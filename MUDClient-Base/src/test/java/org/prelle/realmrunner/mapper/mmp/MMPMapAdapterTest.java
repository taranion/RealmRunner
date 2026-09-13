package org.prelle.realmrunner.mapper.mmp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;

import org.junit.jupiter.api.Test;
import org.prelle.realmrunner.mapper.graph.Coord3D;
import org.prelle.realmrunner.mapper.graph.Direction;
import org.prelle.realmrunner.mapper.graph.ExitLink;
import org.prelle.realmrunner.mapper.graph.MapGraph;
import org.prelle.realmrunner.mapper.graph.RoomNode;
import org.prelle.realmrunner.mapper.graph.WorldMap;

public class MMPMapAdapterTest {

    private static final String GRAPHICMUD_MMP_XML = """
        <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
        <map>
           <rooms>
              <room environment="forest" id="1/1/1" title="Small Bedroom">
                 <coord x="22" y="9" z="0"/>
                 <exit direction="west" target="1/1/2"/>
              </room>
              <room environment="indoor" id="1/1/2" title="Cottage's Main Room">
                 <coord x="16" y="9" z="0"/>
                 <exit direction="east" target="1/1/1"/>
                 <exit direction="north" target="1/1/3"/>
                 <exit direction="south" target="1/1/5"/>
              </room>
              <room environment="indoor" id="1/1/3" title="A Cozy Study">
                 <coord x="16" y="4" z="0"/>
                 <exit direction="south" target="1/1/2"/>
                 <exit direction="up" target="1/1/4"/>
              </room>
              <room environment="roof" id="1/1/4" title="On the Roof">
                 <coord x="16" y="3" z="1"/>
                 <exit direction="down" target="1/1/3"/>
              </room>
           </rooms>
        </map>
        """;

    private static final String IRE_MMP_XML = """
        <?xml version="1.0"?>
        <map>
        <areas>
           <area id="1" name="the ruins of Caanae" />
           <area id="2" name="the Khuno Acropolis" />
        </areas>
        <rooms>
           <room id="8463" area="1" title="Aryana's Spring" environment="8">
              <coord x="10" y="20" z="0" />
              <exit direction="north" target="8472" />
              <exit direction="east" target="8458" />
           </room>
           <room id="8472" area="1" title="The empty northern square" environment="8">
              <coord x="10" y="19" z="0" />
              <exit direction="south" target="8463" />
           </room>
           <room id="9001" area="2" title="Khuno Entrance" environment="1">
              <coord x="0" y="0" z="0" />
              <exit direction="north" target="9002" />
           </room>
        </rooms>
        <environments>
           <environment id="1" name="Dark Forest" color="2" />
           <environment id="8" name="Mountain Spring" color="4" />
        </environments>
        </map>
        """;

    @Test
    public void testParseGraphicMUDMMP() throws Exception {
        MapGraph graph = MMPMapAdapter.parse(GRAPHICMUD_MMP_XML, "zone01");

        assertNotNull(graph);
        assertEquals(4, graph.size());
        assertEquals("zone01", graph.getZoneId());

        RoomNode r1 = graph.getRoom("1/1/1");
        assertNotNull(r1);
        assertEquals("Small Bedroom", r1.getName());
        assertEquals("forest", r1.getTerrain());
        assertEquals(new Coord3D(22, 9, 0), r1.getCoord());
        assertEquals(1, r1.getAllExits().size());

        ExitLink exitWest = r1.getExit(Direction.WEST);
        assertNotNull(exitWest);
        assertEquals("1/1/2", exitWest.getToRoomId());

        RoomNode r4 = graph.getRoom("1/1/4");
        assertNotNull(r4);
        assertEquals("On the Roof", r4.getName());
        assertEquals(new Coord3D(16, 3, 1), r4.getCoord());
        ExitLink exitDown = r4.getExit(Direction.DOWN);
        assertNotNull(exitDown);
        assertEquals("1/1/3", exitDown.getToRoomId());
    }

    @Test
    public void testMergeIREFormatIntoWorldMap() throws Exception {
        MUDMappingProtocol mmp = MMPMapAdapter.read(IRE_MMP_XML);
        assertNotNull(mmp);
        assertEquals(2, mmp.getAreas().size());
        assertEquals(3, mmp.getRooms().size());
        assertEquals(2, mmp.getEnvironments().size());

        WorldMap worldMap = new WorldMap();
        MMPMapAdapter.merge(worldMap, mmp, "default");

        // Area 1 mapped to "the ruins of Caanae"
        MapGraph area1Graph = worldMap.getZoneGraph("the ruins of Caanae");
        assertNotNull(area1Graph);
        assertEquals(2, area1Graph.size());

        RoomNode r8463 = area1Graph.getRoom("8463");
        assertNotNull(r8463);
        assertEquals("Aryana's Spring", r8463.getName());
        assertEquals("Mountain Spring", r8463.getTerrain()); // Environment 8 resolved to "Mountain Spring"
        assertEquals(new Coord3D(10, 20, 0), r8463.getCoord());

        // Area 2 mapped to "the Khuno Acropolis"
        MapGraph area2Graph = worldMap.getZoneGraph("the Khuno Acropolis");
        assertNotNull(area2Graph);
        assertEquals(1, area2Graph.size());
        RoomNode r9001 = area2Graph.getRoom("9001");
        assertNotNull(r9001);
        assertEquals("Dark Forest", r9001.getTerrain()); // Environment 1 resolved
    }
}
