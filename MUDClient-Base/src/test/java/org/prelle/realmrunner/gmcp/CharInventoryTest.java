package org.prelle.realmrunner.gmcp;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.prelle.mud4j.gmcp.GMCPManager;
import org.prelle.mudevents.PipeEvent;
import org.prelle.mudevents.game.EntityListEvent;
import org.prelle.mudevents.game.EntityListScope;

/**
 * Char.Inventory is shown in the inventory view
 */
public class CharInventoryTest {

	@Test
	public void testInventory() {
		GMCPClient client = new GMCPClient();
		List<PipeEvent> out = client.onReceiveFromRemote(GMCPManager.decode("Char.Inventory",
				"{\"items\":[{\"bound\":1,\"worn\":0,\"kind\":\"keepsake\",\"icon\":\"o_compass\",\"name\":\"Tideglass Compass\",\"index\":1,\"id\":\"/items/compass#1\"},"
				+ "{\"worn\":1,\"kind\":\"armour\",\"place\":\"Satchel\",\"name\":\"Grim Satchel\",\"index\":2,\"slot\":\"bag\",\"id\":\"/items/satchel#2\"}],"
				+ "\"load\":5,\"max\":5000,\"coins\":{\"platinum\":5}}"));
		EntityListEvent ev = out.stream().filter(e -> e instanceof EntityListEvent).map(e -> (EntityListEvent)e).findFirst().orElseThrow();
		assertEquals(EntityListScope.INVENTORY, ev.scope());
		assertEquals(1, ev.entities().size());
		assertEquals("Tideglass Compass", ev.entities().get(0).name());
		assertEquals("/items/compass#1", ev.entities().get(0).id());
		// Worn items go to the equipment list
		EntityListEvent eq = out.stream().filter(e -> e instanceof EntityListEvent el && el.scope() == EntityListScope.EQUIPMENT)
				.map(e -> (EntityListEvent)e).findFirst().orElseThrow();
		assertEquals(1, eq.entities().size());
		assertEquals("Grim Satchel", eq.entities().get(0).name());
		assertTrue(eq.entities().get(0).actions().isEmpty());
	}

	@Test
	public void testSWmudNamesOnly() {
		GMCPClient client = new GMCPClient();
		List<PipeEvent> out = client.onReceiveFromRemote(GMCPManager.decode("Char.Inventory",
				"[\"a gem\", {\"a bag\": [\"a gem\"]}]"));
		EntityListEvent ev = out.stream().filter(e -> e instanceof EntityListEvent).map(e -> (EntityListEvent)e).findFirst().orElseThrow();
		assertEquals(3, ev.entities().size());
		assertEquals("a gem", ev.entities().get(0).name());
		assertEquals("  \u2514 a gem", ev.entities().get(2).name());
		assertNotEquals(ev.entities().get(0).id(), ev.entities().get(2).id());
	}

	@Test
	public void testUnknownLayoutKeepsInventory() {
		GMCPClient client = new GMCPClient();
		List<PipeEvent> out = client.onReceiveFromRemote(GMCPManager.decode("Char.Inventory", "{\"foo\":1}"));
		assertTrue(out.stream().noneMatch(e -> e instanceof EntityListEvent));
	}

	@Test
	public void testContainerContentKeepsInventory() {
		GMCPClient client = new GMCPClient();
		List<PipeEvent> out = client.onReceiveFromRemote(GMCPManager.decode("Char.Inventory",
				"{\"oid\":\"0xbag\",\"items\":[{\"oid\":\"0x1\",\"short\":\"a gem\"}]}"));
		assertTrue(out.stream().noneMatch(e -> e instanceof EntityListEvent));
	}

	@Test
	public void testCharItemsWearIsSeparateList() {
		GMCPClient client = new GMCPClient();
		client.onReceiveFromRemote(GMCPManager.decode("Char.Items.List",
				"{\"location\":\"inv\",\"items\":[{\"id\":\"a\",\"name\":\"$wa piece of string$n\",\"type\":\"trash\"}]}"));
		List<PipeEvent> out = client.onReceiveFromRemote(GMCPManager.decode("Char.Items.List",
				"{\"location\":\"wear\",\"items\":[{\"id\":\"c\",\"name\":\"$wa $yR$ru$ys$rt$yy $YLantern$n\",\"type\":\"light\",\"wear\":\"as a light\"}]}"));
		EntityListEvent ev = out.stream().filter(e -> e instanceof EntityListEvent).map(e -> (EntityListEvent)e).findFirst().orElseThrow();
		assertEquals(EntityListScope.EQUIPMENT, ev.scope());
		assertEquals(1, ev.entities().size());
		assertEquals("a Rusty Lantern", ev.entities().get(0).name());
	}
}
