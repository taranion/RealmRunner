package org.prelle.realmrunner.gmcp;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * Opponent from Char.Status
 */
public class FoeInfoStatusTest {

	@Test
	public void testNoneIsNoEnemy() {
		// Realm of Magic outside of combat
		assertNull(FoeInfo.fromStatus(Map.of("enemy", "none", "enemyhealth", "none")));
	}

	@Test
	public void testEnemy() {
		FoeInfo foe = FoeInfo.fromStatus(Map.of("enemy", "a rat", "enemypct", "75"));
		assertEquals("a rat", foe.name());
		assertEquals(75.0, foe.percent());
	}
}
