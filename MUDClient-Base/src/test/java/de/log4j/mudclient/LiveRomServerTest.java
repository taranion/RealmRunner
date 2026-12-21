package de.log4j.mudclient;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.prelle.ansi.PrintableFragment;
import org.prelle.mudevents.MUDEventProcessor;
import org.prelle.mudevents.PipeEvent;
import org.prelle.mudevents.ansi.ANSIEvent;
import org.prelle.realmrunner.network.MUDSession;
import org.prelle.realmrunner.network.MUDSessionUserInterface;
import org.prelle.terminal.TerminalEmulator;

@Tag("live")
public class LiveRomServerTest {

	@Test
	public void testConnectToRomMud() throws Exception {
		CountDownLatch textReceivedLatch = new CountDownLatch(1);
		List<PipeEvent> receivedEvents = new CopyOnWriteArrayList<>();
		StringBuilder receivedText = new StringBuilder();

		TestTerminal terminal = new TestTerminal() {
			@Override
			public List<PipeEvent> onReceiveFromRemote(PipeEvent event) {
				receivedEvents.add(event);
				if (event instanceof ANSIEvent ansi) {
					if (ansi.getFragment() instanceof PrintableFragment pf) {
						receivedText.append(pf.getText());
						textReceivedLatch.countDown();
					}
				}
				return List.of(event);
			}
		};

		MUDSessionUserInterface ui = new MUDSessionUserInterface() {
			@Override
			public TerminalEmulator getTerminal() {
				return terminal;
			}

			@Override
			public void indicateFeatureState(String feature, boolean state) {
			}

			@Override
			public void connectWithSession(MUDSession session) {
			}

			@Override
			public List<PipeEvent> onReceiveFromRemote(PipeEvent event) {
				return List.of(event);
			}

			@Override
			public List<PipeEvent> onSendToRemote(PipeEvent event) {
				return List.of(event);
			}
		};

		MUDSession session = MUDSession.builder()
				.withTarget(URI.create("telnet://rom.mud.de:4000"))
				.withWorld("rom_mud_de")
				.withUserInterface(ui)
				.build();

		try {
			System.out.println("Starting live MUDSession against rom.mud.de:4000...");
			session.start();

			// Wait up to 10 seconds for printable text from the server
			boolean received = textReceivedLatch.await(10, TimeUnit.SECONDS);

			System.out.println("Total events received: " + receivedEvents.size());
			System.out.println("Received Text:\n" + receivedText.toString());

			assertTrue(received, "Expected to receive printable ANSI text from rom.mud.de within 10 seconds");
			assertFalse(receivedText.isEmpty(), "Received text should not be empty");

			// Test sending user input outbound
			session.sendUserInput("hilfe");
			Thread.sleep(500);

		} finally {
			session.close();
			System.out.println("MUDSession closed.");
		}
	}
}
