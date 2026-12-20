package org.prelle.realmrunner.mapper.graph;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.prelle.mud4j.gmcp.GMCPCommandEvent;
import org.prelle.mud4j.gmcp.GenericGMCPCommand;
import org.prelle.mud4j.gmcp.Room.RoomInfo;
import org.prelle.mudevents.PipeEvent;
import org.prelle.realmrunner.mapper.MUDMapperProcessor;
import org.prelle.realmrunner.mapper.MapUpdateEvent;

import com.google.gson.Gson;

public class TerrainPaletteTest {

    @Test
    void testBuiltinDictionaryCoversCommonNames() {
        TerrainPalette palette = new TerrainPalette();
        assertFalse(palette.hasServerDefinitions());

        // Examples from real room.info payloads
        assertEquals(palette.resolveColor("INSIDE", true), palette.resolveColor("inside", true));
        assertEquals(palette.resolveColor("CITY", true), palette.resolveColor("City", true));
        assertEquals(palette.resolveColor("FIELDS", true), palette.resolveColor("field", true));
        assertEquals(palette.resolveColor("WATER SWIM", true), palette.resolveColor("water", true));
        assertEquals(palette.resolveColor("WATER_SWIM", true), palette.resolveColor("water swim", true));
        assertEquals(palette.resolveColor("WATER NOSWIM", true), palette.resolveColor("deep water", true));
        assertNotEquals(palette.resolveColor("WATER SWIM", true), palette.resolveColor("WATER NOSWIM", true));

        // Compound descriptions & modifiers
        assertEquals(palette.resolveColor("Dark Forest", true), palette.resolveColor("forest", true));
        assertEquals(palette.resolveColor("Water (swim)", true), palette.resolveColor("water swim", true));
        assertEquals(palette.resolveColor("Muddy Water Swim", true), palette.resolveColor("water swim", true));
        assertEquals(palette.resolveColor("Shallow River", true), palette.resolveColor("river", true));

        // Dark vs light theme
        assertNotEquals(palette.resolveColor("city", true), palette.resolveColor("city", false));

        // Unknown / blank
        assertNull(palette.resolveColor(null, true));
        assertNull(palette.resolveColor("   ", true));
        assertNull(palette.resolveColor("xyzzyplugh", true));
    }

    @Test
    void testMudStdRoomTerrainOverridesBuiltinCompletely() {
        TerrainPalette palette = new TerrainPalette();

        String json = """
                [
                  { "id": "city", "label": "Metropolis", "color": "C0C0C0" },
                  { "id": "forest", "label": "Ancient Woods", "color": "#228b22", "tile_url": "https://example.com/forest.png" },
                  { "id": "sw", "label": "Swamp", "color": "0f8" },
                  { "id": "nocolor", "label": "No Color" }
                ]
                """;

        assertTrue(palette.loadMudStdJson(json));
        assertTrue(palette.hasServerDefinitions());

        // Server-defined colors (case-insensitive id, normalized hex)
        assertEquals("#C0C0C0", palette.resolveColor("city", true));
        assertEquals("#C0C0C0", palette.resolveColor("CITY", false));
        assertEquals("#228B22", palette.resolveColor("forest", true));
        assertEquals("#00FF88", palette.resolveColor("sw", true));
        assertEquals("Metropolis", palette.getLabel("city"));
        assertEquals("Ancient Woods", palette.getLabel("FOREST"));

        // Defined without color -> null (NOT built-in fallback)
        assertNull(palette.resolveColor("nocolor", true));

        // Built-in names NOT in mudstd.room.terrain MUST return null
        assertNull(palette.resolveColor("inside", true));
        assertNull(palette.resolveColor("FIELDS", true));
        assertNull(palette.resolveColor("WATER SWIM", true));
        assertNull(palette.resolveColor("desert", false));

        // clear() reverts back to built-in dictionary
        palette.clear();
        assertFalse(palette.hasServerDefinitions());
        assertNotNull(palette.resolveColor("inside", true));
        assertNotNull(palette.resolveColor("FIELDS", true));
        assertNull(palette.getLabel("city"));
    }

    @Test
    void testMudStdJsonEdgeCases() {
        TerrainPalette palette = new TerrainPalette();

        assertFalse(palette.loadMudStdJson(null));
        assertFalse(palette.loadMudStdJson("  "));
        assertFalse(palette.loadMudStdJson("[]"));
        assertFalse(palette.loadMudStdJson("not-json"));
        assertFalse(palette.hasServerDefinitions());

        // Map keyed by id
        assertTrue(palette.loadMudStdJson("""
                {
                  "lava": { "label": "Lava", "color": "FF3300" },
                  "bad": { "label": "Bad Color", "color": "not-a-color" }
                }
                """));
        assertEquals("#FF3300", palette.resolveColor("lava", true));
        assertNull(palette.resolveColor("bad", true));

        // 8-digit RGBA hex
        assertEquals("#0000FF80", TerrainPalette.normalizeHexColor("0000ff80"));
        assertEquals("#112233", TerrainPalette.normalizeHexColor("#123"));
        assertNull(TerrainPalette.normalizeHexColor("#12"));
        assertNull(TerrainPalette.normalizeHexColor("GGGGGG"));
    }

    @Test
    void testRoomInfoAdapterReadsEnvironmentAndPrefersTerrain() {
        String envOnlyJson = """
                {
                  "num": 3025,
                  "id": "3025",
                  "name": "The Common Square",
                  "area": "30",
                  "environment": "City",
                  "exits": { "n": 3014 }
                }
                """;
        RoomInfo envOnly = new Gson().fromJson(envOnlyJson, RoomInfo.class);
        WorldMap world = new WorldMap();
        MapGraph graph = RoomInfoAdapter.merge(world, envOnly);
        assertEquals("City", graph.getRoom("3025").getTerrain());

        String bothJson = """
                {
                  "num": 3026,
                  "name": "Both Fields",
                  "area": "30",
                  "environment": "City",
                  "terrain": "FIELDS",
                  "exits": {}
                }
                """;
        RoomInfo both = new Gson().fromJson(bothJson, RoomInfo.class);
        RoomInfoAdapter.merge(world, both);
        assertEquals("FIELDS", graph.getRoom("3026").getTerrain());
    }

    @Test
    void testMapperProcessorHandlesMudStdRoomTerrainCommand() {
        MUDMapperProcessor processor = new MUDMapperProcessor();

        RoomInfo info = new RoomInfo();
        info.setNum(3025);
        info.setName("The Common Square");
        info.setArea("30");
        info.setEnvironment("CITY");
        processor.onReceiveFromRemote(new GMCPCommandEvent(null, info));

        assertEquals("CITY", processor.getCurrentRoom().getTerrain());
        assertFalse(processor.getWorldMap().getTerrainPalette().hasServerDefinitions());
        assertNotNull(processor.getWorldMap().getTerrainPalette().resolveColor("CITY", true));

        String terrainJson = "[{\"id\":\"city\",\"label\":\"Stadt\",\"color\":\"112233\"}]";
        GenericGMCPCommand cmd = new GenericGMCPCommand("mudstd.room.terrain", terrainJson);
        List<PipeEvent> emitted = processor.onReceiveFromRemote(new GMCPCommandEvent(null, cmd));

        assertEquals(2, emitted.size());
        assertInstanceOf(MapUpdateEvent.class, emitted.get(1));
        TerrainPalette palette = ((MapUpdateEvent) emitted.get(1)).getWorldMap().getTerrainPalette();
        assertTrue(palette.hasServerDefinitions());
        assertEquals("#112233", palette.resolveColor("CITY", true));
        assertEquals("Stadt", palette.getLabel("CITY"));
        assertNull(palette.resolveColor("forest", true));

        // Processor clear resets terrain definitions as well
        processor.clear();
        assertFalse(processor.getWorldMap().getTerrainPalette().hasServerDefinitions());
    }
}
