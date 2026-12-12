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
		assertEquals(2, ev.entities().size());
		assertEquals("Tideglass Compass", ev.entities().get(0).name());
		assertEquals("/items/compass#1", ev.entities().get(0).id());
		assertEquals("Grim Satchel (worn)", ev.entities().get(1).name());
		assertTrue(ev.entities().get(1).actions().isEmpty());
	}
}
