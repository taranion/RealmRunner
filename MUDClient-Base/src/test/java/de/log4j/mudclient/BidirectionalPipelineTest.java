package de.log4j.mudclient;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.prelle.mudevents.BinaryDataEvent;
import org.prelle.mudevents.MUDEventPipeline;
import org.prelle.mudevents.MUDEventProcessor;
import org.prelle.mudevents.PipeEvent;
import org.prelle.mudevents.StartEvent;
import org.prelle.mudevents.ansi.ANSIEvent;
import org.prelle.mudevents.ansi.ANSILayer;
import org.prelle.mudevents.game.UserTypedEvent;
import org.prelle.mudevents.telnet.MUDClientTelnet;
import org.prelle.realmrunner.network.MUDConnection;

public class BidirectionalPipelineTest {

	private static class MockMUDConnection extends MUDConnection {
		ByteArrayOutputStream outBytes = new ByteArrayOutputStream();
		boolean started = false;

		public MockMUDConnection() {
			this.supportsTelnet = true;
		}

		@Override
		public String getName() {
			return "MockConnection";
		}

		@Override
		public List<PipeEvent> onReceiveFromRemote(PipeEvent event) {
			return List.of(event);
		}

		@Override
		public List<PipeEvent> onSendToRemote(PipeEvent event) {
			if (event instanceof BinaryDataEvent bin) {
				try {
					outBytes.write(bin.getData());
				} catch (Exception e) {
					throw new RuntimeException(e);
				}
				return List.of();
			}
			return List.of(event);
		}

		@Override
		public void start() {
			started = true;
		}

		@Override
		public void close() {
		}
	}

	@Test
	public void testBidirectionalFlow() {
		MUDEventPipeline pipeline = new MUDEventPipeline("Test-Pipeline");
		MockMUDConnection connection = new MockMUDConnection();
		MUDClientTelnet telnet = new MUDClientTelnet();
		ANSILayer ansi = new ANSILayer();

		List<PipeEvent> receivedEvents = new ArrayList<>();
		MUDEventProcessor terminalReceiver = new MUDEventProcessor() {
			@Override
			public String getName() {
				return "TerminalReceiver";
			}

			@Override
			public List<PipeEvent> onReceiveFromRemote(PipeEvent event) {
				receivedEvents.add(event);
				return List.of(event);
			}

			@Override
			public List<PipeEvent> onSendToRemote(PipeEvent event) {
				return List.of(event);
			}
		};

		pipeline
			.then(connection)
			.then(telnet)
			.then(ansi)
			.then(terminalReceiver);

		// 1. Inbound StartEvent
		pipeline.fireReceive(new StartEvent());
		assertTrue(receivedEvents.stream().anyMatch(e -> e instanceof StartEvent));

		// 2. Inbound Server Text
		byte[] serverGreeting = "Welcome to GraphicMUD!\r\n".getBytes(StandardCharsets.UTF_8);
		pipeline.fireReceive(new BinaryDataEvent(serverGreeting));

		assertTrue(receivedEvents.stream().anyMatch(e -> e instanceof ANSIEvent));

		// 3. Outbound User Typing
		pipeline.fireSend(new UserTypedEvent("look"));

		String sentToServer = connection.outBytes.toString(StandardCharsets.UTF_8);
		assertEquals("look\r\n", sentToServer);
	}
}
