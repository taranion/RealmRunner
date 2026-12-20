package org.prelle.realmrunner.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.prelle.mud4j.gmcp.GMCPCommandEvent;
import org.prelle.mud4j.gmcp.Room.RoomInfo;
import org.prelle.muddown.MessageEnvelope;
import org.prelle.muddown.MessageType;
import org.prelle.mudevents.PipeEvent;
import org.prelle.mudevents.game.EntityItem;
import org.prelle.mudevents.game.EntityListEvent;
import org.prelle.mudevents.game.EntityListScope;

public class ClientMUDDownParserTest {

	@Test
	public void testLinkMapping() {
		assertEquals("send:go%20north", ClientMUDDownParser.mapMuddownLinkURI("go:north"));
		assertEquals("send:examine%20gears", ClientMUDDownParser.mapMuddownLinkURI("cmd:examine gears"));
		assertEquals("send:help%20combat", ClientMUDDownParser.mapMuddownLinkURI("help:combat"));
		assertEquals("send:examine%20notice-board", ClientMUDDownParser.mapMuddownLinkURI("item:notice-board"));
		assertEquals("send:examine%20crier", ClientMUDDownParser.mapMuddownLinkURI("npc:crier"));
		assertEquals("send:examine%20abc-123", ClientMUDDownParser.mapMuddownLinkURI("player:abc-123"));
		assertEquals("https://muddown.com/wiki", ClientMUDDownParser.mapMuddownLinkURI("url:https://muddown.com/wiki"));
		assertNull(ClientMUDDownParser.mapMuddownLinkURI("url:javascript:alert(1)"));
		assertNull(ClientMUDDownParser.mapMuddownLinkURI("unknown:foo"));
	}

	@Test
	public void testRoomExtractionEmitsRoomInfoAndEntities() {
		MessageEnvelope env = new MessageEnvelope();
		env.setType(MessageType.ROOM);
		env.setMeta(Map.of("room_id", "town-square", "region", "northkeep"));
		env.setMuddown("""
				:::room{id="town-square" region="northkeep" lighting="bright"}
				# Town Square

				A bustling square.

				## Exits
				- [North](go:north) — The Iron Gate
				- [East](go:east) — Bakery Lane

				## Present
				- A [town crier](npc:crier) stands here.
				- [@Adventurer-9916](player:0a7392b5-56ab-4669-9d85-d402faeb1af9) is here.

				## Items
				- [Notice Board](item:notice-board)
				:::""");

		ClientMUDDownParser parser = new ClientMUDDownParser();
		List<PipeEvent> events = parser.onReceiveFromRemote(new MUDDownMessageEvent(env));

		RoomInfo roomInfo = events.stream()
				.filter(GMCPCommandEvent.class::isInstance)
				.map(e -> ((GMCPCommandEvent) e).getCommand())
				.filter(RoomInfo.class::isInstance)
				.map(RoomInfo.class::cast)
				.findFirst()
				.orElse(null);

		assertNotNull(roomInfo, "Expected RoomInfo event for ROOM block");
		assertEquals("town-square", roomInfo.getId());
		assertEquals("Town Square", roomInfo.getName());
		assertEquals("northkeep", roomInfo.getZone());
		assertEquals(List.of("north", "east"), roomInfo.getDirections());

		EntityListEvent roomEntities = events.stream()
				.filter(EntityListEvent.class::isInstance)
				.map(EntityListEvent.class::cast)
				.filter(e -> e.scope() == EntityListScope.ROOM)
				.findFirst()
				.orElse(null);

		assertNotNull(roomEntities, "Expected ROOM EntityListEvent");
		assertEquals(3, roomEntities.entities().size());
		assertEquals("crier", roomEntities.entities().get(0).id());
		assertEquals("mobile", roomEntities.entities().get(0).type());
		assertEquals("player", roomEntities.entities().get(1).type());
		assertEquals("notice-board", roomEntities.entities().get(2).id());
		assertEquals("item", roomEntities.entities().get(2).type());
		assertFalse(roomEntities.entities().get(2).actions().isEmpty());
	}

	@Test
	public void testInventoryStateExtraction() {
		ClientMUDDownParser parser = new ClientMUDDownParser();

		// Empty initial inventoryState (as sent by muddown.com on connect)
		MessageEnvelope emptyEnv = new MessageEnvelope();
		emptyEnv.setType(MessageType.SYSTEM);
		emptyEnv.setMuddown("");
		emptyEnv.setMeta(Map.of(
				"ready", true,
				"inventoryState", Map.of(
						"items", List.of(),
						"equipped", Map.of())));

		List<PipeEvent> emptyEvents = parser.onReceiveFromRemote(new MUDDownMessageEvent(emptyEnv));
		EntityListEvent emptyInv = emptyEvents.stream()
				.filter(EntityListEvent.class::isInstance)
				.map(EntityListEvent.class::cast)
				.filter(e -> e.scope() == EntityListScope.INVENTORY)
				.findFirst()
				.orElse(null);
		assertNotNull(emptyInv);
		assertTrue(emptyInv.entities().isEmpty());

		// Populated inventoryState with equipped weapon
		MessageEnvelope fullEnv = new MessageEnvelope();
		fullEnv.setType(MessageType.SYSTEM);
		fullEnv.setMuddown("");
		fullEnv.setMeta(Map.of(
				"inventoryState", Map.of(
						"items", List.of(Map.of("id", "rusty-key", "name", "Rusty Key")),
						"equipped", Map.of("weapon", Map.of("id", "iron-sword", "name", "Iron Sword")))));

		List<PipeEvent> fullEvents = parser.onReceiveFromRemote(new MUDDownMessageEvent(fullEnv));
		EntityListEvent inv = fullEvents.stream()
				.filter(EntityListEvent.class::isInstance)
				.map(EntityListEvent.class::cast)
				.filter(e -> e.scope() == EntityListScope.INVENTORY)
				.findFirst()
				.orElse(null);
		EntityListEvent eq = fullEvents.stream()
				.filter(EntityListEvent.class::isInstance)
				.map(EntityListEvent.class::cast)
				.filter(e -> e.scope() == EntityListScope.EQUIPMENT)
				.findFirst()
				.orElse(null);

		assertNotNull(inv);
		assertEquals(1, inv.entities().size());
		EntityItem key = inv.entities().get(0);
		assertEquals("rusty-key", key.id());
		assertEquals("Rusty Key", key.name());

		assertNotNull(eq);
		assertEquals(1, eq.entities().size());
		assertEquals("item.wielded", eq.entities().get(0).type());
		assertEquals("Iron Sword", eq.entities().get(0).name());
	}

	@Test
	public void testHelpTableRendering() {
		MessageEnvelope env = new MessageEnvelope();
		env.setType(MessageType.SYSTEM);
		env.setMuddown("""
				:::system{type="help"}
				# Commands

				| Command | Description |
				|---------|-------------|
				| [look](help:look) | Look around the current room |
				| [examine](help:examine) | Examine something in the room |

				Type `help <command>` for details.
				:::""");

		ClientMUDDownParser parser = new ClientMUDDownParser();
		List<PipeEvent> events = parser.onReceiveFromRemote(new MUDDownMessageEvent(env));
		String rendered = events.stream()
				.filter(org.prelle.mudevents.BinaryDataEvent.class::isInstance)
				.map(e -> new String(((org.prelle.mudevents.BinaryDataEvent) e).getData(), java.nio.charset.StandardCharsets.UTF_8))
				.findFirst()
				.orElse("");

		System.out.println("Rendered table:\n" + rendered);
		assertTrue(rendered.contains("┌"), "Expected box-drawing top border");
		assertTrue(rendered.contains("│"), "Expected vertical cell separator");
		assertTrue(rendered.contains("└"), "Expected box-drawing bottom border");
		assertTrue(rendered.contains("send:help%20look"), "Expected clickable OSC-8 link inside table cell");
		assertTrue(rendered.contains("send:help%20examine"), "Expected clickable OSC-8 link inside table cell");
		assertTrue(rendered.contains("help <command>"), "Expected inline code span after table");
	}
}
