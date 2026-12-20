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
import org.prelle.realmrunner.media.MediaType;
import org.prelle.realmrunner.media.PlayMediaEvent;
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
import org.prelle.mudevents.game.ChannelDefinitionsEvent;
import org.prelle.mudevents.game.ChannelMessageEvent;
import org.prelle.mudevents.game.ChannelType;
import org.prelle.mudevents.game.EntityListAddEvent;
import org.prelle.mudevents.game.EntityListEvent;
import org.prelle.mudevents.game.EntityListRemoveEvent;
import org.prelle.mudevents.game.EntityListScope;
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
		PlayMediaEvent playEvent = downstreamEvents.stream()
			.filter(PlayMediaEvent.class::isInstance)
			.map(PlayMediaEvent.class::cast)
			.findFirst().orElse(null);
		assertNotNull(playEvent, "Client.Media.Play should have been converted to PlayMediaEvent");
		assertEquals("tavern_theme", playEvent.name());
		assertEquals("https://example.com/audio/tavern.ogg", playEvent.url());
		assertEquals(MediaType.SOUND, playEvent.type());
		assertEquals(PlayMediaEvent.DEFAULT_VOLUME, playEvent.volume());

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

		// 6. Send comm.definitions subnegotiation
		byte[] commDefsMsg = buildSubnegotiation(GMCPHandler.CODE, "comm.definitions [{\"chan\":\"ooc\",\"label\":\"Out of Character\",\"type\":\"ooc\",\"color\":\"#00ff00\",\"colorANSI\":2},{\"chan\":\"chat\",\"label\":\"Plaudern\",\"type\":\"ic\",\"color\":\"#00ffff\",\"colorANSI\":6}]");
		pipeline.fireReceive(new BinaryDataEvent(commDefsMsg));

		ChannelDefinitionsEvent chanDefsEvent = downstreamEvents.stream()
			.filter(ChannelDefinitionsEvent.class::isInstance)
			.map(ChannelDefinitionsEvent.class::cast)
			.findFirst()
			.orElse(null);
		assertNotNull(chanDefsEvent, "ChannelDefinitionsEvent should be produced downstream");
		assertEquals(2, chanDefsEvent.channels().size());
		assertEquals("ooc", chanDefsEvent.channels().get(0).id());
		assertEquals("Out of Character", chanDefsEvent.channels().get(0).name());
		assertEquals(ChannelType.OOC, chanDefsEvent.channels().get(0).type());
		assertEquals("#00ff00", chanDefsEvent.channels().get(0).colorRGB());
		assertEquals(2, chanDefsEvent.channels().get(0).colorANSI());

		assertEquals("chat", chanDefsEvent.channels().get(1).id());
		assertEquals("Plaudern", chanDefsEvent.channels().get(1).name());
		assertEquals(ChannelType.IC, chanDefsEvent.channels().get(1).type());

		// 7. Send comm.channel subnegotiation
		byte[] commChanMsg = buildSubnegotiation(GMCPHandler.CODE, "comm.channel {\"chan\":\"ooc\",\"player\":\"Valares\",\"msg\":\"Hello everyone!\"}");
		pipeline.fireReceive(new BinaryDataEvent(commChanMsg));

		ChannelMessageEvent chanMsgEvent = downstreamEvents.stream()
			.filter(ChannelMessageEvent.class::isInstance)
			.map(ChannelMessageEvent.class::cast)
			.findFirst()
			.orElse(null);
		assertNotNull(chanMsgEvent, "ChannelMessageEvent should be produced downstream");
		assertEquals("ooc", chanMsgEvent.channelId());
		assertEquals("Valares", chanMsgEvent.sender());
		assertEquals("Hello everyone!", chanMsgEvent.message());

		// 8. Send mudstd.room.entities subnegotiation
		byte[] roomEntitiesMsg = buildSubnegotiation(GMCPHandler.CODE, "mudstd.room.entities [{\"name\":\"Rusty\",\"icon_url\":\"http://test/rusty.png\",\"type\":\"mobile\",\"actions\":[{\"name\":\"Attack\",\"command\":\"attack rusty\",\"emoji\":\"⚔️\"}]}]");
		pipeline.fireReceive(new BinaryDataEvent(roomEntitiesMsg));

		EntityListEvent roomEntEvent = downstreamEvents.stream()
			.filter(EntityListEvent.class::isInstance)
			.map(EntityListEvent.class::cast)
			.filter(e -> e.scope() == EntityListScope.ROOM)
			.findFirst()
			.orElse(null);
		assertNotNull(roomEntEvent, "EntityListEvent for ROOM should be produced downstream");
		assertEquals(1, roomEntEvent.entities().size());
		assertEquals("Rusty", roomEntEvent.entities().get(0).name());
		assertEquals("mobile", roomEntEvent.entities().get(0).type());
		assertEquals(1, roomEntEvent.entities().get(0).actions().size());
		assertEquals("Attack", roomEntEvent.entities().get(0).actions().get(0).name());

		// 9. Send char.items.list subnegotiation
		byte[] itemsListMsg = buildSubnegotiation(GMCPHandler.CODE, "char.items.list {\"location\":\"inv\",\"items\":[{\"id\":\"101\",\"name\":\"iron dagger\",\"icon_url\":\"http://test/dagger.png\",\"type\":\"item\",\"actions\":[{\"name\":\"Wield\",\"command\":\"wield dagger\"}]}]}");
		pipeline.fireReceive(new BinaryDataEvent(itemsListMsg));

		EntityListEvent invEntEvent = downstreamEvents.stream()
			.filter(EntityListEvent.class::isInstance)
			.map(EntityListEvent.class::cast)
			.filter(e -> e.scope() == EntityListScope.INVENTORY)
			.findFirst()
			.orElse(null);
		assertNotNull(invEntEvent, "EntityListEvent for INVENTORY should be produced downstream");
		assertEquals(1, invEntEvent.entities().size());
		assertEquals("101", invEntEvent.entities().get(0).id());
		assertEquals("iron dagger", invEntEvent.entities().get(0).name());

		// 10. Send char.items.add subnegotiation
		byte[] itemsAddMsg = buildSubnegotiation(GMCPHandler.CODE, "char.items.add {\"location\":\"inv\",\"item\":{\"id\":\"102\",\"name\":\"gold ring\",\"icon_url\":\"http://test/ring.png\",\"type\":\"item\"}}");
		pipeline.fireReceive(new BinaryDataEvent(itemsAddMsg));

		EntityListAddEvent invAddEvent = downstreamEvents.stream()
			.filter(EntityListAddEvent.class::isInstance)
			.map(EntityListAddEvent.class::cast)
			.findFirst()
			.orElse(null);
		assertNotNull(invAddEvent, "EntityListAddEvent should be produced downstream");
		assertEquals(EntityListScope.INVENTORY, invAddEvent.scope());
		assertEquals("102", invAddEvent.item().id());
		assertEquals("gold ring", invAddEvent.item().name());

		// 11. Send char.items.remove subnegotiation
		byte[] itemsRemMsg = buildSubnegotiation(GMCPHandler.CODE, "char.items.remove {\"location\":\"inv\",\"item\":{\"id\":\"101\",\"name\":\"iron dagger\"}}");
		pipeline.fireReceive(new BinaryDataEvent(itemsRemMsg));

		EntityListRemoveEvent invRemEvent = downstreamEvents.stream()
			.filter(EntityListRemoveEvent.class::isInstance)
			.map(EntityListRemoveEvent.class::cast)
			.findFirst()
			.orElse(null);
		assertNotNull(invRemEvent, "EntityListRemoveEvent should be produced downstream");
		assertEquals(EntityListScope.INVENTORY, invRemEvent.scope());
		assertEquals("101", invRemEvent.id());
		assertEquals("iron dagger", invRemEvent.name());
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

	@Test
	public void testAardwolfGMCPCommands() {
		// 1. Room.Info with string details, outside, coord with cont
		String roomJson = "{ \"num\": 35304, \"name\": \"Pathway around the academy\", \"zone\": \"academy\", \"racebonus\" : 0, \"terrain\": \"field\",  \"mapterrain\": \"\", \"outside\" : 1, \"details\": \"\", \"exits\": { \"e\": 35305, \"w\": 35303 }, \"coord\": { \"id\": 0, \"x\": 30, \"y\": 20, \"cont\": 0 } }";
		GMCPCommand roomCmd = org.prelle.mud4j.gmcp.GMCPManager.decode("room.info", roomJson);
		assertNotNull(roomCmd, "room.info must decode");
		assertTrue(roomCmd instanceof org.prelle.mud4j.gmcp.Room.RoomInfo);
		org.prelle.mud4j.gmcp.Room.RoomInfo room = (org.prelle.mud4j.gmcp.Room.RoomInfo) roomCmd;
		assertEquals(35304, room.getNum());
		assertEquals("Pathway around the academy", room.getName());
		assertEquals("academy", room.getZone());
		assertEquals("field", room.getTerrain());
		assertEquals(1, room.getOutside());
		assertNotNull(room.getCoord());
		assertEquals(30, room.getCoord().getX());
		assertEquals(20, room.getCoord().getY());
		assertEquals(0, room.getCoord().getCont());
		assertNotNull(room.getExits());
		assertEquals(35305L, room.getExits().get("e"));
		assertEquals(35303L, room.getExits().get("w"));
		assertNotNull(room.getDetails());
		assertTrue(room.getDetails().isEmpty());

		// 2. Char.Vitals
		String vitalsJson = "{ \"hp\": 184, \"mana\": 112, \"moves\": 550 }";
		GMCPCommand vitalsCmd = org.prelle.mud4j.gmcp.GMCPManager.decode("char.vitals", vitalsJson);
		assertNotNull(vitalsCmd);
		assertTrue(vitalsCmd instanceof Vitals);
		Vitals vitals = (Vitals) vitalsCmd;
		assertEquals(184.0, ((Number) vitals.get("hp")).doubleValue());

		// 3. Char.Stats
		String statsJson = "{ \"str\": 27, \"int\": 13, \"wis\": 14, \"dex\": 15, \"con\": 16, \"luck\": 12, \"hr\": 37, \"dr\": 28, \"saves\": 0 }";
		GMCPCommand statsCmd = org.prelle.mud4j.gmcp.GMCPManager.decode("char.stats", statsJson);
		assertNotNull(statsCmd);
		assertTrue(statsCmd instanceof org.prelle.mud4j.gmcp.Char.Stats);
		org.prelle.mud4j.gmcp.Char.Stats stats = (org.prelle.mud4j.gmcp.Char.Stats) statsCmd;
		assertEquals(27, stats.get("str"));

		// 4. Char.MaxStats
		String maxstatsJson = "{ \"maxhp\": 184, \"maxmana\": 112, \"maxmoves\": 550, \"maxstr\": 20, \"maxint\": 13, \"maxwis\": 14, \"maxdex\": 14, \"maxcon\": 16, \"maxluck\": 12 }";
		GMCPCommand maxstatsCmd = org.prelle.mud4j.gmcp.GMCPManager.decode("char.maxstats", maxstatsJson);
		assertNotNull(maxstatsCmd);
		assertTrue(maxstatsCmd instanceof org.prelle.mud4j.gmcp.Char.MaxStats);
		org.prelle.mud4j.gmcp.Char.MaxStats maxstats = (org.prelle.mud4j.gmcp.Char.MaxStats) maxstatsCmd;
		assertEquals(184, maxstats.get("maxhp"));

		// 5. Comm.Channel
		String commJson = "{ \"chan\": \"newbie\", \"msg\": \"Hello world\", \"player\": \"Kroz\" }";
		GMCPCommand commCmd = org.prelle.mud4j.gmcp.GMCPManager.decode("comm.channel", commJson);
		assertNotNull(commCmd);
		assertTrue(commCmd instanceof org.prelle.mud4j.gmcp.Comm.AardwolfChannel);
		org.prelle.mud4j.gmcp.Comm.AardwolfChannel comm = (org.prelle.mud4j.gmcp.Comm.AardwolfChannel) commCmd;
		assertEquals("newbie", comm.getChan());
		assertEquals("Kroz", comm.getPlayer());
	}
}
