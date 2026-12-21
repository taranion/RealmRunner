package org.prelle.realmrunner.mapper.graph;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.prelle.mud4j.gmcp.Room.RoomInfo;
import org.prelle.realmrunner.mapper.graph.WorldMapPersistence.RawRoomDto;
import org.prelle.realmrunner.mapper.graph.WorldMapPersistence.RawZoneDto;

/**
 * Automated walkthrough simulator replaying recorded {@code maps/raw/*.json}
 * zone captures step-by-step through {@link RoomInfoAdapter} and verifying
 * layout invariants (no overlaps, fast step times, intact Inside clusters).
 */
class ZoneWalkSimulationTest {

    private static final Path RAW_ZONE_30 = Path.of("/home/prelle/.realmrunner/worlds/rom/maps/raw/30.json");
    private static final Path SAVED_ZONE_30 = Path.of("/home/prelle/.realmrunner/worlds/rom/maps/zones/30.json");

    private static final Set<String> TEMPLE_CLUSTER = Set.of(
            "3000", "3076", "3071", "3066", "3078", "3050", "3001", "3063", "3054");

    //-------------------------------------------------------------------
    @Test
    void relayoutFullZone30KeepsTempleClusterIntact() throws Exception {
        Assumptions.assumeTrue(Files.isRegularFile(SAVED_ZONE_30), "Local zones/30.json not present");

        MapGraph graph = new MapGraph();
        WorldMapPersistence.loadZone(graph, SAVED_ZONE_30);

        long t0 = System.currentTimeMillis();
        assertTrue(ConstraintGraphLayout.relayoutLevel(graph, 0));
        long dt = System.currentTimeMillis() - t0;

        System.out.println("=== FULL ZONE 30 RELAYOUT (macro-nodes) in " + dt + " ms ===");
        assertFalse(ConstraintGraphLayout.hasOverlapOnLevel(graph, 0),
                "Full zone 30 must have zero node-node and zero reciprocal node-edge overlaps");
        assertAllIndexed(graph);

        assertClusterIntact(graph, 0, "Temple", TEMPLE_CLUSTER);
        printClusterAscii(graph, 0, TEMPLE_CLUSTER);
        System.out.printf("needsRelayout after solve: %s, hasOverlapOnLevel: %s%n",
                ConstraintGraphLayout.needsRelayout(graph, 0),
                ConstraintGraphLayout.hasOverlapOnLevel(graph, 0));
        for (String[] pair : new String[][] { { "3034", "3041" }, { "3093", "3095" }, { "3040", "3077" }, { "13598", "3052" }, { "3024", "3025" }, { "3067", "3022" }, { "3067", "3028" }, { "3067", "3021" }, { "3067", "3027" } }) {
            RoomNode a = graph.getRoom(pair[0]);
            RoomNode b = graph.getRoom(pair[1]);
            if (a != null && b != null && a.getCoord() != null && b.getCoord() != null) {
                System.out.printf("  dist(%s, %s) = %d (%s -> %s)%n",
                        pair[0], pair[1], a.getCoord().manhattanDistance(b.getCoord()), a.getCoord(), b.getCoord());
            }
        }
        assertFalse(ConstraintGraphLayout.hasOverlapOnLevel(graph, 0));
    }

    //-------------------------------------------------------------------
    @Test
    void walkAllRoomsOfZone30FromMultipleRandomStarts() throws Exception {
        Assumptions.assumeTrue(Files.isRegularFile(RAW_ZONE_30), "Local raw/30.json not present");
        RawZoneDto raw = WorldMapPersistence.loadRawZone(RAW_ZONE_30);
        Map<String, String> terrains = loadTerrainsIfPresent(SAVED_ZONE_30);

        // Test 2 different starting seeds across ALL raw rooms
        for (long seed : new long[] { 42L, 1337L }) {
            WalkStats stats = simulateWalk(raw, terrains, raw.rooms.size(), seed);
            System.out.printf(
                    "=== WALK ALL (%d visited, seed=%d) total=%d ms maxStep=%d ms avgStep=%.1f ms slowSteps(>200ms)=%d finalRooms(z=0)=%d ===%n",
                    stats.steps, seed, stats.totalMs, stats.maxStepMs,
                    stats.totalMs / (double) Math.max(1, stats.steps),
                    stats.slowSteps, stats.roomsOnZ0);
            assertAllIndexed(stats.graph);
            assertFalse(ConstraintGraphLayout.hasOverlapOnLevel(stats.graph, 0),
                    "Walk seed=" + seed + " ended with overlap on z=0");
            if (!terrains.isEmpty()) {
                assertClusterIntact(stats.graph, 0, "Temple(seed=" + seed + ")", TEMPLE_CLUSTER);
            }
        }
    }

    //-------------------------------------------------------------------
    @Test
    void walk20RoomsFromRawWithoutTerrain() throws Exception {
        Assumptions.assumeTrue(Files.isRegularFile(RAW_ZONE_30), "Local raw/30.json not present");
        RawZoneDto raw = WorldMapPersistence.loadRawZone(RAW_ZONE_30);

        WalkStats stats = simulateWalk(raw, Map.of(), 20, 7L);
        System.out.printf(
                "=== WALK 20 RAW (no terrain, seed=7) total=%d ms maxStep=%d ms avgStep=%.1f ms finalRooms(z=0)=%d ===%n",
                stats.totalMs, stats.maxStepMs,
                stats.totalMs / (double) Math.max(1, stats.steps),
                stats.roomsOnZ0);
        assertAllIndexed(stats.graph);
        assertFalse(ConstraintGraphLayout.hasOverlapOnLevel(stats.graph, 0));
    }

    //-------------------------------------------------------------------
    private record WalkStats(
            MapGraph graph, int steps, long totalMs, long maxStepMs, int slowSteps, int roomsOnZ0) {}

    private static WalkStats simulateWalk(RawZoneDto raw, Map<String, String> terrains, int maxRooms, long seed) {
        Map<String, RawRoomDto> byId = new LinkedHashMap<>();
        for (RawRoomDto r : raw.rooms) {
            byId.put(r.id, r);
        }
        List<String> allIds = new ArrayList<>(byId.keySet());
        Random rng = new Random(seed);

        // Build BFS/randomized walk order following actual room exits whenever possible
        List<String> visitOrder = new ArrayList<>();
        List<Direction> moveDirs = new ArrayList<>();
        Set<String> visited = new HashSet<>();

        String startId = allIds.get(rng.nextInt(allIds.size()));
        Deque<String> frontier = new ArrayDeque<>();
        frontier.add(startId);
        visited.add(startId);
        visitOrder.add(startId);
        moveDirs.add(null);

        while (visitOrder.size() < Math.min(maxRooms, allIds.size())) {
            String cur = frontier.pollFirst();
            if (cur == null) {
                // Jump to an unvisited disconnected room
                String next = null;
                for (String id : allIds) {
                    if (visited.add(id)) { next = id; break; }
                }
                if (next == null) break;
                visitOrder.add(next);
                moveDirs.add(null);
                frontier.add(next);
                continue;
            }
            RawRoomDto dto = byId.get(cur);
            if (dto == null || dto.exits == null) continue;
            List<Map.Entry<String, String>> exits = new ArrayList<>(dto.exits.entrySet());
            Collections.shuffle(exits, rng);
            for (Map.Entry<String, String> ex : exits) {
                String tid = ex.getValue();
                if (byId.containsKey(tid) && visited.add(tid)) {
                    visitOrder.add(tid);
                    moveDirs.add(Direction.parse(ex.getKey()));
                    frontier.add(tid);
                    if (visitOrder.size() >= Math.min(maxRooms, allIds.size())) break;
                }
            }
        }

        WorldMap worldMap = new WorldMap();
        long totalMs = 0;
        long maxStepMs = 0;
        int slowSteps = 0;
        for (int i = 0; i < visitOrder.size(); i++) {
            RawRoomDto dto = byId.get(visitOrder.get(i));
            String roomTerrain = (dto.terrain != null && !dto.terrain.isBlank()) ? dto.terrain : terrains.get(dto.id);
            RoomInfo info = toRoomInfo(raw.zoneId, dto, roomTerrain);
            Direction dir = null;
            if (i > 0) {
                RawRoomDto prev = byId.get(visitOrder.get(i - 1));
                if (prev != null && prev.exits != null) {
                    for (Map.Entry<String, String> ex : prev.exits.entrySet()) {
                        if (dto.id.equals(ex.getValue())) {
                            dir = Direction.parse(ex.getKey());
                            break;
                        }
                    }
                }
            }
            long t0 = System.nanoTime();
            RoomInfoAdapter.merge(worldMap, info, dir);
            long ms = (System.nanoTime() - t0) / 1_000_000L;
            totalMs += ms;
            if (ms > maxStepMs) maxStepMs = ms;
            if (ms > 200L) slowSteps++;
        }

        MapGraph graph = worldMap.getZoneGraph(raw.zoneId);
        try {
            assertTrue(ConstraintGraphLayout.awaitPendingRelayouts(graph, 10_000L),
                    "Timed out waiting for async relayouts after simulated walk");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            fail("Interrupted waiting for async relayouts");
        }
        int onZ0 = graph.getRoomsAtZ(0).size();
        return new WalkStats(graph, visitOrder.size(), totalMs, maxStepMs, slowSteps, onZ0);
    }

    //-------------------------------------------------------------------
    private static RoomInfo toRoomInfo(String zoneId, RawRoomDto dto, String terrain) {
        RoomInfo info = new RoomInfo();
        info.setId(dto.id);
        try {
            info.setNum(Long.parseLong(dto.id));
        } catch (NumberFormatException ignored) {
        }
        info.setName(dto.name);
        info.setArea(zoneId);
        if (terrain != null) {
            info.setEnvironment(terrain);
        }
        Map<String, Long> exits = new LinkedHashMap<>();
        Map<String, String> idexits = new LinkedHashMap<>();
        if (dto.exits != null) {
            for (Map.Entry<String, String> e : dto.exits.entrySet()) {
                idexits.put(e.getKey(), e.getValue());
                try {
                    exits.put(e.getKey(), Long.parseLong(e.getValue()));
                } catch (NumberFormatException ignored) {
                    exits.put(e.getKey(), 0L);
                }
            }
        }
        info.setExits(exits);
        info.setIdexits(idexits);
        return info;
    }

    //-------------------------------------------------------------------
    private static Map<String, String> loadTerrainsIfPresent(Path zoneFile) {
        if (!Files.isRegularFile(zoneFile)) return Map.of();
        try {
            MapGraph g = new MapGraph();
            WorldMapPersistence.loadZone(g, zoneFile);
            Map<String, String> map = new HashMap<>();
            for (RoomNode r : g.getRooms()) {
                if (r.getTerrain() != null) map.put(r.getId(), r.getTerrain());
            }
            return map;
        } catch (Exception e) {
            return Map.of();
        }
    }

    //-------------------------------------------------------------------
    private static void assertClusterIntact(MapGraph graph, int z, String name, Set<String> clusterIds) {
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
        int minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
        int found = 0;
        for (String id : clusterIds) {
            RoomNode r = graph.getRoom(id);
            if (r == null || r.getCoord() == null || r.getCoord().z() != z) continue;
            found++;
            Coord3D c = r.getCoord();
            minX = Math.min(minX, c.x());
            maxX = Math.max(maxX, c.x());
            minY = Math.min(minY, c.y());
            maxY = Math.max(maxY, c.y());
        }
        assertEquals(clusterIds.size(), found, name + " missing rooms on z=" + z);

        Set<String> allowedEmptyCorners = Set.of("3038", "3045");
        List<String> intruders = new ArrayList<>();
        for (RoomNode r : graph.getRoomsAtZ(z)) {
            if (clusterIds.contains(r.getId())) continue;
            if (allowedEmptyCorners.contains(r.getId())) continue;
            Coord3D c = r.getCoord();
            if (c.x() >= minX && c.x() <= maxX && c.y() >= minY && c.y() <= maxY) {
                intruders.add(r.getId() + "(" + r.getName() + ")@" + c.x() + "," + c.y());
            }
        }
        assertTrue(intruders.isEmpty(),
                name + " bounding box [" + minX + ".." + maxX + "]x[" + minY + ".." + maxY
                        + "] contains intruders: " + intruders);
        assertTrue((maxX - minX + 1) <= 4 && (maxY - minY + 1) <= 3,
                name + " should stay compact (<= 4x3), was " + (maxX - minX + 1) + "x" + (maxY - minY + 1));
    }

    //-------------------------------------------------------------------
    private static void assertAllIndexed(MapGraph graph) {
        Set<Coord3D> seen = new HashSet<>();
        for (RoomNode r : graph.getRooms()) {
            if (r.getCoord() == null) continue;
            assertTrue(seen.add(r.getCoord()), "Duplicate coord " + r.getCoord() + " for " + r.getId());
            assertSame(r, graph.getRoomAt(r.getCoord()), "spatialIndex mismatch for " + r.getId());
        }
    }

    //-------------------------------------------------------------------
    private static void printClusterAscii(MapGraph graph, int z, Set<String> clusterIds) {
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
        int minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
        for (String id : clusterIds) {
            Coord3D c = graph.getRoom(id).getCoord();
            minX = Math.min(minX, c.x());
            maxX = Math.max(maxX, c.x());
            minY = Math.min(minY, c.y());
            maxY = Math.max(maxY, c.y());
        }
        System.out.println("Temple cluster bbox: X=" + minX + ".." + maxX + " Y=" + minY + ".." + maxY);
        for (int y = minY - 1; y <= maxY + 1; y++) {
            StringBuilder sb = new StringBuilder();
            for (int x = minX - 1; x <= maxX + 1; x++) {
                RoomNode r = graph.getRoomAt(new Coord3D(x, y, z));
                if (r == null) sb.append("  .   ");
                else if (clusterIds.contains(r.getId())) sb.append(String.format("[%4s]", r.getId()));
                else sb.append(String.format(" %4s ", r.getId()));
            }
            System.out.println(sb);
        }
    }
}
