package org.prelle.mudclient.jfx;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.prelle.mudclient.jfx.MUDSessionUserInterfaceJFX.ParsedVital;

/**
 * Selection of the resource bars from Char.Vitals
 */
public class ParseVitalsTest {

	private static Map<String, Object> vitals(Object... kv) {
		Map<String, Object> map = new LinkedHashMap<>();
		for (int i = 0; i < kv.length; i += 2) map.put((String) kv[i], kv[i + 1]);
		return map;
	}

	@Test
	public void testApocalypse6() {
		// "sp" must not show up as a second MANA and push MOVE out
		Map<String, Object> map = vitals("hp", 34, "maxhp", 34, "mana", 101, "maxmana", 101, "move", 84, "maxmove", 84,
				"xp", 1, "xp_to_level", 1999, "sp", 0, "level", 1, "alignment", 0, "practices", 20, "questpoints", 0);
		List<ParsedVital> list = MUDSessionUserInterfaceJFX.parseVitals(map, Map.of());
		assertEquals(List.of("hp", "mana", "move"), list.stream().map(ParsedVital::key).toList());
		assertEquals(List.of("HP", "MANA", "MOVE"), list.stream().map(ParsedVital::displayName).toList());
		assertEquals(101.0, list.get(1).current());
		assertEquals(101.0, list.get(1).max());
	}

	@Test
	public void testSpIsManaIfThereIsNoMana() {
		Map<String, Object> map = vitals("hp", 10, "maxhp", 20, "sp", 5, "maxsp", 8, "mv", 3, "maxmv", 9);
		List<ParsedVital> list = MUDSessionUserInterfaceJFX.parseVitals(map, Map.of());
		assertEquals(List.of("hp", "sp", "mv"), list.stream().map(ParsedVital::key).toList());
	}

	@Test
	public void testValueWithMaximumWins() {
		// "sp" first, but only "mana" has a maximum
		Map<String, Object> map = vitals("hp", 10, "maxhp", 20, "sp", 0, "mana", 7, "maxmana", 9);
		List<ParsedVital> list = MUDSessionUserInterfaceJFX.parseVitals(map, Map.of());
		assertEquals(List.of("hp", "mana"), list.stream().map(ParsedVital::key).limit(2).toList());
	}

	@Test
	public void testRealmOfMagic() {
		// "hit"/"hp" and "move"/"mv" are sent twice, maxima come in Char.MaxStats
		Map<String, Object> map = vitals("hit", 97, "mana", 102, "move", 89, "hp", 97, "mv", 89, "tnl", 49185, "tnq", 0);
		Map<String, Double> max = Map.of("hit", 97.0, "mana", 102.0, "move", 89.0, "hp", 97.0, "mv", 89.0);
		assertEquals(List.of("HP", "MANA", "MOVE"),
				MUDSessionUserInterfaceJFX.parseVitals(map, max).stream().map(ParsedVital::displayName).toList());
		// Before Char.MaxStats arrived
		assertEquals(List.of("HP", "MANA", "MOVE"),
				MUDSessionUserInterfaceJFX.parseVitals(map, Map.of()).stream().map(ParsedVital::displayName).toList());
	}
}
