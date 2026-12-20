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
}
