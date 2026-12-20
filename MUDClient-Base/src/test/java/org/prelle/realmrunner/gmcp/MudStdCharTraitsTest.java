package org.prelle.realmrunner.gmcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.prelle.mud4j.gmcp.GMCPManager;
import org.prelle.mudevents.PipeEvent;
import org.prelle.mudevents.game.TraitValue;

/**
 * mudstd.char.stats.* and mudstd.char.skills.* are merged into CharTraitsEvents
 */
public class MudStdCharTraitsTest {

	@BeforeAll
	public static void register() {
		GMCPClient.registerDefaultPackages();
	}

	private static CharTraitsEvent traits(List<PipeEvent> out) {
		return out.stream().filter(e -> e instanceof CharTraitsEvent).map(e -> (CharTraitsEvent)e).findFirst().orElseThrow();
	}

	@Test
	public void testStats() {
		GMCPClient client = new GMCPClient();
		CharTraitsEvent ev = traits(client.onReceiveFromRemote(GMCPManager.decode("mudstd.char.stats.def",
				"{\"stats\":[{\"id\":\"str\",\"label\":\"Strength\",\"abbrev\":\"STR\"},{\"id\":\"dex\",\"label\":\"Dexterity\"}]}")));
		assertEquals(CharTraitsEvent.Kind.STATS, ev.kind());
		assertEquals(2, ev.traits().size());
		assertTrue(ev.values().isEmpty());

		ev = traits(client.onReceiveFromRemote(GMCPManager.decode("mudstd.char.stats.values",
				"[{\"id\":\"str\",\"value\":16},{\"id\":\"dex\",\"value\":12,\"mod\":2}]")));
		assertEquals("16", TraitValue.format(ev.valueOf("str").getValue()));
		assertTrue(ev.valueOf("dex").isModified());

		// Delta: only "str" changes, "dex" is kept
		ev = traits(client.onReceiveFromRemote(GMCPManager.decode("mudstd.char.stats.values", "[{\"id\":\"str\",\"value\":17}]")));
		assertEquals("17", TraitValue.format(ev.valueOf("str").getValue()));
		assertEquals("12", TraitValue.format(ev.valueOf("dex").getValue()));
		assertEquals(2, ev.traits().size(), "Definition is kept");
	}

	@Test
	public void testSkillsSeparateFromStats() {
		GMCPClient client = new GMCPClient();
		client.onReceiveFromRemote(GMCPManager.decode("mudstd.char.stats.values", "[{\"id\":\"str\",\"value\":3}]"));
		CharTraitsEvent ev = traits(client.onReceiveFromRemote(GMCPManager.decode("mudstd.char.skills.values",
				"[{\"id\":\"close\",\"value\":1,\"extra\":{\"tn\":12}}]")));
		assertEquals(CharTraitsEvent.Kind.SKILLS, ev.kind());
		assertNull(ev.definition(), "Values may arrive before the definition");
		assertEquals(1, ev.values().size());
		assertNull(ev.valueOf("str"));

		ev = traits(client.onReceiveFromRemote(GMCPManager.decode("mudstd.char.skills.def",
				"{\"skills\":[{\"id\":\"close\",\"label\":\"Close Combat\",\"stats\":[\"agi\"]}]}")));
		assertEquals(1, ev.traits().size());
		assertEquals("12", ev.valueOf("close").getExtraAsString("tn"), "Values survive a new definition");
	}
}
