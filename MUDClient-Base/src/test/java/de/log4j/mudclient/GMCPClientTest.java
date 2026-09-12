package de.log4j.mudclient;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.prelle.mud4j.gmcp.Char.Vitals;
import org.prelle.mud4j.gmcp.ClientMedia.ClientMediaPlay;
import org.prelle.mud4j.gmcp.Core.Hello;
import org.prelle.mud4j.gmcp.GMCPCommand;
import org.prelle.mud4j.gmcp.GMCPHandler;
import org.prelle.mud4j.gmcp.mudstandards.frame.FrameOpen;
import org.prelle.mud4j.gmcp.mudstandards.resources.ResourcesDefinition;
import org.prelle.mud4j.gmcp.mudstandards.resources.ResourcesUpdate;
import org.prelle.mudevents.BinaryDataEvent;
import org.prelle.mudevents.MUDEventPipeline;
import org.prelle.mudevents.MUDEventProcessor;
import org.prelle.mudevents.PipeEvent;
import org.prelle.mudevents.Resource;
import org.prelle.mudevents.ResourceDefinition;
import org.prelle.mudevents.ResourceDefinitionEvent;
import org.prelle.mudevents.ResourceUpdateEvent;
import org.prelle.mudevents.ansi.ANSILayer;
import org.prelle.mudevents.telnet.MUDClientTelnet;
import org.prelle.realmrunner.gmcp.GMCPClient;
import org.prelle.realmrunner.network.MUDConnection;
import org.prelle.telnet.option.CommunicationRole;
import org.prelle.telnet.parser.TelnetConstants;

public class GMCPClientTest implements TelnetConstants {

	private static class MockMUDConnection extends MUDConnection {
		ByteArrayOutputStream outBytes = new ByteArrayOutputStream();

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
		public void start() {}

		@Override
		public void close() {}
	}

	@BeforeAll
	public static void setup() {
		GMCPClient.registerDefaultPackages();
	}

	private static byte[] buildSubnegotiation(int optionCode, String payload) {
		byte[] payloadBytes = payload.getBytes(StandardCharsets.UTF_8);
		byte[] bytes = new byte[5 + payloadBytes.length];
		bytes[0] = (byte) IAC;
		bytes[1] = (byte) SB;
		bytes[2] = (byte) optionCode;
		System.arraycopy(payloadBytes, 0, bytes, 3, payloadBytes.length);
		bytes[bytes.length - 2] = (byte) IAC;
		bytes[bytes.length - 1] = (byte) SE;
		return bytes;
	}

	@Test
	public void testInboundGMCPDispatchingAndDomainEvents() {
		MUDEventPipeline pipeline = new MUDEventPipeline("GMCP-Inbound-Test");
		MockMUDConnection connection = new MockMUDConnection();
		GMCPHandler gmcpHandler = new GMCPHandler(CommunicationRole.CLIENT, "RealmRunnerTest", "1.0.0");
		MUDClientTelnet telnet = new MUDClientTelnet(gmcpHandler);
		GMCPClient gmcpClient = new GMCPClient();
		ANSILayer ansi = new ANSILayer();

		List<PipeEvent> downstreamEvents = new ArrayList<>();
		MUDEventProcessor downstreamCollector = new MUDEventProcessor() {
			@Override
			public String getName() { return "DownstreamCollector"; }
			@Override
			public List<PipeEvent> onReceiveFromRemote(PipeEvent event) {
				downstreamEvents.add(event);
				return List.of(event);
			}
			@Override
			public List<PipeEvent> onSendToRemote(PipeEvent event) { return List.of(event); }
		};

		pipeline
			.then(connection)
			.then(telnet)
			.then(gmcpClient)
			.then(ansi)
			.then(downstreamCollector);

		AtomicReference<Vitals> receivedVitals = new AtomicReference<>();
		AtomicReference<FrameOpen> receivedFrameOpen = new AtomicReference<>();
		AtomicReference<ClientMediaPlay> receivedMedia = new AtomicReference<>();
		List<GMCPCommand> globalReceived = new ArrayList<>();

		gmcpClient.registerListener(Vitals.class, receivedVitals::set);
		gmcpClient.registerListener(FrameOpen.class, receivedFrameOpen::set);
		gmcpClient.registerListener(ClientMediaPlay.class, receivedMedia::set);
		gmcpClient.registerGlobalListener(globalReceived::add);

		// 1. Send Char.Vitals subnegotiation
		byte[] vitalsMsg = buildSubnegotiation(GMCPHandler.CODE, "char.vitals {\"hp\":150,\"maxhp\":200,\"mp\":75,\"maxmp\":100}");
		pipeline.fireReceive(new BinaryDataEvent(vitalsMsg));

		assertNotNull(receivedVitals.get(), "Vitals should have been received");
		assertEquals(150.0, ((Number) receivedVitals.get().get("hp")).doubleValue());
		assertEquals(200.0, ((Number) receivedVitals.get().get("maxhp")).doubleValue());

		// 2. Send mudstd.frame.open subnegotiation
		byte[] frameMsg = buildSubnegotiation(GMCPHandler.CODE, "mudstd.frame.open {\"id\":\"minimap\",\"label\":\"Area Map\"}");
		pipeline.fireReceive(new BinaryDataEvent(frameMsg));

		assertNotNull(receivedFrameOpen.get(), "FrameOpen should have been received");
		assertEquals("minimap", receivedFrameOpen.get().getId());
		assertEquals("Area Map", receivedFrameOpen.get().getLabel());

		// 3. Send Client.Media.Play subnegotiation
		byte[] mediaMsg = buildSubnegotiation(GMCPHandler.CODE, "Client.Media.Play {\"name\":\"tavern_theme\",\"url\":\"https://example.com/audio/tavern.ogg\"}");
		pipeline.fireReceive(new BinaryDataEvent(mediaMsg));

		assertNotNull(receivedMedia.get(), "ClientMediaPlay should have been received");
		assertEquals("tavern_theme", receivedMedia.get().getName());
		assertEquals("https://example.com/audio/tavern.ogg", receivedMedia.get().getUrl());

		// 4. Send mudstd.resources.definitions subnegotiation
		byte[] rsrcDefMsg = buildSubnegotiation(GMCPHandler.CODE, "mudstd.resources.definitions [{\"id\":\"hp\",\"label\":\"Trefferpunkte\",\"abbrev\":\"TP\",\"color\":\"#ff0000\"},{\"id\":\"mana\",\"label\":\"Astralenergie\",\"abbrev\":\"AE\",\"color\":\"#0000ff\"}]");
		pipeline.fireReceive(new BinaryDataEvent(rsrcDefMsg));

		ResourceDefinitionEvent defEvent = downstreamEvents.stream()
			.filter(ResourceDefinitionEvent.class::isInstance)
			.map(ResourceDefinitionEvent.class::cast)
			.findFirst()
			.orElse(null);
		assertNotNull(defEvent, "ResourceDefinitionEvent should be produced downstream");
		assertEquals(2, defEvent.data().size());
		assertEquals("Trefferpunkte", defEvent.data().get(0).getName());
		assertEquals("TP", defEvent.data().get(0).getShortName());
		assertEquals("#ff0000", defEvent.data().get(0).getRgb());

		// 5. Send mudstd.resources.update subnegotiation
		byte[] rsrcUpdMsg = buildSubnegotiation(GMCPHandler.CODE, "mudstd.resources.update [{\"id\":\"hp\",\"max\":100,\"current\":85,\"blocked\":0,\"exhausted\":15},{\"id\":\"mana\",\"max\":50,\"current\":50,\"blocked\":0,\"exhausted\":0}]");
		pipeline.fireReceive(new BinaryDataEvent(rsrcUpdMsg));

		ResourceUpdateEvent updEvent = downstreamEvents.stream()
			.filter(ResourceUpdateEvent.class::isInstance)
			.map(ResourceUpdateEvent.class::cast)
			.findFirst()
			.orElse(null);
		assertNotNull(updEvent, "ResourceUpdateEvent should be produced downstream");
		Map<String, Resource> resources = updEvent.resources();
		assertNotNull(resources.get("hp"));
		assertEquals(100, resources.get("hp").getMax());
		assertEquals(85, resources.get("hp").getCurrent());
		assertEquals("Trefferpunkte", resources.get("hp").getName());
		assertEquals("TP", resources.get("hp").getShortName());
	}

	@Test
	public void testOutboundDomainEventsAndGMCPCommands() {
		MUDEventPipeline pipeline = new MUDEventPipeline("GMCP-Outbound-Test");
		MockMUDConnection connection = new MockMUDConnection();
		GMCPHandler gmcpHandler = new GMCPHandler(CommunicationRole.CLIENT, "RealmRunnerTest", "1.0.0");
		MUDClientTelnet telnet = new MUDClientTelnet(gmcpHandler);
		GMCPClient gmcpClient = new GMCPClient();
		ANSILayer ansi = new ANSILayer();

		pipeline
			.then(connection)
			.then(telnet)
			.then(gmcpClient)
			.then(ansi);

		// 1. Send Core.Hello via GMCPClient
		gmcpClient.send(new Hello("RealmRunner", "0.0.1"));

		byte[] sentBytes = connection.outBytes.toByteArray();
		assertTrue(sentBytes.length > 5, "Bytes should be sent out");
		assertEquals((byte) IAC, sentBytes[0]);
		assertEquals((byte) SB, sentBytes[1]);
		assertEquals((byte) GMCPHandler.CODE, sentBytes[2]);

		String payload = new String(sentBytes, 3, sentBytes.length - 5, StandardCharsets.UTF_8);
		assertTrue(payload.startsWith("core.hello") || payload.startsWith("Core.hello"), "Payload: " + payload);
		assertTrue(payload.contains("RealmRunner"), "Payload: " + payload);

		// 2. Request resources via GMCPClient
		connection.outBytes.reset();
		gmcpClient.requestResources();
		sentBytes = connection.outBytes.toByteArray();
		payload = new String(sentBytes, 3, sentBytes.length - 5, StandardCharsets.UTF_8);
		assertTrue(payload.startsWith("mudstd.resources.request"), "Payload should be request: " + payload);

		// 3. Fire outbound ResourceDefinitionEvent via pipeline
		connection.outBytes.reset();
		ResourceDefinition def = new ResourceDefinition("stamina", "Ausdauer", "AU", "#00ff00");
		pipeline.fireSend(new ResourceDefinitionEvent(List.of(def), new String[]{"stamina"}));
		sentBytes = connection.outBytes.toByteArray();
		payload = new String(sentBytes, 3, sentBytes.length - 5, StandardCharsets.UTF_8);
		assertTrue(payload.startsWith("mudstd.resources.definitions"), "Payload should be definitions: " + payload);
		assertTrue(payload.contains("stamina"), "Payload should contain stamina: " + payload);

		// 4. Fire outbound ResourceUpdateEvent via pipeline
		connection.outBytes.reset();
		Resource rsrc = new Resource("stamina", 100, 75, 5, 20);
		pipeline.fireSend(new ResourceUpdateEvent(Map.of("stamina", rsrc)));
		sentBytes = connection.outBytes.toByteArray();
		payload = new String(sentBytes, 3, sentBytes.length - 5, StandardCharsets.UTF_8);
		assertTrue(payload.startsWith("mudstd.resources.update"), "Payload should be update: " + payload);
		assertTrue(payload.contains("stamina"), "Payload should contain stamina: " + payload);
	}
}
