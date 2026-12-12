package org.prelle.realmrunner.mapper;

import static org.junit.jupiter.api.Assertions.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.prelle.mud4j.gmcp.GMCPCommandEvent;
import org.prelle.mud4j.gmcp.Room.RoomInfo;
import org.prelle.mudevents.PipeEvent;
import org.prelle.mudevents.telnet.TelnetCommandEvent;
import org.prelle.realmrunner.mapper.graph.Direction;
import org.prelle.realmrunner.mapper.graph.MapGraph;
import org.prelle.realmrunner.mapper.graph.RoomNode;
import org.prelle.telnet.mud.MUDServerDataProtocol.MSDPVariablesEvent;

import com.google.gson.Gson;

/**
 * MUDs sending the room both via GMCP Room.Info and via MSDP variables
 */
public class MSDPAndGMCPRoomTest {

	private final static String ROOM_INFO = "{\"num\":460,\"name\":\"Basic Gameplay\",\"area\":\"Newbie Academy\",\"environment\":\"city\",\"exits\":{\"u\":347,\"d\":461},\"details\":[]}";

	private MUDMapperProcessor processor;

	@BeforeEach
	public void setUp() {
		processor = new MUDMapperProcessor();
	}

	private List<PipeEvent> msdp(Map<String, Object> data) {
		return processor.onReceiveFromRemote(new TelnetCommandEvent(new MSDPVariablesEvent(data)));
	}

	/** MSDP as observed: ROOM_EXITS table flattened into direction -> door state */
	private void sendObservedMSDP() {
		Map<String, Object> exits = new LinkedHashMap<>();
		exits.put("ROOM_EXITS", "");
		exits.put("up", "O");
		exits.put("down", "O");
		msdp(exits);
		msdp(Map.of("ROOM_NAME", "Basic Gameplay"));
		msdp(Map.of("ROOM_VNUM", "460"));
	}

	@Test
	public void testGMCPWinsOverLaterMSDP() {
		RoomInfo info = new Gson().fromJson(ROOM_INFO, RoomInfo.class);
		processor.onReceiveFromRemote(new GMCPCommandEvent(null, info));
		sendObservedMSDP();

		assertNull(processor.flushMsdpDraft(), "MSDP must not produce a map update after GMCP Room.Info");
		MapGraph graph = processor.getActiveGraph();
		assertEquals("Newbie Academy", graph.getZoneId());
		assertEquals(3, graph.getRooms().size());
		RoomNode room = graph.getCurrentRoom();
		assertEquals("460", room.getId());
		assertTrue(room.hasExit(Direction.UP));
		assertTrue(room.hasExit(Direction.DOWN));
	}

	@Test
	public void testMSDPOnlyDoorStateExits() {
		sendObservedMSDP();
		MapUpdateEvent update = processor.flushMsdpDraft();
		assertNotNull(update);
		RoomNode room = update.getCurrentRoom();
		assertEquals("Basic Gameplay", room.getName());
		// Exit targets are unknown, but the exits exist
		assertTrue(room.hasExit(Direction.UP));
		assertTrue(room.hasExit(Direction.DOWN));
		assertTrue(room.getExit(Direction.UP).isStub());
	}

	@Test
	public void testMSDPWithoutAreaKeepsZone() {
		msdp(Map.of("ROOM_VNUM", "100", "ROOM_NAME", "First", "ROOM_AREA", "Temple"));
		assertEquals("Temple", processor.flushMsdpDraft().getActiveGraph().getZoneId());
		msdp(Map.of("ROOM_VNUM", "101", "ROOM_NAME", "Second"));
		MapUpdateEvent update = processor.flushMsdpDraft();
		assertEquals("Temple", update.getActiveGraph().getZoneId());
		assertFalse(update.isZoneChanged());
	}

	//-------------------------------------------------------------------
	@Test
	public void testNestedExitTableWithDoorStates() {
		// As delivered by the fixed MSDP parser: ROOM_EXITS { up: O, down: O }
		msdp(Map.of("ROOM_EXITS", Map.of("up", "O", "down", "C")));
		msdp(Map.of("ROOM_VNUM", "460", "ROOM_NAME", "Basic Gameplay"));
		RoomNode room = processor.flushMsdpDraft().getCurrentRoom();
		assertTrue(room.hasExit(Direction.UP));
		assertTrue(room.hasExit(Direction.DOWN));
		assertTrue(room.getExit(Direction.UP).isStub());
	}

	//-------------------------------------------------------------------
	@Test
	public void testRoomTable() {
		// KaVir style: everything in one ROOM table, exits with room numbers or nested tables
		Map<String, Object> exits = new LinkedHashMap<>();
		exits.put("n", "6011");
		exits.put("e", Map.of("VNUM", "6012", "DOOR", "closed"));
		msdp(Map.of("ROOM", Map.of(
				"VNUM", "6008",
				"NAME", "Town Square",
				"AREA", "Midgaard",
				"TERRAIN", "city",
				"EXITS", exits)));
		MapUpdateEvent update = processor.flushMsdpDraft();
		assertEquals("Midgaard", update.getActiveGraph().getZoneId());
		RoomNode room = update.getCurrentRoom();
		assertEquals("6008", room.getId());
		assertEquals("Town Square", room.getName());
		assertEquals("city", room.getTerrain());
		assertEquals("6011", room.getExit(Direction.NORTH).getToRoomId());
		assertEquals("6012", room.getExit(Direction.EAST).getToRoomId());
	}
}
