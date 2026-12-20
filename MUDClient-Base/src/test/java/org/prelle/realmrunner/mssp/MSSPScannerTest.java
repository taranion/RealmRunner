package org.prelle.realmrunner.mssp;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.prelle.telnet.mud.MUDServerStatusProtocol;

public class MSSPScannerTest {

	@Test
	public void negotiatesAndReadsMSSPSubnegotiation() throws IOException {
		ByteArrayOutputStream serverData = new ByteArrayOutputStream();
		// Unrelated WILL ECHO, DO TTYPE, unrelated SB, then WILL MSSP, then SB MSSP ... IAC SE
		serverData.write(new byte[] { (byte) 255, (byte) 251, 1 });
		serverData.write(new byte[] { (byte) 255, (byte) 253, 24 });
		serverData.write(new byte[] { (byte) 255, (byte) 250, 24, 1, (byte) 255, (byte) 240 });
		serverData.write(new byte[] { (byte) 255, (byte) 251, 70 });
		serverData.writeBytes("Welcome banner!\r\n".getBytes(StandardCharsets.UTF_8));
		serverData.write(new byte[] { (byte) 255, (byte) 250, 70, MUDServerStatusProtocol.MSSP_VAR });
		serverData.writeBytes("NAME".getBytes(StandardCharsets.UTF_8));
		serverData.write(MUDServerStatusProtocol.MSSP_VAL);
		serverData.writeBytes("UnitTestMUD".getBytes(StandardCharsets.UTF_8));
		serverData.write(MUDServerStatusProtocol.MSSP_VAR);
		serverData.writeBytes("GENRE".getBytes(StandardCharsets.UTF_8));
		serverData.write(MUDServerStatusProtocol.MSSP_VAL);
		serverData.writeBytes("Science Fiction".getBytes(StandardCharsets.UTF_8));
		serverData.write(new byte[] { (byte) 255, (byte) 240 });

		ByteArrayOutputStream clientOut = new ByteArrayOutputStream();
		Optional<MSSPInfo> result = MSSPScanner.readMSSP(
				new ByteArrayInputStream(serverData.toByteArray()), clientOut);

		assertTrue(result.isPresent());
		assertEquals("UnitTestMUD", result.get().name());
		assertEquals("Science Fiction", result.get().genre());

		// Client should reply: DONT ECHO, WONT TTYPE, DO MSSP
		byte[] expectedOut = new byte[] {
				(byte) 255, (byte) 254, 1,
				(byte) 255, (byte) 252, 24,
				(byte) 255, (byte) 253, 70
		};
		assertArrayEquals(expectedOut, clientOut.toByteArray());
	}

	@Test
	public void returnsEmptyWhenServerDoesNotSendMSSP() throws IOException {
		byte[] plain = "Hello, no telnet here\r\n".getBytes(StandardCharsets.UTF_8);
		Optional<MSSPInfo> result = MSSPScanner.readMSSP(new ByteArrayInputStream(plain), new ByteArrayOutputStream());
		assertTrue(result.isEmpty());
	}

	@Test
	public void determinesIconExtensionFromUrlAndContentType() {
		assertEquals("gif", MSSPScanner.extensionFromUrl(URI.create("https://example.org/assets/logo.GIF?v=2")));
		assertEquals("png", MSSPScanner.extensionFromUrl(URI.create("https://example.org/icon")));
		assertEquals("jpg", MSSPScanner.extensionFromContentType("image/jpeg; charset=binary"));
		assertEquals("bmp", MSSPScanner.extensionFromContentType("image/bmp"));
	}
}
