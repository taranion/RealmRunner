package org.prelle.realmrunner.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.prelle.mudevents.PipeEvent;
import org.prelle.mudevents.StartEvent;
import org.prelle.realmrunner.debug.PipeEventRecorder;

import de.log4j.mudclient.TestTerminal;

/**
 * Live integration test against the public MUDdown server at wss://muddown.com/ws.
 */
@Tag("live")
public class LiveMuddownServerTest {

	private static final URI MUDDOWN_URI = URI.create("wss://muddown.com/ws");

	@Test
	public void testConnectToMuddown() throws Exception {
		CountDownLatch serverEventLatch = new CountDownLatch(1);
		List<PipeEvent> terminalEvents = new CopyOnWriteArrayList<>();

		TestTerminal terminal = new TestTerminal() {
			@Override
			public List<PipeEvent> onReceiveFromRemote(PipeEvent event) {
				System.out.println("[Terminal] Received: " + event);
				if (!(event instanceof StartEvent)) {
					terminalEvents.add(event);
					serverEventLatch.countDown();
				}
				return List.of(event);
			}
		};

		MUDSessionUserInterface ui = new MUDSessionUserInterface() {
			@Override
			public TestTerminal getTerminal() {
				return terminal;
			}

			@Override
			public void indicateFeatureState(String feature, boolean state) {
				System.out.println("[UI] Feature " + feature + " = " + state);
			}

			@Override
			public void connectWithSession(MUDSession session) {
			}

			@Override
			public List<PipeEvent> onReceiveFromRemote(PipeEvent event) {
				System.out.println("[UI] Received: " + event);
				return List.of(event);
			}

			@Override
			public List<PipeEvent> onSendToRemote(PipeEvent event) {
				return List.of(event);
			}
		};

		MUDSession session = MUDSession.builder()
				.withTarget(MUDDOWN_URI)
				.withWorld("muddown_com")
				.withUserInterface(ui)
				.withWebsocketSubprotocol(WebsocketMUDConnection.SUBPROTOCOL_MUDDOWN)
				.build();

		try {
			MUDConnection conn = session.getConnection();
			assertInstanceOf(WebsocketMUDConnection.class, conn);
			WebsocketMUDConnection ws = (WebsocketMUDConnection) conn;

			System.out.println("Negotiated subprotocol: '" + ws.getNegotiatedSubprotocol() + "'");
			System.out.println("supportsMUDDown: " + ws.isSupportsMUDDown());
			System.out.println("supportsTelnet : " + ws.isSupportsTelnet());

			session.start();

			// Give the server a few seconds to send welcome, room, ready, and narrative envelopes
			boolean received = serverEventLatch.await(5, TimeUnit.SECONDS);
			if (!received) {
				System.out.println("No server events reached Terminal within 5 seconds.");
			}

			// Verify outbound command via ANSIEvent line sequence (same path as GhosttyTerminalView / tfInput / links)
			CountDownLatch ironGateLatch = new CountDownLatch(1);
			terminalEvents.clear();
			session.getPipeline().fireSend(new org.prelle.mudevents.ansi.ANSIEvent(new org.prelle.ansi.PrintableFragment("go north")));
			session.getPipeline().fireSend(new org.prelle.mudevents.ansi.ANSIEvent(new org.prelle.ansi.C0Fragment(org.prelle.ansi.C0Code.CR)));
			session.getPipeline().fireSend(new org.prelle.mudevents.ansi.ANSIEvent(new org.prelle.ansi.C0Fragment(org.prelle.ansi.C0Code.LF)));

			long deadline = System.currentTimeMillis() + 5000;
			boolean arrivedAtIronGate = false;
			while (System.currentTimeMillis() < deadline) {
				boolean found = terminalEvents.stream().anyMatch(e ->
						e instanceof org.prelle.realmrunner.mapper.MapUpdateEvent mu
								&& mu.getCurrentRoom() != null
								&& "iron-gate".equals(mu.getCurrentRoom().getId()));
				if (found) {
					arrivedAtIronGate = true;
					ironGateLatch.countDown();
					break;
				}
				Thread.sleep(100);
			}

			// Also verify UserTypedEvent (same path as EntitiesView action buttons)
			session.sendUserInput("examine gears");
			Thread.sleep(800);

			PipeEventRecorder recorder = session.getRecorder();
			List<PipeEventRecorder.Entry> serverEntries = recorder.getEntries().stream()
					.filter(e -> !(e.event() instanceof StartEvent))
					.toList();

			System.out.println("Recorded total events : " + recorder.getEntries().size());
			System.out.println("Recorded server events: " + serverEntries.size());
			recorder.getEntries().forEach(e -> System.out.println("  [Recorder] " + e));
			System.out.println("Server events reaching Terminal: " + terminalEvents.size());

			assertEquals(WebsocketMUDConnection.SUBPROTOCOL_MUDDOWN, ws.getNegotiatedSubprotocol(),
					"Server should negotiate 'muddown' WebSocket subprotocol");
			assertTrue(ws.isSupportsMUDDown(), "Connection should detect MUDdown support");
			assertFalse(ws.isSupportsTelnet(), "Connection should not treat MUDdown as Telnet");
			assertTrue(received, "Expected to receive at least one server event (beyond StartEvent) from wss://muddown.com/ws");
			assertTrue(arrivedAtIronGate, "Expected 'go north' to move session to iron-gate");
			assertFalse(serverEntries.isEmpty(), "Expected server events in pipeline recorder");

			var zone = session.getWorldMap().getZoneGraph("northkeep");
			var townSquare = zone != null ? zone.getRoom("town-square") : null;
			assertTrue(townSquare != null
					&& townSquare.getExit(org.prelle.realmrunner.mapper.graph.Direction.NORTH) != null
					&& "iron-gate".equals(townSquare.getExit(org.prelle.realmrunner.mapper.graph.Direction.NORTH).getToRoomId()),
					"Expected mapper to connect town-square NORTH -> iron-gate");
		} finally {
			session.close();
			System.out.println("MUDSession closed.");
		}
	}
}
