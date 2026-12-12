package org.prelle.realmrunner.mapper.graph;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.prelle.mud4j.gmcp.Room.RoomInfo;
import org.prelle.mud4j.gmcp.Room.RoomMap;

import com.google.gson.Gson;

/**
 * Room.Map as supplementary source for Room.Info
 */
public class RoomMapAdapterTest {

	private final static Gson GSON = new Gson();

	private final static String INFO_GALLERY = "{\"num\":\"frame:far_gallery\",\"name\":\"A Hall of Pillars\",\"area\":\"The Underframe\",\"environment\":\"inside\",\"exits\":{\"n\":\"frame:counting_room\",\"s\":\"frame:waking_stair\"}}";
	private final static String MAP_GALLERY = "{\"area\":\"The Underframe\",\"rows\":[\" ? \",\" |\",\"[@]\",\" |\",\"[ ]\"],\"rooms\":[{\"col\":0,\"row\":2,\"here\":true,\"known\":true,\"name\":\"A Hall of Pillars\",\"path\":[]},{\"col\":0,\"row\":0,\"here\":false,\"known\":false,\"name\":\"?\",\"path\":[\"n\"]},{\"col\":0,\"row\":4,\"here\":false,\"known\":true,\"name\":\"A Stair, Somewhere\",\"path\":[\"s\"]}]}";

	private final static String INFO_CROSSROADS = "{\"num\":\"lowfield:crossroads\",\"name\":\"The Crossroads\",\"area\":\"Lowfield\",\"environment\":\"road\",\"exits\":{\"n\":\"lowfield:road_south\",\"w\":\"lowfield:phone_box\",\"e\":\"lowfield:village_shop\",\"s\":\"lowfield:village_green\"}}";
	private final static String INFO_ROAD_SOUTH = "{\"num\":\"lowfield:road_south\",\"name\":\"The Lowfield Road, South\",\"area\":\"Lowfield\",\"environment\":\"road\",\"exits\":{\"n\":\"lowfield:bus_stop\",\"s\":\"lowfield:crossroads\"}}";
	private final static String MAP_CROSSROADS = "{\"area\":\"Lowfield\",\"rows\":[\"     ? \",\"     |\",\" ? -[ ]- ? \",\"     |\",\"    [ ]\",\"     |\",\" ? -[@]- ? \",\"     |\",\"     ? \"],\"rooms\":[{\"col\":4,\"row\":6,\"here\":true,\"known\":true,\"name\":\"The Crossroads\",\"path\":[]},{\"col\":4,\"row\":4,\"here\":false,\"known\":true,\"name\":\"The Lowfield Road, South\",\"path\":[\"n\"]},{\"col\":8,\"row\":6,\"here\":false,\"known\":false,\"name\":\"?\",\"path\":[\"e\"]},{\"col\":4,\"row\":8,\"here\":false,\"known\":false,\"name\":\"?\",\"path\":[\"s\"]},{\"col\":0,\"row\":6,\"here\":false,\"known\":false,\"name\":\"?\",\"path\":[\"w\"]},{\"col\":4,\"row\":2,\"here\":false,\"known\":true,\"name\":\"Bus Stop on the Lowfield Road\",\"path\":[\"n\",\"n\"]},{\"col\":4,\"row\":0,\"here\":false,\"known\":false,\"name\":\"?\",\"path\":[\"n\",\"n\",\"n\"]},{\"col\":8,\"row\":2,\"here\":false,\"known\":false,\"name\":\"?\",\"path\":[\"n\",\"n\",\"e\"]},{\"col\":0,\"row\":2,\"here\":false,\"known\":false,\"name\":\"?\",\"path\":[\"n\",\"n\",\"w\"]}]}";

	private WorldMap world;

	//-------------------------------------------------------------------
	@BeforeEach
	public void setUp() {
		world = new WorldMap();
	}

	private MapGraph info(String json) {
		return RoomInfoAdapter.merge(world, GSON.fromJson(json, RoomInfo.class));
	}

	private MapGraph map(String json) {
		return RoomMapAdapter.merge(world, GSON.fromJson(json, RoomMap.class));
	}

	//-------------------------------------------------------------------
	@Test
	public void testParse() {
		RoomMap map = GSON.fromJson(MAP_CROSSROADS, RoomMap.class);
		assertEquals("Lowfield", map.getArea());
		assertEquals(9, map.getRows().size());
		assertEquals(9, map.getRooms().size());
		RoomMap.MapRoom here = map.getRooms().get(0);
		assertTrue(here.isHere());
		assertEquals(4, here.getCol());
		assertEquals(6, here.getRow());
		assertEquals("Bus Stop on the Lowfield Road", map.getRooms().get(5).getName());
		assertEquals(java.util.List.of("n","n"), map.getRooms().get(5).getPath());
	}

	//-------------------------------------------------------------------
	@Test
	public void testNameForUnvisitedNeighbour() {
		info(INFO_GALLERY);
		MapGraph graph = map(MAP_GALLERY);
		assertNotNull(graph, "Graph should have been changed");
		assertEquals("A Stair, Somewhere", graph.getRoom("frame:waking_stair").getName());
		assertFalse(graph.getRoom("frame:waking_stair").isVisited());
		// Unknown rooms stay without name
		assertNull(graph.getRoom("frame:counting_room").getName());
		// Current room unchanged
		assertEquals("frame:far_gallery", graph.getCurrentRoomId());
	}

	//-------------------------------------------------------------------
	@Test
	public void testPathBeyondKnownExits() {
		info(INFO_CROSSROADS);
		MapGraph graph = map(MAP_CROSSROADS);
		assertEquals("The Lowfield Road, South", graph.getRoom("lowfield:road_south").getName());
		// Exits of road_south are unknown yet - bus stop cannot be resolved, and no room is invented
		assertEquals(5, graph.getRooms().size());
	}

	//-------------------------------------------------------------------
	@Test
	public void testDeeperPathAndStubExits() {
		info(INFO_ROAD_SOUTH);
		info(INFO_CROSSROADS);
		MapGraph graph = map(MAP_CROSSROADS);
		RoomNode busStop = graph.getRoom("lowfield:bus_stop");
		assertNotNull(busStop);
		assertEquals("Bus Stop on the Lowfield Road", busStop.getName());
		// Map shows exits n, e and w from the bus stop
		assertNotNull(busStop.getExit(Direction.NORTH));
		assertNotNull(busStop.getExit(Direction.EAST));
		assertNotNull(busStop.getExit(Direction.WEST));
		assertTrue(busStop.getExit(Direction.EAST).isStub());
		// South exit of the bus stop is the real link back, not a stub
		assertFalse(busStop.getExit(Direction.SOUTH).isStub());
	}

	//-------------------------------------------------------------------
	@Test
	public void testOutOfSyncMapIgnored() {
		info(INFO_CROSSROADS);
		assertNull(map(MAP_GALLERY), "Map of another area must not be applied");
		info(INFO_GALLERY);
		// Map centered on a different room than the current one
		String wrong = MAP_GALLERY.replace("\"A Hall of Pillars\"", "\"Somewhere Else\"");
		assertNull(map(wrong));
		assertNull(world.getZoneGraph("The Underframe").getRoom("frame:waking_stair").getName());
	}

	//-------------------------------------------------------------------
	@Test
	public void testRepeatedMapChangesNothing() {
		info(INFO_GALLERY);
		assertNotNull(map(MAP_GALLERY));
		assertNull(map(MAP_GALLERY), "Second identical map should not produce an update");
	}
}
