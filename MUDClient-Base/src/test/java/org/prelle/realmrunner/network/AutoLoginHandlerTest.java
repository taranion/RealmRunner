package org.prelle.realmrunner.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.prelle.mud4j.gmcp.CharLogin.CharLoginPackage.AuthType;
import org.prelle.mud4j.gmcp.CharLogin.LoginCredentials;
import org.prelle.mud4j.gmcp.CharLogin.LoginDefault;
import org.prelle.mud4j.gmcp.GMCPCommand;
import org.prelle.realmrunner.gmcp.GMCPClient;

public class AutoLoginHandlerTest {

	@Test
	public void usesGmcpCharLoginWhenOffered() throws Exception {
		List<GMCPCommand> sentGmcp = new CopyOnWriteArrayList<>();
		List<String> sentLines = new CopyOnWriteArrayList<>();
		GMCPClient gmcp = new GMCPClient() {
			@Override
			public void send(GMCPCommand command) {
				sentGmcp.add(command);
			}
		};

		WorldAccount acc = new WorldAccount("hero", "secret", Instant.now());
		AutoLoginHandler handler = new AutoLoginHandler(acc, gmcp, sentLines::add, 200, 200);
		try {
			handler.start();
			gmcp.dispatch(new LoginDefault(AuthType.PASSWORD));

			assertEquals(1, sentGmcp.size());
			LoginCredentials creds = (LoginCredentials) sentGmcp.getFirst();
			assertEquals("hero", creds.getAccount());
			assertEquals("secret", creds.getPassword());

			// Wait past fallback window to verify fallback does not fire
			Thread.sleep(350);
			assertTrue(sentLines.isEmpty(), "Fallback lines must not be sent after GMCP login");
		} finally {
			handler.close();
		}
	}

	@Test
	public void fallsBackToDelayedLoginAndPassword() throws Exception {
		List<String> sentLines = new CopyOnWriteArrayList<>();
		CountDownLatch bothSent = new CountDownLatch(2);
		WorldAccount acc = new WorldAccount("hero", "secret", null);
		AutoLoginHandler handler = new AutoLoginHandler(acc, null, line -> {
			sentLines.add(line);
			bothSent.countDown();
		}, 60, 60);
		try {
			handler.start();
			assertTrue(bothSent.await(2, TimeUnit.SECONDS), "Expected login and password to be sent");
			assertEquals(List.of("hero", "secret"), sentLines);
		} finally {
			handler.close();
		}
	}

	@Test
	public void closeCancelsPendingFallback() throws Exception {
		List<String> sentLines = new CopyOnWriteArrayList<>();
		WorldAccount acc = new WorldAccount("hero", "secret", null);
		AutoLoginHandler handler = new AutoLoginHandler(acc, null, sentLines::add, 150, 150);
		handler.start();
		handler.close();
		Thread.sleep(300);
		assertTrue(sentLines.isEmpty(), "Cancelled handler must not send credentials");
	}

}
