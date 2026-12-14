package org.prelle.mudclient.jfx;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.prelle.mud4j.gmcp.mudstandards.character.MudStdCharSkillsDef;
import org.prelle.mud4j.gmcp.mudstandards.character.TraitGroup;
import org.prelle.mud4j.gmcp.mudstandards.character.TraitValue;
import org.prelle.mud4j.gmcp.mudstandards.character.TransmittedSkill;
import org.prelle.mud4j.gmcp.mudstandards.character.TransmittedTrait;

public class CharTraitsViewTest {

	private static TraitValue value(Number value, String display, Number mod, Number max) {
		return new TraitValue("x", value, display, mod, max, null);
	}

	@Test
	public void testValueText() {
		assertEquals("", CharTraitsView.valueText(null));
		assertEquals("12", CharTraitsView.valueText(value(12, null, null, null)));
		assertEquals("12+2", CharTraitsView.valueText(value(12, null, 2, null)));
		assertEquals("12-1", CharTraitsView.valueText(value(12, null, -1, null)));
		assertEquals("12", CharTraitsView.valueText(value(12, null, 0, null)), "Zero modification is not shown");
		assertEquals("3/6", CharTraitsView.valueText(value(3, null, null, 6)));
		assertEquals("Journeyman", CharTraitsView.valueText(value(4, "Journeyman", 1, null)), "Display text wins");
		assertEquals("", CharTraitsView.valueText(value(null, null, null, null)));
	}

	@Test
	public void testGrouping() {
		MudStdCharSkillsDef def = new MudStdCharSkillsDef(List.of(
				new TransmittedSkill("fire", "Fire", "magic", null),
				new TransmittedSkill("close", "Close Combat", "combat", null),
				new TransmittedSkill("swim", "Swimming", null, null),
				new TransmittedSkill("odd", "Odd", "undefined", null)));
		def.setGroups(List.of(new TraitGroup("combat", "Combat"), new TraitGroup("magic", "Magic")));

		Map<String, List<TransmittedTrait>> sections = CharTraitsView.groupTraits(def, def.getTraits());
		List<String> keys = new ArrayList<>(sections.keySet());
		assertEquals(4, keys.size());
		assertNull(keys.get(0), "Ungrouped entries first");
		assertEquals(List.of("Combat", "Magic", "undefined"), keys.subList(1, 4), "Order of group definitions, unknown groups last");
		assertEquals("swim", sections.get(null).get(0).getId());
	}
}
