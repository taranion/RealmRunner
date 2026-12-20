package org.prelle.realmrunner.mssp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.OptionalInt;

import org.junit.jupiter.api.Test;
import org.prelle.telnet.mud.MUDServerStatusProtocol;

public class MSSPInfoTest {

	private static byte[] buildPayload(Object... tokens) {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		for (Object t : tokens) {
			if (t instanceof Integer b) {
				out.write(b);
			} else if (t instanceof String s) {
				out.writeBytes(s.getBytes(StandardCharsets.UTF_8));
			}
		}
		return out.toByteArray();
	}

	@Test
	public void parsesStartingAtIndexZeroIncludingUtf8AndMultiValue() {
		byte[] payload = buildPayload(
				MUDServerStatusProtocol.MSSP_VAR, "NAME", MUDServerStatusProtocol.MSSP_VAL, "M\u00e4rchenMUD",
				MUDServerStatusProtocol.MSSP_VAR, "PORT", MUDServerStatusProtocol.MSSP_VAL, "23", MUDServerStatusProtocol.MSSP_VAL, "4000",
				MUDServerStatusProtocol.MSSP_VAR, "SSL", MUDServerStatusProtocol.MSSP_VAL, "4443",
				MUDServerStatusProtocol.MSSP_VAR, "ICON", MUDServerStatusProtocol.MSSP_VAL, "https://example.org/icon.png",
				MUDServerStatusProtocol.MSSP_VAR, "WEBSITE", MUDServerStatusProtocol.MSSP_VAL, "https://example.org/",
				MUDServerStatusProtocol.MSSP_VAR, "DISCORD", MUDServerStatusProtocol.MSSP_VAL, "https://discord.gg/test",
				MUDServerStatusProtocol.MSSP_VAR, "LANGUAGE", MUDServerStatusProtocol.MSSP_VAL, "German",
				MUDServerStatusProtocol.MSSP_VAR, "GENRE", MUDServerStatusProtocol.MSSP_VAL, "Fantasy",
				MUDServerStatusProtocol.MSSP_VAR, "CRAWL DELAY", MUDServerStatusProtocol.MSSP_VAL, "5",
				MUDServerStatusProtocol.MSSP_VAR, "PLAYERS", MUDServerStatusProtocol.MSSP_VAL, "42"
		);

		MSSPInfo info = MSSPInfo.parse(payload);
		assertFalse(info.isEmpty());
		assertEquals("M\u00e4rchenMUD", info.name());
		assertEquals(List.of("23", "4000"), info.getAll("PORT"));
		assertEquals("4000", info.get("PORT"));
		assertEquals(OptionalInt.of(4443), info.sslPort());
		assertEquals("https://example.org/icon.png", info.icon());
		assertEquals("https://example.org/", info.website());
		assertEquals("https://discord.gg/test", info.discord());
		assertEquals("German", info.language());
		assertEquals("Fantasy", info.genre());
		assertEquals("5", info.get("CRAWL_DELAY"));
		assertEquals("5", info.get("crawl delay"));
		assertEquals(OptionalInt.of(42), info.players());
	}

	@Test
	public void stripsNulAndHandlesRepeatedVariablesAndInvalidNumbers() {
		byte[] payload = buildPayload(
				MUDServerStatusProtocol.MSSP_VAR, "GENRE", MUDServerStatusProtocol.MSSP_VAL, "Horror",
				MUDServerStatusProtocol.MSSP_VAR, "GENRE", MUDServerStatusProtocol.MSSP_VAL, "Sci", 0, "ence Fiction",
				MUDServerStatusProtocol.MSSP_VAR, "SSL", MUDServerStatusProtocol.MSSP_VAL, "99999",
				MUDServerStatusProtocol.MSSP_VAR, "PLAYERS", MUDServerStatusProtocol.MSSP_VAL, "-1",
				255, 240
		);

		MSSPInfo info = MSSPInfo.parse(payload);
		assertEquals(List.of("Horror", "Science Fiction"), info.getAll("GENRE"));
		assertEquals("Science Fiction", info.genre());
		assertTrue(info.sslPort().isEmpty());
		assertTrue(info.players().isEmpty());
		assertNull(info.icon());
	}
}
