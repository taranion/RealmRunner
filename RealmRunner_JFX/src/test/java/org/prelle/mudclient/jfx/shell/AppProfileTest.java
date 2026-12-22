package org.prelle.mudclient.jfx.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.util.Properties;

import org.junit.jupiter.api.Test;

class AppProfileTest {

	@Test
	void defaultsToRealmRunner() {
		AppProfile profile = AppProfile.defaultRealmRunner();
		assertEquals("RealmRunner", profile.appTitle());
		assertFalse(profile.skipWelcomeScreen());
		assertFalse(profile.hasDirectTarget());
		assertNull(profile.fixedServerUri());
	}

	@Test
	void loadsSteamArcanaDirectProfile() {
		Properties props = new Properties();
		props.setProperty("app.title", "Steam Arcana");
		props.setProperty("app.skipWelcomeScreen", "true");
		props.setProperty("app.fixedWorldName", "Steam Arcana");
		props.setProperty("app.fixedServerUri", "wss://play.steam-arcana.example/mud");

		AppProfile profile = AppProfile.fromProperties(props);
		assertEquals("Steam Arcana", profile.appTitle());
		assertTrue(profile.skipWelcomeScreen());
		assertEquals("Steam Arcana", profile.fixedWorldName());
		assertTrue(profile.hasDirectTarget());
		assertEquals(URI.create("wss://play.steam-arcana.example/mud"), profile.fixedServerUri());
	}
}
