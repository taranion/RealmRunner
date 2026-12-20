package org.prelle.realmrunner.mapper;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.prelle.mud4j.gmcp.GMCPCommand;
import org.prelle.mud4j.gmcp.GMCPCommandEvent;
import org.prelle.mud4j.gmcp.Room.RoomInfo;
import org.prelle.mud4j.gmcp.nukefire.NukeFireMapLocal;
import org.prelle.mudevents.BinaryDataEvent;
import org.prelle.mudevents.MUDEventPipeline;
import org.prelle.mudevents.MUDEventProcessor;
import org.prelle.mudevents.PipeEvent;
import org.prelle.mudevents.game.UserTypedEvent;
import org.prelle.mudevents.telnet.TelnetCommandEvent;
import org.prelle.realmrunner.gmcp.GMCPClient;
import org.prelle.realmrunner.mapper.graph.Coord3D;
import org.prelle.realmrunner.mapper.graph.Direction;
import org.prelle.realmrunner.mapper.graph.MapGraph;
import org.prelle.realmrunner.mapper.graph.RoomNode;
import org.prelle.telnet.mud.MUDServerDataProtocol.MSDPSubscribeVariable;
import org.prelle.telnet.mud.MUDServerDataProtocol.MSDPVariablesEvent;

public class MUDMapperProcessorTest {

    private MUDMapperProcessor processor;

    @BeforeEach
    void setUp() {
        GMCPClient.registerDefaultPackages();
        processor = new MUDMapperProcessor();
    }

    @Test
    void testMovementCommandTracking() {
        // Outbound movement commands
        processor.onSendToRemote(new UserTypedEvent("n"));
        assertEquals(Direction.NORTH, processor.getPendingDirection());

        processor.onSendToRemote(new UserTypedEvent("east"));
        assertEquals(Direction.EAST, processor.getPendingDirection());

        processor.onSendToRemote(new UserTypedEvent("go south"));
        assertEquals(Direction.SOUTH, processor.getPendingDirection());

        processor.onSendToRemote(new UserTypedEvent("walk nw"));
        assertEquals(Direction.NORTHWEST, processor.getPendingDirection());

        // Non-movement command should not overwrite pendingDirection to OTHER
        processor.onSendToRemote(new UserTypedEvent("say hello world"));
        assertEquals(Direction.NORTHWEST, processor.getPendingDirection());
    }

    @Test
    void testInboundRoomInfoEmitsMapUpdateEvent() {
        RoomInfo info = new RoomInfo();
        info.setNum(35304);
        info.setName("Academy Grounds");
        info.setZone("academy");
        info.setExits(Map.of("e", 35305L, "w", 35303L));

        GMCPCommandEvent gce = new GMCPCommandEvent(null, info);
        List<PipeEvent> emitted = processor.onReceiveFromRemote(gce);

        assertEquals(2, emitted.size());
        assertSame(gce, emitted.get(0));
        assertTrue(emitted.get(1) instanceof MapUpdateEvent);

        MapUpdateEvent mapEv = (MapUpdateEvent) emitted.get(1);
        assertNotNull(mapEv.getActiveGraph());
        assertEquals("academy", mapEv.getActiveGraph().getZoneId());
        assertNotNull(mapEv.getCurrentRoom());
        assertEquals("35304", mapEv.getCurrentRoom().getId());
        assertEquals("Academy Grounds", mapEv.getCurrentRoom().getName());
        assertEquals(Coord3D.ZERO, mapEv.getCurrentRoom().getCoord());

        // Placeholders created for exits
        assertNotNull(mapEv.getActiveGraph().getRoom("35305"));
        assertEquals(new Coord3D(1, 0, 0), mapEv.getActiveGraph().getRoom("35305").getCoord());
    }

    @Test
    void testPendingDirectionRelativeRoomPlacement() {
        // 1. Initial Room
        RoomInfo room1 = new RoomInfo();
        room1.setNum(100);
        room1.setName("Town Square");
        room1.setZone("midgaard");
        processor.onReceiveFromRemote(new GMCPCommandEvent(null, room1));

        RoomNode node1 = processor.getActiveGraph().getRoom("100");
        assertEquals(Coord3D.ZERO, node1.getCoord());

        // 2. User walks North
        processor.onSendToRemote(new UserTypedEvent("n"));
        assertEquals(Direction.NORTH, processor.getPendingDirection());

        // 3. New room arrives without exits back or targets
        RoomInfo room2 = new RoomInfo();
        room2.setNum(101);
        room2.setName("North Gate");
        room2.setZone("midgaard");

        List<PipeEvent> emitted = processor.onReceiveFromRemote(new GMCPCommandEvent(null, room2));
        assertEquals(2, emitted.size());
        MapUpdateEvent mapEv = (MapUpdateEvent) emitted.get(1);

        // Verify room2 placed North of room1: y = -1
        RoomNode node2 = mapEv.getCurrentRoom();
        assertEquals("101", node2.getId());
        assertEquals(new Coord3D(0, -1, 0), node2.getCoord());
        assertEquals(Direction.NORTH, mapEv.getMovementDirection());
        assertNull(processor.getPendingDirection()); // reset after processing

        // Verify reciprocal exit links established
        assertNotNull(node1.getExit(Direction.NORTH));
        assertEquals("101", node1.getExit(Direction.NORTH).getToRoomId());
        assertNotNull(node2.getExit(Direction.SOUTH));
        assertEquals("100", node2.getExit(Direction.SOUTH).getToRoomId());
    }

    @Test
    void testInboundNukeFireMapEmitsMapUpdateEvent() {
        NukeFireMapLocal localMap = new NukeFireMapLocal();
        localMap.setCenter(3001);
        localMap.setZone(30);

        NukeFireMapLocal.Room r1 = new NukeFireMapLocal.Room();
        r1.setVnum(3001);
        r1.setName("Temple of Technology");
        r1.setZone(30);
        r1.setX(0);
        r1.setY(0);
        r1.setCurrent(true);

        NukeFireMapLocal.Room r2 = new NukeFireMapLocal.Room();
        r2.setVnum(3002);
        r2.setName("Training Center");
        r2.setZone(30);
        r2.setX(0);
        r2.setY(1);

        localMap.setRooms(List.of(r1, r2));

        List<PipeEvent> emitted = processor.onReceiveFromRemote(new GMCPCommandEvent(null, localMap));
        assertEquals(2, emitted.size());
        assertTrue(emitted.get(1) instanceof MapUpdateEvent);

        MapUpdateEvent mapEv = (MapUpdateEvent) emitted.get(1);
        assertEquals("30", mapEv.getActiveGraph().getZoneId());
        assertEquals("3001", mapEv.getCurrentRoom().getId());
        assertEquals(2, mapEv.getActiveGraph().size());
    }

    @Test
    void testPipelineIntegration() {
        MUDEventPipeline pipeline = new MUDEventPipeline("MapperTestPipeline");
        List<PipeEvent> capturedEvents = new ArrayList<>();

        MUDEventProcessor collector = new MUDEventProcessor() {
            @Override
            public String getName() {
                return "Collector";
            }

            @Override
            public List<PipeEvent> onReceiveFromRemote(PipeEvent event) {
                capturedEvents.add(event);
                return List.of(event);
            }

            @Override
            public List<PipeEvent> onSendToRemote(PipeEvent event) {
                return List.of(event);
            }
        };

        pipeline
            .then(processor)
            .then(collector);

        // 1. Send outbound move command
        pipeline.fireSend(new UserTypedEvent("e"));
        assertEquals(Direction.EAST, processor.getPendingDirection());

        // 2. Receive inbound RoomInfo
        RoomInfo room = new RoomInfo();
        room.setNum(500);
        room.setName("East Road");
        room.setZone("valley");

        pipeline.fireReceive(new GMCPCommandEvent(null, room));

        // Downstream collector should have received both the GMCPCommandEvent and MapUpdateEvent
        assertTrue(capturedEvents.stream().anyMatch(e -> e instanceof GMCPCommandEvent));
        assertTrue(capturedEvents.stream().anyMatch(e -> e instanceof MapUpdateEvent));

        MapUpdateEvent update = (MapUpdateEvent) capturedEvents.stream()
                .filter(e -> e instanceof MapUpdateEvent)
                .findFirst()
                .orElseThrow();

        assertEquals("500", update.getCurrentRoom().getId());
        assertEquals("valley", update.getActiveGraph().getZoneId());
    }

    @Test
    void testMSDPVariablesEventSubscribesRoomVariables() {
        MUDEventPipeline pipeline = new MUDEventPipeline("MSDPTestPipeline");
        List<PipeEvent> sentToRemoteEvents = new ArrayList<>();

        MUDEventProcessor upstreamMock = new MUDEventProcessor() {
            @Override
            public String getName() {
                return "TelnetMock";
            }

            @Override
            public List<PipeEvent> onReceiveFromRemote(PipeEvent event) {
                return List.of(event);
            }

            @Override
            public List<PipeEvent> onSendToRemote(PipeEvent event) {
                sentToRemoteEvents.add(event);
                return List.of(event);
            }
        };

        pipeline
            .then(upstreamMock)
            .then(processor);

        // Simulate server sending MSDPVariablesEvent wrapped in TelnetCommandEvent
        Map<String, Object> msdpData = Map.of(
            "REPORTABLE_VARIABLES", List.of(
                "CHARACTER_NAME", "SERVER_ID", "ROOM", "ROOM_EXITS",
                "ROOM_NAME", "ROOM_VNUM", "WORLD_TIME", "UTF_8"
            )
        );

        TelnetCommandEvent inboundEvent = new TelnetCommandEvent(new MSDPVariablesEvent(msdpData));
        pipeline.fireReceive(inboundEvent);

        // Verify upstream received an outbound TelnetCommandEvent wrapping MSDPSubscribeVariable
        assertEquals(1, sentToRemoteEvents.size(), "Upstream should receive 1 subscribe command");
        assertTrue(sentToRemoteEvents.get(0) instanceof TelnetCommandEvent);
        TelnetCommandEvent cmd = (TelnetCommandEvent) sentToRemoteEvents.get(0);
        assertTrue(cmd.getWrapped() instanceof MSDPSubscribeVariable);

        MSDPSubscribeVariable sub = (MSDPSubscribeVariable) cmd.getWrapped();
        List<String> subscribed = sub.getVariables();
        assertEquals(List.of("ROOM", "ROOM_EXITS", "ROOM_NAME", "ROOM_VNUM"), subscribed);
        assertEquals(Set.of("ROOM", "ROOM_EXITS", "ROOM_NAME", "ROOM_VNUM"), processor.getSubscribedMSDPVariables());

        // Firing same event again should not emit another subscription (deduplication)
        pipeline.fireReceive(inboundEvent);
        assertEquals(1, sentToRemoteEvents.size(), "Duplicate variables should not trigger re-subscription");
    }

    @Test
    void testMSDPMultipleVariablesCoalescing() {
        MUDEventPipeline pipeline = new MUDEventPipeline("MSDPRoomPipeline");
        List<MapUpdateEvent> emittedUpdates = new ArrayList<>();

        MUDEventProcessor collector = new MUDEventProcessor() {
            @Override
            public String getName() {
                return "Collector";
            }

            @Override
            public List<PipeEvent> onReceiveFromRemote(PipeEvent event) {
                if (event instanceof MapUpdateEvent update) {
                    emittedUpdates.add(update);
                }
                return List.of(event);
            }
        };

        pipeline
            .then(processor)
            .then(collector);

        // 1. Send movement command East
        pipeline.fireSend(new UserTypedEvent("e"));
        assertEquals(Direction.EAST, processor.getPendingDirection());

        // 2. Simulate the exact sequence of MSDP events from Aardwolf / TekAngeles:
        // Event 1: ROOM_EXITS
        pipeline.fireReceive(new TelnetCommandEvent(new MSDPVariablesEvent(Map.of(
            "ROOM_EXITS", "north=3007 east=3011 south=3014 west=3001"
        ))));

        // Event 2: ROOM_NAME
        pipeline.fireReceive(new TelnetCommandEvent(new MSDPVariablesEvent(Map.of(
            "ROOM_NAME", "Technology Square"
        ))));

        // Event 3: ROOM_VNUM
        pipeline.fireReceive(new TelnetCommandEvent(new MSDPVariablesEvent(Map.of(
            "ROOM_VNUM", "3010"
        ))));

        // Event 4: ROOM table with zone / area / terrain and direction keys
        pipeline.fireReceive(new TelnetCommandEvent(new MSDPVariablesEvent(Map.of(
            "VNUM", "3010",
            "NAME", "Technology Square",
            "AREA", "Tek Angeles",
            "TERRAIN", "Inside",
            "n", "3007",
            "e", "3011",
            "s", "3014",
            "w", "3001"
        ))));

        // While accumulating MSDP events, no MapUpdateEvent should be emitted prematurely
        assertEquals(0, emittedUpdates.size(), "Should coalesce MSDP events without premature commits");

        // 3. Game text / prompt arrives (BinaryDataEvent) -> triggers immediate flush
        pipeline.fireReceive(new BinaryDataEvent(new byte[] { 'O', 'K', '\n' }));

        // Now exactly 1 MapUpdateEvent should have been emitted
        assertEquals(1, emittedUpdates.size(), "Should have emitted exactly 1 coalesced MapUpdateEvent");

        MapUpdateEvent update = emittedUpdates.get(0);
        assertNotNull(update.getCurrentRoom());
        assertEquals("3010", update.getCurrentRoom().getId());
        assertEquals("Technology Square", update.getCurrentRoom().getName());
        assertEquals("Tek Angeles", update.getActiveGraph().getZoneId());
        assertEquals(Direction.EAST, update.getMovementDirection());

        // Verify exits
        RoomNode room = update.getCurrentRoom();
        assertNotNull(room.getExit(Direction.NORTH));
        assertEquals("3007", room.getExit(Direction.NORTH).getToRoomId());
        assertNotNull(room.getExit(Direction.EAST));
        assertEquals("3011", room.getExit(Direction.EAST).getToRoomId());
        assertNotNull(room.getExit(Direction.SOUTH));
        assertEquals("3014", room.getExit(Direction.SOUTH).getToRoomId());
        assertNotNull(room.getExit(Direction.WEST));
        assertEquals("3001", room.getExit(Direction.WEST).getToRoomId());

        // Verify placeholders for neighbors exist
        assertNotNull(update.getActiveGraph().getRoom("3007"));
        assertNotNull(update.getActiveGraph().getRoom("3011"));
        assertNotNull(update.getActiveGraph().getRoom("3014"));
        assertNotNull(update.getActiveGraph().getRoom("3001"));
    }

    @Test
    void testMSDPAsyncDebounceFlush() throws Exception {
        MUDEventPipeline pipeline = new MUDEventPipeline("MSDPAsyncPipeline");
        List<MapUpdateEvent> emittedUpdates = new ArrayList<>();

        MUDEventProcessor collector = new MUDEventProcessor() {
            @Override
            public String getName() {
                return "Collector";
            }

            @Override
            public List<PipeEvent> onReceiveFromRemote(PipeEvent event) {
                if (event instanceof MapUpdateEvent update) {
                    emittedUpdates.add(update);
                }
                return List.of(event);
            }
        };

        pipeline
            .then(processor)
            .then(collector);

        // Send MSDP variables without any following text/prompt
        pipeline.fireReceive(new TelnetCommandEvent(new MSDPVariablesEvent(Map.of(
            "ROOM_VNUM", "2000",
            "ROOM_NAME", "Silent Sanctuary",
            "ROOM_AREA", "Temple"
        ))));

        assertEquals(0, emittedUpdates.size(), "Should not emit immediately before debounce window");

        // Wait for async debounce timer (30ms debounce + grace period)
        Thread.sleep(80);

        assertEquals(1, emittedUpdates.size(), "Debounce timer should have flushed draft");
        assertEquals("2000", emittedUpdates.get(0).getCurrentRoom().getId());
        assertEquals("Silent Sanctuary", emittedUpdates.get(0).getCurrentRoom().getName());
        assertEquals("Temple", emittedUpdates.get(0).getActiveGraph().getZoneId());
    }

    @Test
    void testMMPMapLoadingViaRoomInfo() throws Exception {
        java.nio.file.Path tempMmp = java.nio.file.Files.createTempFile("zone_mmp", ".xml");
        String mmpXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <map>
               <rooms>
                  <room environment="outdoor" id="1001001" title="Garden Path">
                     <coord x="5" y="5" z="0"/>
                     <exit direction="north" target="1001002"/>
                  </room>
                  <room environment="indoor" id="1001002" title="Cottage Porch">
                     <coord x="5" y="4" z="0"/>
                     <exit direction="south" target="1001001"/>
                  </room>
               </rooms>
            </map>
            """;
        java.nio.file.Files.writeString(tempMmp, mmpXml);

        MUDEventPipeline pipeline = new MUDEventPipeline("MMPTestPipeline");
        List<MapUpdateEvent> emittedUpdates = new ArrayList<>();

        MUDEventProcessor collector = new MUDEventProcessor() {
            @Override
            public String getName() {
                return "Collector";
            }

            @Override
            public List<PipeEvent> onReceiveFromRemote(PipeEvent event) {
                if (event instanceof MapUpdateEvent update) {
                    emittedUpdates.add(update);
                }
                return List.of(event);
            }
        };

        pipeline
            .then(processor)
            .then(collector);

        RoomInfo roomInfo = new RoomInfo();
        roomInfo.setNum(1001001);
        roomInfo.setName("Garden Path");
        roomInfo.setZone("cottage_zone");
        roomInfo.setMap(tempMmp.toUri().toString());

        pipeline.fireReceive(new GMCPCommandEvent(null, roomInfo));

        // Initial RoomInfo MapUpdateEvent should be emitted
        assertFalse(emittedUpdates.isEmpty());

        // Wait brief moment for file async processing
        Thread.sleep(50);

        MapGraph graph = processor.getWorldMap().getZoneGraph("cottage_zone");
        assertNotNull(graph);
        assertEquals(2, graph.size());

        RoomNode porch = graph.getRoom("1001002");
        assertNotNull(porch);
        assertEquals("Cottage Porch", porch.getName());
        assertEquals(new Coord3D(5, 4, 0), porch.getCoord());
        assertEquals("indoor", porch.getTerrain());

        java.nio.file.Files.deleteIfExists(tempMmp);
    }

    @Test
    void testNormalizeMmpUrl() {
        // IRE style: URL without scheme, followed by room coordinates
        assertEquals("https://www.starmourn.com/irex/maps/clientmap.php?map=124&building=0&level=0",
                MUDMapperProcessor.normalizeMmpUrl("www.starmourn.com/irex/maps/clientmap.php?map=124&building=0&level=0 8 5"));
        assertEquals("http://example.org/map.xml", MUDMapperProcessor.normalizeMmpUrl("  http://example.org/map.xml  "));
        assertEquals("https://example.org/map.xml", MUDMapperProcessor.normalizeMmpUrl("//example.org/map.xml"));
        assertEquals("file:///tmp/map.xml", MUDMapperProcessor.normalizeMmpUrl("file:///tmp/map.xml"));
        assertEquals("/tmp/map.xml", MUDMapperProcessor.normalizeMmpUrl("/tmp/map.xml 1 2"));
        assertNull(MUDMapperProcessor.normalizeMmpUrl("   "));
        assertNull(MUDMapperProcessor.normalizeMmpUrl(null));
    }

    private static final String MINI_MMP = """
        <?xml version="1.0"?>
        <map>
        <areas><area id="7" name="Testville" /></areas>
        <rooms>
           <room id="70" area="7" title="Square" environment="1"><coord x="0" y="0" z="0" /><exit direction="north" target="71" /></room>
           <room id="71" area="7" title="Gate" environment="1"><coord x="0" y="1" z="0" /><exit direction="south" target="70" /></room>
        </rooms>
        <environments><environment id="1" name="urban" color="116" htmlcolor="#87d7d7" /></environments>
        </map>
        """;

    @Test
    void testClientMapLoadsMMP() throws Exception {
        java.nio.file.Path tempMmp = java.nio.file.Files.createTempFile("client_map", ".xml");
        try {
            java.nio.file.Files.writeString(tempMmp, MINI_MMP);
            MUDEventPipeline pipeline = new MUDEventPipeline("ClientMapPipeline");
            pipeline.then(processor);

            pipeline.fireReceive(new GMCPCommandEvent(null,
                    new org.prelle.mud4j.gmcp.Client.Map(tempMmp.toUri().toString())));

            MapGraph graph = processor.getWorldMap().getZoneGraph("Testville");
            assertNotNull(graph);
            assertEquals(2, graph.size());
            assertEquals("Testville", processor.getWorldMap().getZoneForArea("7"));
        } finally {
            java.nio.file.Files.deleteIfExists(tempMmp);
        }
    }

    @Test
    void testFailedMapUrlIsNotRetried() throws Exception {
        java.nio.file.Path tempMap = java.nio.file.Files.createTempFile("web_map", ".xml");
        try {
            // IRE Room.Info "map" points to a web page, not to an MMP document
            java.nio.file.Files.writeString(tempMap, "<!DOCTYPE html><html><body>map</body></html>");
            MUDEventPipeline pipeline = new MUDEventPipeline("FailedMapPipeline");
            pipeline.then(processor);

            RoomInfo roomInfo = new RoomInfo();
            roomInfo.setNum(70);
            roomInfo.setName("Square");
            roomInfo.setZone("Testville");
            roomInfo.setMap(tempMap.toUri() + " 8 5");
            pipeline.fireReceive(new GMCPCommandEvent(null, roomInfo));
            assertEquals(1, processor.getWorldMap().getZoneGraph("Testville").size());

            // Even if the URL would deliver a map now, it is not requested again
            java.nio.file.Files.writeString(tempMap, MINI_MMP);
            pipeline.fireReceive(new GMCPCommandEvent(null, roomInfo));
            assertEquals(1, processor.getWorldMap().getZoneGraph("Testville").size());
            assertNull(processor.getWorldMap().getZoneForArea("7"));
        } finally {
            java.nio.file.Files.deleteIfExists(tempMap);
        }
    }
}
