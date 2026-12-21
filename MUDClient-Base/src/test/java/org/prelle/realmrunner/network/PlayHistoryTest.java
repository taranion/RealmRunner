package org.prelle.realmrunner.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.net.URI;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.prelle.realmrunner.mssp.MSSPInfo;

public class PlayHistoryTest {

	private static Config cfg(String server, int port) {
		Config c = new Config();
		c.setServer(server);
		c.setPort(port);
		return c;
	}

	@Test
	public void ordersByLastPlayedAndPersists(@TempDir Path dir) {
		Path file = dir.resolve(PlayHistory.FILE_NAME);
		PlayHistory h = new PlayHistory(file);
		h.recordPlay("alpha", cfg("a.example", 4000), Instant.parse("2026-01-01T10:00:00Z"));
		h.recordPlay("beta",  cfg("b.example", 23),   Instant.parse("2026-01-02T10:00:00Z"));
		Config ws = new Config();
		ws.setProtocol(SessionProtocol.WEBSOCKET);
		ws.setServer("c.example");
		ws.setUrl(URI.create("wss://c.example/ws"));
		h.recordPlay("gamma", ws, Instant.parse("2026-01-03T10:00:00Z"));
		h.recordPlay("alpha", cfg("a.example", 4000), Instant.parse("2026-01-04T10:00:00Z"));

		List<String> names = h.getRecent().stream().map(PlayHistory.PlayedWorld::name).toList();
		assertEquals(List.of("alpha", "gamma", "beta"), names);
		assertEquals(2, h.get("alpha").orElseThrow().timesPlayed());

		PlayHistory reread = new PlayHistory(file);
		assertEquals(names, reread.getRecent().stream().map(PlayHistory.PlayedWorld::name).toList());
		Config c = reread.get("gamma").orElseThrow().toConfig();
		assertEquals(SessionProtocol.WEBSOCKET, c.getProtocol());
		assertEquals(URI.create("wss://c.example/ws"), c.getUrl());
		assertEquals(4000, reread.get("alpha").orElseThrow().toConfig().getPort());
	}

	@Test
	public void persistsMSSPAndPreservesAcrossRecordPlay(@TempDir Path dir) {
		Path file = dir.resolve(PlayHistory.FILE_NAME);
		PlayHistory h = new PlayHistory(file);
		MSSPInfo info = new MSSPInfo(Map.of(
				"NAME", List.of("TestWorld"),
				"GENRE", List.of("Fantasy"),
				"PORT", List.of("23", "4000"),
				"SSL", List.of("4443")));
		Instant scannedAt = Instant.parse("2026-02-01T12:00:00Z");

		// Scanned configured world that was never played yet
		h.updateMSSP("unplayed", cfg("u.example", 4000), info, scannedAt);
		assertNull(h.get("unplayed").orElseThrow().lastPlayed());
		assertEquals(0, h.get("unplayed").orElseThrow().timesPlayed());

		// Playing preserves previously stored MSSP info
		h.recordPlay("unplayed", cfg("u.example", 4000), Instant.parse("2026-02-02T12:00:00Z"));

		PlayHistory reread = new PlayHistory(file);
		PlayHistory.PlayedWorld w = reread.get("unplayed").orElseThrow();
		assertEquals(1, w.timesPlayed());
		assertEquals(scannedAt, w.msspUpdatedAt());
		assertEquals("Fantasy", w.mssp().genre());
		assertEquals(List.of("23", "4000"), w.mssp().getAll("PORT"));
		assertEquals(4443, w.mssp().sslPort().getAsInt());
	}

	@Test
	public void persistsAndSortsAccountsAndSettings(@TempDir Path dir) {
		Path file = dir.resolve(PlayHistory.FILE_NAME);
		PlayHistory h = new PlayHistory(file);
		h.recordPlay("myworld", cfg("old.example", 4000), Instant.parse("2026-03-01T10:00:00Z"));

		Config updated = cfg("new.example", 4444);
		List<WorldAccount> accounts = List.of(
				new WorldAccount("alice", "pw1", Instant.parse("2026-03-01T12:00:00Z")),
				new WorldAccount("bob", "pw2", null),
				new WorldAccount("charlie", "pw3", Instant.parse("2026-03-02T12:00:00Z")));
		h.updateWorldSettings("myworld", updated, accounts);

		PlayHistory.PlayedWorld w = h.get("myworld").orElseThrow();
		assertEquals("new.example", w.server());
		assertEquals(4444, w.port());
		assertEquals(true, w.connectionOverridden());
		assertEquals(1, w.timesPlayed());
		assertEquals(List.of("charlie", "alice", "bob"), w.accounts().stream().map(WorldAccount::login).toList());

		// Connecting as "bob" promotes bob to the top and preserves accounts across recordPlay
		h.recordPlay("myworld", updated, "bob", Instant.parse("2026-03-03T12:00:00Z"));

		PlayHistory reread = new PlayHistory(file);
		PlayHistory.PlayedWorld rw = reread.get("myworld").orElseThrow();
		assertEquals(2, rw.timesPlayed());
		assertEquals(true, rw.connectionOverridden());
		assertEquals(List.of("bob", "charlie", "alice"), rw.accounts().stream().map(WorldAccount::login).toList());
		assertEquals("pw2", rw.accounts().get(0).password());
		assertEquals(Instant.parse("2026-03-03T12:00:00Z"), rw.accounts().get(0).lastUsed());

		// recordAccountUse reorders as well
		reread.recordAccountUse("myworld", "alice", Instant.parse("2026-03-04T12:00:00Z"));
		PlayHistory reread2 = new PlayHistory(file);
		assertEquals(List.of("alice", "bob", "charlie"),
				reread2.get("myworld").orElseThrow().accounts().stream().map(WorldAccount::login).toList());
	}
}
