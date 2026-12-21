package org.prelle.realmrunner.mapper.graph;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.chocosolver.solver.Model;
import org.chocosolver.solver.Solution;
import org.chocosolver.solver.Solver;
import org.chocosolver.solver.search.limits.FailCounter;
import org.chocosolver.solver.search.restart.LubyCutoff;
import org.chocosolver.solver.search.restart.Restarter;
import org.chocosolver.solver.search.strategy.Search;
import org.chocosolver.solver.variables.BoolVar;
import org.chocosolver.solver.variables.IntVar;

/**
 * Constraint-programming graph layout for relative MUD maps powered by Choco-solver.
 * <p>
 * Solves each Z-level independently on an integer grid with the following goals:
 * <ul>
 *   <li>No node-node overlaps ({@code diffN} on 1x1 room cells)</li>
 *   <li>Preservation of compass directions (N/E/S/W and diagonals)</li>
 *   <li>No node-edge overlaps (a straight corridor edge must not pass through an unrelated room)</li>
 *   <li>Minimal total Manhattan edge length and minimal orthogonal edge crossings</li>
 * </ul>
 * Before building the strict CP model, rooms connected by {@code NORTH/SOUTH} chains
 * share a single column variable ({@code X}) and rooms connected by {@code EAST/WEST}
 * chains share a single row variable ({@code Y}) via Union-Find. Tarjan's SCC algorithm
 * is run on the resulting X/Y inequality graphs to detect non-Euclidean cycles so that
 * only contradicting edges are relaxed instead of degrading the entire floor.
 * <p>
 * If the strict model still cannot be solved (e.g. timeout or complex geometric conflict),
 * a relaxed fallback treats direction and node-edge rules as high-penalty soft constraints.
 */
public class ConstraintGraphLayout {

    private static final Logger logger = System.getLogger(ConstraintGraphLayout.class.getPackageName());

    public static final long DEFAULT_TIMEOUT_MS = 2500L;
    private static final int MAX_ROOMS_FOR_SOLVER = 120;
    private static final int MAX_CROSSING_PAIRS = 250;
    private static final int SOFT_DIRECTION_PENALTY = 100;
    private static final int SOFT_NODE_EDGE_PENALTY = 50;
    private static final int CROSSING_PENALTY = 4;
    private static final int WEIGHT_INSIDE_BOTH = 4;
    private static final int WEIGHT_INSIDE_ONE = 2;
    private static final int WEIGHT_OUTDOOR = 1;

    private static final ExecutorService RELAYOUT_EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "MapLayoutSolver");
        t.setDaemon(true);
        t.setPriority(Math.max(Thread.MIN_PRIORITY, Thread.NORM_PRIORITY - 1));
        return t;
    });

    private static final Object SCHEDULER_LOCK = new Object();
    private static final Map<MapGraph, Map<Integer, LayoutTask>> ACTIVE_TASKS = new WeakHashMap<>();

    private static final class LayoutTask {
        boolean pending;
        boolean force;
        boolean checkNeedsRelayout;
        long timeoutMs;
        final CompletableFuture<Boolean> future = new CompletableFuture<>();
    }

    private record NormalizedEdge(int u, int v, Direction dir, boolean reciprocal, int weight) {
        boolean isHorizontal() {
            return dir == Direction.EAST;
        }

        boolean isVertical() {
            return dir == Direction.SOUTH;
        }

        boolean isCardinal() {
            return dir == Direction.EAST || dir == Direction.SOUTH;
        }
    }

    private record LevelData(List<RoomNode> rooms, List<NormalizedEdge> edges) {}

    private record GroupPair(int gx, int gy) {}

    private record StrictModelResult(int[][] coords, boolean timedOut) {}

    private record MacroNode(int[] roomIndices, int[] relX, int[] relY, int width, int height) {}

    private record MacroInfo(List<MacroNode> nodes, int[] macroOf, int collapsedClusters) {
        boolean isInternal(NormalizedEdge e) {
            return macroOf[e.u()] == macroOf[e.v()];
        }

        static MacroInfo identity(int n) {
            List<MacroNode> nodes = new ArrayList<>(n);
            int[] macroOf = new int[n];
            for (int i = 0; i < n; i++) {
                nodes.add(new MacroNode(new int[] { i }, new int[] { 0 }, new int[] { 0 }, 1, 1));
                macroOf[i] = i;
            }
            return new MacroInfo(nodes, macroOf, 0);
        }
    }

    private record PartitionResult(
            List<NormalizedEdge> strictEdges,
            List<NormalizedEdge> relaxedEdges,
            int[] gx, int[] gy,
            int[] ox, int[] oy,
            int numX, int numY) {}

    /**
     * Union-Find tracking relative integer offsets: {@code coord[i] = coord[parent[i]] + offset[i]}.
     */
    private static final class WeightedUnionFind {
        private final int[] parent;
        private final int[] offset;

        WeightedUnionFind(int n) {
            parent = new int[n];
            offset = new int[n];
            for (int i = 0; i < n; i++) parent[i] = i;
        }

        int find(int a) {
            if (parent[a] != a) {
                int root = find(parent[a]);
                offset[a] += offset[parent[a]];
                parent[a] = root;
            }
            return parent[a];
        }

        int offsetOf(int a) {
            find(a);
            return offset[a];
        }

        /**
         * Enforce {@code coord[b] - coord[a] == delta}.
         *
         * @return {@code false} if already in the same group with a contradicting offset
         */
        boolean union(int a, int b, int delta) {
            int ra = find(a);
            int rb = find(b);
            if (ra == rb) {
                return (offset[b] - offset[a]) == delta;
            }
            // Attach rb under ra so that offset[b] becomes offset[a] + delta
            parent[rb] = ra;
            offset[rb] = offset[a] + delta - offset[b];
            return true;
        }

        void compact(int[] outGroup, int[] outOffset, int[] outGroupCount) {
            Map<Integer, Integer> map = new HashMap<>();
            int n = parent.length;
            for (int i = 0; i < n; i++) {
                int r = find(i);
                outGroup[i] = map.computeIfAbsent(r, k -> map.size());
                outOffset[i] = offset[i];
            }
            int numGroups = map.size();
            outGroupCount[0] = numGroups;

            // Shift every group so its minimum offset is 0
            int[] minOff = new int[numGroups];
            java.util.Arrays.fill(minOff, Integer.MAX_VALUE);
            for (int i = 0; i < n; i++) {
                int g = outGroup[i];
                if (outOffset[i] < minOff[g]) minOff[g] = outOffset[i];
            }
            for (int i = 0; i < n; i++) {
                outOffset[i] -= minOff[outGroup[i]];
            }
        }
    }

    //-------------------------------------------------------------------
    private ConstraintGraphLayout() {
    }

    //-------------------------------------------------------------------
    /**
     * Detect whether a Z-level currently has any node-node overlap or any
     * reciprocal cardinal edge (length &gt; 1) passing through an unrelated room.
     * Non-reciprocal (one-way) edges are ignored so known secret passages or
     * bridge ramps do not re-trigger layout continuously.
     */
    public static boolean hasOverlapOnLevel(MapGraph graph, int z) {
        if (graph == null || graph.isServerLayout()) return false;
        LevelData data = extractLevel(graph, z);
        List<RoomNode> rooms = data.rooms();
        if (rooms.size() < 2) return false;

        Set<Coord3D> occupied = new HashSet<>(rooms.size() * 2);
        for (RoomNode r : rooms) {
            if (!occupied.add(r.getCoord())) {
                return true; // node-node overlap
            }
        }

        for (NormalizedEdge e : data.edges()) {
            if (!e.isCardinal() || !e.reciprocal()) continue;
            Coord3D cu = rooms.get(e.u()).getCoord();
            Coord3D cv = rooms.get(e.v()).getCoord();
            if (e.isHorizontal() && cu.y() == cv.y()) {
                int minX = Math.min(cu.x(), cv.x());
                int maxX = Math.max(cu.x(), cv.x());
                if (maxX - minX <= 1) continue;
                for (int w = 0; w < rooms.size(); w++) {
                    if (w == e.u() || w == e.v()) continue;
                    Coord3D cw = rooms.get(w).getCoord();
                    if (cw.y() == cu.y() && cw.x() > minX && cw.x() < maxX) {
                        return true;
                    }
                }
            } else if (e.isVertical() && cu.x() == cv.x()) {
                int minY = Math.min(cu.y(), cv.y());
                int maxY = Math.max(cu.y(), cv.y());
                if (maxY - minY <= 1) continue;
                for (int w = 0; w < rooms.size(); w++) {
                    if (w == e.u() || w == e.v()) continue;
                    Coord3D cw = rooms.get(w).getCoord();
                    if (cw.x() == cu.x() && cw.y() > minY && cw.y() < maxY) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    //-------------------------------------------------------------------
    /**
     * Detect whether a Z-level needs rebalancing: either it has a node-node or
     * reciprocal node-edge overlap, or a reciprocal cardinal/diagonal edge is
     * misaligned or points in the wrong direction.
     */
    public static boolean needsRelayout(MapGraph graph, int z) {
        if (hasOverlapOnLevel(graph, z)) {
            return true;
        }
        if (graph == null || graph.isServerLayout()) return false;
        LevelData data = extractLevel(graph, z);
        List<RoomNode> rooms = data.rooms();
        for (NormalizedEdge e : data.edges()) {
            if (!e.reciprocal()) continue;
            Coord3D cu = rooms.get(e.u()).getCoord();
            Coord3D cv = rooms.get(e.v()).getCoord();
            switch (e.dir()) {
                case EAST -> {
                    if (cu.y() != cv.y() || cv.x() <= cu.x()) return true;
                }
                case SOUTH -> {
                    if (cu.x() != cv.x() || cv.y() <= cu.y()) return true;
                }
                case NORTHEAST -> {
                    if (cv.x() <= cu.x() || cv.y() >= cu.y()) return true;
                }
                case SOUTHEAST -> {
                    if (cv.x() <= cu.x() || cv.y() <= cu.y()) return true;
                }
                default -> {}
            }
        }
        // Check if any collapsible multi-room Inside cluster is currently split or invaded
        MacroInfo macros = buildInsideMacros(graph.getZoneId(), data);
        if (macros.collapsedClusters() > 0) {
            for (MacroNode mn : macros.nodes()) {
                int[] members = mn.roomIndices();
                if (members.length < 2) continue;
                int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
                int minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
                for (int idx : members) {
                    Coord3D c = rooms.get(idx).getCoord();
                    if (c.x() < minX) minX = c.x();
                    if (c.x() > maxX) maxX = c.x();
                    if (c.y() < minY) minY = c.y();
                    if (c.y() > maxY) maxY = c.y();
                }
                if ((maxX - minX + 1) > mn.width() || (maxY - minY + 1) > mn.height()) {
                    return true;
                }
                if (members.length == mn.width() * mn.height()) {
                    for (int w = 0; w < rooms.size(); w++) {
                        if (macros.macroOf()[w] == macros.macroOf()[members[0]]) continue;
                        Coord3D c = rooms.get(w).getCoord();
                        if (c.x() >= minX && c.x() <= maxX && c.y() >= minY && c.y() <= maxY) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    //-------------------------------------------------------------------
    /**
     * Re-layout every Z-level present in the graph using the default timeout.
     *
     * @return {@code true} if at least one Z-level was solved successfully
     */
    public static boolean relayout(MapGraph graph) {
        return relayout(graph, DEFAULT_TIMEOUT_MS);
    }

    //-------------------------------------------------------------------
    /**
     * Re-layout every Z-level present in the graph.
     *
     * @param timeoutMsPerLevel Maximum solver runtime per Z-level in milliseconds
     * @return {@code true} if at least one Z-level was solved successfully
     */
    public static boolean relayout(MapGraph graph, long timeoutMsPerLevel) {
        if (graph == null || graph.isEmpty()) return false;
        Set<Integer> levels = new LinkedHashSet<>();
        for (RoomNode r : graph.getRooms()) {
            if (r.getCoord() != null) {
                levels.add(r.getCoord().z());
            }
        }
        boolean anyChanged = false;
        for (int z : levels) {
            anyChanged |= relayoutLevel(graph, z, timeoutMsPerLevel);
        }
        return anyChanged;
    }

    //-------------------------------------------------------------------
    /**
     * Schedule an asynchronous, coalesced overlap/relayout check and Choco solve
     * for {@code z} on the dedicated background {@code MapLayoutSolver} thread.
     * Returns immediately without blocking event processing.
     *
     * @param checkNeedsRelayout If {@code true}, also trigger a solve when topology changed and edges/clusters are misaligned
     * @return A future completing with {@code true} if a new layout was applied
     */
    public static CompletableFuture<Boolean> scheduleRelayoutLevel(MapGraph graph, int z, boolean checkNeedsRelayout) {
        if (graph == null || graph.isServerLayout()) {
            return CompletableFuture.completedFuture(false);
        }
        return scheduleInternal(graph, z, false, checkNeedsRelayout, DEFAULT_TIMEOUT_MS);
    }

    //-------------------------------------------------------------------
    /**
     * Schedule an unconditional asynchronous relayout of {@code z} (e.g. manual Rebuild button)
     * serialized on the same background solver thread as automatic relayouts.
     */
    public static CompletableFuture<Boolean> scheduleForceRelayoutLevel(MapGraph graph, int z) {
        return scheduleForceRelayoutLevel(graph, z, DEFAULT_TIMEOUT_MS);
    }

    //-------------------------------------------------------------------
    /**
     * Schedule an unconditional asynchronous relayout of {@code z} with a custom timeout.
     */
    public static CompletableFuture<Boolean> scheduleForceRelayoutLevel(MapGraph graph, int z, long timeoutMs) {
        if (graph == null || graph.isServerLayout()) {
            return CompletableFuture.completedFuture(false);
        }
        return scheduleInternal(graph, z, true, true, timeoutMs);
    }

    //-------------------------------------------------------------------
    /**
     * Wait until no background relayout tasks are pending or running for {@code graph}.
     * Intended primarily for deterministic unit tests and shutdown hooks.
     *
     * @return {@code true} if the graph became idle before {@code timeoutMs} elapsed
     */
    public static boolean awaitPendingRelayouts(MapGraph graph, long timeoutMs) throws InterruptedException {
        if (graph == null) return true;
        long deadline = System.currentTimeMillis() + Math.max(0L, timeoutMs);
        synchronized (SCHEDULER_LOCK) {
            while (true) {
                Map<Integer, LayoutTask> byZ = ACTIVE_TASKS.get(graph);
                if (byZ == null || byZ.isEmpty()) {
                    return true;
                }
                long remaining = deadline - System.currentTimeMillis();
                if (remaining <= 0L) {
                    return false;
                }
                SCHEDULER_LOCK.wait(remaining);
            }
        }
    }

    //-------------------------------------------------------------------
    private static CompletableFuture<Boolean> scheduleInternal(
            MapGraph graph, int z, boolean force, boolean checkNeedsRelayout, long timeoutMs) {
        synchronized (SCHEDULER_LOCK) {
            Map<Integer, LayoutTask> byZ = ACTIVE_TASKS.computeIfAbsent(graph, _ -> new HashMap<>());
            LayoutTask task = byZ.get(z);
            if (task != null) {
                task.pending = true;
                task.force |= force;
                task.checkNeedsRelayout |= checkNeedsRelayout;
                task.timeoutMs = Math.max(task.timeoutMs, timeoutMs);
                return task.future;
            }
            task = new LayoutTask();
            task.pending = true;
            task.force = force;
            task.checkNeedsRelayout = checkNeedsRelayout;
            task.timeoutMs = timeoutMs;
            byZ.put(z, task);
            final LayoutTask scheduled = task;
            RELAYOUT_EXECUTOR.execute(() -> runLayoutTask(graph, z, scheduled));
            return scheduled.future;
        }
    }

    //-------------------------------------------------------------------
    private static void runLayoutTask(MapGraph graph, int z, LayoutTask task) {
        boolean anyApplied = false;
        Throwable error = null;
        try {
            while (true) {
                boolean force;
                boolean checkNeedsRelayout;
                long timeoutMs;
                synchronized (SCHEDULER_LOCK) {
                    if (!task.pending) {
                        break;
                    }
                    task.pending = false;
                    force = task.force;
                    checkNeedsRelayout = task.checkNeedsRelayout;
                    timeoutMs = task.timeoutMs;
                    task.force = false;
                    task.checkNeedsRelayout = false;
                }

                if (graph.isServerLayout()) {
                    continue;
                }

                long genBefore = graph.getLayoutGeneration();
                boolean shouldSolve = force
                        || hasOverlapOnLevel(graph, z)
                        || (checkNeedsRelayout && needsRelayout(graph, z));
                if (!shouldSolve) {
                    continue;
                }

                boolean applied = relayoutLevelInternal(graph, z, timeoutMs, genBefore);
                if (applied) {
                    anyApplied = true;
                } else if (graph.getLayoutGeneration() != genBefore) {
                    // Graph mutated while solving: discard stale result and re-solve once on latest snapshot
                    logger.log(Level.DEBUG,
                            "Discarded stale Choco layout on zone {0} level {1} (gen {2} -> {3}); re-queuing",
                            graph.getZoneId(), z, genBefore, graph.getLayoutGeneration());
                    synchronized (SCHEDULER_LOCK) {
                        task.pending = true;
                        task.force |= force;
                        task.checkNeedsRelayout |= checkNeedsRelayout;
                        task.timeoutMs = Math.max(task.timeoutMs, timeoutMs);
                    }
                }
            }
        } catch (Throwable t) {
            error = t;
            logger.log(Level.WARNING, "Async Choco layout failed for zone " + graph.getZoneId() + " level " + z, t);
        } finally {
            synchronized (SCHEDULER_LOCK) {
                Map<Integer, LayoutTask> byZ = ACTIVE_TASKS.get(graph);
                if (byZ != null) {
                    byZ.remove(z, task);
                    if (byZ.isEmpty()) {
                        ACTIVE_TASKS.remove(graph);
                    }
                }
                SCHEDULER_LOCK.notifyAll();
            }
            if (error != null) {
                task.future.completeExceptionally(error);
            } else {
                task.future.complete(anyApplied);
            }
        }
    }

    //-------------------------------------------------------------------
    /**
     * Re-layout a single Z-level of {@code graph} using the default timeout.
     *
     * @return {@code true} if a valid layout was found and applied
     */
    public static boolean relayoutLevel(MapGraph graph, int z) {
        return relayoutLevel(graph, z, DEFAULT_TIMEOUT_MS);
    }

    //-------------------------------------------------------------------
    /**
     * Re-layout a single Z-level of {@code graph}.
     *
     * @param timeoutMs Maximum solver runtime in milliseconds (shared across strict and relaxed pass)
     * @return {@code true} if a valid layout was found and applied
     */
    public static boolean relayoutLevel(MapGraph graph, int z, long timeoutMs) {
        return relayoutLevelInternal(graph, z, timeoutMs, null);
    }

    //-------------------------------------------------------------------
    private static boolean relayoutLevelInternal(MapGraph graph, int z, long timeoutMs, Long expectedGeneration) {
        if (graph == null) return false;
        if (graph.isServerLayout()) {
            logger.log(Level.INFO, "Skipping Choco layout on zone {0} level {1}: layout is provided by server/MMP",
                    graph.getZoneId(), z);
            return false;
        }
        LevelData data = extractLevel(graph, z);
        int n = data.rooms().size();
        if (n < 2) return false;
        if (n > MAX_ROOMS_FOR_SOLVER) {
            logger.log(Level.INFO, "Skipping Choco layout on zone {0} level {1}: {2} rooms exceeds limit {3}",
                    graph.getZoneId(), z, n, MAX_ROOMS_FOR_SOLVER);
            return false;
        }

        long t0 = System.currentTimeMillis();
        MacroInfo macros = buildInsideMacros(graph.getZoneId(), data);
        if (macros.collapsedClusters() > 0) {
            logger.log(Level.INFO,
                    "Choco collapsed {0} Inside cluster(s) on zone {1} level {2}: {3} rooms -> {4} macro-nodes",
                    macros.collapsedClusters(), graph.getZoneId(), z, n, macros.nodes().size());
        }

        // Partition out only contradicting external edges (via Weighted Union-Find + Bellman-Ford cycle check)
        boolean hasOneWay = data.edges().stream().anyMatch(e -> !macros.isInternal(e) && !e.reciprocal());
        boolean skipTier1 = hasOneWay && macros.nodes().size() > 35;

        PartitionResult activePartition;
        StrictModelResult strict;
        int[][] solved = null;

        if (!skipTier1) {
            PartitionResult partition = partitionConsistentEdges(graph.getZoneId(), data, macros, true);
            boolean hasOneWayInStrict = partition.strictEdges().stream().anyMatch(e -> !e.reciprocal());
            long strictBudget = Math.max(150L, hasOneWayInStrict ? timeoutMs / 3 : timeoutMs / 2);
            strict = solveStrict(data, macros, partition, true, strictBudget);
            solved = strict.coords();

            if (solved != null) {
                compactSolution(data, macros, partition, solved[0], solved[1]);
                long dt = System.currentTimeMillis() - t0;
                logger.log(Level.INFO,
                        "Choco strict layout solved zone {0} level {1}: {2} rooms ({3} macro-nodes, {4} X-groups, {5} Y-groups, {6} relaxed edges) in {7} ms",
                        graph.getZoneId(), z, n, macros.nodes().size(), partition.numX(), partition.numY(), partition.relaxedEdges().size(), dt);
                return applySolution(graph, z, data.rooms(), solved[0], solved[1], expectedGeneration);
            }
            activePartition = partition;
            hasOneWay = hasOneWayInStrict;
        } else {
            activePartition = null;
            strict = new StrictModelResult(null, false);
        }

        // Tier 1b: if one-way secret doors / shortcuts glued unrelated buildings together,
        // keep bidirectional streets strictly orthogonal + hard node-edge, relax one-way edges to soft penalties.
        if (hasOneWay) {
            PartitionResult bidirPartition = partitionConsistentEdges(graph.getZoneId(), data, macros, false);
            long bidirBudget = Math.max(200L, (timeoutMs - (System.currentTimeMillis() - t0)) * 3 / 4);
            if (!skipTier1) {
                logger.log(Level.INFO,
                        "Choco strict tier-1 {0} on zone {1} level {2} ({3} rooms, {4} macro-nodes, {5} X-groups, {6} Y-groups, {7} relaxed edges) — retrying with one-way edges relaxed ({8} ms)",
                        strict.timedOut() ? "timed out" : "infeasible",
                        graph.getZoneId(), z, n, macros.nodes().size(), activePartition.numX(), activePartition.numY(), activePartition.relaxedEdges().size(), bidirBudget);
            }

            StrictModelResult bidir = solveStrict(data, macros, bidirPartition, true, bidirBudget);
            solved = bidir.coords();
            if (solved != null) {
                compactSolution(data, macros, bidirPartition, solved[0], solved[1]);
                long dt = System.currentTimeMillis() - t0;
                logger.log(Level.INFO,
                        "Choco strict(one-way-soft) layout solved zone {0} level {1}: {2} rooms ({3} macro-nodes, {4} X-groups, {5} Y-groups, {6} relaxed edges) in {7} ms",
                        graph.getZoneId(), z, n, macros.nodes().size(), bidirPartition.numX(), bidirPartition.numY(), bidirPartition.relaxedEdges().size(), dt);
                return applySolution(graph, z, data.rooms(), solved[0], solved[1], expectedGeneration);
            }
            activePartition = bidirPartition;
            strict = bidir;
        }

        // Tier 2: keep all consistent compass directions strictly orthogonal (Union-Find X/Y chains),
        // only relax node-edge non-overlap to a high-penalty soft constraint.
        long tier2Budget = Math.max(150L, (timeoutMs - (System.currentTimeMillis() - t0)) * 2 / 3);
        logger.log(Level.INFO,
                "Choco strict tier-1/1b {0} on zone {1} level {2} ({3} rooms, {4} macro-nodes, {5} X-groups, {6} Y-groups, {7} relaxed edges) — trying strict directions with soft node-edge ({8} ms)",
                strict.timedOut() ? "timed out" : "infeasible",
                graph.getZoneId(), z, n, macros.nodes().size(), activePartition.numX(), activePartition.numY(), activePartition.relaxedEdges().size(), tier2Budget);

        StrictModelResult tier2 = solveStrict(data, macros, activePartition, false, tier2Budget);
        solved = tier2.coords();
        if (solved != null) {
            long dt = System.currentTimeMillis() - t0;
            logger.log(Level.INFO,
                    "Choco strict(soft-node-edge) layout solved zone {0} level {1}: {2} rooms ({3} macro-nodes, {4} X-groups, {5} Y-groups, {6} relaxed edges) in {7} ms",
                    graph.getZoneId(), z, n, macros.nodes().size(), activePartition.numX(), activePartition.numY(), activePartition.relaxedEdges().size(), dt);
            return applySolution(graph, z, data.rooms(), solved[0], solved[1], expectedGeneration);
        }

        // Tier 3: last-resort full relaxed fallback
        long relaxedBudget = Math.max(150L, timeoutMs - (System.currentTimeMillis() - t0));
        logger.log(Level.INFO,
                "Choco strict tier-2 {0} on zone {1} level {2} — falling back to relaxed pass ({3} ms)",
                tier2.timedOut() ? "timed out" : "infeasible",
                graph.getZoneId(), z, relaxedBudget);

        solved = solveRelaxed(data, relaxedBudget);
        if (solved == null) {
            logger.log(Level.WARNING, "Choco layout could not find a solution on zone {0} level {1} ({2} rooms, timeout={3} ms)",
                    graph.getZoneId(), z, n, timeoutMs);
            return false;
        }

        logger.log(Level.INFO, "Choco relaxed layout solved zone {0} level {1} in {2} ms",
                graph.getZoneId(), z, System.currentTimeMillis() - t0);
        return applySolution(graph, z, data.rooms(), solved[0], solved[1], expectedGeneration);
    }

    //-------------------------------------------------------------------
    /**
     * Collapse contiguous bidirectional {@code Inside} components into rigid
     * rectangular macro-nodes so buildings stay tightly grouped and nothing
     * unrelated can be placed inside them.
     */
    private static MacroInfo buildInsideMacros(String zoneId, LevelData data) {
        List<RoomNode> rooms = data.rooms();
        int n = rooms.size();
        if (n < 2) return MacroInfo.identity(n);

        // Build adjacency over reciprocal cardinal edges connecting two Inside rooms
        List<List<Integer>> insideAdj = new ArrayList<>(n);
        for (int i = 0; i < n; i++) insideAdj.add(new ArrayList<>());
        for (NormalizedEdge e : data.edges()) {
            if (!e.reciprocal() || !e.isCardinal()) continue;
            if (isInside(rooms.get(e.u())) && isInside(rooms.get(e.v()))) {
                insideAdj.get(e.u()).add(e.v());
                insideAdj.get(e.v()).add(e.u());
            }
        }

        boolean[] visited = new boolean[n];
        List<MacroNode> macros = new ArrayList<>();
        int[] macroOf = new int[n];
        int collapsed = 0;

        for (int i = 0; i < n; i++) {
            if (visited[i]) continue;
            if (!isInside(rooms.get(i)) || insideAdj.get(i).isEmpty()) {
                visited[i] = true;
                macroOf[i] = macros.size();
                macros.add(new MacroNode(new int[] { i }, new int[] { 0 }, new int[] { 0 }, 1, 1));
                continue;
            }

            // BFS component of Inside rooms
            List<Integer> comp = new ArrayList<>();
            Deque<Integer> queue = new ArrayDeque<>();
            visited[i] = true;
            queue.add(i);
            while (!queue.isEmpty()) {
                int u = queue.poll();
                comp.add(u);
                for (int v : insideAdj.get(u)) {
                    if (!visited[v]) {
                        visited[v] = true;
                        queue.add(v);
                    }
                }
            }

            MacroNode packed = (comp.size() > 1) ? tryPackInsideCluster(data, comp) : null;
            if (packed != null) {
                int mIdx = macros.size();
                macros.add(packed);
                for (int r : packed.roomIndices()) {
                    macroOf[r] = mIdx;
                }
                collapsed++;
            } else {
                for (int r : comp) {
                    macroOf[r] = macros.size();
                    macros.add(new MacroNode(new int[] { r }, new int[] { 0 }, new int[] { 0 }, 1, 1));
                }
            }
        }
        return new MacroInfo(macros, macroOf, collapsed);
    }

    //-------------------------------------------------------------------
    private static MacroNode tryPackInsideCluster(LevelData data, List<Integer> comp) {
        int size = comp.size();
        Map<Integer, Integer> localIdx = new HashMap<>(size * 2);
        int[] roomIndices = new int[size];
        for (int k = 0; k < size; k++) {
            roomIndices[k] = comp.get(k);
            localIdx.put(comp.get(k), k);
        }

        // Gather reciprocal cardinal edges internal to this cluster
        List<NormalizedEdge> internal = new ArrayList<>();
        for (NormalizedEdge e : data.edges()) {
            Integer lu = localIdx.get(e.u());
            Integer lv = localIdx.get(e.v());
            if (lu != null && lv != null && e.reciprocal() && e.isCardinal()) {
                internal.add(new NormalizedEdge(lu, lv, e.dir(), true, e.weight()));
            }
        }

        // Fast BFS grid walk first
        int[] rx = new int[size];
        int[] ry = new int[size];
        boolean[] placed = new boolean[size];
        List<List<int[]>> adj = new ArrayList<>(size);
        for (int k = 0; k < size; k++) adj.add(new ArrayList<>());
        for (NormalizedEdge e : internal) {
            adj.get(e.u()).add(new int[] { e.v(), e.dir().getDx(), e.dir().getDy() });
            adj.get(e.v()).add(new int[] { e.u(), -e.dir().getDx(), -e.dir().getDy() });
        }

        boolean bfsOk = true;
        Deque<Integer> q = new ArrayDeque<>();
        placed[0] = true;
        q.add(0);
        while (!q.isEmpty() && bfsOk) {
            int u = q.poll();
            for (int[] step : adj.get(u)) {
                int v = step[0];
                int nx = rx[u] + step[1];
                int ny = ry[u] + step[2];
                if (!placed[v]) {
                    placed[v] = true;
                    rx[v] = nx;
                    ry[v] = ny;
                    q.add(v);
                } else if (rx[v] != nx || ry[v] != ny) {
                    bfsOk = false;
                    break;
                }
            }
        }

        if (bfsOk && isMacroPackingValid(data, roomIndices, localIdx, internal, rx, ry)) {
            return normalizeMacro(roomIndices, rx, ry);
        }

        // Fallback: tiny mini-Choco solve for irregular buildings (<= 20 rooms)
        if (size > 20) return null;
        List<RoomNode> subRooms = new ArrayList<>(size);
        for (int idx : roomIndices) subRooms.add(data.rooms().get(idx));
        LevelData subData = new LevelData(subRooms, internal);
        MacroInfo subMacros = MacroInfo.identity(size);
        PartitionResult subPart = partitionConsistentEdges("cluster", subData, subMacros, false);
        if (!subPart.relaxedEdges().isEmpty()) return null;
        StrictModelResult res = solveStrict(subData, subMacros, subPart, true, 120L);
        if (res.coords() == null) return null;
        int[] sx = res.coords()[0];
        int[] sy = res.coords()[1];
        if (!isMacroPackingValid(data, roomIndices, localIdx, internal, sx, sy)) return null;
        return normalizeMacro(roomIndices, sx, sy);
    }

    //-------------------------------------------------------------------
    private static boolean isMacroPackingValid(
            LevelData data,
            int[] roomIndices,
            Map<Integer, Integer> localIdx,
            List<NormalizedEdge> internal,
            int[] rx, int[] ry) {
        int size = roomIndices.length;

        // 1. Distinct cells
        Set<GroupPair> seen = new HashSet<>(size * 2);
        for (int k = 0; k < size; k++) {
            if (!seen.add(new GroupPair(rx[k], ry[k]))) return false;
        }

        // 2. Internal directions and zero internal node-edge overlaps
        for (NormalizedEdge e : internal) {
            int u = e.u(), v = e.v();
            if (e.isHorizontal()) {
                if (ry[u] != ry[v] || rx[v] <= rx[u]) return false;
                for (int w = 0; w < size; w++) {
                    if (w != u && w != v && ry[w] == ry[u] && rx[w] > rx[u] && rx[w] < rx[v]) return false;
                }
            } else if (e.isVertical()) {
                if (rx[u] != rx[v] || ry[v] <= ry[u]) return false;
                for (int w = 0; w < size; w++) {
                    if (w != u && w != v && rx[w] == rx[u] && ry[w] > ry[u] && ry[w] < ry[v]) return false;
                }
            }
        }

        // 3. No reciprocal external cardinal exit may be blocked by another room of this same cluster
        for (NormalizedEdge e : data.edges()) {
            if (!e.reciprocal() || !e.isCardinal()) continue;
            Integer lu = localIdx.get(e.u());
            Integer lv = localIdx.get(e.v());
            if ((lu == null) == (lv == null)) continue; // both inside or both outside

            int member = (lu != null) ? lu : lv;
            // Direction pointing OUT of the cluster from 'member'
            int dx, dy;
            if (e.isHorizontal()) {
                dx = (lu != null) ? 1 : -1;
                dy = 0;
            } else {
                dx = 0;
                dy = (lu != null) ? 1 : -1;
            }
            for (int w = 0; w < size; w++) {
                if (w == member) continue;
                if (dx != 0 && ry[w] == ry[member] && (rx[w] - rx[member]) * dx > 0) return false;
                if (dy != 0 && rx[w] == rx[member] && (ry[w] - ry[member]) * dy > 0) return false;
            }
        }
        return true;
    }

    //-------------------------------------------------------------------
    private static MacroNode normalizeMacro(int[] roomIndices, int[] rx, int[] ry) {
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
        int minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
        for (int k = 0; k < roomIndices.length; k++) {
            if (rx[k] < minX) minX = rx[k];
            if (rx[k] > maxX) maxX = rx[k];
            if (ry[k] < minY) minY = ry[k];
            if (ry[k] > maxY) maxY = ry[k];
        }
        int[] nx = new int[roomIndices.length];
        int[] ny = new int[roomIndices.length];
        for (int k = 0; k < roomIndices.length; k++) {
            nx[k] = rx[k] - minX;
            ny[k] = ry[k] - minY;
        }
        return new MacroNode(roomIndices, nx, ny, maxX - minX + 1, maxY - minY + 1);
    }

    //-------------------------------------------------------------------
    /**
     * Repeatedly lock rigid Inside macro-nodes, collapse external N/S chains
     * into X groups and E/W chains into Y groups (with integer offsets), and
     * run Bellman-Ford on the resulting X/Y difference-constraint graphs.
     * Whenever a contradiction is found (offset clash, self-loop, same-cell
     * collision, or positive-weight cycle), relax a single offending external
     * edge and re-check.
     */
    private static PartitionResult partitionConsistentEdges(
            String zoneId, LevelData data, MacroInfo macros, boolean includeOneWay) {
        List<RoomNode> rooms = data.rooms();
        int n = rooms.size();
        List<NormalizedEdge> strict = new ArrayList<>();
        List<NormalizedEdge> relaxed = new ArrayList<>();
        for (NormalizedEdge e : data.edges()) {
            if (macros.isInternal(e)) continue;
            if (includeOneWay || e.reciprocal()) {
                strict.add(e);
            } else {
                relaxed.add(e);
            }
        }

        int[] gx = new int[n];
        int[] gy = new int[n];
        int[] ox = new int[n];
        int[] oy = new int[n];
        int[] nxHolder = new int[1];
        int[] nyHolder = new int[1];

        while (true) {
            WeightedUnionFind ufX = new WeightedUnionFind(n);
            WeightedUnionFind ufY = new WeightedUnionFind(n);

            // Lock internal offsets of every collapsed macro-node first (cannot fail)
            for (MacroNode mn : macros.nodes()) {
                int[] members = mn.roomIndices();
                if (members.length < 2) continue;
                int a = members[0];
                for (int k = 1; k < members.length; k++) {
                    ufX.union(a, members[k], mn.relX()[k] - mn.relX()[0]);
                    ufY.union(a, members[k], mn.relY()[k] - mn.relY()[0]);
                }
            }

            NormalizedEdge offender = null;
            String reason = null;
            for (NormalizedEdge e : strict) {
                boolean ok = true;
                if (e.isVertical()) ok = ufX.union(e.u(), e.v(), 0);
                else if (e.isHorizontal()) ok = ufY.union(e.u(), e.v(), 0);
                if (!ok) {
                    offender = e;
                    reason = "macro-offset-conflict";
                    break;
                }
            }

            if (offender == null) {
                ufX.compact(gx, ox, nxHolder);
                ufY.compact(gy, oy, nyHolder);
                int numX = nxHolder[0];
                int numY = nyHolder[0];

                // 1. Direct self-loop contradictions (e.g. EAST edge where x[v] <= x[u] already)
                for (NormalizedEdge e : strict) {
                    boolean badX = (e.isHorizontal() || e.dir() == Direction.NORTHEAST || e.dir() == Direction.SOUTHEAST)
                            && gx[e.u()] == gx[e.v()] && ox[e.v()] <= ox[e.u()];
                    boolean badY = (e.isVertical() || e.dir() == Direction.SOUTHEAST)
                            && gy[e.u()] == gy[e.v()] && oy[e.v()] <= oy[e.u()];
                    boolean badNE = (e.dir() == Direction.NORTHEAST)
                            && gy[e.u()] == gy[e.v()] && oy[e.v()] >= oy[e.u()];
                    if (badX || badY || badNE) {
                        offender = e;
                        reason = "self-loop";
                        break;
                    }
                }

                // 2. Two distinct rooms forced onto the exact same cell
                if (offender == null) {
                    Map<List<Integer>, Integer> cellOwner = new HashMap<>(n * 2);
                    for (int i = 0; i < n; i++) {
                        List<Integer> key = List.of(gx[i], ox[i], gy[i], oy[i]);
                        Integer prev = cellOwner.putIfAbsent(key, i);
                        if (prev != null) {
                            offender = pickEdgeIncidentTo(strict, rooms, prev, i);
                            reason = "same-cell(" + rooms.get(prev).getId() + "," + rooms.get(i).getId() + ")";
                            break;
                        }
                    }
                }

                // 3. Positive-weight cycle on X-inequality graph
                if (offender == null) {
                    offender = findCycleEdge(strict, rooms, gx, ox, numX, true);
                    if (offender != null) reason = "X-cycle";
                }

                // 4. Positive-weight cycle on Y-inequality graph
                if (offender == null) {
                    offender = findCycleEdge(strict, rooms, gy, oy, numY, false);
                    if (offender != null) reason = "Y-cycle";
                }

                if (offender == null) {
                    return new PartitionResult(strict, relaxed, gx, gy, ox, oy, numX, numY);
                }
            }

            strict.remove(offender);
            relaxed.add(offender);
            logger.log(Level.INFO, "Choco relaxing contradicting edge in zone {0}: {1} --{2}--> {3} ({4})",
                    zoneId,
                    rooms.get(offender.u()).getId(),
                    offender.dir(),
                    rooms.get(offender.v()).getId(),
                    reason);
        }
    }

    //-------------------------------------------------------------------
    /**
     * Detect an inconsistent positive-gain cycle among strict difference
     * constraints {@code G[from] + off[from] + 1 <= G[to] + off[to]} using
     * Bellman-Ford, and return the highest-scoring edge on that cycle.
     */
    private static NormalizedEdge findCycleEdge(
            List<NormalizedEdge> edges,
            List<RoomNode> rooms,
            int[] groupOf,
            int[] offOf,
            int numGroups,
            boolean xAxis) {
        int[] from = new int[edges.size()];
        int[] to = new int[edges.size()];
        int[] gain = new int[edges.size()];
        NormalizedEdge[] edgeRef = new NormalizedEdge[edges.size()];
        int m = 0;

        for (NormalizedEdge e : edges) {
            boolean matches = xAxis
                    ? (e.dir() == Direction.EAST || e.dir() == Direction.NORTHEAST || e.dir() == Direction.SOUTHEAST)
                    : (e.dir() == Direction.SOUTH || e.dir() == Direction.SOUTHEAST);
            boolean reversed = !xAxis && e.dir() == Direction.NORTHEAST; // NE: y[v] < y[u]
            if (!matches && !reversed) continue;
            int u = reversed ? e.v() : e.u();
            int v = reversed ? e.u() : e.v();
            int gu = groupOf[u];
            int gv = groupOf[v];
            int g = offOf[u] - offOf[v] + 1;
            if (gu == gv) {
                if (g > 0) return e;
                continue;
            }
            from[m] = gu;
            to[m] = gv;
            gain[m] = g;
            edgeRef[m] = e;
            m++;
        }

        if (m == 0) return null;

        // Bellman-Ford longest-path (initialized to 0 so all components are checked simultaneously)
        int[] dist = new int[numGroups];
        int[] prevNode = new int[numGroups];
        int[] prevArc = new int[numGroups];
        java.util.Arrays.fill(prevNode, -1);
        java.util.Arrays.fill(prevArc, -1);

        int lastUpdated = -1;
        for (int iter = 0; iter < numGroups; iter++) {
            lastUpdated = -1;
            for (int i = 0; i < m; i++) {
                int nd = dist[from[i]] + gain[i];
                if (nd > dist[to[i]]) {
                    dist[to[i]] = nd;
                    prevNode[to[i]] = from[i];
                    prevArc[to[i]] = i;
                    lastUpdated = to[i];
                }
            }
            if (lastUpdated == -1) return null; // consistent!
        }

        // Step back numGroups times to guarantee we land inside the actual cycle
        int cur = lastUpdated;
        for (int i = 0; i < numGroups && cur != -1; i++) {
            cur = prevNode[cur];
        }
        if (cur == -1) return null;

        int start = cur;
        NormalizedEdge best = null;
        int bestScore = Integer.MIN_VALUE;
        do {
            int arc = prevArc[cur];
            if (arc == -1) break;
            NormalizedEdge e = edgeRef[arc];
            int score = relaxationScore(e, rooms);
            if (score > bestScore) {
                bestScore = score;
                best = e;
            }
            cur = prevNode[cur];
        } while (cur != start && cur != -1);

        return best;
    }

    //-------------------------------------------------------------------
    private static NormalizedEdge pickEdgeIncidentTo(
            List<NormalizedEdge> strict, List<RoomNode> rooms, int a, int b) {
        NormalizedEdge best = null;
        int bestScore = Integer.MIN_VALUE;
        for (NormalizedEdge e : strict) {
            if (e.u() == a || e.v() == a || e.u() == b || e.v() == b) {
                int score = relaxationScore(e, rooms);
                if (score > bestScore) {
                    bestScore = score;
                    best = e;
                }
            }
        }
        return best;
    }

    //-------------------------------------------------------------------
    /**
     * Prefer relaxing one-way edges first, then diagonals, then currently longest edges.
     */
    private static int relaxationScore(NormalizedEdge e, List<RoomNode> rooms) {
        int score = 0;
        if (!e.reciprocal()) score += 10_000;
        if (!e.isCardinal()) score += 1_000;
        Coord3D cu = rooms.get(e.u()).getCoord();
        Coord3D cv = rooms.get(e.v()).getCoord();
        if (cu != null && cv != null) {
            score += cu.manhattanDistance(cv);
        }
        return score;
    }

    //-------------------------------------------------------------------
    private static StrictModelResult solveStrict(
            LevelData data, MacroInfo macros, PartitionResult p, boolean hardNodeEdge, long timeoutMs) {
        int n = data.rooms().size();
        int[] curSpan = currentSpan(data.rooms());
        int clampedSpanX = Math.min(curSpan[0], Math.max(p.numX(), 12));
        int clampedSpanY = Math.min(curSpan[1], Math.max(p.numY(), 12));
        int maxAllowedX = Math.max(n, 8);
        int maxAllowedY = Math.max(n, 8);
        int tightX = Math.min(maxAllowedX, Math.max(Math.min(Math.max(p.numX() + 4, 8), clampedSpanX + 4), 8));
        int tightY = Math.min(maxAllowedY, Math.max(Math.min(Math.max(p.numY() + 4, 8), clampedSpanY + 4), 8));

        // Ensure tight bounds are large enough to fit the largest offset inside any group
        int maxOx = 0, maxOy = 0;
        for (int o : p.ox()) if (o > maxOx) maxOx = o;
        for (int o : p.oy()) if (o > maxOy) maxOy = o;
        tightX = Math.max(tightX, maxOx + 2);
        tightY = Math.max(tightY, maxOy + 2);

        long deadline = System.currentTimeMillis() + timeoutMs;
        StrictModelResult first = solveStrictWithBounds(data, macros, p, hardNodeEdge, tightX, tightY,
                Math.max(80L, (timeoutMs * 4) / 5));
        if (first.coords() != null || first.timedOut()) {
            return first;
        }

        // Only widen bounds if the tight model was proven unsatisfiable (not timed out).
        // Guarantee the widened box can fit every group and macro offset regardless of curSpan.
        long remaining = deadline - System.currentTimeMillis();
        int wideX = Math.min(Math.max(n + maxOx, 12), Math.max(p.numX() + maxOx + 4, tightX + 6));
        int wideY = Math.min(Math.max(n + maxOy, 12), Math.max(p.numY() + maxOy + 4, tightY + 6));
        if (remaining > 40L && (wideX > tightX || wideY > tightY)) {
            return solveStrictWithBounds(data, macros, p, hardNodeEdge, wideX, wideY, remaining);
        }
        return first;
    }

    //-------------------------------------------------------------------
    private static StrictModelResult solveStrictWithBounds(
            LevelData data,
            MacroInfo macros,
            PartitionResult p,
            boolean hardNodeEdge,
            int maxX, int maxY,
            long timeoutMs) {
        List<RoomNode> rooms = data.rooms();
        int n = rooms.size();
        int[] gx = p.gx();
        int[] gy = p.gy();
        int[] ox = p.ox();
        int[] oy = p.oy();
        int numX = p.numX();
        int numY = p.numY();
        int[] macroOf = macros.macroOf();
        List<MacroNode> macroList = macros.nodes();
        int mCount = macroList.size();

        Model model = new Model(hardNodeEdge ? "MudMapLayoutStrict" : "MudMapLayoutStrictSoftEdge");
        IntVar[] xGroup = model.intVarArray("X", numX, 0, maxX);
        IntVar[] yGroup = model.intVarArray("Y", numY, 0, maxY);

        IntVar[] x = new IntVar[n];
        IntVar[] y = new IntVar[n];
        for (int i = 0; i < n; i++) {
            x[i] = (ox[i] == 0) ? xGroup[gx[i]] : model.intOffsetView(xGroup[gx[i]], ox[i]);
            y[i] = (oy[i] == 0) ? yGroup[gy[i]] : model.intOffsetView(yGroup[gy[i]], oy[i]);
        }

        // 1. Hard constraint: no overlap on occupied cells (single box for solid macros, 1x1 cells for non-solid)
        IntVar[] mx = new IntVar[mCount];
        IntVar[] my = new IntVar[mCount];
        IntVar[] mxRight = new IntVar[mCount];
        IntVar[] myBottom = new IntVar[mCount];
        IntVar[] mw = new IntVar[mCount];
        IntVar[] mh = new IntVar[mCount];
        int[] mAnchorGx = new int[mCount];
        int[] mAnchorGy = new int[mCount];
        int[] mTopOx = new int[mCount];
        int[] mTopOy = new int[mCount];
        boolean[] isSolidMacro = new boolean[mCount];
        List<IntVar> diffX = new ArrayList<>(n);
        List<IntVar> diffY = new ArrayList<>(n);
        List<IntVar> diffW = new ArrayList<>(n);
        List<IntVar> diffH = new ArrayList<>(n);
        IntVar one = model.intVar(1);
        for (int m = 0; m < mCount; m++) {
            MacroNode mn = macroList.get(m);
            int a = mn.roomIndices()[0];
            int topOx = ox[a] - mn.relX()[0];
            int topOy = oy[a] - mn.relY()[0];
            mAnchorGx[m] = gx[a];
            mAnchorGy[m] = gy[a];
            mTopOx[m] = topOx;
            mTopOy[m] = topOy;
            isSolidMacro[m] = (mn.roomIndices().length == mn.width() * mn.height());
            mx[m] = (topOx == 0) ? xGroup[gx[a]] : model.intOffsetView(xGroup[gx[a]], topOx);
            my[m] = (topOy == 0) ? yGroup[gy[a]] : model.intOffsetView(yGroup[gy[a]], topOy);
            mxRight[m] = (mn.width() == 1) ? mx[m] : model.intOffsetView(xGroup[gx[a]], topOx + mn.width() - 1);
            myBottom[m] = (mn.height() == 1) ? my[m] : model.intOffsetView(yGroup[gy[a]], topOy + mn.height() - 1);
            mw[m] = model.intVar(mn.width());
            mh[m] = model.intVar(mn.height());
            if (isSolidMacro[m]) {
                diffX.add(mx[m]);
                diffY.add(my[m]);
                diffW.add(mw[m]);
                diffH.add(mh[m]);
            } else {
                for (int w : mn.roomIndices()) {
                    diffX.add(x[w]);
                    diffY.add(y[w]);
                    diffW.add(one);
                    diffH.add(one);
                }
            }
        }
        model.diffN(
                diffX.toArray(new IntVar[0]),
                diffY.toArray(new IntVar[0]),
                diffW.toArray(new IntVar[0]),
                diffH.toArray(new IntVar[0]),
                true).post();

        // Break translation symmetry
        IntVar minX = model.intVar("minX", 0, maxX);
        IntVar minY = model.intVar("minY", 0, maxY);
        model.min(minX, xGroup).post();
        model.min(minY, yGroup).post();
        model.arithm(minX, "=", 0).post();
        model.arithm(minY, "=", 0).post();

        List<IntVar> costTerms = new ArrayList<>();
        List<Integer> costWeights = new ArrayList<>();
        int maxDist = maxX + maxY;

        // 2. Strict direction constraints + edge lengths + occupied-cell/solid-macro non-overlap
        for (NormalizedEdge e : p.strictEdges()) {
            IntVar xu = x[e.u()];
            IntVar yu = y[e.u()];
            IntVar xv = x[e.v()];
            IntVar yv = y[e.v()];
            int mu = macroOf[e.u()];
            int mv = macroOf[e.v()];

            switch (e.dir()) {
                case EAST -> {
                    model.arithm(xv, "-", xu, ">=", 1).post();
                    int maxLen = maxX + Math.max(ox[e.v()], 0) + 1;
                    IntVar len = model.intVar("lenE_" + e.u() + "_" + e.v(), 1, maxLen);
                    model.arithm(xv, "-", xu, "=", len).post();
                    costTerms.add(len);
                    costWeights.add(e.weight());

                    // Node-edge non-overlap against every other solid macro rectangle or occupied 1x1 cell
                    for (int m = 0; m < mCount; m++) {
                        if (m == mu || m == mv) continue;
                        MacroNode mn = macroList.get(m);
                        if (isSolidMacro[m]) {
                            addEastBlockConstraint(
                                    model, hardNodeEdge, xu, yu, xv,
                                    gx[e.u()], ox[e.u()], gy[e.u()], oy[e.u()],
                                    gx[e.v()], ox[e.v()],
                                    mx[m], mxRight[m], my[m], myBottom[m],
                                    mn.width(), mn.height(),
                                    mAnchorGx[m], mAnchorGy[m], mTopOx[m], mTopOy[m],
                                    costTerms, costWeights);
                        } else {
                            for (int w : mn.roomIndices()) {
                                addEastBlockConstraint(
                                        model, hardNodeEdge, xu, yu, xv,
                                        gx[e.u()], ox[e.u()], gy[e.u()], oy[e.u()],
                                        gx[e.v()], ox[e.v()],
                                        x[w], x[w], y[w], y[w],
                                        1, 1,
                                        gx[w], gy[w], ox[w], oy[w],
                                        costTerms, costWeights);
                            }
                        }
                    }
                }
                case SOUTH -> {
                    model.arithm(yv, "-", yu, ">=", 1).post();
                    int maxLen = maxY + Math.max(oy[e.v()], 0) + 1;
                    IntVar len = model.intVar("lenS_" + e.u() + "_" + e.v(), 1, maxLen);
                    model.arithm(yv, "-", yu, "=", len).post();
                    costTerms.add(len);
                    costWeights.add(e.weight());

                    for (int m = 0; m < mCount; m++) {
                        if (m == mu || m == mv) continue;
                        MacroNode mn = macroList.get(m);
                        if (isSolidMacro[m]) {
                            addSouthBlockConstraint(
                                    model, hardNodeEdge, xu, yu, yv,
                                    gx[e.u()], ox[e.u()], gy[e.u()], oy[e.u()],
                                    gy[e.v()], oy[e.v()],
                                    mx[m], mxRight[m], my[m], myBottom[m],
                                    mn.width(), mn.height(),
                                    mAnchorGx[m], mAnchorGy[m], mTopOx[m], mTopOy[m],
                                    costTerms, costWeights);
                        } else {
                            for (int w : mn.roomIndices()) {
                                addSouthBlockConstraint(
                                        model, hardNodeEdge, xu, yu, yv,
                                        gx[e.u()], ox[e.u()], gy[e.u()], oy[e.u()],
                                        gy[e.v()], oy[e.v()],
                                        x[w], x[w], y[w], y[w],
                                        1, 1,
                                        gx[w], gy[w], ox[w], oy[w],
                                        costTerms, costWeights);
                            }
                        }
                    }
                }
                case NORTHEAST -> {
                    model.arithm(xv, "-", xu, ">=", 1).post();
                    model.arithm(yu, "-", yv, ">=", 1).post();
                    addManhattanLengthCost(model, xu, yu, xv, yv, maxDist, e.weight(), costTerms, costWeights);
                }
                case SOUTHEAST -> {
                    model.arithm(xv, "-", xu, ">=", 1).post();
                    model.arithm(yv, "-", yu, ">=", 1).post();
                    addManhattanLengthCost(model, xu, yu, xv, yv, maxDist, e.weight(), costTerms, costWeights);
                }
                default -> addManhattanLengthCost(model, xu, yu, xv, yv, maxDist, e.weight(), costTerms, costWeights);
            }
        }

        // 2b. Any selectively relaxed cycle edges become soft penalties (leaving all other edges strict!)
        for (NormalizedEdge e : p.relaxedEdges()) {
            addSoftDirectionPenalty(model, e, x[e.u()], y[e.u()], x[e.v()], y[e.v()], costTerms, costWeights);
            addManhattanLengthCost(model, x[e.u()], y[e.u()], x[e.v()], y[e.v()], maxDist, e.weight(), costTerms, costWeights);
        }

        // 3. Soft penalty for orthogonal edge-edge crossings among strict edges
        int pairs = 0;
        for (NormalizedEdge h : p.strictEdges()) {
            if (!h.isHorizontal()) continue;
            for (NormalizedEdge v : p.strictEdges()) {
                if (!v.isVertical()) continue;
                if ((gx[h.u()] == gx[v.u()] && ox[h.u()] == ox[v.u()])
                        || (gx[h.v()] == gx[v.u()] && ox[h.v()] == ox[v.u()])
                        || (gy[v.u()] == gy[h.u()] && oy[v.u()] == oy[h.u()])
                        || (gy[v.v()] == gy[h.u()] && oy[v.v()] == oy[h.u()])) {
                    continue;
                }
                if (pairs++ >= MAX_CROSSING_PAIRS) break;
                BoolVar crosses = model.and(
                        model.arithm(x[h.u()], "<", x[v.u()]),
                        model.arithm(x[v.u()], "<", x[h.v()]),
                        model.arithm(y[v.u()], "<", y[h.u()]),
                        model.arithm(y[h.u()], "<", y[v.v()])
                ).reify();
                costTerms.add(crosses);
                costWeights.add(CROSSING_PENALTY);
            }
            if (pairs >= MAX_CROSSING_PAIRS) break;
        }

        IntVar[] decisionVars = new IntVar[numX + numY];
        System.arraycopy(xGroup, 0, decisionVars, 0, numX);
        System.arraycopy(yGroup, 0, decisionVars, numX, numY);

        return optimize(model, decisionVars, x, y, costTerms, costWeights, timeoutMs);
    }

    //-------------------------------------------------------------------
    private static int[][] solveRelaxed(LevelData data, long timeoutMs) {
        List<RoomNode> rooms = data.rooms();
        List<NormalizedEdge> edges = data.edges();
        int n = rooms.size();
        int[] curSpan = currentSpan(rooms);
        int maxX = Math.min(Math.max(n + 4, 8), Math.max(curSpan[0] + 4, 8));
        int maxY = Math.min(Math.max(n + 4, 8), Math.max(curSpan[1] + 4, 8));
        int maxDist = maxX + maxY;

        Model model = new Model("MudMapLayoutRelaxed");
        IntVar[] x = model.intVarArray("x", n, 0, maxX);
        IntVar[] y = model.intVarArray("y", n, 0, maxY);
        IntVar[] ones = new IntVar[n];
        IntVar one = model.intVar(1);
        for (int i = 0; i < n; i++) ones[i] = one;

        // Node-node non-overlap stays hard even in the relaxed fallback
        model.diffN(x, y, ones, ones, true).post();

        IntVar minX = model.intVar("minX", 0, maxX);
        IntVar minY = model.intVar("minY", 0, maxY);
        model.min(minX, x).post();
        model.min(minY, y).post();
        model.arithm(minX, "=", 0).post();
        model.arithm(minY, "=", 0).post();

        List<IntVar> costTerms = new ArrayList<>();
        List<Integer> costWeights = new ArrayList<>();

        for (NormalizedEdge e : edges) {
            IntVar xu = x[e.u()];
            IntVar yu = y[e.u()];
            IntVar xv = x[e.v()];
            IntVar yv = y[e.v()];

            addSoftDirectionPenalty(model, e, xu, yu, xv, yv, costTerms, costWeights);

            if (e.isHorizontal()) {
                for (int w = 0; w < n; w++) {
                    if (w == e.u() || w == e.v()) continue;
                    BoolVar hit = model.and(
                            model.arithm(y[w], "=", yu),
                            model.arithm(x[w], ">", xu),
                            model.arithm(x[w], "<", xv)
                    ).reify();
                    costTerms.add(hit);
                    costWeights.add(SOFT_NODE_EDGE_PENALTY);
                }
            } else if (e.isVertical()) {
                for (int w = 0; w < n; w++) {
                    if (w == e.u() || w == e.v()) continue;
                    BoolVar hit = model.and(
                            model.arithm(x[w], "=", xu),
                            model.arithm(y[w], ">", yu),
                            model.arithm(y[w], "<", yv)
                    ).reify();
                    costTerms.add(hit);
                    costWeights.add(SOFT_NODE_EDGE_PENALTY);
                }
            }
            addManhattanLengthCost(model, xu, yu, xv, yv, maxDist, e.weight(), costTerms, costWeights);
        }

        IntVar[] decisionVars = new IntVar[2 * n];
        for (int i = 0; i < n; i++) {
            decisionVars[2 * i] = x[i];
            decisionVars[2 * i + 1] = y[i];
        }

        return optimize(model, decisionVars, x, y, costTerms, costWeights, timeoutMs).coords();
    }

    //-------------------------------------------------------------------
    private static void addSoftDirectionPenalty(
            Model model,
            NormalizedEdge e,
            IntVar xu, IntVar yu, IntVar xv, IntVar yv,
            List<IntVar> costTerms,
            List<Integer> costWeights) {
        switch (e.dir()) {
            case EAST -> {
                costTerms.add(model.arithm(xv, ">", xu).reify().not());
                costWeights.add(SOFT_DIRECTION_PENALTY);
                costTerms.add(model.arithm(yv, "=", yu).reify().not());
                costWeights.add(SOFT_DIRECTION_PENALTY);
            }
            case SOUTH -> {
                costTerms.add(model.arithm(yv, ">", yu).reify().not());
                costWeights.add(SOFT_DIRECTION_PENALTY);
                costTerms.add(model.arithm(xv, "=", xu).reify().not());
                costWeights.add(SOFT_DIRECTION_PENALTY);
            }
            case NORTHEAST -> {
                costTerms.add(model.arithm(xv, ">", xu).reify().not());
                costWeights.add(SOFT_DIRECTION_PENALTY);
                costTerms.add(model.arithm(yv, "<", yu).reify().not());
                costWeights.add(SOFT_DIRECTION_PENALTY);
            }
            case SOUTHEAST -> {
                costTerms.add(model.arithm(xv, ">", xu).reify().not());
                costWeights.add(SOFT_DIRECTION_PENALTY);
                costTerms.add(model.arithm(yv, ">", yu).reify().not());
                costWeights.add(SOFT_DIRECTION_PENALTY);
            }
            default -> {}
        }
    }

    //-------------------------------------------------------------------
    private static void addEastBlockConstraint(
            Model model,
            boolean hardNodeEdge,
            IntVar xu, IntVar yu, IntVar xv,
            int uGx, int uOx, int uGy, int uOy,
            int vGx, int vOx,
            IntVar boxX, IntVar boxXRight, IntVar boxY, IntVar boxYBottom,
            int boxW, int boxH,
            int boxGx, int boxGy, int boxOx, int boxOy,
            List<IntVar> costTerms, List<Integer> costWeights) {
        if (boxW == 1 && boxGx == uGx && boxOx == uOx) return;
        if (boxW == 1 && boxGx == vGx && boxOx == vOx) return;

        boolean sameYGroup = (boxGy == uGy);
        if (sameYGroup) {
            boolean yOverlaps = (boxOy <= uOy) && (boxOy + boxH - 1 >= uOy);
            if (!yOverlaps) return;
            if (hardNodeEdge) {
                model.or(
                        model.arithm(boxXRight, "<", xu),
                        model.arithm(boxX, ">", xv)
                ).post();
            } else {
                BoolVar hit = model.and(
                        model.arithm(boxXRight, ">=", xu),
                        model.arithm(boxX, "<=", xv)
                ).reify();
                costTerms.add(hit);
                costWeights.add(SOFT_NODE_EDGE_PENALTY);
            }
        } else if (hardNodeEdge) {
            if (boxH == 1) {
                model.or(
                        model.arithm(boxY, "!=", yu),
                        model.arithm(boxXRight, "<", xu),
                        model.arithm(boxX, ">", xv)
                ).post();
            } else {
                model.or(
                        model.arithm(boxY, ">", yu),
                        model.arithm(boxYBottom, "<", yu),
                        model.arithm(boxXRight, "<", xu),
                        model.arithm(boxX, ">", xv)
                ).post();
            }
        } else {
            BoolVar hit = (boxH == 1)
                    ? model.and(
                            model.arithm(boxY, "=", yu),
                            model.arithm(boxXRight, ">=", xu),
                            model.arithm(boxX, "<=", xv)
                    ).reify()
                    : model.and(
                            model.arithm(boxY, "<=", yu),
                            model.arithm(boxYBottom, ">=", yu),
                            model.arithm(boxXRight, ">=", xu),
                            model.arithm(boxX, "<=", xv)
                    ).reify();
            costTerms.add(hit);
            costWeights.add(SOFT_NODE_EDGE_PENALTY);
        }
    }

    //-------------------------------------------------------------------
    private static void addSouthBlockConstraint(
            Model model,
            boolean hardNodeEdge,
            IntVar xu, IntVar yu, IntVar yv,
            int uGx, int uOx, int uGy, int uOy,
            int vGy, int vOy,
            IntVar boxX, IntVar boxXRight, IntVar boxY, IntVar boxYBottom,
            int boxW, int boxH,
            int boxGx, int boxGy, int boxOx, int boxOy,
            List<IntVar> costTerms, List<Integer> costWeights) {
        if (boxH == 1 && boxGy == uGy && boxOy == uOy) return;
        if (boxH == 1 && boxGy == vGy && boxOy == vOy) return;

        boolean sameXGroup = (boxGx == uGx);
        if (sameXGroup) {
            boolean xOverlaps = (boxOx <= uOx) && (boxOx + boxW - 1 >= uOx);
            if (!xOverlaps) return;
            if (hardNodeEdge) {
                model.or(
                        model.arithm(boxYBottom, "<", yu),
                        model.arithm(boxY, ">", yv)
                ).post();
            } else {
                BoolVar hit = model.and(
                        model.arithm(boxYBottom, ">=", yu),
                        model.arithm(boxY, "<=", yv)
                ).reify();
                costTerms.add(hit);
                costWeights.add(SOFT_NODE_EDGE_PENALTY);
            }
        } else if (hardNodeEdge) {
            if (boxW == 1) {
                model.or(
                        model.arithm(boxX, "!=", xu),
                        model.arithm(boxYBottom, "<", yu),
                        model.arithm(boxY, ">", yv)
                ).post();
            } else {
                model.or(
                        model.arithm(boxX, ">", xu),
                        model.arithm(boxXRight, "<", xu),
                        model.arithm(boxYBottom, "<", yu),
                        model.arithm(boxY, ">", yv)
                ).post();
            }
        } else {
            BoolVar hit = (boxW == 1)
                    ? model.and(
                            model.arithm(boxX, "=", xu),
                            model.arithm(boxYBottom, ">=", yu),
                            model.arithm(boxY, "<=", yv)
                    ).reify()
                    : model.and(
                            model.arithm(boxX, "<=", xu),
                            model.arithm(boxXRight, ">=", xu),
                            model.arithm(boxYBottom, ">=", yu),
                            model.arithm(boxY, "<=", yv)
                    ).reify();
            costTerms.add(hit);
            costWeights.add(SOFT_NODE_EDGE_PENALTY);
        }
    }

    //-------------------------------------------------------------------
    private static StrictModelResult optimize(
            Model model,
            IntVar[] decisionVars,
            IntVar[] x, IntVar[] y,
            List<IntVar> costTerms,
            List<Integer> costWeights,
            long timeoutMs) {
        IntVar objective = null;
        if (!costTerms.isEmpty()) {
            IntVar[] vars = costTerms.toArray(new IntVar[0]);
            int[] weights = costWeights.stream().mapToInt(Integer::intValue).toArray();
            int maxCost = 0;
            for (int i = 0; i < vars.length; i++) {
                maxCost += vars[i].getUB() * weights[i];
            }
            objective = model.intVar("cost", 0, Math.max(0, maxCost));
            model.scalar(vars, weights, "=", objective).post();
            model.setObjective(Model.MINIMIZE, objective);
        }

        Solver solver = model.getSolver();
        solver.setSearch(Search.domOverWDegSearch(decisionVars));
        if (decisionVars.length > 35) {
            solver.addRestarter(new Restarter(new LubyCutoff(50), new FailCounter(model, 50), 100, true));
        }
        solver.limitTime(timeoutMs + "ms");

        boolean[] found = { false };
        long[] optimizeDeadlineNs = { Long.MAX_VALUE };
        long optWindowNs = Math.min(200L, Math.max(60L, timeoutMs / 3)) * 1_000_000L;
        solver.addStopCriterion(() -> found[0] && System.nanoTime() >= optimizeDeadlineNs[0]);

        Solution best = new Solution(model);
        while (solver.solve()) {
            if (!found[0]) {
                found[0] = true;
                optimizeDeadlineNs[0] = System.nanoTime() + optWindowNs;
            }
            best.record();
            if (objective == null) {
                break;
            }
        }

        if (!found[0]) {
            return new StrictModelResult(null, solver.isStopCriterionMet());
        }

        int n = x.length;
        int[] xs = new int[n];
        int[] ys = new int[n];
        for (int i = 0; i < n; i++) {
            xs[i] = best.getIntVal(x[i]);
            ys[i] = best.getIntVal(y[i]);
        }
        return new StrictModelResult(new int[][] { xs, ys }, false);
    }

    //-------------------------------------------------------------------
    private static int[] currentSpan(List<RoomNode> rooms) {
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
        int minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
        for (RoomNode r : rooms) {
            Coord3D c = r.getCoord();
            if (c == null) continue;
            minX = Math.min(minX, c.x());
            maxX = Math.max(maxX, c.x());
            minY = Math.min(minY, c.y());
            maxY = Math.max(maxY, c.y());
        }
        if (minX == Integer.MAX_VALUE) {
            return new int[] { 0, 0 };
        }
        return new int[] { maxX - minX, maxY - minY };
    }

    //-------------------------------------------------------------------
    private static void addManhattanLengthCost(
            Model model,
            IntVar xu, IntVar yu, IntVar xv, IntVar yv,
            int maxBound,
            int weight,
            List<IntVar> costTerms,
            List<Integer> costWeights) {
        IntVar dx = model.intVar(0, maxBound);
        IntVar dy = model.intVar(0, maxBound);
        model.distance(xv, xu, "=", dx).post();
        model.distance(yv, yu, "=", dy).post();
        costTerms.add(dx);
        costWeights.add(weight);
        costTerms.add(dy);
        costWeights.add(weight);
    }

    //-------------------------------------------------------------------
    /**
     * Fast monotonic post-optimization pass that pulls free X/Y groups and
     * tightly attached dangling branches closer to their connected neighbors
     * without ever violating macro-node separation, strict edge directions,
     * or node-edge non-overlap.
     */
    private static void compactSolution(
            LevelData data, MacroInfo macros, PartitionResult p, int[] xs, int[] ys) {
        List<NormalizedEdge> strict = p.strictEdges();
        if (strict.isEmpty()) return;
        int n = xs.length;
        int[] gx = p.gx();
        int[] gy = p.gy();
        int numX = p.numX();
        int numY = p.numY();
        int[] macroOf = macros.macroOf();
        List<MacroNode> macroList = macros.nodes();

        long curCost = weightedEdgeCost(strict, xs, ys);
        boolean improved = true;
        for (int pass = 0; pass < 20 && improved; pass++) {
            improved = false;

            // 1. Single Y-group and X-group slides
            for (int g = 0; g < numY; g++) {
                boolean[] move = groupMask(gy, g);
                for (int dy : new int[] { 1, -1 }) {
                    long next = tryShift(data.rooms(), macroList, macroOf, strict, xs, ys, move, 0, dy, curCost);
                    if (next < curCost) {
                        curCost = next;
                        improved = true;
                    }
                }
            }
            for (int g = 0; g < numX; g++) {
                boolean[] move = groupMask(gx, g);
                for (int dx : new int[] { 1, -1 }) {
                    long next = tryShift(data.rooms(), macroList, macroOf, strict, xs, ys, move, dx, 0, curCost);
                    if (next < curCost) {
                        curCost = next;
                        improved = true;
                    }
                }
            }

            // 2. Pull tightly attached branches across stretched cardinal edges (len > 1)
            for (NormalizedEdge e : strict) {
                if (e.isVertical() && ys[e.v()] - ys[e.u()] > 1) {
                    boolean[] topSide = collectTightSide(n, strict, gy, gy[e.u()], gy[e.v()], false);
                    long next = tryShift(data.rooms(), macroList, macroOf, strict, xs, ys, topSide, 0, 1, curCost);
                    if (next < curCost) {
                        curCost = next;
                        improved = true;
                    } else {
                        boolean[] botSide = collectTightSide(n, strict, gy, gy[e.v()], gy[e.u()], false);
                        next = tryShift(data.rooms(), macroList, macroOf, strict, xs, ys, botSide, 0, -1, curCost);
                        if (next < curCost) {
                            curCost = next;
                            improved = true;
                        }
                    }
                } else if (e.isHorizontal() && xs[e.v()] - xs[e.u()] > 1) {
                    boolean[] leftSide = collectTightSide(n, strict, gx, gx[e.u()], gx[e.v()], true);
                    long next = tryShift(data.rooms(), macroList, macroOf, strict, xs, ys, leftSide, 1, 0, curCost);
                    if (next < curCost) {
                        curCost = next;
                        improved = true;
                    } else {
                        boolean[] rightSide = collectTightSide(n, strict, gx, gx[e.v()], gx[e.u()], true);
                        next = tryShift(data.rooms(), macroList, macroOf, strict, xs, ys, rightSide, -1, 0, curCost);
                        if (next < curCost) {
                            curCost = next;
                            improved = true;
                        }
                    }
                }
            }
        }

        // 3. Re-anchor floating islands connected only via relaxed (one-way) edges
        placeFloatingIslands(macros, p, xs, ys);
    }

    //-------------------------------------------------------------------
    /**
     * Find connected components over {@code strictEdges} (plus rigid macro-nodes).
     * Any smaller component connected to the rest of the floor only via
     * {@code relaxedEdges} (e.g. a one-way secret passage like 3067-3039) is moved
     * to the best valid free position near its relaxed neighbors so its arrows
     * stay local instead of crossing the whole map.
     */
    private static void placeFloatingIslands(
            MacroInfo macros, PartitionResult p, int[] xs, int[] ys) {
        List<NormalizedEdge> relaxed = p.relaxedEdges();
        if (relaxed.isEmpty()) return;

        List<NormalizedEdge> strict = p.strictEdges();
        List<MacroNode> macroList = macros.nodes();
        int[] macroOf = macros.macroOf();
        int n = xs.length;

        // Build adjacency over strict edges and rigid macro-nodes
        WeightedUnionFind uf = new WeightedUnionFind(n);
        for (MacroNode mn : macroList) {
            int[] members = mn.roomIndices();
            for (int k = 1; k < members.length; k++) {
                uf.union(members[0], members[k], 0);
            }
        }
        for (NormalizedEdge e : strict) {
            uf.union(e.u(), e.v(), 0);
        }

        Map<Integer, List<Integer>> comps = new HashMap<>();
        for (int i = 0; i < n; i++) {
            comps.computeIfAbsent(uf.find(i), k -> new ArrayList<>()).add(i);
        }
        if (comps.size() < 2) return;

        // Identify the largest component as fixed anchor
        int mainRoot = -1;
        int mainSize = -1;
        for (Map.Entry<Integer, List<Integer>> entry : comps.entrySet()) {
            if (entry.getValue().size() > mainSize) {
                mainSize = entry.getValue().size();
                mainRoot = entry.getKey();
            }
        }

        for (Map.Entry<Integer, List<Integer>> entry : comps.entrySet()) {
            if (entry.getKey() == mainRoot) continue;
            List<Integer> comp = entry.getValue();
            boolean[] inComp = new boolean[n];
            for (int idx : comp) inComp[idx] = true;

            // Gather relaxed edges linking this island to outside rooms
            List<NormalizedEdge> links = new ArrayList<>();
            int minNx = Integer.MAX_VALUE, maxNx = Integer.MIN_VALUE;
            int minNy = Integer.MAX_VALUE, maxNy = Integer.MIN_VALUE;
            for (NormalizedEdge e : relaxed) {
                boolean uIn = inComp[e.u()];
                boolean vIn = inComp[e.v()];
                if (uIn == vIn) continue;
                links.add(e);
                int ext = uIn ? e.v() : e.u();
                if (xs[ext] < minNx) minNx = xs[ext];
                if (xs[ext] > maxNx) maxNx = xs[ext];
                if (ys[ext] < minNy) minNy = ys[ext];
                if (ys[ext] > maxNy) maxNy = ys[ext];
            }
            if (links.isEmpty()) continue;

            // Compute component's current anchor (first room)
            int anchor = comp.get(0);
            int origAx = xs[anchor];
            int origAy = ys[anchor];
            int[] origXs = new int[comp.size()];
            int[] origYs = new int[comp.size()];
            for (int k = 0; k < comp.size(); k++) {
                origXs[k] = xs[comp.get(k)];
                origYs[k] = ys[comp.get(k)];
            }

            long bestScore = islandScore(links, xs, ys);
            int bestDx = 0;
            int bestDy = 0;

            int searchMinX = minNx - 3;
            int searchMaxX = maxNx + 3;
            int searchMinY = minNy - 3;
            int searchMaxY = maxNy + 3;
            // Guard against absurdly wide bounding boxes
            if (searchMaxX - searchMinX > 28) {
                int midX = (searchMinX + searchMaxX) / 2;
                searchMinX = midX - 14;
                searchMaxX = midX + 14;
            }
            if (searchMaxY - searchMinY > 28) {
                int midY = (searchMinY + searchMaxY) / 2;
                searchMinY = midY - 14;
                searchMaxY = midY + 14;
            }

            for (int targetX = searchMinX; targetX <= searchMaxX; targetX++) {
                int dx = targetX - origAx;
                for (int targetY = searchMinY; targetY <= searchMaxY; targetY++) {
                    int dy = targetY - origAy;
                    if (dx == 0 && dy == 0) continue;

                    for (int k = 0; k < comp.size(); k++) {
                        int idx = comp.get(k);
                        xs[idx] = origXs[k] + dx;
                        ys[idx] = origYs[k] + dy;
                    }
                    long score = islandScore(links, xs, ys);
                    if (score < bestScore && isValidCompactedLayout(macroList, macroOf, strict, xs, ys)) {
                        bestScore = score;
                        bestDx = dx;
                        bestDy = dy;
                    }
                }
            }

            // Apply best valid placement (or restore original)
            for (int k = 0; k < comp.size(); k++) {
                int idx = comp.get(k);
                xs[idx] = origXs[k] + bestDx;
                ys[idx] = origYs[k] + bestDy;
            }
        }
    }

    //-------------------------------------------------------------------
    private static long islandScore(List<NormalizedEdge> links, int[] xs, int[] ys) {
        long score = 0L;
        for (NormalizedEdge e : links) {
            int dx = xs[e.v()] - xs[e.u()];
            int dy = ys[e.v()] - ys[e.u()];
            score += (Math.abs(dx) + Math.abs(dy)) * 2L;
            switch (e.dir()) {
                case EAST -> {
                    if (dx <= 0) score += 20;
                    if (dy != 0) score += 2;
                }
                case SOUTH -> {
                    if (dy <= 0) score += 20;
                    if (dx != 0) score += 2;
                }
                case NORTHEAST -> {
                    if (dx <= 0) score += 20;
                    if (dy >= 0) score += 20;
                }
                case SOUTHEAST -> {
                    if (dx <= 0) score += 20;
                    if (dy <= 0) score += 20;
                }
                default -> {}
            }
        }
        return score;
    }

    //-------------------------------------------------------------------
    private static boolean[] groupMask(int[] groupOf, int targetGroup) {
        boolean[] mask = new boolean[groupOf.length];
        for (int i = 0; i < groupOf.length; i++) {
            if (groupOf[i] == targetGroup) mask[i] = true;
        }
        return mask;
    }

    //-------------------------------------------------------------------
    private static boolean[] collectTightSide(
            int n, List<NormalizedEdge> strict, int[] groupOf,
            int startGroup, int forbiddenGroup, boolean xAxis) {
        Set<Integer> groups = new HashSet<>();
        Deque<Integer> queue = new ArrayDeque<>();
        groups.add(startGroup);
        queue.add(startGroup);

        while (!queue.isEmpty()) {
            int g = queue.poll();
            for (NormalizedEdge e : strict) {
                if (xAxis ? !e.isHorizontal() : !e.isVertical()) continue;
                int gu = groupOf[e.u()];
                int gv = groupOf[e.v()];
                int other = (gu == g) ? gv : (gv == g ? gu : -1);
                if (other == -1 || other == forbiddenGroup || groups.contains(other)) continue;
                groups.add(other);
                queue.add(other);
            }
        }

        boolean[] mask = new boolean[n];
        for (int i = 0; i < n; i++) {
            if (groups.contains(groupOf[i])) mask[i] = true;
        }
        return mask;
    }

    //-------------------------------------------------------------------
    private static long tryShift(
            List<RoomNode> rooms,
            List<MacroNode> macroList,
            int[] macroOf,
            List<NormalizedEdge> strict,
            int[] xs, int[] ys,
            boolean[] move,
            int dx, int dy,
            long curCost) {
        int n = xs.length;
        // Never split a rigid macro-node
        for (MacroNode mn : macroList) {
            int[] members = mn.roomIndices();
            if (members.length < 2) continue;
            boolean first = move[members[0]];
            for (int k = 1; k < members.length; k++) {
                if (move[members[k]] != first) return curCost;
            }
        }

        int movedCount = 0;
        for (int i = 0; i < n; i++) {
            if (move[i]) {
                xs[i] += dx;
                ys[i] += dy;
                movedCount++;
            }
        }
        if (movedCount == 0 || movedCount == n) {
            for (int i = 0; i < n; i++) {
                if (move[i]) { xs[i] -= dx; ys[i] -= dy; }
            }
            return curCost;
        }

        long nextCost = weightedEdgeCost(strict, xs, ys);
        if (nextCost < curCost && isValidCompactedLayout(macroList, macroOf, strict, xs, ys)) {
            return nextCost;
        }

        // Revert
        for (int i = 0; i < n; i++) {
            if (move[i]) {
                xs[i] -= dx;
                ys[i] -= dy;
            }
        }
        return curCost;
    }

    //-------------------------------------------------------------------
    private static long weightedEdgeCost(List<NormalizedEdge> strict, int[] xs, int[] ys) {
        long cost = 0L;
        for (NormalizedEdge e : strict) {
            long dist = Math.abs(xs[e.v()] - xs[e.u()]) + Math.abs(ys[e.v()] - ys[e.u()]);
            cost += dist * e.weight();
        }
        return cost;
    }

    //-------------------------------------------------------------------
    private static boolean isValidCompactedLayout(
            List<MacroNode> macroList, int[] macroOf, List<NormalizedEdge> strict, int[] xs, int[] ys) {
        int mCount = macroList.size();
        int[] minX = new int[mCount];
        int[] maxX = new int[mCount];
        int[] minY = new int[mCount];
        int[] maxY = new int[mCount];
        boolean[] isSolid = new boolean[mCount];
        for (int m = 0; m < mCount; m++) {
            MacroNode mn = macroList.get(m);
            int a = mn.roomIndices()[0];
            minX[m] = xs[a] - mn.relX()[0];
            minY[m] = ys[a] - mn.relY()[0];
            maxX[m] = minX[m] + mn.width() - 1;
            maxY[m] = minY[m] + mn.height() - 1;
            isSolid[m] = (mn.roomIndices().length == mn.width() * mn.height());
        }

        // 1. Disjoint occupied 1x1 room cells
        for (int i = 0; i < xs.length; i++) {
            for (int j = i + 1; j < xs.length; j++) {
                if (xs[i] == xs[j] && ys[i] == ys[j]) {
                    return false;
                }
            }
        }

        // 2. Exact strict directions & zero occupied-cell/solid-macro node-edge overlaps
        for (NormalizedEdge e : strict) {
            int xu = xs[e.u()], yu = ys[e.u()];
            int xv = xs[e.v()], yv = ys[e.v()];
            int mu = macroOf[e.u()], mv = macroOf[e.v()];
            switch (e.dir()) {
                case EAST -> {
                    if (yu != yv || xv <= xu) return false;
                    for (int m = 0; m < mCount; m++) {
                        if (m == mu || m == mv) continue;
                        if (isSolid[m]) {
                            if (minY[m] <= yu && maxY[m] >= yu && maxX[m] >= xu && minX[m] <= xv) {
                                return false;
                            }
                        } else {
                            for (int w : macroList.get(m).roomIndices()) {
                                if (ys[w] == yu && xs[w] >= xu && xs[w] <= xv) {
                                    return false;
                                }
                            }
                        }
                    }
                }
                case SOUTH -> {
                    if (xu != xv || yv <= yu) return false;
                    for (int m = 0; m < mCount; m++) {
                        if (m == mu || m == mv) continue;
                        if (isSolid[m]) {
                            if (minX[m] <= xu && maxX[m] >= xu && maxY[m] >= yu && minY[m] <= yv) {
                                return false;
                            }
                        } else {
                            for (int w : macroList.get(m).roomIndices()) {
                                if (xs[w] == xu && ys[w] >= yu && ys[w] <= yv) {
                                    return false;
                                }
                            }
                        }
                    }
                }
                case NORTHEAST -> {
                    if (xv <= xu || yv >= yu) return false;
                }
                case SOUTHEAST -> {
                    if (xv <= xu || yv <= yu) return false;
                }
                default -> {}
            }
        }
        return true;
    }

    //-------------------------------------------------------------------
    private static boolean applySolution(
            MapGraph graph, int z, List<RoomNode> rooms, int[] xs, int[] ys, Long expectedGeneration) {
        // Keep the current room (if on this level) or the first room at its previous coordinate
        int anchorIdx = 0;
        String currentId = graph.getCurrentRoomId();
        if (currentId != null) {
            for (int i = 0; i < rooms.size(); i++) {
                if (currentId.equals(rooms.get(i).getId())) {
                    anchorIdx = i;
                    break;
                }
            }
        }
        Coord3D anchorOld = rooms.get(anchorIdx).getCoord();
        int offsetX = (anchorOld != null) ? anchorOld.x() - xs[anchorIdx] : 0;
        int offsetY = (anchorOld != null) ? anchorOld.y() - ys[anchorIdx] : 0;

        Map<RoomNode, Coord3D> newCoords = new HashMap<>(rooms.size() * 2);
        for (int i = 0; i < rooms.size(); i++) {
            newCoords.put(rooms.get(i), new Coord3D(xs[i] + offsetX, ys[i] + offsetY, z));
        }
        if (expectedGeneration != null) {
            return graph.applyCoordinatesIfGenerationMatches(newCoords, expectedGeneration);
        }
        graph.applyCoordinates(newCoords);
        return true;
    }

    //-------------------------------------------------------------------
    private static LevelData extractLevel(MapGraph graph, int z) {
        List<RoomNode> rooms = new ArrayList<>();
        Map<String, Integer> indexById = new HashMap<>();

        for (RoomNode r : graph.getRooms()) {
            if (r.getCoord() != null && r.getCoord().z() == z) {
                indexById.put(r.getId(), rooms.size());
                rooms.add(r);
            }
        }

        // Deduplicate opposing edges and track reciprocity flags:
        // bit 1 = confirmed/provisional reciprocal, bit 2 = explicitly/proven one-way
        Map<EdgeKey, Integer> edgeFlags = new HashMap<>();
        for (int u = 0; u < rooms.size(); u++) {
            RoomNode room = rooms.get(u);
            for (ExitLink link : room.getAllExits()) {
                if (link.isStub() || link.getToRoomId() == null || link.getDirection() == null) {
                    continue;
                }
                Direction dir = link.getDirection();
                if (dir.getDx() == 0 && dir.getDy() == 0) {
                    continue;
                }
                RoomNode target = graph.getRoom(link.getToRoomId());
                if (target == null) continue;
                Integer v = indexById.get(target.getId());
                if (v == null || v == u) continue;

                EdgeKey key = normalizeKey(u, v, dir);
                if (key != null) {
                    int flag;
                    if (link.isOneWay() || !link.isBidirectional()) {
                        flag = 2; // one-way
                    } else {
                        Direction opp = dir.opposite();
                        ExitLink rev = (opp != null) ? target.getExit(opp) : null;
                        boolean trueBack = rev != null && !rev.isStub()
                                && room.isKnownAs(rev.getToRoomId()) && !rev.isOneWay();
                        boolean targetAuthoritative = Boolean.TRUE.equals(target.getAttribute("authoritativeExits"));
                        if (trueBack || !targetAuthoritative) {
                            flag = 1; // confirmed or provisional reciprocal
                        } else {
                            // Target's real exits are known and do not point back to this room
                            flag = 2; // non-reciprocal (e.g. one-way ramp or bridge overpass)
                        }
                    }
                    edgeFlags.merge(key, flag, (a, b) -> a | b);
                }
            }
        }

        List<NormalizedEdge> edges = new ArrayList<>(edgeFlags.size());
        for (Map.Entry<EdgeKey, Integer> entry : edgeFlags.entrySet()) {
            EdgeKey k = entry.getKey();
            int flags = entry.getValue();
            boolean reciprocal = (flags & 1) != 0 && (flags & 2) == 0;
            int weight = edgeStretchWeight(rooms.get(k.u()), rooms.get(k.v()));
            edges.add(new NormalizedEdge(k.u(), k.v(), k.dir(), reciprocal, weight));
        }
        return new LevelData(rooms, edges);
    }

    //-------------------------------------------------------------------
    private static int edgeStretchWeight(RoomNode a, RoomNode b) {
        boolean insideA = isInside(a);
        boolean insideB = isInside(b);
        if (insideA && insideB) return WEIGHT_INSIDE_BOTH;
        if (insideA || insideB) return WEIGHT_INSIDE_ONE;
        return WEIGHT_OUTDOOR;
    }

    private static boolean isInside(RoomNode room) {
        return room != null && room.isIndoors();
    }

    //-------------------------------------------------------------------
    private static record EdgeKey(int u, int v, Direction dir) {}

    private static EdgeKey normalizeKey(int u, int v, Direction dir) {
        return switch (dir) {
            case EAST -> new EdgeKey(u, v, Direction.EAST);
            case WEST -> new EdgeKey(v, u, Direction.EAST);
            case SOUTH -> new EdgeKey(u, v, Direction.SOUTH);
            case NORTH -> new EdgeKey(v, u, Direction.SOUTH);
            case NORTHEAST -> new EdgeKey(u, v, Direction.NORTHEAST);
            case SOUTHWEST -> new EdgeKey(v, u, Direction.NORTHEAST);
            case SOUTHEAST -> new EdgeKey(u, v, Direction.SOUTHEAST);
            case NORTHWEST -> new EdgeKey(v, u, Direction.SOUTHEAST);
            default -> null;
        };
    }
}
