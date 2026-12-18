package org.prelle.realmrunner.gmcp;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.prelle.mud4j.gmcp.GMCPManager;
import org.prelle.mudevents.PipeEvent;
import org.prelle.mudevents.game.EntityItem;
import org.prelle.mudevents.game.EntityListEvent;
import org.prelle.mudevents.game.EntityListScope;

/**
 * Char.Equipment as sent by Apocalypse 6 becomes the equipment list
 */
public class CharEquipmentTest {

	private static EntityListEvent receive(GMCPClient client, String json) {
		List<PipeEvent> out = client.onReceiveFromRemote(GMCPManager.decode("Char.Equipment", json));
		return out.stream()
				.filter(e -> e instanceof EntityListEvent)
				.map(e -> (EntityListEvent)e)
				.findFirst().orElseThrow(() -> new AssertionError("No EntityListEvent: "+out));
	}

	@Test
	public void testApocalypse6() {
		GMCPClient client = new GMCPClient();
		EntityListEvent ev = receive(client, "{\"equipment\":{\"body\":{\"name\":\"damaged plate mail suit armor\",\"short\":\"a damaged suit of plate mail armor\"},"
				+ "\"wielded\":{\"name\":\"rusty long sword\",\"short\":\"a rusty long sword\"}}}");
		assertEquals(EntityListScope.EQUIPMENT, ev.scope());
		assertEquals(2, ev.entities().size());
		EntityItem armor = ev.entities().get(0);
		assertEquals("a damaged suit of plate mail armor", armor.name());
		assertEquals("item.worn", armor.type());
		assertEquals("damaged plate mail suit armor", armor.keyword());
		EntityItem sword = ev.entities().get(1);
		assertEquals("a rusty long sword", sword.name());
		assertEquals("item.wielded", sword.type());

		// Everything removed
		ev = receive(client, "{\"equipment\":{}}");
		assertTrue(ev.entities().isEmpty());
	}
}
