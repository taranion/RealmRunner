package org.prelle.realmrunner.mapper.graph;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.prelle.mud4j.gmcp.Room.RoomInfo;

import com.google.gson.Gson;

/**
 * Tests for {@link ConstraintGraphLayout} (Choco-solver).
 */
public class ConstraintGraphLayoutTest {

    private static final Gson GSON = new Gson();

    private void merge(MapGraph graph, String json) {
        RoomInfoAdapter.merge(graph, GSON.fromJson(json, RoomInfo.class));
    }

    @Test
    void testTenRoomNodeEdgeOverlapWithFConnectedToG() {
        // Problem described by user:
        //   A - B
        //   |   |
        //   C - D - I - J - E
        //           |   |   |
        //           H   G - F
        // where D connects EAST directly to E (skipping I and J).
        MapGraph graph = new MapGraph("zone");

        // Deliberately visit G, H, I, J first, then F, E, then A, B, C, D
        merge(graph, "{\"num\":\"G\",\"name\":\"G\",\"exits\":{\"n\":\"J\",\"w\":\"H\",\"e\":\"F\"}}");
        merge(graph, "{\"num\":\"H\",\"name\":\"H\",\"exits\":{\"e\":\"G\",\"n\":\"I\"}}");
        merge(graph, "{\"num\":\"I\",\"name\":\"I\",\"exits\":{\"s\":\"H\",\"e\":\"J\"}}");
        merge(graph, "{\"num\":\"J\",\"name\":\"J\",\"exits\":{\"w\":\"I\",\"s\":\"G\"}}");
        merge(graph, "{\"num\":\"F\",\"name\":\"F\",\"exits\":{\"w\":\"G\",\"n\":\"E\"}}");
        merge(graph, "{\"num\":\"E\",\"name\":\"E\",\"exits\":{\"s\":\"F\",\"w\":\"D\"}}");
        merge(graph, "{\"num\":\"D\",\"name\":\"D\",\"exits\":{\"e\":\"E\",\"w\":\"C\",\"n\":\"B\"}}");
        merge(graph, "{\"num\":\"B\",\"name\":\"B\",\"exits\":{\"s\":\"D\",\"w\":\"A\"}}");
        merge(graph, "{\"num\":\"A\",\"name\":\"A\",\"exits\":{\"e\":\"B\",\"s\":\"C\"}}");
        merge(graph, "{\"num\":\"C\",\"name\":\"C\",\"exits\":{\"n\":\"A\",\"e\":\"D\"}}");

        // Ensure solver runs (and verify result even if triggered automatically)
        assertTrue(ConstraintGraphLayout.relayoutLevel(graph, 0, 1000L));
        System.out.println("=== Layout (G connected to F) ===");
        System.out.println(renderAscii(graph, 0));

        assertFalse(ConstraintGraphLayout.hasOverlapOnLevel(graph, 0),
                "No node-node or node-edge overlap allowed");
        assertAllDirectionsExact(graph, 0);
        assertAllIndexed(graph);

        RoomNode d = graph.getRoom("D");
        RoomNode e = graph.getRoom("E");
        RoomNode i = graph.getRoom("I");
        RoomNode j = graph.getRoom("J");
        assertNotEquals(d.getCoord().y(), i.getCoord().y(), "I must not lie on the D-E corridor");
        assertNotEquals(d.getCoord().y(), j.getCoord().y(), "J must not lie on the D-E corridor");
        assertEquals(d.getCoord().y(), e.getCoord().y(), "D and E must share the same row");
    }

    @Test
    void testManualBadPlacementWithNodeEdgeOverlapIsFixed() {
        // Construct the exact bad layout directly in MapGraph:
        //   A(0,0) - B(1,0)
        //     |        |
        //   C(0,1) - D(1,1)  I(2,1) - J(3,1)  E(4,1)
        //                      |        |       |
        //                    H(2,2) - G(3,2) - F(4,2)
        // with direct edge D --east--> E passing right through I and J.
        MapGraph graph = new MapGraph("zone");
        addRoom(graph, "A", 0, 0, 0);
        addRoom(graph, "B", 1, 0, 0);
        addRoom(graph, "C", 0, 1, 0);
        addRoom(graph, "D", 1, 1, 0);
        addRoom(graph, "I", 2, 1, 0);
        addRoom(graph, "J", 3, 1, 0);
        addRoom(graph, "E", 4, 1, 0);
        addRoom(graph, "H", 2, 2, 0);
        addRoom(graph, "G", 3, 2, 0);
        addRoom(graph, "F", 4, 2, 0);

        linkBoth(graph, "A", "B", Direction.EAST);
        linkBoth(graph, "A", "C", Direction.SOUTH);
        linkBoth(graph, "B", "D", Direction.SOUTH);
        linkBoth(graph, "C", "D", Direction.EAST);
        linkBoth(graph, "D", "E", Direction.EAST);
        linkBoth(graph, "E", "F", Direction.SOUTH);
        linkBoth(graph, "F", "G", Direction.WEST);
        linkBoth(graph, "G", "H", Direction.WEST);
        linkBoth(graph, "H", "I", Direction.NORTH);
        linkBoth(graph, "I", "J", Direction.EAST);
        linkBoth(graph, "J", "G", Direction.SOUTH);

        assertTrue(ConstraintGraphLayout.hasOverlapOnLevel(graph, 0),
                "Initial layout has node-edge overlap on D -> E through I, J");

        assertTrue(ConstraintGraphLayout.relayoutLevel(graph, 0, 1000L));
        System.out.println("=== Layout (fixed from bad placement) ===");
        System.out.println(renderAscii(graph, 0));

        assertFalse(ConstraintGraphLayout.hasOverlapOnLevel(graph, 0));
        assertAllDirectionsExact(graph, 0);
        assertAllIndexed(graph);

        // Expect E->F stretched so I-J sits cleanly between D-E and H-G-F without crossing D-E
        RoomNode d = graph.getRoom("D");
        RoomNode j = graph.getRoom("J");
        assertTrue(j.getCoord().y() > d.getCoord().y(),
                "I-J should be placed below D-E to avoid crossing D-E with J-G");
    }

    @Test
    void testSimpleABCDE() {
        MapGraph graph = new MapGraph("zone");
        addRoom(graph, "A", 1, 0, 0);
        addRoom(graph, "B", 0, 0, 0);
        addRoom(graph, "C", 1, 1, 0);
        addRoom(graph, "D", 0, 1, 0);
        addRoom(graph, "E", 0, 0, 0); // collision with B

        linkBoth(graph, "A", "B", Direction.WEST);
        linkBoth(graph, "A", "C", Direction.SOUTH);
        linkBoth(graph, "C", "D", Direction.WEST);
        linkBoth(graph, "D", "E", Direction.NORTH);

        assertTrue(ConstraintGraphLayout.hasOverlapOnLevel(graph, 0));
        assertTrue(ConstraintGraphLayout.relayoutLevel(graph, 0, 1000L));
        assertFalse(ConstraintGraphLayout.hasOverlapOnLevel(graph, 0));
        assertAllDirectionsExact(graph, 0);
        assertAllIndexed(graph);

        RoomNode a = graph.getRoom("A");
        RoomNode c = graph.getRoom("C");
        assertEquals(2, c.getCoord().y() - a.getCoord().y());
    }

    @Test
    void testNonEuclideanCycleFallsBackToRelaxedPass() {
        MapGraph graph = new MapGraph("maze");
        addRoom(graph, "A", 0, 0, 0);
        addRoom(graph, "B", 1, 0, 0);
        addRoom(graph, "C", 2, 0, 0);
        // Contradictory cycle: A -> E -> B -> E -> C -> E -> A
        graph.upsertLink(new ExitLink("A", "B", Direction.EAST));
        graph.upsertLink(new ExitLink("B", "C", Direction.EAST));
        graph.upsertLink(new ExitLink("C", "A", Direction.EAST));

        assertTrue(ConstraintGraphLayout.relayoutLevel(graph, 0, 1000L));
        // Node-node non-overlap is always hard even in relaxed pass
        Set<Coord3D> seen = new HashSet<>();
        for (RoomNode r : graph.getRooms()) {
            assertTrue(seen.add(r.getCoord()), "Duplicate coord in relaxed layout: " + r.getCoord());
        }
        assertAllIndexed(graph);
    }

    @Test
    void testOtherZLevelUntouched() {
        MapGraph graph = new MapGraph("tower");
        addRoom(graph, "A", 0, 0, 0);
        addRoom(graph, "B", 0, 0, 0); // collision on z=0
        addRoom(graph, "UP", 5, 5, 1);
        graph.upsertLink(new ExitLink("A", "B", Direction.EAST));

        assertTrue(ConstraintGraphLayout.relayoutLevel(graph, 0, 1000L));
        assertEquals(new Coord3D(5, 5, 1), graph.getRoom("UP").getCoord());
        assertFalse(ConstraintGraphLayout.hasOverlapOnLevel(graph, 0));
    }

    @Test
    void testScreenshotSubgraph() {
        // Exact visible subgraph from user screenshot (21 rooms):
        // Row 0:        r10 - r20   r30   r40         r60
        // Row 1: r01    r11 ------- r31 - r41 - r51 - r61
        // Row 2: r02 -- r12 ------ [Y32]  r42 - r52   r62   (Y32 only connects north to r31!)
        // Row 3: r03                      r43
        MapGraph graph = new MapGraph("screenshot");
        addRoom(graph, "r10", 1, 0, 0);
        addRoom(graph, "r20", 2, 0, 0);
        addRoom(graph, "r30", 3, 0, 0);
        addRoom(graph, "r40", 4, 0, 0);
        addRoom(graph, "r60", 6, 0, 0);

        addRoom(graph, "r01", 0, 1, 0);
        addRoom(graph, "r11", 1, 1, 0);
        addRoom(graph, "r31", 3, 1, 0);
        addRoom(graph, "r41", 4, 1, 0);
        addRoom(graph, "r51", 5, 1, 0);
        addRoom(graph, "r61", 6, 1, 0);

        addRoom(graph, "r02", 0, 2, 0);
        addRoom(graph, "r12", 1, 2, 0);
        addRoom(graph, "Y",   3, 2, 0);
        addRoom(graph, "r42", 4, 2, 0);
        addRoom(graph, "r52", 5, 2, 0);
        addRoom(graph, "r62", 6, 2, 0);

        addRoom(graph, "r03", 0, 3, 0);
        addRoom(graph, "r43", 4, 3, 0);

        // Vertical links
        linkBoth(graph, "r01", "r02", Direction.SOUTH);
        linkBoth(graph, "r02", "r03", Direction.SOUTH);
        linkBoth(graph, "r10", "r11", Direction.SOUTH);
        linkBoth(graph, "r11", "r12", Direction.SOUTH);
        linkBoth(graph, "r30", "r31", Direction.SOUTH);
        linkBoth(graph, "r31", "Y",   Direction.SOUTH);
        linkBoth(graph, "r40", "r41", Direction.SOUTH);
        linkBoth(graph, "r41", "r42", Direction.SOUTH);
        linkBoth(graph, "r42", "r43", Direction.SOUTH);
        linkBoth(graph, "r60", "r61", Direction.SOUTH);
        linkBoth(graph, "r61", "r62", Direction.SOUTH);

        // Horizontal links
        linkBoth(graph, "r10", "r20", Direction.EAST);
        linkBoth(graph, "r02", "r12", Direction.EAST);
        linkBoth(graph, "r11", "r31", Direction.EAST);
        linkBoth(graph, "r31", "r41", Direction.EAST);
        linkBoth(graph, "r41", "r51", Direction.EAST);
        linkBoth(graph, "r51", "r61", Direction.EAST);
        linkBoth(graph, "r12", "r42", Direction.EAST); // passes directly through Y!
        linkBoth(graph, "r42", "r52", Direction.EAST);

        assertTrue(ConstraintGraphLayout.hasOverlapOnLevel(graph, 0));

        long t0 = System.currentTimeMillis();
        boolean ok = ConstraintGraphLayout.relayoutLevel(graph, 0, ConstraintGraphLayout.DEFAULT_TIMEOUT_MS);
        long dt = System.currentTimeMillis() - t0;
        System.out.println("=== Screenshot subgraph (ok=" + ok + ", " + dt + " ms) ===");
        System.out.println(renderAscii(graph, 0));

        assertTrue(ok);
        assertFalse(ConstraintGraphLayout.hasOverlapOnLevel(graph, 0),
                "Y must not sit on the r12 -> r42 corridor");
        assertAllDirectionsExact(graph, 0);
        assertAllIndexed(graph);
    }

    @Test
    void testSelectiveTarjanRelaxationKeepsRestOrthogonal() {
        // Clean 3x2 orthogonal grid plus 1 contradicting one-way shortcut (R2 --east--> R0)
        // Only the contradicting edge should be relaxed; all other E/W and N/S edges stay strictly aligned!
        MapGraph graph = new MapGraph("zone30");
        addRoom(graph, "R0", 0, 0, 0);
        addRoom(graph, "R1", 1, 0, 0);
        addRoom(graph, "R2", 2, 0, 0);
        addRoom(graph, "R3", 0, 1, 0);
        addRoom(graph, "R4", 1, 1, 0);
        addRoom(graph, "R5", 2, 1, 0);
        addRoom(graph, "R6", 2, 2, 0);

        linkBoth(graph, "R0", "R1", Direction.EAST);
        linkBoth(graph, "R1", "R2", Direction.EAST);
        linkBoth(graph, "R3", "R4", Direction.EAST);
        linkBoth(graph, "R4", "R5", Direction.EAST);
        linkBoth(graph, "R0", "R3", Direction.SOUTH);
        linkBoth(graph, "R1", "R4", Direction.SOUTH);
        linkBoth(graph, "R2", "R5", Direction.SOUTH);
        linkBoth(graph, "R5", "R6", Direction.SOUTH);

        // One-way contradicting edge forming an X-cycle: R0 < R1 < R2 < R0
        graph.upsertLink(new ExitLink("R2", "R0", Direction.EAST));

        assertTrue(ConstraintGraphLayout.relayoutLevel(graph, 0, 1000L));
        assertAllIndexed(graph);

        // All consistent horizontal edges stay strictly horizontal
        assertEquals(graph.getRoom("R0").getCoord().y(), graph.getRoom("R1").getCoord().y());
        assertEquals(graph.getRoom("R1").getCoord().y(), graph.getRoom("R2").getCoord().y());
        assertEquals(graph.getRoom("R3").getCoord().y(), graph.getRoom("R4").getCoord().y());
        assertEquals(graph.getRoom("R4").getCoord().y(), graph.getRoom("R5").getCoord().y());
        assertTrue(graph.getRoom("R0").getCoord().x() < graph.getRoom("R1").getCoord().x());
        assertTrue(graph.getRoom("R1").getCoord().x() < graph.getRoom("R2").getCoord().x());

        // All consistent vertical edges stay strictly vertical
        assertEquals(graph.getRoom("R0").getCoord().x(), graph.getRoom("R3").getCoord().x());
        assertEquals(graph.getRoom("R1").getCoord().x(), graph.getRoom("R4").getCoord().x());
        assertEquals(graph.getRoom("R2").getCoord().x(), graph.getRoom("R5").getCoord().x());
        assertEquals(graph.getRoom("R5").getCoord().x(), graph.getRoom("R6").getCoord().x());
    }

    @Test
    void testOneWayThievesGuildLoop() {
        // A: Entrance Hall -> E: B
        // B: The Thieves Bar -> W: A, E: C
        // C: A Secret Way -> S: A (no W exit!)
        MapGraph graph = new MapGraph("30");
        merge(graph, "{\"num\":3027,\"name\":\"Entrance Hall\",\"area\":\"30\",\"exits\":{\"e\":3028}}");
        merge(graph, "{\"num\":3028,\"name\":\"The Thieves Bar\",\"area\":\"30\",\"exits\":{\"w\":3027,\"e\":3029}}");
        merge(graph, "{\"num\":3029,\"name\":\"A Secret Way\",\"area\":\"30\",\"exits\":{\"s\":3027}}");

        RoomNode a = graph.getRoom("3027");
        RoomNode b = graph.getRoom("3028");
        RoomNode c = graph.getRoom("3029");

        // A <-> B is confirmed bidirectional
        ExitLink ab = a.getExit(Direction.EAST);
        ExitLink ba = b.getExit(Direction.WEST);
        assertNotNull(ab);
        assertNotNull(ba);
        assertTrue(ab.isBidirectional());
        assertFalse(ab.isOneWay());
        assertFalse(ab.isInferred());
        assertTrue(ba.isBidirectional());
        assertFalse(ba.isOneWay());
        assertFalse(ba.isInferred());

        // C must NOT keep the falsely inferred WEST -> B exit
        assertNull(c.getExit(Direction.WEST), "Inferred WEST exit on C should have been removed");

        // B -> C is now marked one-way
        ExitLink bc = b.getExit(Direction.EAST);
        assertNotNull(bc);
        assertTrue(bc.isOneWay());
        assertFalse(bc.isBidirectional());

        // C --SOUTH--> A is preserved and marked one-way
        ExitLink ca = c.getExit(Direction.SOUTH);
        assertNotNull(ca);
        assertEquals("3027", ca.getToRoomId());
        assertTrue(ca.isOneWay());
        assertFalse(ca.isBidirectional());

        // A, B, C stay cleanly aligned west-to-east with no overlap
        assertAllIndexed(graph);
        assertEquals(a.getCoord().y(), b.getCoord().y());
        assertEquals(b.getCoord().y(), c.getCoord().y());
        assertTrue(a.getCoord().x() < b.getCoord().x());
        assertTrue(b.getCoord().x() < c.getCoord().x());
    }

    @Test
    void testForcedCollinearNodeEdgeKeepsHorizontalAlignment() {
        // A --EAST--> B --EAST--> C AND direct A --EAST--> C forces B onto A-C's row.
        // Tier 1 (hard node-edge) is mathematically UNSAT; Tier 2 MUST keep A, B, C horizontal
        // instead of dropping into full relaxed fallback and stacking them vertically!
        MapGraph graph = new MapGraph("30");
        addRoom(graph, "A", 0, 0, 0);
        addRoom(graph, "B", 1, 0, 0);
        addRoom(graph, "C", 2, 0, 0);
        addRoom(graph, "D", 0, 1, 0);

        linkBoth(graph, "A", "B", Direction.EAST);
        linkBoth(graph, "B", "C", Direction.EAST);
        graph.upsertLink(new ExitLink("A", "C", Direction.EAST));
        linkBoth(graph, "A", "D", Direction.SOUTH);

        assertTrue(ConstraintGraphLayout.relayoutLevel(graph, 0, 1000L));
        assertAllIndexed(graph);

        RoomNode a = graph.getRoom("A");
        RoomNode b = graph.getRoom("B");
        RoomNode c = graph.getRoom("C");
        RoomNode d = graph.getRoom("D");

        assertEquals(a.getCoord().y(), b.getCoord().y(), "A and B must remain horizontal");
        assertEquals(b.getCoord().y(), c.getCoord().y(), "B and C must remain horizontal");
        assertTrue(a.getCoord().x() < b.getCoord().x());
        assertTrue(b.getCoord().x() < c.getCoord().x());
        assertEquals(a.getCoord().x(), d.getCoord().x(), "A and D must remain vertical");
        assertTrue(d.getCoord().y() > a.getCoord().y());
    }

    //-------------------------------------------------------------------
    @Test
    void testInsideEdgesStayCompactOverOutdoorEdges() {
        MapGraph graph = new MapGraph("temple");
        addRoomWithTerrain(graph, "3005", "City", 0, 1);
        addRoomWithTerrain(graph, "3098", "City", 1, 1);
        addRoomWithTerrain(graph, "3099", "City", 0, 0);
        addRoomWithTerrain(graph, "3001", "Inside", 1, 0);
        addRoomWithTerrain(graph, "3000", "Inside", -1, 0);

        linkBoth(graph, "3005", "3098", Direction.EAST);
        linkBoth(graph, "3005", "3099", Direction.NORTH);
        linkBoth(graph, "3098", "3001", Direction.NORTH);
        linkBoth(graph, "3001", "3000", Direction.WEST);

        assertTrue(ConstraintGraphLayout.relayoutLevel(graph, 0, 1000L));
        assertAllIndexed(graph);
        assertFalse(ConstraintGraphLayout.hasOverlapOnLevel(graph, 0));

        Coord3D c3000 = graph.getRoom("3000").getCoord();
        Coord3D c3001 = graph.getRoom("3001").getCoord();
        Coord3D c3005 = graph.getRoom("3005").getCoord();
        Coord3D c3098 = graph.getRoom("3098").getCoord();
        assertEquals(1, c3000.manhattanDistance(c3001),
                "Inside-Inside link 3000-3001 should stay compact at distance 1");
        assertEquals(2, c3005.manhattanDistance(c3098),
                "City-City link 3005-3098 should stretch to make room for 3000");
    }

    //-------------------------------------------------------------------
    @Test
    void testFalseReciprocalBridgeOverpassIsNotForcedCollinear() {
        MapGraph graph = new MapGraph("bridge");
        addRoom(graph, "3082", 0, 0, 0);
        addRoom(graph, "3016", 0, 1, 0);
        addRoom(graph, "3083", 0, 2, 0);
        addRoom(graph, "3015", 0, 1, 0); // same coord initially
        for (RoomNode r : graph.getRooms()) {
            r.setAttribute("authoritativeExits", Boolean.TRUE);
        }

        // River chain 3082 <-> 3016 <-> 3083
        linkBoth(graph, "3082", "3016", Direction.SOUTH);
        linkBoth(graph, "3016", "3083", Direction.SOUTH);

        // Bridge 3015 has a stale one-sided NORTH -> 3082 link (not flagged oneWay yet)
        ExitLink staleNorth = new ExitLink("3015", "3082", Direction.NORTH);
        staleNorth.setBidirectional(true);
        staleNorth.setOneWay(false);
        graph.getRoom("3015").addExit(staleNorth);
        ExitLink oneWaySouth = new ExitLink("3015", "3083", Direction.SOUTH);
        oneWaySouth.setBidirectional(false);
        oneWaySouth.setOneWay(true);
        graph.getRoom("3015").addExit(oneWaySouth);

        assertTrue(ConstraintGraphLayout.relayoutLevel(graph, 0, 1000L));
        assertAllIndexed(graph);
        Coord3D c3082 = graph.getRoom("3082").getCoord();
        Coord3D c3016 = graph.getRoom("3016").getCoord();
        Coord3D c3083 = graph.getRoom("3083").getCoord();
        Coord3D c3015 = graph.getRoom("3015").getCoord();
        assertEquals(c3082.x(), c3016.x());
        assertEquals(c3016.x(), c3083.x());
        assertEquals(1, c3082.manhattanDistance(c3016));
        assertEquals(1, c3016.manhattanDistance(c3083));
        assertFalse(c3015.equals(c3082) || c3015.equals(c3016) || c3015.equals(c3083));
        assertFalse(c3015.x() == c3082.x() && c3015.y() > c3082.y() && c3015.y() < c3083.y(),
                "Bridge 3015 must not be forced between river rooms 3082/3016/3083");
    }

    //-------------------------------------------------------------------
    @Test
    void testOverwrittenInferredExitMarksIncomingOneWay() {
        WorldMap worldMap = new WorldMap();

        org.prelle.mud4j.gmcp.Room.RoomInfo bridge = new org.prelle.mud4j.gmcp.Room.RoomInfo();
        bridge.setNum(3015);
        bridge.setName("On a Small Bridge");
        bridge.setArea("30");
        bridge.setExits(java.util.Map.of("n", 3082L));
        RoomInfoAdapter.merge(worldMap, bridge);

        org.prelle.mud4j.gmcp.Room.RoomInfo river = new org.prelle.mud4j.gmcp.Room.RoomInfo();
        river.setNum(3082);
        river.setName("On a Small River");
        river.setArea("30");
        river.setExits(java.util.Map.of("s", 3016L));
        RoomInfoAdapter.merge(worldMap, river);

        MapGraph graph = worldMap.getZoneGraph("30");
        ExitLink bridgeNorth = graph.getRoom("3015").getExit(Direction.NORTH);
        assertNotNull(bridgeNorth);
        assertTrue(bridgeNorth.isOneWay(), "3015 -> NORTH -> 3082 must be flagged oneWay once 3082 reports SOUTH -> 3016");
        assertFalse(bridgeNorth.isBidirectional());
    }

    //-------------------------------------------------------------------
    @Test
    void testServerLayoutDisablesRelayout() {
        MapGraph graph = new MapGraph("mmp-zone");
        graph.setServerLayout(true);
        addRoom(graph, "A", 0, 0, 0);
        addRoom(graph, "B", 1, 0, 0);
        addRoom(graph, "C", 2, 0, 0);
        // Intentional overlap/misalignment provided by server MMP map
        linkBoth(graph, "A", "C", Direction.EAST);

        assertFalse(ConstraintGraphLayout.hasOverlapOnLevel(graph, 0));
        assertFalse(ConstraintGraphLayout.needsRelayout(graph, 0));
        assertFalse(ConstraintGraphLayout.relayoutLevel(graph, 0));
        assertEquals(new Coord3D(0, 0, 0), graph.getRoom("A").getCoord());
        assertEquals(new Coord3D(1, 0, 0), graph.getRoom("B").getCoord());
        assertEquals(new Coord3D(2, 0, 0), graph.getRoom("C").getCoord());
    }

    //-------------------------------------------------------------------
    /**
     * Regression test for rom.mud.de zone 30 (Temple of New Midgaard):
     * an L/T-shaped cluster of visited Inside rooms whose bounding box has
     * empty corners occupied by unvisited/non-Inside rooms pinned on both axes.
     */
    @Test
    public void testNonRectangularInsideClusterAllowsExternalRoomInEmptyCorner() {
        MapGraph graph = new MapGraph();
        graph.setZoneId("30");

        // Deliberately scramble starting coordinates so relayout is required
        addRoomWithTerrain(graph, "3078", "Inside", 0, 0);
        addRoomWithTerrain(graph, "3054", "Inside", 2, 0);
        addRoomWithTerrain(graph, "3066", "Inside", 0, 1);
        addRoomWithTerrain(graph, "3000", "Inside", 1, 1);
        addRoomWithTerrain(graph, "3001", "Inside", 2, 1);
        addRoomWithTerrain(graph, "3063", "Inside", 3, 1);
        addRoomWithTerrain(graph, "3076", "Inside", 1, 2);
        // Unvisited rooms (terrain == null) pinned strictly inside empty bbox corners
        addRoomWithTerrain(graph, "3050", null, 0, 0); // overlaps 3078 initially
        addRoomWithTerrain(graph, "3071", null, 0, 1); // overlaps 3066 initially

        // Inside cluster backbone
        linkBoth(graph, "3078", "3066", Direction.SOUTH);
        linkBoth(graph, "3066", "3000", Direction.EAST);
        linkBoth(graph, "3000", "3001", Direction.EAST);
        linkBoth(graph, "3001", "3063", Direction.EAST);
        linkBoth(graph, "3054", "3001", Direction.SOUTH);
        linkBoth(graph, "3000", "3076", Direction.SOUTH);

        // External rooms pinned into empty corners (1, 0) and (0, 2)
        linkBoth(graph, "3078", "3050", Direction.EAST);
        linkBoth(graph, "3050", "3054", Direction.EAST);
        linkBoth(graph, "3066", "3071", Direction.SOUTH);
        linkBoth(graph, "3071", "3076", Direction.EAST);

        assertTrue(ConstraintGraphLayout.needsRelayout(graph, 0));
        assertTrue(ConstraintGraphLayout.relayoutLevel(graph, 0, 2000));
        assertFalse(ConstraintGraphLayout.hasOverlapOnLevel(graph, 0));
        assertFalse(ConstraintGraphLayout.needsRelayout(graph, 0));
        assertAllIndexed(graph);
        assertAllDirectionsExact(graph, 0);

        // Verify the two unvisited rooms occupy the exact empty corners
        Coord3D c3078 = graph.getRoom("3078").getCoord();
        assertEquals(new Coord3D(c3078.x() + 1, c3078.y(), 0), graph.getRoom("3050").getCoord());
        assertEquals(new Coord3D(c3078.x(), c3078.y() + 2, 0), graph.getRoom("3071").getCoord());
    }

    //-------------------------------------------------------------------
    @Test
    public void testAsyncScheduleRelayoutResolvesOverlaps() throws Exception {
        MapGraph graph = new MapGraph("async_test");
        addRoom(graph, "A", 0, 0, 0);
        addRoom(graph, "B", 0, 0, 0);
        addRoom(graph, "C", 1, 0, 0);
        linkBoth(graph, "A", "B", Direction.EAST);
        linkBoth(graph, "B", "C", Direction.EAST);

        assertTrue(ConstraintGraphLayout.hasOverlapOnLevel(graph, 0));
        var future = ConstraintGraphLayout.scheduleRelayoutLevel(graph, 0, true);
        assertTrue(future.get(5, java.util.concurrent.TimeUnit.SECONDS));
        assertTrue(ConstraintGraphLayout.awaitPendingRelayouts(graph, 2000));
        assertFalse(ConstraintGraphLayout.hasOverlapOnLevel(graph, 0));
        assertAllIndexed(graph);
        assertAllDirectionsExact(graph, 0);
    }

    //-------------------------------------------------------------------
    @Test
    public void testApplyCoordinatesRejectsStaleGeneration() {
        MapGraph graph = new MapGraph("stale_test");
        addRoom(graph, "A", 0, 0, 0);
        addRoom(graph, "B", 1, 0, 0);
        long oldGen = graph.getLayoutGeneration();

        // Simulate a newer mutation occurring while the solver ran
        addRoom(graph, "C", 2, 0, 0);

        java.util.Map<RoomNode, Coord3D> staleCoords = java.util.Map.of(
                graph.getRoom("A"), new Coord3D(10, 10, 0),
                graph.getRoom("B"), new Coord3D(11, 10, 0));
        assertFalse(graph.applyCoordinatesIfGenerationMatches(staleCoords, oldGen));
        assertEquals(new Coord3D(0, 0, 0), graph.getRoom("A").getCoord());
        assertEquals(new Coord3D(1, 0, 0), graph.getRoom("B").getCoord());
        assertEquals(new Coord3D(2, 0, 0), graph.getRoom("C").getCoord());
    }

    //-------------------------------------------------------------------
    private static void addRoomWithTerrain(MapGraph graph, String id, String terrain, int x, int y) {
        RoomNode r = new RoomNode(id, id, new Coord3D(x, y, 0));
        r.setTerrain(terrain);
        graph.upsertRoom(r);
    }

    //-------------------------------------------------------------------
    private static void addRoom(MapGraph graph, String id, int x, int y, int z) {
        graph.upsertRoom(new RoomNode(id, id, new Coord3D(x, y, z)));
    }

    private static void linkBoth(MapGraph graph, String from, String to, Direction dir) {
        ExitLink link = new ExitLink(from, to, dir);
        link.setBidirectional(true);
        graph.upsertLink(link);
    }

    private static void assertAllIndexed(MapGraph graph) {
        Set<Coord3D> seen = new HashSet<>();
        for (RoomNode r : graph.getRooms()) {
            assertNotNull(r.getCoord(), "Missing coord for " + r.getId());
            assertTrue(seen.add(r.getCoord()), "Duplicate coord " + r.getCoord() + " for " + r.getId());
            assertSame(r, graph.getRoomAt(r.getCoord()), "spatialIndex mismatch for " + r.getId());
        }
    }

    private static void assertAllDirectionsExact(MapGraph graph, int z) {
        for (RoomNode u : graph.getRoomsAtZ(z)) {
            for (ExitLink link : u.getAllExits()) {
                if (link.isStub() || link.getToRoomId() == null || link.getDirection() == null) continue;
                Direction dir = link.getDirection();
                if (dir.getDx() == 0 && dir.getDy() == 0) continue;
                RoomNode v = graph.getRoom(link.getToRoomId());
                if (v == null || v.getCoord() == null || v.getCoord().z() != z) continue;
                int dx = v.getCoord().x() - u.getCoord().x();
                int dy = v.getCoord().y() - u.getCoord().y();
                assertEquals(Integer.signum(dir.getDx()), Integer.signum(dx),
                        "X direction violated for " + u.getId() + " --" + dir + "--> " + v.getId()
                        + " (" + u.getCoord() + " -> " + v.getCoord() + ")");
                assertEquals(Integer.signum(dir.getDy()), Integer.signum(dy),
                        "Y direction violated for " + u.getId() + " --" + dir + "--> " + v.getId()
                        + " (" + u.getCoord() + " -> " + v.getCoord() + ")");
            }
        }
    }

    private static String renderAscii(MapGraph graph, int z) {
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
        int minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
        for (RoomNode r : graph.getRoomsAtZ(z)) {
            Coord3D c = r.getCoord();
            minX = Math.min(minX, c.x());
            maxX = Math.max(maxX, c.x());
            minY = Math.min(minY, c.y());
            maxY = Math.max(maxY, c.y());
        }
        StringBuilder sb = new StringBuilder();
        for (int y = minY; y <= maxY; y++) {
            for (int x = minX; x <= maxX; x++) {
                RoomNode r = graph.getRoomAt(new Coord3D(x, y, z));
                sb.append(r != null ? String.format("%2s ", r.getId()) : " . ");
            }
            sb.append('\n');
        }
        return sb.toString();
    }
}
