package org.prelle.realmrunner.mapper.graph;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.prelle.mud4j.gmcp.Room.RoomInfo;
import org.prelle.mud4j.gmcp.nukefire.NukeFireMapLocal;

public class MapGraphTest {

    private MapGraph graph;

    @BeforeEach
    void setUp() {
        org.prelle.realmrunner.gmcp.GMCPClient.registerDefaultPackages();
        graph = new MapGraph();
    }

    @Test
    void testCoord3DOperations() {
        Coord3D zero = Coord3D.ZERO;
        assertEquals(0, zero.x());
        assertEquals(0, zero.y());
        assertEquals(0, zero.z());

        Coord3D north = zero.plus(Direction.NORTH);
        assertEquals(0, north.x());
        assertEquals(-1, north.y()); // Screen/MUD grid: North is y = -1
        assertEquals(0, north.z());

        Coord3D east = zero.plus(Direction.EAST);
        assertEquals(1, east.x());
        assertEquals(0, east.y());

        Coord3D diff = north.minus(east);
        assertEquals(-1, diff.x());
        assertEquals(-1, diff.y());
        assertEquals(0, diff.z());

        assertEquals(2, north.manhattanDistance(east));
        assertEquals(Math.sqrt(2), north.distance(east), 0.0001);
    }

    @Test
    void testDirectionOppositesAndParsing() {
        assertEquals(Direction.SOUTH, Direction.NORTH.opposite());
        assertEquals(Direction.NORTH, Direction.SOUTH.opposite());
        assertEquals(Direction.WEST, Direction.EAST.opposite());
        assertEquals(Direction.EAST, Direction.WEST.opposite());
        assertEquals(Direction.UP, Direction.DOWN.opposite());
        assertEquals(Direction.DOWN, Direction.UP.opposite());
        assertEquals(Direction.SOUTHWEST, Direction.NORTHEAST.opposite());

        assertEquals(Direction.NORTH, Direction.parse("north"));
        assertEquals(Direction.NORTH, Direction.parse("n"));
        assertEquals(Direction.NORTHEAST, Direction.parse("ne"));
        assertEquals(Direction.DOWN, Direction.parse("d"));
        assertEquals(Direction.OTHER, Direction.parse("somewhere_unknown"));
    }

    @Test
    void testRoomAndLinkOperations() {
        RoomNode room1 = new RoomNode("100", "Town Square", new Coord3D(0, 0, 0));
        RoomNode room2 = new RoomNode("101", "North Gate", new Coord3D(0, -1, 0));

        graph.upsertRoom(room1);
        graph.upsertRoom(room2);

        assertEquals(2, graph.size());
        assertEquals(room1, graph.getRoom("100"));
        assertEquals(room1, graph.getRoomAt(new Coord3D(0, 0, 0)));

        ExitLink link = new ExitLink("100", "101", Direction.NORTH);
        link.setBidirectional(true);
        link.setDoorState(DoorState.CLOSED);
        graph.upsertLink(link);

        assertTrue(room1.hasExit(Direction.NORTH));
        assertEquals(DoorState.CLOSED, room1.getExit(Direction.NORTH).getDoorState());
        assertTrue(room1.getExit(Direction.NORTH).isClosed());

        // Reciprocal exit should be created on room2
        assertTrue(room2.hasExit(Direction.SOUTH));
        assertEquals("100", room2.getExit(Direction.SOUTH).getToRoomId());
        assertEquals(DoorState.CLOSED, room2.getExit(Direction.SOUTH).getDoorState());
    }

    @Test
    void testCurrentRoomTrackingAndListeners() {
        List<String> visitedOrder = new ArrayList<>();
        graph.addListener(new MapGraphListener() {
            @Override
            public void onCurrentRoomChanged(RoomNode previous, RoomNode current) {
                if (current != null) {
                    visitedOrder.add(current.getId());
                }
            }
        });

        RoomNode room1 = new RoomNode("100", "Start", Coord3D.ZERO);
        RoomNode room2 = new RoomNode("101", "Next", new Coord3D(1, 0, 0));
        graph.upsertRoom(room1);
        graph.upsertRoom(room2);

        graph.setCurrentRoom("100");
        assertEquals("100", graph.getCurrentRoomId());
        assertTrue(room1.isCurrent());
        assertTrue(room1.isVisited());

        graph.setCurrentRoom("101");
        assertEquals("101", graph.getCurrentRoomId());
        assertFalse(room1.isCurrent());
        assertTrue(room2.isCurrent());
        assertTrue(room2.isVisited());

        assertEquals(List.of("100", "101"), visitedOrder);
    }

    @Test
    void testNukeFireMapAdapterIncrementalAnchoring() {
        // 1. First step at 3001
        NukeFireMapLocal step1 = new NukeFireMapLocal();
        step1.setCenter(3001);
        NukeFireMapLocal.Room r3001_1 = new NukeFireMapLocal.Room(3001, "Temple", 30, "Inside", 0, 0, 0, true, false, false);
        NukeFireMapLocal.Room r3010_1 = new NukeFireMapLocal.Room(3010, "Square", 30, "Inside", 1, 0, 0, false, false, false);
        NukeFireMapLocal.Room r3004_1 = new NukeFireMapLocal.Room(3004, "Reading Room", 30, "Inside", 0, -1, 0, false, false, false);
        step1.setRooms(List.of(r3001_1, r3010_1, r3004_1));
        step1.setLinks(List.of(
            new NukeFireMapLocal.Link(3001, 3010, "east", true, false, false, false),
            new NukeFireMapLocal.Link(3001, 3004, "north", true, false, false, false)
        ));

        NukeFireMapAdapter.merge(graph, step1);
        assertEquals(3, graph.size());
        assertEquals("3001", graph.getCurrentRoomId());
        assertEquals(new Coord3D(0, 0, 0), graph.getRoom("3001").getCoord());
        assertEquals(new Coord3D(1, 0, 0), graph.getRoom("3010").getCoord());
        assertEquals(new Coord3D(0, -1, 0), graph.getRoom("3004").getCoord());

        // 2. Second step moving East to 3010
        NukeFireMapLocal step2 = new NukeFireMapLocal();
        step2.setCenter(3010);
        // Relative to 3010: 3010 is (0,0), 3001 is (-1,0), 3011 is (1,0), 3014 is (0,1)
        NukeFireMapLocal.Room r3010_2 = new NukeFireMapLocal.Room(3010, "Square", 30, "Inside", 0, 0, 0, true, false, false);
        NukeFireMapLocal.Room r3001_2 = new NukeFireMapLocal.Room(3001, "Temple", 30, "Inside", -1, 0, 0, false, false, false);
        NukeFireMapLocal.Room r3011_2 = new NukeFireMapLocal.Room(3011, "Bag's Inn", 30, "Inside", 1, 0, 0, false, false, false);
        NukeFireMapLocal.Room r3014_2 = new NukeFireMapLocal.Room(3014, "Crater", 30, "Inside", 0, 1, 0, false, false, false);
        step2.setRooms(List.of(r3010_2, r3001_2, r3011_2, r3014_2));
        step2.setLinks(List.of(
            new NukeFireMapLocal.Link(3010, 3011, "east", true, false, false, false),
            new NukeFireMapLocal.Link(3010, 3014, "south", true, false, false, false)
        ));

        NukeFireMapAdapter.merge(graph, step2);
        // Size should be 5 unique rooms (3001, 3010, 3004, 3011, 3014)
        assertEquals(5, graph.size());
        assertEquals("3010", graph.getCurrentRoomId());
        // Coords should be stable in world coordinates:
        assertEquals(new Coord3D(0, 0, 0), graph.getRoom("3001").getCoord());
        assertEquals(new Coord3D(1, 0, 0), graph.getRoom("3010").getCoord());
        assertEquals(new Coord3D(0, -1, 0), graph.getRoom("3004").getCoord());
        assertEquals(new Coord3D(2, 0, 0), graph.getRoom("3011").getCoord());
        assertEquals(new Coord3D(1, 1, 0), graph.getRoom("3014").getCoord());

        // 3. Third step moving East to 3011
        NukeFireMapLocal step3 = new NukeFireMapLocal();
        step3.setCenter(3011);
        NukeFireMapLocal.Room r3011_3 = new NukeFireMapLocal.Room(3011, "Bag's Inn", 30, "Inside", 0, 0, 0, true, false, false);
        NukeFireMapLocal.Room r3012_3 = new NukeFireMapLocal.Room(3012, "Bag's Lounge", 30, "Inside", 1, 0, 0, false, false, false);
        NukeFireMapLocal.Room r3010_3 = new NukeFireMapLocal.Room(3010, "Square", 30, "Inside", -1, 0, 0, false, false, false);
        step3.setRooms(List.of(r3011_3, r3012_3, r3010_3));
        step3.setLinks(List.of(
            new NukeFireMapLocal.Link(3011, 3012, "east", true, false, false, false)
        ));

        NukeFireMapAdapter.merge(graph, step3);
        assertEquals(6, graph.size());
        assertEquals("3011", graph.getCurrentRoomId());
        assertEquals(new Coord3D(3, 0, 0), graph.getRoom("3012").getCoord());
        assertEquals(new Coord3D(2, 0, 0), graph.getRoom("3011").getCoord());
        assertEquals(new Coord3D(1, 0, 0), graph.getRoom("3010").getCoord());
    }

    @Test
    void testWorldMapZoneSwitching() {
        WorldMap worldMap = new WorldMap();

        // 1. Standing in Room 3005 in Zone 30, with boundary room 4001 in Zone 40
        NukeFireMapLocal packetZone30 = new NukeFireMapLocal();
        packetZone30.setCenter(3005);
        packetZone30.setZone(30);
        NukeFireMapLocal.Room r3005 = new NukeFireMapLocal.Room(3005, "Northern Gates", 30, "Inside", 0, 0, 0, true, false, false);
        NukeFireMapLocal.Room r4001_in30 = new NukeFireMapLocal.Room(4001, "Highway", 40, "Smooth", 0, -1, 0, false, false, false);
        packetZone30.setRooms(List.of(r3005, r4001_in30));
        packetZone30.setLinks(List.of(
            new NukeFireMapLocal.Link(3005, 4001, "north", true, false, false, false)
        ));

        MapGraph graphZ30 = NukeFireMapAdapter.merge(worldMap, packetZone30);
        assertNotNull(graphZ30);
        assertEquals("30", graphZ30.getZoneId());
        assertEquals(1, worldMap.getZoneCount());
        assertEquals("30", worldMap.getCurrentZoneId());
        assertEquals("3005", graphZ30.getCurrentRoomId());
        assertEquals(2, graphZ30.size());
        // In Zone 30, room 4001 is a boundary room
        assertEquals("40", graphZ30.getRoom("4001").getZone());

        // 2. Step north into Room 4001 in Zone 40
        NukeFireMapLocal packetZone40 = new NukeFireMapLocal();
        packetZone40.setCenter(4001);
        packetZone40.setZone(40);
        NukeFireMapLocal.Room r4001 = new NukeFireMapLocal.Room(4001, "Highway", 40, "Smooth", 0, 0, 0, true, false, false);
        NukeFireMapLocal.Room r3005_in40 = new NukeFireMapLocal.Room(3005, "Northern Gates", 30, "Inside", 0, 1, 0, false, false, false);
        NukeFireMapLocal.Room r4002 = new NukeFireMapLocal.Room(4002, "Highway 2", 40, "Smooth", 0, -1, 0, false, false, false);
        packetZone40.setRooms(List.of(r4001, r3005_in40, r4002));
        packetZone40.setLinks(List.of(
            new NukeFireMapLocal.Link(4001, 4002, "north", true, false, false, false),
            new NukeFireMapLocal.Link(3005, 4001, "north", true, false, false, false)
        ));

        MapGraph graphZ40 = NukeFireMapAdapter.merge(worldMap, packetZone40);
        assertNotNull(graphZ40);
        assertNotSame(graphZ30, graphZ40);
        assertEquals("40", graphZ40.getZoneId());
        assertEquals(2, worldMap.getZoneCount());
        assertEquals("40", worldMap.getCurrentZoneId());
        assertEquals("4001", graphZ40.getCurrentRoomId());
        assertEquals(3, graphZ40.size());

        // Zone 30 graph is preserved
        MapGraph storedZ30 = worldMap.getZoneGraph("30");
        assertNotNull(storedZ30);
        assertEquals(2, storedZ30.size());
    }

    @Test
    void testRoomInfoAdapterAardwolf() {
        WorldMap worldMap = new WorldMap();

        // 1. Ingest Aardwolf room.info for room 35306
        String roomJson1 = "{ \"num\": 35306, \"name\": \"Pathway around the academy\", \"zone\": \"academy\", \"racebonus\" : 0, \"terrain\": \"field\",  \"mapterrain\": \"\", \"outside\" : 1, \"details\": \"\", \"exits\": { \"e\": 35234, \"w\": 35305 }, \"coord\": { \"id\": 0, \"x\": 30, \"y\": 20, \"cont\": 0 } }";
        RoomInfo roomInfo1 = (RoomInfo) org.prelle.mud4j.gmcp.GMCPManager.decode("room.info", roomJson1);
        assertNotNull(roomInfo1);

        MapGraph graph = RoomInfoAdapter.merge(worldMap, roomInfo1);
        assertNotNull(graph);
        assertEquals("academy", worldMap.getCurrentZoneId());
        assertEquals("35306", graph.getCurrentRoomId());
        assertEquals(new Coord3D(30, 20, 0), graph.getZoneAnchor());

        RoomNode room35306 = graph.getRoom("35306");
        assertNotNull(room35306);
        assertEquals("Pathway around the academy", room35306.getName());
        assertEquals("field", room35306.getTerrain());
        assertEquals(new Coord3D(0, 0, 0), room35306.getCoord());
        assertTrue(room35306.isCurrent());
        assertTrue(room35306.isVisited());

        // Placeholders 35234 (East) and 35305 (West) created
        RoomNode room35234 = graph.getRoom("35234");
        assertNotNull(room35234);
        assertEquals(new Coord3D(1, 0, 0), room35234.getCoord());
        assertFalse(room35234.isVisited());

        RoomNode room35305 = graph.getRoom("35305");
        assertNotNull(room35305);
        assertEquals(new Coord3D(-1, 0, 0), room35305.getCoord());
        assertFalse(room35305.isVisited());

        // 2. Step East into 35234 (server sends same coord {x: 30, y: 20})
        String roomJson2 = "{ \"num\": 35234, \"name\": \"Academy Courtyard\", \"zone\": \"academy\", \"racebonus\" : 0, \"terrain\": \"city\",  \"mapterrain\": \"\", \"outside\" : 1, \"details\": \"\", \"exits\": { \"n\": 35307, \"e\": 35233, \"s\": 35232, \"w\": 35306 }, \"coord\": { \"id\": 0, \"x\": 30, \"y\": 20, \"cont\": 0 } }";
        RoomInfo roomInfo2 = (RoomInfo) org.prelle.mud4j.gmcp.GMCPManager.decode("room.info", roomJson2);
        RoomInfoAdapter.merge(worldMap, roomInfo2);

        assertEquals("35234", graph.getCurrentRoomId());
        assertFalse(room35306.isCurrent());
        assertTrue(room35234.isCurrent());
        assertTrue(room35234.isVisited());
        assertEquals("Academy Courtyard", room35234.getName());
        // Coordinate MUST stay (1, 0, 0) and not collapse to (0, 0, 0) or overwrite 35306
        assertEquals(new Coord3D(1, 0, 0), room35234.getCoord());
        assertEquals(new Coord3D(0, 0, 0), room35306.getCoord());

        // Placeholder 35233 (East of 35234) created at (2, 0, 0)
        RoomNode room35233 = graph.getRoom("35233");
        assertNotNull(room35233);
        assertEquals(new Coord3D(2, 0, 0), room35233.getCoord());
        assertFalse(room35233.isVisited());

        // 3. Step East into 35233 (server sends same coord {x: 30, y: 20})
        String roomJson3 = "{ \"num\": 35233, \"name\": \"Academy Courtyard Fountain\", \"zone\": \"academy\", \"racebonus\" : 0, \"terrain\": \"afountain\",  \"mapterrain\": \"\", \"outside\" : 1, \"details\": \"\", \"exits\": { \"n\": 35308, \"e\": 35235, \"s\": 35229, \"w\": 35234 }, \"coord\": { \"id\": 0, \"x\": 30, \"y\": 20, \"cont\": 0 } }";
        RoomInfo roomInfo3 = (RoomInfo) org.prelle.mud4j.gmcp.GMCPManager.decode("room.info", roomJson3);
        RoomInfoAdapter.merge(worldMap, roomInfo3);

        assertEquals("35233", graph.getCurrentRoomId());
        assertFalse(room35234.isCurrent());
        assertTrue(room35233.isCurrent());
        assertTrue(room35233.isVisited());
        assertEquals("Academy Courtyard Fountain", room35233.getName());
        // Coordinate MUST stay (2, 0, 0)
        assertEquals(new Coord3D(2, 0, 0), room35233.getCoord());
        assertEquals(new Coord3D(1, 0, 0), room35234.getCoord());
        assertEquals(new Coord3D(0, 0, 0), room35306.getCoord());

        // All 3 rooms are distinct and in a straight horizontal line
        assertEquals(graph.getRoom("35306"), graph.getRoomAt(new Coord3D(0, 0, 0)));
        assertEquals(graph.getRoom("35234"), graph.getRoomAt(new Coord3D(1, 0, 0)));
        assertEquals(graph.getRoom("35233"), graph.getRoomAt(new Coord3D(2, 0, 0)));
    }

    @Test
    void testRoomInfoAlphanumericWithDirectionsAndRelativeMovement() {
        WorldMap worldMap = new WorldMap();

        // 1. Ingest room with alphanumeric num, empty exits, and directions list
        String json1 = "{\"num\":\"candlemaker_row_mid\",\"name\":\"Candlemaker Row (Middle)\",\"area\":\"Altstadt\",\"exits\":{},\"directions\":[\"east\",\"north\",\"south\",\"west\"]}";
        RoomInfo room1 = (RoomInfo) org.prelle.mud4j.gmcp.GMCPManager.decode("room.info", json1);
        assertNotNull(room1);

        MapGraph graph = RoomInfoAdapter.merge(worldMap, room1);
        assertNotNull(graph);
        assertEquals("Altstadt", worldMap.getCurrentZoneId());
        assertEquals("candlemaker_row_mid", graph.getCurrentRoomId());

        RoomNode node1 = graph.getRoom("candlemaker_row_mid");
        assertNotNull(node1);
        assertEquals("Candlemaker Row (Middle)", node1.getName());
        assertEquals(new Coord3D(0, 0, 0), node1.getCoord());
        assertTrue(node1.isCurrent());

        // Stubs should exist for east, north, south, west
        assertNotNull(node1.getExit(Direction.EAST));
        assertTrue(node1.getExit(Direction.EAST).isStub());
        assertNotNull(node1.getExit(Direction.NORTH));
        assertTrue(node1.getExit(Direction.NORTH).isStub());
        assertNotNull(node1.getExit(Direction.SOUTH));
        assertTrue(node1.getExit(Direction.SOUTH).isStub());
        assertNotNull(node1.getExit(Direction.WEST));
        assertTrue(node1.getExit(Direction.WEST).isStub());

        // 2. Step east with pendingDirection = Direction.EAST
        String json2 = "{\"num\":\"candlemaker_row_east\",\"name\":\"Candlemaker Row (East)\",\"area\":\"Altstadt\",\"exits\":{},\"directions\":[\"west\"]}";
        RoomInfo room2 = (RoomInfo) org.prelle.mud4j.gmcp.GMCPManager.decode("room.info", json2);
        assertNotNull(room2);

        RoomInfoAdapter.merge(graph, room2, Direction.EAST);
        assertEquals("candlemaker_row_east", graph.getCurrentRoomId());

        RoomNode node2 = graph.getRoom("candlemaker_row_east");
        assertNotNull(node2);
        assertEquals("Candlemaker Row (East)", node2.getName());
        assertEquals(new Coord3D(1, 0, 0), node2.getCoord());
        assertTrue(node2.isCurrent());
        assertFalse(node1.isCurrent());

        // The stub exit east from node1 should now be resolved to node2
        assertFalse(node1.getExit(Direction.EAST).isStub());
        assertEquals("candlemaker_row_east", node1.getExit(Direction.EAST).getToRoomId());

        // The reverse exit west from node2 should point to node1
        assertNotNull(node2.getExit(Direction.WEST));
        assertFalse(node2.getExit(Direction.WEST).isStub());
        assertEquals("candlemaker_row_mid", node2.getExit(Direction.WEST).getToRoomId());
    }
}
