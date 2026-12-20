package org.prelle.realmrunner.mapper.graph;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.prelle.mud4j.gmcp.Room.RoomInfo;
import org.prelle.realmrunner.mapper.MUDMapperProcessor;
import org.prelle.realmrunner.mapper.graph.TerrainPalette.TerrainDefinition;

import com.google.gson.Gson;

/**
 * Round-trip and fault-tolerance tests for {@link WorldMapPersistence}.
 */
public class WorldMapPersistenceTest {

    @TempDir
    Path tempDir;

    @Test
    void testFullRoundTripPreservesAllDomainFieldsAndDropsTransients() throws IOException {
        WorldMap original = new WorldMap();
        original.getTerrainPalette().putDefinition(
                new TerrainDefinition("inside", "Indoors", "#abb2bf", "https://example.test/in.png"));
        original.setCurrentZoneId("30");

        MapGraph z30 = original.getOrCreateZoneGraph("30");
        z30.setZoneAnchor(new Coord3D(30, 20, 0));
        z30.setServerYSign(1);
        z30.setServerYSignKnown(true);

        RoomNode r3027 = new RoomNode("3027", "Entrance Hall", new Coord3D(0, 0, 0));
        r3027.setZone("30");
        r3027.setTerrain("inside");
        r3027.setVisited(true);
        r3027.setCurrent(true);       // transient
        r3027.setRoute(true);         // transient
        r3027.setDestination(true);   // transient
        r3027.setAttribute(WorldMapPersistence.ATTR_AUTHORITATIVE_EXITS, Boolean.TRUE);
        r3027.setAttribute("note", "Guild entrance");
        r3027.setAttribute(RoomOccupant.ATTRIBUTE, List.of(
                new RoomOccupant("Guard", RoomOccupant.Kind.CREATURE, false))); // transient
        r3027.addAlias("guild/entrance");

        ExitLink eEast = new ExitLink("3027", "3028", Direction.EAST);
        eEast.setDoorState(DoorState.LOCKED);
        eEast.setBidirectional(false);
        eEast.setOneWay(true);
        eEast.setWeight(3);
        eEast.setRoute(true); // transient
        r3027.addExit(eEast);
        r3027.addExit(ExitLink.stub("3027", Direction.WEST));

        ExitLink custom = new ExitLink("3027", "3099", Direction.OTHER);
        custom.setCustomCommand("enter portal");
        custom.setInferred(true);
        r3027.addExit(custom);

        RoomNode r3028 = new RoomNode("3028", null, new Coord3D(3, 1, 0)); // intentionally misaligned
        r3028.setZone("30");
        r3028.setVisited(false);

        z30.upsertRoom(r3027);
        z30.upsertRoom(r3028);
        z30.setCurrentRoom("3027");

        // Second zone with special characters in zone ID
        String specialZone = "The Underframe/Wing 1";
        MapGraph zSpecial = original.getOrCreateZoneGraph(specialZone);
        RoomNode rs = new RoomNode("frame:1", "Archway", new Coord3D(-2, 4, 1));
        rs.setZone(specialZone);
        rs.setVisited(true);
        zSpecial.upsertRoom(rs);

        Path mapsDir = tempDir.resolve("maps");
        WorldMapPersistence.save(original, mapsDir);

        assertTrue(Files.exists(mapsDir.resolve(WorldMapPersistence.WORLD_FILE)));
        assertTrue(Files.exists(mapsDir.resolve(WorldMapPersistence.ZONES_DIR).resolve("30.json")));

        // Load into a brand-new WorldMap
        WorldMap loaded = new WorldMap();
        assertTrue(WorldMapPersistence.load(loaded, mapsDir));

        assertEquals(2, loaded.getZoneCount());
        assertEquals("30", loaded.getCurrentZoneId());
        assertTrue(loaded.getTerrainPalette().hasServerDefinitions());
        TerrainDefinition loadedDef = loaded.getTerrainPalette().getServerDefinitions().get("inside");
        assertNotNull(loadedDef);
        assertEquals("Indoors", loadedDef.label());
        assertEquals("#abb2bf", loadedDef.colorHex());
        assertEquals("https://example.test/in.png", loadedDef.tileUrl());

        MapGraph lz30 = loaded.getZoneGraph("30");
        assertNotNull(lz30);
        assertEquals(new Coord3D(30, 20, 0), lz30.getZoneAnchor());
        assertEquals(1, lz30.getServerYSign());
        assertTrue(lz30.isServerYSignKnown());
        assertNull(lz30.getCurrentRoomId(), "currentRoomId is transient and must not be restored");

        RoomNode lr3027 = lz30.getRoom("3027");
        assertNotNull(lr3027);
        assertSame(lr3027, lz30.getRoom("guild/entrance"), "Alias index must be rebuilt on load");
        assertSame(lr3027, lz30.getRoomAt(new Coord3D(0, 0, 0)), "Spatial index must be rebuilt on load");
        assertEquals("Entrance Hall", lr3027.getName());
        assertEquals("inside", lr3027.getTerrain());
        assertTrue(lr3027.isVisited());
        assertEquals(Boolean.TRUE, lr3027.getAttribute(WorldMapPersistence.ATTR_AUTHORITATIVE_EXITS));
        assertEquals("Guild entrance", lr3027.getAttribute("note"));
        assertFalse(lr3027.isCurrent());
        assertFalse(lr3027.isRoute());
        assertFalse(lr3027.isDestination());
        assertNull(lr3027.getAttribute(RoomOccupant.ATTRIBUTE));

        ExitLink leEast = lr3027.getExit(Direction.EAST);
        assertNotNull(leEast);
        assertEquals("3028", leEast.getToRoomId());
        assertEquals(DoorState.LOCKED, leEast.getDoorState());
        assertFalse(leEast.isBidirectional());
        assertTrue(leEast.isOneWay());
        assertFalse(leEast.isInferred());
        assertFalse(leEast.isRoute());
        assertEquals(3, leEast.getWeight());

        ExitLink leWest = lr3027.getExit(Direction.WEST);
        assertNotNull(leWest);
        assertTrue(leWest.isStub());

        assertEquals(1, lr3027.getCustomExits().size());
        ExitLink lCustom = lr3027.getCustomExits().get(0);
        assertEquals("enter portal", lCustom.getCustomCommand());
        assertEquals("3099", lCustom.getToRoomId());
        assertTrue(lCustom.isInferred());

        // Misaligned coordinate must be preserved verbatim (no relayout on load)
        RoomNode lr3028 = lz30.getRoom("3028");
        assertNotNull(lr3028);
        assertEquals(new Coord3D(3, 1, 0), lr3028.getCoord());
        assertFalse(lr3028.isVisited());

        // Special-character zone ID restored accurately
        MapGraph lSpecial = loaded.getZoneGraph(specialZone);
        assertNotNull(lSpecial);
        assertEquals(new Coord3D(-2, 4, 1), lSpecial.getRoom("frame:1").getCoord());
    }

    @Test
    void testCorruptZoneFileIsSkippedGracefully() throws IOException {
        WorldMap wm = new WorldMap();
        MapGraph ok = wm.getOrCreateZoneGraph("good");
        ok.upsertRoom(new RoomNode("1", "Safe Room", Coord3D.ZERO));
        MapGraph bad = wm.getOrCreateZoneGraph("bad");
        bad.upsertRoom(new RoomNode("2", "Broken Room", Coord3D.ZERO));

        Path mapsDir = tempDir.resolve("maps_corrupt");
        WorldMapPersistence.save(wm, mapsDir);

        // Corrupt bad.json
        Files.writeString(mapsDir.resolve("zones").resolve("bad.json"), "{not valid json", StandardCharsets.UTF_8);

        WorldMap loaded = new WorldMap();
        assertTrue(WorldMapPersistence.load(loaded, mapsDir));
        assertNotNull(loaded.getZoneGraph("good"));
        assertEquals(1, loaded.getZoneGraph("good").size());
        assertEquals(0, loaded.getZoneGraph("bad").size());
    }

    @Test
    void testProcessorConfigureSaveAndReload() {
        Path mapsDir = tempDir.resolve("processor_maps");
        MUDMapperProcessor proc1 = new MUDMapperProcessor();
        try {
            proc1.configurePersistence(mapsDir);
            Gson gson = new Gson();
            RoomInfoAdapter.merge(proc1.getWorldMap(),
                    gson.fromJson("{\"num\":3027,\"name\":\"Entrance Hall\",\"area\":\"30\",\"exits\":{\"e\":3028}}", RoomInfo.class));
            RoomInfoAdapter.merge(proc1.getWorldMap(),
                    gson.fromJson("{\"num\":3028,\"name\":\"The Thieves Bar\",\"area\":\"30\",\"exits\":{\"w\":3027}}", RoomInfo.class));
            proc1.saveNow();
        } finally {
            proc1.shutdown();
        }

        MUDMapperProcessor proc2 = new MUDMapperProcessor();
        try {
            proc2.configurePersistence(mapsDir);
            MapGraph z30 = proc2.getWorldMap().getZoneGraph("30");
            assertNotNull(z30);
            assertEquals(2, z30.size());
            assertEquals("Entrance Hall", z30.getRoom("3027").getName());
            assertEquals("The Thieves Bar", z30.getRoom("3028").getName());
            assertEquals(new Coord3D(1, 0, 0), z30.getRoom("3028").getCoord());
        } finally {
            proc2.shutdown();
        }
    }

    @Test
    void testLoadMissingDirectoryReturnsFalse() {
        WorldMap wm = new WorldMap();
        assertFalse(WorldMapPersistence.load(wm, tempDir.resolve("does_not_exist")));
        assertEquals(0, wm.getZoneCount());
    }

    @Test
    void testRawZoneSnapshotRecordingAndAccumulation() {
        Path mapsDir = tempDir.resolve("raw_maps");
        MUDMapperProcessor proc1 = new MUDMapperProcessor();
        try {
            proc1.configurePersistence(mapsDir);
            proc1.onReceiveFromRemote(gmcpRoom("{\"num\":3027,\"name\":\"Entrance Hall\",\"area\":\"30\",\"environment\":\"Inside\",\"exits\":{\"e\":3028,\"w\":3030}}"));
            proc1.onReceiveFromRemote(gmcpRoom("{\"num\":3028,\"name\":\"The Thieves Bar\",\"area\":\"30\",\"exits\":{\"w\":3027,\"e\":3067}}"));
            proc1.saveNow();
        } finally {
            proc1.shutdown();
        }

        // Second session visits another room and enriches 3028 with terrain -> must keep visit order
        MUDMapperProcessor proc2 = new MUDMapperProcessor();
        try {
            proc2.configurePersistence(mapsDir);
            proc2.onReceiveFromRemote(gmcpRoom("{\"num\":3067,\"name\":\"A Secret Way\",\"area\":\"30\",\"environment\":\"Inside\",\"exits\":{\"n\":3021,\"e\":3039,\"s\":3027}}"));
            proc2.onReceiveFromRemote(gmcpRoom("{\"num\":3028,\"name\":\"The Thieves Bar\",\"area\":\"30\",\"terrain\":\"Inside\",\"exits\":{\"w\":3027,\"e\":3067}}"));
            proc2.saveNow();
        } finally {
            proc2.shutdown();
        }

        Path rawFile = WorldMapPersistence.rawZoneFile(mapsDir, "30");
        assertTrue(Files.exists(rawFile));
        WorldMapPersistence.RawZoneDto raw = WorldMapPersistence.loadRawZone(rawFile);
        assertNotNull(raw);
        assertEquals("30", raw.zoneId);
        assertEquals(3, raw.rooms.size());
        assertEquals("3027", raw.rooms.get(0).id);
        assertEquals("Entrance Hall", raw.rooms.get(0).name);
        assertEquals("Inside", raw.rooms.get(0).terrain);
        assertEquals("3028", raw.rooms.get(0).exits.get("e"));
        assertEquals("3030", raw.rooms.get(0).exits.get("w"));
        assertEquals("3028", raw.rooms.get(1).id);
        assertEquals("Inside", raw.rooms.get(1).terrain);
        assertEquals("3067", raw.rooms.get(2).id);
        assertEquals("Inside", raw.rooms.get(2).terrain);
        assertEquals("3027", raw.rooms.get(2).exits.get("s"));
    }

    private static org.prelle.mud4j.gmcp.GMCPCommandEvent gmcpRoom(String json) {
        org.prelle.mud4j.gmcp.Room.RoomInfo cmd = new com.google.gson.Gson()
                .fromJson(json, org.prelle.mud4j.gmcp.Room.RoomInfo.class);
        return new org.prelle.mud4j.gmcp.GMCPCommandEvent(null, cmd);
    }
}
