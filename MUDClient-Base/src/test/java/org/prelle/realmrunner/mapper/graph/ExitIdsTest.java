package org.prelle.realmrunner.mapper.graph;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.prelle.mud4j.gmcp.Room.RoomInfo;

import com.google.gson.Gson;

/**
 * Rogue MUD sends paths in "exits" and the numeric ids (matching "num") in "exit_ids".
 * Exits must link to the same rooms, so no duplicate placeholders without coordinates appear.
 */
public class ExitIdsTest {

	private final static String ROOM60 = "{\"terrain\":\"indoors\",\"coord\":{\"y\":-1,\"cont\":0,\"x\":-3},\"coords\":{\"z\":0,\"y\":-1,\"x\":-3},"
			+ "\"exit_ids\":{\"south\":1126118653},\"exits\":{\"south\":\"/realms/loralei/aurin/rooms/room59\"},\"name\":\"Explorer's Guild Lounge\","
			+ "\"zone\":\"Aurin\",\"num\":1126118675,\"id\":\"/realms/loralei/aurin/rooms/room60\"}";
	private final static String ROOM59 = "{\"terrain\":\"indoors\",\"coord\":{\"y\":-2,\"cont\":0,\"x\":-3},\"coords\":{\"z\":0,\"y\":-2,\"x\":-3},"
			+ "\"exit_ids\":{\"north\":1126118675,\"east\":1126118652,\"west\":1126118739},"
			+ "\"exits\":{\"north\":\"/realms/loralei/aurin/rooms/room60\",\"east\":\"/realms/loralei/aurin/rooms/room58\",\"west\":\"/realms/loralei/aurin/rooms/room82\"},"
			+ "\"name\":\"Explorer's Guild Armory\",\"zone\":\"Aurin\",\"num\":1126118653,\"id\":\"/realms/loralei/aurin/rooms/room59\"}";

	@Test
	public void testWalkSouth() {
		Gson gson = new Gson();
		WorldMap world = new WorldMap();
		RoomInfoAdapter.merge(world, gson.fromJson(ROOM60, RoomInfo.class));
		MapGraph graph = RoomInfoAdapter.merge(world, gson.fromJson(ROOM59, RoomInfo.class));

		RoomNode armory = graph.getCurrentRoom();
		assertNotNull(armory);
		RoomNode lounge = graph.getRoom(armory.getExit(Direction.NORTH).getToRoomId());
		assertEquals("Explorer's Guild Armory", armory.getName());
		assertNotNull(lounge);
		assertEquals("Explorer's Guild Lounge", lounge.getName());
		assertEquals(armory.getId(), lounge.getExit(Direction.SOUTH).getToRoomId());
		// Armory lies south of the lounge
		assertEquals(lounge.getCoord().plus(Direction.SOUTH.getDelta()), armory.getCoord());
		// No room without coordinate, no duplicates
		for (RoomNode r : graph.getRooms()) {
			assertNotNull(r.getCoord(), "Room without coordinate: " + r.getId());
		}
		assertEquals(4, graph.getRooms().size());
		// Path is the primary id, the number an alias
		assertEquals("/realms/loralei/aurin/rooms/room59", armory.getId());
		assertSame(armory, graph.getRoom("1126118653"));
		assertSame(lounge, graph.getRoom("1126118675"));
		assertSame(lounge, graph.getRoom("/realms/loralei/aurin/rooms/room60"));
		// Unvisited neighbour known under both ids
		assertSame(graph.getRoom("/realms/loralei/aurin/rooms/room58"), graph.getRoom("1126118652"));
	}

	@Test
	public void testServerCoordinatesUsed() {
		Gson gson = new Gson();
		WorldMap world = new WorldMap();
		RoomInfoAdapter.merge(world, gson.fromJson(ROOM60, RoomInfo.class));
		MapGraph graph = RoomInfoAdapter.merge(world, gson.fromJson(ROOM59, RoomInfo.class), Direction.SOUTH);
		RoomNode armory = graph.getCurrentRoom();
		RoomNode lounge = graph.getRoom(armory.getExit(Direction.NORTH).getToRoomId());
		// Server: y grows north -> mirrored into our grid, which grows south
		assertEquals(new Coord3D(-3, 1, 0), lounge.getCoord());
		assertEquals(new Coord3D(-3, 2, 0), armory.getCoord());
		assertTrue(graph.isServerYSignKnown());
		assertSame(armory, graph.getRoomAt(new Coord3D(-3, 2, 0)));
		assertSame(lounge, graph.getRoomAt(new Coord3D(-3, 1, 0)));
	}

	@Test
	public void testServerYGrowsSouth() {
		Gson gson = new Gson();
		WorldMap world = new WorldMap();
		// Same rooms, but a server whose Y axis points south
		RoomInfoAdapter.merge(world, gson.fromJson(ROOM60.replace("\"y\":-1", "\"y\":1"), RoomInfo.class));
		MapGraph graph = RoomInfoAdapter.merge(world, gson.fromJson(ROOM59.replace("\"y\":-2", "\"y\":2"), RoomInfo.class), Direction.SOUTH);
		RoomNode armory = graph.getCurrentRoom();
		RoomNode lounge = graph.getRoom(armory.getExit(Direction.NORTH).getToRoomId());
		assertEquals(new Coord3D(-3, 1, 0), lounge.getCoord());
		assertEquals(new Coord3D(-3, 2, 0), armory.getCoord());
		assertSame(armory, graph.getRoomAt(new Coord3D(-3, 2, 0)));
		// Armory still lies south of the lounge
		assertEquals(lounge.getCoord().plus(Direction.SOUTH.getDelta()), armory.getCoord());
	}

	@Test
	public void testPathOnlyExitsThenNumberedRoom() {
		// Exits only name paths, the room itself arrives with path and number
		Gson gson = new Gson();
		WorldMap world = new WorldMap();
		RoomInfoAdapter.merge(world, gson.fromJson("{\"num\":100,\"id\":\"/a/room1\",\"name\":\"One\",\"zone\":\"Z\",\"exits\":{\"east\":\"/a/room2\"}}", RoomInfo.class));
		MapGraph graph = RoomInfoAdapter.merge(world, gson.fromJson("{\"num\":200,\"id\":\"/a/room2\",\"name\":\"Two\",\"zone\":\"Z\",\"exits\":{\"west\":\"/a/room1\"}}", RoomInfo.class), Direction.EAST);
		assertEquals(2, graph.size());
		RoomNode two = graph.getCurrentRoom();
		assertEquals("Two", two.getName());
		assertSame(two, graph.getRoom("200"));
		assertSame(two, graph.getRoom("/a/room2"));
		assertEquals(graph.getRoom("100").getCoord().plus(Direction.EAST.getDelta()), two.getCoord());
	}

	@Test
	public void testMergeDuplicates() {
		MapGraph graph = new MapGraph("Z");
		RoomNode byNum = new RoomNode("42", null, new Coord3D(1, 0, 0));
		RoomNode byPath = new RoomNode("/x/room42", "Hall", null);
		RoomNode other = new RoomNode("7", "Other", Coord3D.ZERO);
		other.addExit(new ExitLink("7", "42", Direction.EAST));
		byPath.addExit(new ExitLink("/x/room42", "7", Direction.WEST));
		graph.upsertRoom(byNum);
		graph.upsertRoom(byPath);
		graph.upsertRoom(other);
		graph.addAlias(byPath, "42");
		assertEquals(2, graph.size());
		assertSame(byPath, graph.getRoom("42"));
		assertEquals("Hall", graph.getRoom("42").getName());
		assertEquals(new Coord3D(1, 0, 0), byPath.getCoord());
		assertSame(byPath, graph.getRoomAt(new Coord3D(1, 0, 0)));
		assertEquals("/x/room42", other.getExit(Direction.EAST).getToRoomId());
	}

	@Test
	public void testUnsigned32BitNumWithTextIdMerges() {
		Gson gson = new Gson();
		WorldMap world = new WorldMap();
		String start = "{\"num\":1977135019,\"id\":\"f01.hollowmere_green\",\"name\":\"Hollowmere Green\",\"area\":\"Tier 1, floor 1\","
				+ "\"idexits\":{\"e\":\"3597191449\"},\"exits\":{\"e\":3597191449}}";
		String east = "{\"num\":3597191449,\"id\":\"f01.east_square\",\"name\":\"East Square\",\"area\":\"Tier 1, floor 1\","
				+ "\"idexits\":{\"w\":\"1977135019\"},\"exits\":{\"w\":1977135019}}";
		RoomInfoAdapter.merge(world, gson.fromJson(start, RoomInfo.class));
		MapGraph graph = RoomInfoAdapter.merge(world, gson.fromJson(east, RoomInfo.class), Direction.EAST);
		assertEquals(2, graph.size());
		RoomNode eastNode = graph.getCurrentRoom();
		assertEquals("East Square", eastNode.getName());
		assertSame(eastNode, graph.getRoom("f01.east_square"));
		assertSame(eastNode, graph.getRoom("3597191449"));
		assertSame(graph.getRoom("f01.hollowmere_green"), graph.getRoom("1977135019"));
		assertSame(eastNode, graph.getRoom(graph.getRoom("f01.hollowmere_green").getExit(Direction.EAST).getToRoomId()));
	}
}
