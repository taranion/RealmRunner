package org.prelle.realmrunner.mapper.graph;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.prelle.mud4j.gmcp.Room.RoomInfo;

import com.google.gson.Gson;

/**
 * Up/down exits must be registered on the room, so the map view can show its indicators
 */
public class UpDownExitTest {

	@Test
	public void testUpDownExits() {
		RoomInfo info = new Gson().fromJson("{\"num\":460,\"name\":\"Basic Gameplay\",\"area\":\"Newbie Academy\",\"environment\":\"city\",\"exits\":{\"u\":347,\"d\":461},\"details\":[]}", RoomInfo.class);
		MapGraph graph = RoomInfoAdapter.merge(new WorldMap(), info);
		RoomNode room = graph.getRoom("460");
		assertTrue(room.hasExit(Direction.UP));
		assertTrue(room.hasExit(Direction.DOWN));
		// Neighbours are placed on the floors above and below
		assertEquals(new Coord3D(0,0,1), graph.getRoom("347").getCoord());
		assertEquals(new Coord3D(0,0,-1), graph.getRoom("461").getCoord());
	}
}
