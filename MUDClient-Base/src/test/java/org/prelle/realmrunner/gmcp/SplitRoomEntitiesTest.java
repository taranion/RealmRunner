package org.prelle.realmrunner.gmcp;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.prelle.mud4j.gmcp.GMCPManager;
import org.prelle.mudevents.PipeEvent;
import org.prelle.mudevents.game.EntityItem;
import org.prelle.mudevents.game.EntityListEvent;
import org.prelle.mudevents.game.EntityListScope;

/**
 * Room content sent in separate packages (CoffeeMUD/IRE) is combined into one room entity list
 */
public class SplitRoomEntitiesTest {

	private GMCPClient client;

	@BeforeEach
	public void setUp() {
		client = new GMCPClient();
	}

	private EntityListEvent receive(String command, String json) {
		List<PipeEvent> out = client.onReceiveFromRemote(GMCPManager.decode(command, json));
		return out.stream()
				.filter(e -> e instanceof EntityListEvent)
				.map(e -> (EntityListEvent)e)
				.findFirst().orElseThrow(() -> new AssertionError("No EntityListEvent for "+command+": "+out));
	}

	private static List<String> names(EntityListEvent ev) {
		return ev.entities().stream().map(EntityItem::name).toList();
	}

	@Test
	public void testCoffeeMUDSequence() {
		EntityListEvent ev = receive("room.mobiles", "{\"npcs\":[]}");
		assertEquals(EntityListScope.ROOM, ev.scope());
		assertTrue(ev.entities().isEmpty());

		ev = receive("room.players", "{\"pcs\":[{\"Taranion\":\"Taranion\"}]}");
		assertEquals(List.of("Taranion"), names(ev));

		ev = receive("room.items.list", "{\"location\":\"room\",\"items\":[{\"id\":10216603,\"name\":\"a sign\"}]}");
		assertEquals(EntityListScope.ROOM, ev.scope());
		assertEquals(List.of("Taranion", "a sign"), names(ev));
		EntityItem player = ev.entities().get(0);
		assertEquals("player", player.type());
		assertTrue(player.actions().isEmpty(), "No actions from this source");
		EntityItem sign = ev.entities().get(1);
		assertEquals("item", sign.type());
		assertEquals("10216603", sign.id());

		// A new mobile list keeps players and items
		ev = receive("room.mobiles", "{\"npcs\":[{\"id\":1,\"name\":\"a rat\"}]}");
		assertEquals(List.of("Taranion", "a rat", "a sign"), names(ev));
		assertEquals("mobile", ev.entities().get(1).type());
	}

	@Test
	public void testRemoveUpdatesCache() {
		receive("room.items.list", "{\"location\":\"room\",\"items\":[{\"id\":1,\"name\":\"a sign\"},{\"id\":2,\"name\":\"a rock\"}]}");
		client.onReceiveFromRemote(GMCPManager.decode("room.items.remove", "{\"item\":{\"id\":\"1\",\"name\":\"a sign\"}}"));
		EntityListEvent ev = receive("room.players", "{\"pcs\":[]}");
		assertEquals(List.of("a rock"), names(ev));
	}

	@Test
	public void testInventoryListUnaffected() {
		EntityListEvent ev = receive("char.items.list", "{\"location\":\"inv\",\"items\":[{\"id\":5,\"name\":\"a sword\"}]}");
		assertEquals(EntityListScope.INVENTORY, ev.scope());
		ev = receive("room.players", "{\"pcs\":[]}");
		assertTrue(ev.entities().isEmpty(), "Inventory must not show up in room");
	}
}
