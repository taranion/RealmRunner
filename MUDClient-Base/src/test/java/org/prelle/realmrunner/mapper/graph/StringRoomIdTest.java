package org.prelle.realmrunner.mapper.graph;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.prelle.mud4j.gmcp.Room.RoomInfo;

import com.google.gson.Gson;

/**
 * Room.Info with non-numeric room IDs (e.g. "frame:far_gallery")
 */
public class StringRoomIdTest {

	private static final String JSON = "{\"num\":\"frame:far_gallery\",\"name\":\"A Hall of Pillars\",\"area\":\"The Underframe\",\"environment\":\"inside\",\"exits\":{\"n\":\"frame:counting_room\",\"s\":\"frame:waking_stair\"}}";

	@Test
	public void testStringIds() {
		RoomInfo info = new Gson().fromJson(JSON, RoomInfo.class);
		WorldMap world = new WorldMap();
		MapGraph graph = RoomInfoAdapter.merge(world, info);
		RoomNode cur = graph.getRoom("frame:far_gallery");
		assertNotNull(cur);
		assertEquals("A Hall of Pillars", cur.getName());
		assertTrue(cur.isVisited());
		// Neighbours are known only by their ID - no name must be invented
		RoomNode north = graph.getRoom("frame:counting_room");
		assertNotNull(north);
		assertNull(north.getName());
		assertFalse(north.isVisited());
		assertEquals(new Coord3D(0,-1,0), north.getCoord());
		RoomNode south = graph.getRoom("frame:waking_stair");
		assertNotNull(south);
		assertEquals(new Coord3D(0,1,0), south.getCoord());
	}
}
