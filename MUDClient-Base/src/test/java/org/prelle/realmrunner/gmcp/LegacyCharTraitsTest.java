package org.prelle.realmrunner.gmcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.prelle.mud4j.gmcp.GMCPManager;
import org.prelle.mud4j.gmcp.GenericGMCPCommand;
import org.prelle.mudevents.PipeEvent;
import org.prelle.mudevents.game.TraitValue;
import org.prelle.mudevents.game.TransmittedSkill;
import org.prelle.mudevents.game.TransmittedTrait;

/**
 * Char.Stats, Char.MaxStats, Char.Base, Char.Worth and Char.Skills of various MUDs
 * are shown like mudstd.char.stats/skills
 */
public class LegacyCharTraitsTest {

	private final static String APOC6_STATS = "{\"str\":18,\"int\":12,\"wis\":12,\"dex\":15,\"con\":17,\"cha\":10,\"hitroll\":0,\"damroll\":0,\"ac\":64,\"gold\":4170,\"gold_bank\":0,\"hunger\":10,\"thirst\":17,\"drunk\":0,\"weight\":9,\"items\":8,\"class\":3,\"race\":12,\"size\":4,\"sex\":1,\"age\":18,\"natural_age\":18,\"month\":0,\"day\":0,\"character_trait\":0,\"hp_gain\":8,\"mana_gain\":5,\"move_gain\":11,\"hit_steal\":0,\"mana_steal\":0,\"move_steal\":0,\"dmg_self\":0,\"lingering_regen\":0,\"armor_points\":64,\"thac0\":18,\"hit_bonus\":0,\"damage_bonus\":4,\"weapon_prof_primary_hit\":2,\"weapon_prof_primary_dam\":2,\"weapon_prof_secondary_hit\":0,\"weapon_prof_secondary_dam\":0,\"attacks\":3,\"crit_damage\":10,\"crit_chance\":1,\"str_max\":18,\"int_max\":16,\"wis_max\":15,\"dex_max\":18,\"con_max\":17,\"cha_max\":15,\"str_nat\":18,\"int_nat\":12,\"wis_nat\":12,\"dex_nat\":15,\"con_nat\":17,\"cha_nat\":10,\"save_para\":70,\"save_rod\":80,\"save_petr\":75,\"save_breath\":85,\"save_spell\":85,\"spell_fire\":0,\"spell_elec\":0,\"spell_crit_damage\":10,\"resist_fire\":0,\"resist_lght\":-50,\"resist_slsh\":0,\"charmed_followers\":0,\"max_charmed_followers\":2,\"rebellion_imminent\":false,\"total_kills\":0,\"quest_kills\":0,\"pvp_kills\":0,\"honor_status\":\"honorable\"}";

	private final static String ROM_SKILLS = "{\"skills\":{\"kick\":{\"level\":\"very good\",\"kind\":\"skill\",\"use\":\"attack\",\"command\":\"kick\",\"rounds\":2},\"rescue\":{\"level\":\"very good\",\"kind\":\"skill\",\"use\":\"other\"},\"critical hit\":{\"level\":\"not learned\",\"kind\":\"skill\",\"use\":\"other\"},\"pounding weapons\":{\"level\":\"fair\",\"kind\":\"skill\",\"use\":\"other\"}},\"count\":4}";

	@BeforeAll
	public static void register() {
		GMCPClient.registerDefaultPackages();
	}

	private static CharTraitsEvent traits(List<PipeEvent> out) {
		return out.stream().filter(e -> e instanceof CharTraitsEvent).map(e -> (CharTraitsEvent)e).findFirst().orElse(null);
	}

	private static Map<String,TransmittedTrait> byId(CharTraitsEvent ev) {
		return ev.traits().stream().collect(Collectors.toMap(TransmittedTrait::getId, t -> t));
	}

	@Test
	public void testApocalypse6Stats() {
		GMCPClient client = new GMCPClient();
		CharTraitsEvent ev = traits(client.onReceiveFromRemote(GMCPManager.decode("Char.Stats", APOC6_STATS)));
		assertNotNull(ev);
		assertEquals(CharTraitsEvent.Kind.STATS, ev.kind());
		Map<String,TransmittedTrait> traits = byId(ev);

		// Attributes first, without a group, with maximum and natural value
		assertEquals("str", ev.traits().get(0).getId());
		assertEquals("Strength", traits.get("str").getDisplayLabel());
		assertNull(traits.get("str").getGroup());
		TraitValue intVal = ev.valueOf("int");
		assertEquals(12, intVal.getValue().intValue());
		assertEquals(16, intVal.getMax().intValue());
		assertFalse(intVal.isModified());
		assertFalse(traits.containsKey("str_max"), "Maximum is no entry of its own");
		assertFalse(traits.containsKey("str_nat"), "Natural value is no entry of its own");

		// Groups by prefix and suffix
		assertEquals("save", traits.get("save_para").getGroup());
		assertEquals("Para", traits.get("save_para").getDisplayLabel());
		assertEquals("resist", traits.get("resist_lght").getGroup());
		assertEquals("gain", traits.get("hp_gain").getGroup());
		assertEquals("Hp", traits.get("hp_gain").getDisplayLabel());
		assertEquals("kills", traits.get("pvp_kills").getGroup());
		assertEquals("wealth", traits.get("gold").getGroup());
		assertEquals("other", traits.get("ac").getGroup());
		assertEquals("Armor class", traits.get("ac").getDisplayLabel());
		// max_charmed_followers is the maximum of charmed_followers
		assertFalse(traits.containsKey("max_charmed_followers"));
		assertEquals(2, ev.valueOf("charmed_followers").getMax().intValue());
		// Group labels
		assertTrue(ev.definition().getGroups().stream().anyMatch(g -> g.getId().equals("save") && g.getLabel().equals("Saves")));
	}

	@Test
	public void testNaturalValueBecomesModification() {
		GMCPClient client = new GMCPClient();
		CharTraitsEvent ev = traits(client.onReceiveFromRemote(GMCPManager.decode("Char.Stats", "{\"str\":14,\"str_nat\":12,\"str_max\":18}")));
		TraitValue str = ev.valueOf("str");
		assertEquals(12, str.getValue().intValue());
		assertEquals(2, str.getMod().intValue());
		assertEquals(18, str.getMax().intValue());
	}

	@Test
	public void testRealmOfMagic() {
		GMCPClient client = new GMCPClient();
		// MaxStats before any stats: no tab yet, but remembered
		assertNull(traits(client.onReceiveFromRemote(GMCPManager.decode("Char.MaxStats", "{\"maxhit\":97,\"maxmana\":102,\"maxstr\":19}"))));

		CharTraitsEvent ev = traits(client.onReceiveFromRemote(GMCPManager.decode("Char.Stats", "{\"str\":17,\"int\":10,\"wis\":11,\"dex\":13,\"con\":12}")));
		assertEquals(5, ev.traits().size());
		assertEquals(19, ev.valueOf("str").getMax().intValue());
		assertNull(ev.valueOf("int").getMax());

		ev = traits(client.onReceiveFromRemote(new GenericGMCPCommand("Char.Base", "{\"name\":\"Sigiswild\",\"class\":\"Warrior\",\"race\":\"Human\",\"sex\":\"male\",\"level\":7,\"mayedit\":false}")));
		Map<String,TransmittedTrait> traits = byId(ev);
		assertEquals("character", traits.get("character.class").getGroup());
		assertEquals("Warrior", ev.valueOf("character.class").getDisplay());
		assertEquals("Male", ev.valueOf("character.sex").getDisplay());
		assertEquals(7, ev.valueOf("character.level").getValue().intValue());
		assertFalse(traits.containsKey("character.mayedit"), "Flags are not shown");
		assertEquals(17, ev.valueOf("str").getValue().intValue(), "Stats are kept");

		ev = traits(client.onReceiveFromRemote(new GenericGMCPCommand("Char.Worth", "{\"gold\":13230,\"goldbank\":109000}")));
		traits = byId(ev);
		assertEquals("wealth", traits.get("wealth.goldbank").getGroup());
		assertEquals("Gold (bank)", traits.get("wealth.goldbank").getDisplayLabel());
		assertEquals(13230, ev.valueOf("wealth.gold").getValue().intValue());
	}

	@Test
	public void testRealmOfMagicSkills() {
		GMCPClient client = new GMCPClient();
		CharTraitsEvent ev = traits(client.onReceiveFromRemote(new GenericGMCPCommand("Char.Skills", ROM_SKILLS)));
		assertNotNull(ev);
		assertEquals(CharTraitsEvent.Kind.SKILLS, ev.kind());
		assertEquals(4, ev.traits().size(), "count is no skill");
		Map<String,TransmittedTrait> traits = byId(ev);
		assertEquals("Kick", traits.get("kick").getDisplayLabel());
		assertEquals("attack", traits.get("kick").getGroup());
		assertEquals("very good", ev.valueOf("kick").getDisplay());
		assertEquals("kick", ev.valueOf("kick").getExtraAsString("command"));
		assertFalse(((TransmittedSkill)traits.get("critical hit")).isLearned());
		assertTrue(((TransmittedSkill)traits.get("rescue")).isLearned());
	}

	@Test
	public void testStandardWins() {
		GMCPClient client = new GMCPClient();
		client.onReceiveFromRemote(GMCPManager.decode("mudstd.char.stats.def", "{\"stats\":[{\"id\":\"str\",\"label\":\"Strength\"}]}"));
		assertNull(traits(client.onReceiveFromRemote(GMCPManager.decode("Char.Stats", "{\"str\":17,\"dex\":12}"))),
				"Derived stats are ignored if the server uses mudstd.char");
	}

	@Test
	public void testUnknownGenericIsUntouched() {
		GMCPClient client = new GMCPClient();
		List<PipeEvent> out = client.onReceiveFromRemote(new GenericGMCPCommand("Foo.Bar", "{\"a\":1}"));
		assertEquals(1, out.size());
	}
}
