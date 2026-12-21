package org.prelle.mudclient.jfx.welcome;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.prelle.realmrunner.network.Config;
import org.prelle.realmrunner.network.MainConfig;
import org.prelle.realmrunner.network.PlayHistory;
import org.prelle.realmrunner.network.WorldAccount;

public class KnownWorldTest {

	@Test
	public void collectsLegacyAndOverriddenAccounts(@TempDir Path dir) {
		MainConfig main = new MainConfig();
		Config legacy = new Config();
		legacy.setServer("old.example");
		legacy.setPort(4000);
		legacy.setLogin("legacyUser");
		legacy.setPassword("legacyPw");
		legacy.setDisableMXP(true);
		main.addWorld("alpha", legacy);

		PlayHistory history = new PlayHistory(dir.resolve(PlayHistory.FILE_NAME));
		// Before overriding settings, legacy credentials are surfaced
		List<KnownWorld> before = KnownWorld.collect(main, history);
		assertEquals(1, before.size());
		assertEquals(List.of("legacyUser"), before.getFirst().accounts().stream().map(WorldAccount::login).toList());

		// After overriding in settings, new host/port and sorted accounts take precedence while preserving disableMXP
		Config edited = new Config();
		edited.setServer("new.example");
		edited.setPort(5000);
		List<WorldAccount> newAccounts = List.of(
				new WorldAccount("mage", "pw1", Instant.parse("2026-04-01T10:00:00Z")),
				new WorldAccount("warrior", "pw2", Instant.parse("2026-04-02T10:00:00Z")));
		history.updateWorldSettings("alpha", edited, newAccounts);

		List<KnownWorld> after = KnownWorld.collect(main, history);
		KnownWorld w = after.getFirst();
		assertEquals("new.example", w.config().getServer());
		assertEquals(5000, w.config().getPort());
		assertTrue(Boolean.TRUE.equals(w.config().getDisableMXP()));
		assertEquals(List.of("warrior", "mage"), w.accounts().stream().map(WorldAccount::login).toList());
	}

}
