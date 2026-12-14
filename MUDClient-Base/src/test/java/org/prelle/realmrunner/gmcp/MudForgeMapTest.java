package org.prelle.realmrunner.gmcp;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.prelle.mud4j.gmcp.GMCPManager;
import org.prelle.mud4j.gmcp.mudforge.MudForgeMapUpdate;
import org.prelle.mud4j.gmcp.mudforge.MudForgeMapView;
import org.prelle.mudevents.PipeEvent;
import org.prelle.mudevents.game.EntityListEvent;
import org.prelle.mudevents.game.EntityListScope;
import org.prelle.realmrunner.mapper.graph.Direction;
import org.prelle.realmrunner.mapper.graph.DoorState;
import org.prelle.realmrunner.mapper.graph.ExitLink;
import org.prelle.realmrunner.mapper.graph.MapGraph;
import org.prelle.realmrunner.mapper.graph.MudForgeMapAdapter;
import org.prelle.realmrunner.mapper.graph.RoomNode;
import org.prelle.realmrunner.mapper.graph.RoomOccupant;

/**
 * MudForge.Map: entities in the current room become room entities, entities
 * anywhere become map markers, doors are applied to exits.
 */
public class MudForgeMapTest {

	private final static String VIEW = "{\"range\": [12, 12], \"ents\": [[4411, 3001, 5, 12, \"a grey wolf\", \"wolf\"], [9, 3001, 9, 0, \"Hilda\", \"human\"], [7, 3002, 160, 30, \"the Ogre King\", \"ogre\"]], \"doors\": [[3001, 2]]}";

	private static EntityListEvent roomList(List<PipeEvent> events) {
		return events.stream().filter(e -> e instanceof EntityListEvent).map(e -> (EntityListEvent) e).findFirst().orElse(null);
	}

	@Test
	public void testRoomEntities() {
		GMCPClient client = new GMCPClient();
		// Before any View: Room.Info does not touch the room entity list
		assertNull(roomList(client.onReceiveFromRemote(GMCPManager.decode("Room.Info", "{\"num\": 3001, \"name\": \"Gate\", \"exits\": {\"n\": 3002}}"))));

		EntityListEvent ev = roomList(client.onReceiveFromRemote(GMCPManager.decode("MudForge.Map.View", VIEW)));
		assertNotNull(ev);
		assertEquals(EntityListScope.ROOM, ev.scope());
		assertEquals(2, ev.entities().size());
		assertEquals("a grey wolf [12]", ev.entities().get(0).name());
		assertEquals("mobile", ev.entities().get(0).type());

		// Wolf leaves
		ev = roomList(client.onReceiveFromRemote(GMCPManager.decode("MudForge.Map.Update", "{\"del\": [4411]}")));
		assertEquals(1, ev.entities().size());

		// Walking north shows the boss of the next room
		ev = roomList(client.onReceiveFromRemote(GMCPManager.decode("Room.Info", "{\"num\": 3002, \"name\": \"Hall\", \"exits\": {\"s\": 3001}}")));
		assertEquals(1, ev.entities().size());
		assertTrue(ev.entities().get(0).name().startsWith("the Ogre King [30]"));

		// Changes in other rooms do not produce a room list
		assertNull(roomList(client.onReceiveFromRemote(GMCPManager.decode("MudForge.Map.Update", "{\"move\": [[9, 3005, 9]]}"))));
	}

	@Test
	public void testMapMarkersAndDoors() {
		MapGraph graph = new MapGraph("Z");
		RoomNode gate = new RoomNode("/z/gate", "Gate", null);
		gate.addAlias("3001");
		gate.addExit(new ExitLink("/z/gate", "3002", Direction.NORTH));
		RoomNode hall = new RoomNode("3002", "Hall", null);
		graph.upsertRoom(gate);
		graph.upsertRoom(hall);

		MudForgeEntityTracker tracker = new MudForgeEntityTracker();
		MudForgeMapView view = (MudForgeMapView) GMCPManager.decode("MudForge.Map.View", VIEW);
		MudForgeMapAdapter.updateOccupants(graph, tracker, tracker.apply(view));
		MudForgeMapAdapter.applyDoors(graph, view.getDoors());

		List<RoomOccupant> atGate = gate.getAttribute(RoomOccupant.ATTRIBUTE);
		assertEquals(2, atGate.size());
		assertEquals(RoomOccupant.Kind.HOSTILE, atGate.get(0).kind());
		assertEquals(RoomOccupant.Kind.SHOP, atGate.get(1).kind());
		List<RoomOccupant> atHall = hall.getAttribute(RoomOccupant.ATTRIBUTE);
		assertTrue(atHall.get(0).boss());
		assertEquals(RoomOccupant.Kind.PLAYER, atHall.get(0).kind());
		assertEquals(DoorState.CLOSED, gate.getExit(Direction.NORTH).getDoorState());

		// Ogre King leaves the hall
		MudForgeMapUpdate upd = (MudForgeMapUpdate) GMCPManager.decode("MudForge.Map.Update", "{\"del\": [7]}");
		MudForgeMapAdapter.updateOccupants(graph, tracker, tracker.apply(upd));
		assertNull(hall.getAttribute(RoomOccupant.ATTRIBUTE));
	}

	@Test
	public void testDarkWizardryIdsDoNotCollide() {
		MudForgeEntityTracker tracker = new MudForgeEntityTracker();
		tracker.apply((MudForgeMapView) GMCPManager.decode("MudForge.Map.View",
				"{\"range\":[12,12],\"ents\":[[646073743430,3715,1,1,\"a hunting hound\",\"wolf\",\"dog\"],[646077384860,3716,1,1,\"the failed knight\",\"humanoid\"]],\"doors\":[]}"));
		assertEquals(1, tracker.inRoom(3715).size());
		assertEquals(1, tracker.inRoom(3716).size());
		tracker.apply((MudForgeMapUpdate) GMCPManager.decode("MudForge.Map.Update", "{\"del\":[646073743430]}"));
		assertTrue(tracker.inRoom(3715).isEmpty());
		assertEquals(1, tracker.inRoom(3716).size());
	}
}
