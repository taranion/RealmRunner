package org.prelle.realmrunner.mapper.mmp;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.prelle.mud4j.gmcp.Room.RoomInfo;
import org.prelle.realmrunner.mapper.graph.Coord3D;
import org.prelle.realmrunner.mapper.graph.Direction;
import org.prelle.realmrunner.mapper.graph.DoorState;
import org.prelle.realmrunner.mapper.graph.MapGraph;
import org.prelle.realmrunner.mapper.graph.RoomInfoAdapter;
import org.prelle.realmrunner.mapper.graph.RoomNode;
import org.prelle.realmrunner.mapper.graph.TerrainPalette;
import org.prelle.realmrunner.mapper.graph.WorldMap;
import org.prelle.realmrunner.mapper.graph.WorldMapPersistence;
import org.prelle.realmrunner.mapper.mmp.MUDMappingProtocol.MMPEnvironment;
import org.prelle.realmrunner.mapper.mmp.MUDMappingProtocol.MMPExit;
import org.prelle.realmrunner.mapper.mmp.MUDMappingProtocol.MMPRoom;

import com.google.gson.Gson;

/**
 * IRE style MMP maps (excerpt of Starmourn's Client.Map) combined with IRE Room.Info
 */
public class StarmournMMPTest {

    private static final String STARMOURN_XML = """
        <?xml version="1.0"?>
        <map>
        <areas>
           <area id="92" name="Fort Ixsei" x="0" y="0" />
           <area id="124" name="(unnamed)" x="0" y="0" />
           <area id="125" name="Fort Ixsei" x="0" y="0" />
        </areas>
        <rooms>
           <room id="15499" area="124" title="At the entrance of a small satellite city." environment="24">
              <coord x="-1" y="-2" z="0" />
              <exit direction="west" target="15533" />
              <exit direction="north" target="15500" door="1" />
           </room>
           <room id="15500" area="124" title="A noisy establishment" environment="24" important="1" color="#34">
              <coord x="-1" y="-1" z="0" />
              <exit direction="south" target="15499" door="1" hidden="1" />
           </room>
           <room id="15533" area="124" title="A well worn path across the asteroid." environment="24" marker="clear" markerdir="east">
              <coord x="-2" y="-2" z="0" />
              <exit direction="east" target="15499" />
              <exit direction="west" target="900" tgarea="92" />
           </room>
           <room id="900" area="92" title="Fort gate" environment="5">
              <coord x="0" y="0" z="0" />
              <exit direction="east" target="15533" tgarea="124" />
           </room>
           <room id="901" area="125" title="Other fort gate" environment="5">
              <coord x="0" y="0" z="0" />
           </room>
        </rooms>
        <environments>
           <environment id="5" name="building" color="116" htmlcolor="#87d7d7" />
           <environment id="24" name="asteroid" color="130" htmlcolor="#af5f00" />
        </environments>
        </map>
        """;

    private static final String ROOM_INFO = "{ \"num\": 15499, \"name\": \"At the entrance of a small satellite city.\", \"area\": \"Approaching an asteroid city\", \"environment\": \"asteroid\", \"coords\": \"124,-1,-2,0\", \"map\": \"www.starmourn.com/irex/maps/clientmap.php?map=124&building=0&level=0 8 5\", \"details\": [ \"indoors\" ], \"exits\": { \"w\": 15533, \"n\": 15500 } }";

    @TempDir
    Path tempDir;

    //-------------------------------------------------------------------
    @Test
    public void testReadAllAttributes() throws Exception {
        MUDMappingProtocol mmp = MMPMapAdapter.read(STARMOURN_XML);
        assertEquals(3, mmp.getAreas().size());
        assertEquals(5, mmp.getRooms().size());
        assertEquals(2, mmp.getEnvironments().size());
        assertEquals(0, mmp.getAreas().get(0).getX());
        assertEquals("#af5f00", mmp.getEnvironments().get(1).getHtmlcolor());

        MMPRoom r15500 = mmp.getRooms().get(1);
        assertEquals(1, r15500.getImportant());
        assertEquals("#34", r15500.getColor());
        MMPExit south = r15500.getExits().get(0);
        assertEquals(1, south.getDoor());
        assertEquals(1, south.getHidden());

        MMPRoom r15533 = mmp.getRooms().get(2);
        assertEquals("clear", r15533.getMarker());
        assertEquals("east", r15533.getMarkerdir());
        assertEquals("92", r15533.getExits().get(1).getTgarea());
        assertEquals(-2, r15533.getCoord().getX());
        assertEquals(0, r15533.getCoord().getZ());
    }

    //-------------------------------------------------------------------
    @Test
    public void testHtmlIsRejected() {
        String html = "<!DOCTYPE html>\n<html><head><title>Starmourn</title></head><body><p>Map</p></body></html>";
        IOException e = assertThrows(IOException.class, () -> MMPMapAdapter.read(html));
        assertNotNull(e.getMessage());
        assertThrows(IOException.class, () -> MMPMapAdapter.read("<html><body>no map</body></html>"));
    }

    //-------------------------------------------------------------------
    @Test
    public void testYAxisIsFlipped() throws Exception {
        // IRE: north is y+1, our grid: north is y-1
        assertEquals(-1, MMPMapAdapter.detectYSign(MMPMapAdapter.read(STARMOURN_XML)));

        WorldMap world = new WorldMap();
        MMPMapAdapter.merge(world, MMPMapAdapter.read(STARMOURN_XML), null);
        MapGraph zone = world.getZoneGraph("Area 124");
        RoomNode entrance = zone.getRoom("15499");
        RoomNode north = zone.getRoom("15500");
        assertEquals(new Coord3D(-1, 2, 0), entrance.getCoord());
        assertEquals(entrance.getCoord().plus(Direction.NORTH.getDelta()), north.getCoord());
        assertEquals(DoorState.OPEN, entrance.getExit(Direction.NORTH).getDoorState());
        assertEquals(DoorState.NONE, entrance.getExit(Direction.WEST).getDoorState());
    }

    //-------------------------------------------------------------------
    @Test
    public void testDuplicateAreaNamesStaySeparate() throws Exception {
        WorldMap world = new WorldMap();
        MMPMapAdapter.merge(world, MMPMapAdapter.read(STARMOURN_XML), null);
        assertEquals("Fort Ixsei", world.getZoneForArea("92"));
        assertEquals("Fort Ixsei [125]", world.getZoneForArea("125"));
        assertNotNull(world.getZoneGraph("Fort Ixsei").getRoom("900"));
        assertNotNull(world.getZoneGraph("Fort Ixsei [125]").getRoom("901"));
        assertNull(world.getZoneGraph("Fort Ixsei").getRoom("901"));
    }

    //-------------------------------------------------------------------
    @Test
    public void testRoomInfoBeforeMap() throws Exception {
        WorldMap world = new WorldMap();
        RoomInfoAdapter.merge(world, new Gson().fromJson(ROOM_INFO, RoomInfo.class));
        assertEquals("Approaching an asteroid city", world.getCurrentZoneId());
        assertEquals("Approaching an asteroid city", world.getZoneForArea("124"));

        MMPMapAdapter.merge(world, MMPMapAdapter.read(STARMOURN_XML), world.getCurrentZoneId());
        assertCurrentZone(world);
    }

    //-------------------------------------------------------------------
    @Test
    public void testMapBeforeRoomInfo() throws Exception {
        WorldMap world = new WorldMap();
        MMPMapAdapter.merge(world, MMPMapAdapter.read(STARMOURN_XML), null);
        assertEquals("Area 124", world.getZoneForArea("124"));

        // The name from GMCP replaces the placeholder
        RoomInfoAdapter.merge(world, new Gson().fromJson(ROOM_INFO, RoomInfo.class));
        assertEquals("Approaching an asteroid city", world.getZoneForArea("124"));
        assertNull(world.getZoneGraph("Area 124"));
        assertCurrentZone(world);
    }

    //-------------------------------------------------------------------
    private static void assertCurrentZone(WorldMap world) {
        MapGraph zone = world.getCurrentZoneGraph();
        assertEquals("Approaching an asteroid city", zone.getZoneId());
        assertEquals(3, zone.size());
        RoomNode entrance = zone.getRoom("15499");
        assertTrue(entrance.isCurrent());
        assertEquals("asteroid", entrance.getTerrain());
        assertTrue(entrance.isIndoors());
        assertEquals(new Coord3D(-1, 2, 0), entrance.getCoord());
        assertEquals(new Coord3D(-2, 2, 0), zone.getRoom("15533").getCoord());
        for (RoomNode room : zone.getRooms()) {
            assertEquals("Approaching an asteroid city", room.getZone());
        }
    }

    //-------------------------------------------------------------------
    @Test
    public void testAreaZonesArePersisted() throws Exception {
        WorldMap world = new WorldMap();
        MMPMapAdapter.merge(world, MMPMapAdapter.read(STARMOURN_XML), null);
        RoomInfoAdapter.merge(world, new Gson().fromJson(ROOM_INFO, RoomInfo.class));
        WorldMapPersistence.save(world, tempDir);

        WorldMap loaded = new WorldMap();
        assertTrue(WorldMapPersistence.load(loaded, tempDir));
        assertEquals("Approaching an asteroid city", loaded.getZoneForArea("124"));
        assertEquals("Fort Ixsei [125]", loaded.getZoneForArea("125"));
        assertFalse(loaded.consumeAreaZonesDirty());
    }

    //-------------------------------------------------------------------
    @Test
    public void testEnvironmentColors() throws Exception {
        WorldMap world = new WorldMap();
        MMPMapAdapter.merge(world, MMPMapAdapter.read(STARMOURN_XML), null);
        TerrainPalette palette = world.getTerrainPalette();
        assertTrue(palette.hasServerDefinitions());
        assertEquals("#AF5F00", palette.resolveColor("asteroid", true));
        assertEquals("#87D7D7", palette.resolveColor("Building", false));
        assertEquals("asteroid", palette.getLabel("asteroid"));

        // Colors are saved with the world
        WorldMapPersistence.save(world, tempDir);
        WorldMap loaded = new WorldMap();
        assertTrue(WorldMapPersistence.load(loaded, tempDir));
        assertEquals("#AF5F00", loaded.getTerrainPalette().resolveColor("asteroid", true));
    }

    //-------------------------------------------------------------------
    @Test
    public void testAnsiColorFallback() {
        MMPEnvironment env = new MMPEnvironment();
        env.setName("mountain");
        env.setColor("173");
        assertEquals("#D7875F", MMPMapAdapter.environmentColor(env)); // same as Starmourn's htmlcolor
        env.setColor("2");
        assertEquals("#008000", MMPMapAdapter.environmentColor(env));
        env.setColor("244");
        assertEquals("#808080", MMPMapAdapter.environmentColor(env));
        env.setColor("#abc");
        assertEquals("#AABBCC", MMPMapAdapter.environmentColor(env));
        env.setColor("999");
        assertNull(MMPMapAdapter.environmentColor(env));
        env.setHtmlcolor("#d7875f");
        assertEquals("#D7875F", MMPMapAdapter.environmentColor(env));
    }
}
