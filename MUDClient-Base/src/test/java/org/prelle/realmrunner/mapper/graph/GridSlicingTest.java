package org.prelle.realmrunner.mapper.graph;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.prelle.mud4j.gmcp.Room.RoomInfo;

import com.google.gson.Gson;

/**
 * Tests for grid-slicing collision resolution in {@link MapGraph} and {@link RoomInfoAdapter}.
 */
public class GridSlicingTest {

    private static final Gson GSON = new Gson();
    private MapGraph graph;

    @BeforeEach
    void setUp() {
        graph = new MapGraph("test_zone");
    }

    private void merge(String json) {
        RoomInfoAdapter.merge(graph, GSON.fromJson(json, RoomInfo.class));
    }

    private void merge(String json, Direction pending) {
        RoomInfoAdapter.merge(graph, GSON.fromJson(json, RoomInfo.class), pending);
    }

    @Test
    void testUserScenarioWithExits() {
        // B --- A
        //       |
        // E     |
        // |     |
        // D --- C
        merge("{\"num\":1,\"name\":\"A\",\"exits\":{\"w\":2,\"s\":3}}");
        merge("{\"num\":2,\"name\":\"B\",\"exits\":{\"e\":1}}");
        merge("{\"num\":1,\"name\":\"A\",\"exits\":{\"w\":2,\"s\":3}}");
        merge("{\"num\":3,\"name\":\"C\",\"exits\":{\"n\":1,\"w\":4}}");
        merge("{\"num\":4,\"name\":\"D\",\"exits\":{\"e\":3,\"n\":5}}");
        merge("{\"num\":5,\"name\":\"E\",\"exits\":{\"s\":4}}");

        RoomNode a = graph.getRoom("1");
        RoomNode b = graph.getRoom("2");
        RoomNode c = graph.getRoom("3");
        RoomNode d = graph.getRoom("4");
        RoomNode e = graph.getRoom("5");

        // Exact coordinates after north slice between D(-1,1) and B(-1,0)
        assertEquals(new Coord3D(0, -1, 0), a.getCoord());
        assertEquals(new Coord3D(-1, -1, 0), b.getCoord());
        assertEquals(new Coord3D(0, 1, 0), c.getCoord());
        assertEquals(new Coord3D(-1, 1, 0), d.getCoord());
        assertEquals(new Coord3D(-1, 0, 0), e.getCoord());

        // Relative compass geometry and spatial index integrity
        assertAllRoomsDistinctAndIndexed(a, b, c, d, e);
        assertEquals(0, a.getCoord().y() - b.getCoord().y());
        assertTrue(b.getCoord().x() < a.getCoord().x());
        assertEquals(0, c.getCoord().x() - a.getCoord().x());
        assertEquals(2, c.getCoord().y() - a.getCoord().y());
        assertEquals(0, d.getCoord().y() - c.getCoord().y());
        assertTrue(d.getCoord().x() < c.getCoord().x());
        assertEquals(0, e.getCoord().x() - d.getCoord().x());
        assertEquals(-1, e.getCoord().y() - d.getCoord().y());
    }

    @Test
    void testUserScenarioWithDirectionsOnly() {
        merge("{\"num\":\"A\",\"name\":\"A\",\"exits\":{},\"directions\":[\"west\",\"south\"]}");
        merge("{\"num\":\"B\",\"name\":\"B\",\"exits\":{},\"directions\":[\"east\"]}", Direction.WEST);
        merge("{\"num\":\"A\",\"name\":\"A\",\"exits\":{},\"directions\":[\"west\",\"south\"]}", Direction.EAST);
        merge("{\"num\":\"C\",\"name\":\"C\",\"exits\":{},\"directions\":[\"north\",\"west\"]}", Direction.SOUTH);
        merge("{\"num\":\"D\",\"name\":\"D\",\"exits\":{},\"directions\":[\"east\",\"north\"]}", Direction.WEST);
        merge("{\"num\":\"E\",\"name\":\"E\",\"exits\":{},\"directions\":[\"south\"]}", Direction.NORTH);

        RoomNode a = graph.getRoom("A");
        RoomNode b = graph.getRoom("B");
        RoomNode c = graph.getRoom("C");
        RoomNode d = graph.getRoom("D");
        RoomNode e = graph.getRoom("E");

        assertEquals(new Coord3D(0, -1, 0), a.getCoord());
        assertEquals(new Coord3D(-1, -1, 0), b.getCoord());
        assertEquals(new Coord3D(0, 1, 0), c.getCoord());
        assertEquals(new Coord3D(-1, 1, 0), d.getCoord());
        assertEquals(new Coord3D(-1, 0, 0), e.getCoord());
        assertAllRoomsDistinctAndIndexed(a, b, c, d, e);
    }

    @Test
    void testEastSliceStretchesHorizontalEdge() {
        RoomNode a = new RoomNode("A", "A", new Coord3D(0, 0, 0));
        RoomNode b = new RoomNode("B", "B", new Coord3D(1, 0, 0));
        RoomNode c = new RoomNode("C", "C", new Coord3D(0, 1, 0));
        RoomNode otherFloor = new RoomNode("Z", "Z", new Coord3D(1, 0, 1));
        graph.upsertRoom(a);
        graph.upsertRoom(b);
        graph.upsertRoom(c);
        graph.upsertRoom(otherFloor);

        // Moving EAST from C(0,1,0) targets (1,1,0) -> empty, no slice
        assertFalse(graph.makeSpaceAt(new Coord3D(1, 1, 0), Direction.EAST));

        // Moving EAST from A(0,0,0) targets (1,0,0) occupied by B -> slice x >= 1
        assertTrue(graph.makeSpaceAt(new Coord3D(1, 0, 0), Direction.EAST));
        assertEquals(new Coord3D(0, 0, 0), a.getCoord());
        assertEquals(new Coord3D(2, 0, 0), b.getCoord());
        assertEquals(new Coord3D(0, 1, 0), c.getCoord());
        assertEquals(new Coord3D(1, 0, 1), otherFloor.getCoord(), "Other Z-level must not move");
        assertNull(graph.getRoomAt(new Coord3D(1, 0, 0)));
        assertEquals(b, graph.getRoomAt(new Coord3D(2, 0, 0)));
    }

    @Test
    void testDiagonalSliceChoosesSmallerHalfPlane() {
        // Occupied target (1,0,0)
        // X >= 1 has 1 room (T)
        // Y <= 0 has 3 rooms (T, U, V)
        RoomNode t = new RoomNode("T", "T", new Coord3D(1, 0, 0));
        RoomNode u = new RoomNode("U", "U", new Coord3D(0, -1, 0));
        RoomNode v = new RoomNode("V", "V", new Coord3D(-1, 0, 0));
        graph.upsertRoom(t);
        graph.upsertRoom(u);
        graph.upsertRoom(v);

        assertTrue(graph.makeSpaceAt(new Coord3D(1, 0, 0), Direction.NORTHEAST));
        assertEquals(new Coord3D(2, 0, 0), t.getCoord(), "Should slice along X (fewer rooms)");
        assertEquals(new Coord3D(0, -1, 0), u.getCoord());
        assertEquals(new Coord3D(-1, 0, 0), v.getCoord());
        assertNull(graph.getRoomAt(new Coord3D(1, 0, 0)));
    }

    @Test
    void testVerticalAndInvalidDirectionsDoNotSlice() {
        RoomNode a = new RoomNode("A", "A", new Coord3D(0, 0, 0));
        graph.upsertRoom(a);

        assertFalse(graph.makeSpaceAt(new Coord3D(0, 0, 0), Direction.UP));
        assertFalse(graph.makeSpaceAt(new Coord3D(0, 0, 0), Direction.DOWN));
        assertFalse(graph.makeSpaceAt(new Coord3D(0, 0, 0), Direction.OTHER));
        assertFalse(graph.makeSpaceAt(new Coord3D(0, 0, 0), null));
        assertEquals(new Coord3D(0, 0, 0), a.getCoord());
    }

    @Test
    void testMakeSpaceMaintainsIndexWhenShiftingAdjacentChain() {
        // Chain of rooms all inside the half-plane must not clobber each other in spatialIndex
        RoomNode r1 = new RoomNode("1", "1", new Coord3D(0, 0, 0));
        RoomNode r2 = new RoomNode("2", "2", new Coord3D(1, 0, 0));
        RoomNode r3 = new RoomNode("3", "3", new Coord3D(2, 0, 0));
        graph.upsertRoom(r1);
        graph.upsertRoom(r2);
        graph.upsertRoom(r3);

        assertTrue(graph.makeSpaceAt(new Coord3D(0, 0, 0), Direction.EAST));
        assertNull(graph.getRoomAt(new Coord3D(0, 0, 0)));
        assertEquals(r1, graph.getRoomAt(new Coord3D(1, 0, 0)));
        assertEquals(r2, graph.getRoomAt(new Coord3D(2, 0, 0)));
        assertEquals(r3, graph.getRoomAt(new Coord3D(3, 0, 0)));
    }

    private void assertAllRoomsDistinctAndIndexed(RoomNode... rooms) {
        Set<Coord3D> seen = new HashSet<>();
        for (RoomNode r : rooms) {
            assertNotNull(r, "Room must exist");
            assertNotNull(r.getCoord(), "Room " + r.getId() + " must have a coordinate");
            assertTrue(seen.add(r.getCoord()), "Duplicate coordinate " + r.getCoord() + " for room " + r.getId());
            assertSame(r, graph.getRoomAt(r.getCoord()), "spatialIndex mismatch for room " + r.getId());
        }
    }
}
