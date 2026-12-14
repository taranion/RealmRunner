package org.prelle.realmrunner.gmcp;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.prelle.mud4j.gmcp.GMCPManager;
import org.prelle.mud4j.gmcp.Char.CharPackage;
import org.prelle.mud4j.gmcp.Char.Vitals;

public class FoeInfoTest {

	@BeforeAll
	public static void register() {
		GMCPManager.registerPackage(new CharPackage());
	}

	private static Vitals vitals(String json) {
		return (Vitals) GMCPManager.decode("Char.Vitals", json);
	}

	@Test
	public void testFoeAsPercent() {
		FoeInfo foe = FoeInfo.fromVitals(vitals("{\"foe\":{\"name\":\"a wild boar\",\"hp\":50,\"on\":\"Valares\"},\"hp\":17,\"incombat\":true,\"maxhp\":20,\"position\":\"standing\"}"));
		assertNotNull(foe);
		assertEquals("a wild boar", foe.name());
		assertEquals(50.0, foe.percent());
		assertEquals("Valares", foe.target());
	}

	@Test
	public void testNoFoeOutsideCombat() {
		assertNull(FoeInfo.fromVitals(vitals("{\"hp\":20,\"incombat\":false,\"maxhp\":20}")));
		assertNull(FoeInfo.fromVitals(vitals("{\"foe\":{\"name\":\"a wild boar\",\"hp\":0},\"incombat\":false}")));
	}

	@Test
	public void testFoeWithMaximum() {
		FoeInfo foe = FoeInfo.fromVitals(vitals("{\"foe\":{\"name\":\"a troll\",\"hp\":30,\"maxhp\":120}}"));
		assertEquals(25.0, foe.percent());
		assertNull(foe.target());
	}

	@Test
	public void testFoeWithoutHealth() {
		FoeInfo foe = FoeInfo.fromVitals(vitals("{\"foe\":{\"name\":\"a ghost\"},\"incombat\":true}"));
		assertEquals("a ghost", foe.name());
		assertNull(foe.percent());
		// Absolute value without maximum cannot be shown as percentage
		assertNull(FoeInfo.fromVitals(vitals("{\"foe\":{\"name\":\"a dragon\",\"hp\":5000}}")).percent());
	}

	@Test
	public void testFromStatusAardwolf() {
		java.util.Map<String, String> status = new java.util.LinkedHashMap<>();
		status.put("level", "1");
		status.put("pos", "Fighting");
		status.put("enemy", "a giant rat");
		status.put("enemypct", "75");
		assertTrue(FoeInfo.hasEnemyData(status));
		FoeInfo foe = FoeInfo.fromStatus(status);
		assertEquals("a giant rat", foe.name());
		assertEquals(75.0, foe.percent());
		assertNull(foe.target());
	}

	@Test
	public void testFromStatusNoEnemy() {
		java.util.Map<String, String> status = new java.util.LinkedHashMap<>();
		status.put("enemy", "");
		status.put("enemypct", "0");
		assertTrue(FoeInfo.hasEnemyData(status));
		assertNull(FoeInfo.fromStatus(status));
		assertFalse(FoeInfo.hasEnemyData(java.util.Map.of("level", "1")));
	}

	@Test
	public void testVitalsWithoutFoeData() {
		assertFalse(FoeInfo.hasFoeData(java.util.Map.of("hp", 17, "mana", 115)));
		assertTrue(FoeInfo.hasFoeData(java.util.Map.of("hp", 17, "incombat", false)));
	}
}
