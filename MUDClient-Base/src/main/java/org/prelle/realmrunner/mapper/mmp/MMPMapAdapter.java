package org.prelle.realmrunner.mapper.mmp;

import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.util.HashMap;
import java.util.Map;

import org.prelle.realmrunner.mapper.graph.Coord3D;
import org.prelle.realmrunner.mapper.graph.Direction;
import org.prelle.realmrunner.mapper.graph.ExitLink;
import org.prelle.realmrunner.mapper.graph.MapGraph;
import org.prelle.realmrunner.mapper.graph.RoomNode;
import org.prelle.realmrunner.mapper.graph.WorldMap;
import org.prelle.realmrunner.mapper.mmp.MUDMappingProtocol.MMPArea;
import org.prelle.realmrunner.mapper.mmp.MUDMappingProtocol.MMPEnvironment;
import org.prelle.realmrunner.mapper.mmp.MUDMappingProtocol.MMPExit;
import org.prelle.realmrunner.mapper.mmp.MUDMappingProtocol.MMPRoom;
import org.prelle.simplepersist.Persister;
import org.prelle.simplepersist.SerializationException;

/**
 * Adapter to parse and convert MUD Mapping Protocol (MMP) XML maps
 * into {@link MapGraph} and {@link WorldMap} instances.
 */
public class MMPMapAdapter {

    private final static Logger logger = System.getLogger("mud.client.mapper.mmp");

    //-------------------------------------------------------------------
    public static MUDMappingProtocol read(InputStream in) throws IOException, SerializationException {
        Persister persister = new Persister();
        MUDMappingProtocol mmp = persister.read(MUDMappingProtocol.class, in);
        logger.log(Level.INFO, "Parsed MMP from InputStream: {0} rooms, {1} areas, {2} environments",
                mmp.getRooms() != null ? mmp.getRooms().size() : 0,
                mmp.getAreas() != null ? mmp.getAreas().size() : 0,
                mmp.getEnvironments() != null ? mmp.getEnvironments().size() : 0);
        return mmp;
    }

    //-------------------------------------------------------------------
    public static MUDMappingProtocol read(Reader reader) throws IOException, SerializationException {
        Persister persister = new Persister();
        MUDMappingProtocol mmp = persister.read(MUDMappingProtocol.class, reader);
        logger.log(Level.INFO, "Parsed MMP from Reader: {0} rooms, {1} areas, {2} environments",
                mmp.getRooms() != null ? mmp.getRooms().size() : 0,
                mmp.getAreas() != null ? mmp.getAreas().size() : 0,
                mmp.getEnvironments() != null ? mmp.getEnvironments().size() : 0);
        return mmp;
    }

    //-------------------------------------------------------------------
    public static MUDMappingProtocol read(String xml) throws IOException, SerializationException {
        Persister persister = new Persister();
        MUDMappingProtocol mmp = persister.read(MUDMappingProtocol.class, xml);
        logger.log(Level.INFO, "Parsed MMP from String ({0} bytes): {1} rooms, {2} areas, {3} environments",
                xml != null ? xml.length() : 0,
                mmp.getRooms() != null ? mmp.getRooms().size() : 0,
                mmp.getAreas() != null ? mmp.getAreas().size() : 0,
                mmp.getEnvironments() != null ? mmp.getEnvironments().size() : 0);
        return mmp;
    }

    //-------------------------------------------------------------------
    public static MapGraph parse(InputStream in, String zoneId) throws IOException, SerializationException {
        MUDMappingProtocol mmp = read(in);
        MapGraph graph = new MapGraph(zoneId != null ? zoneId : "default");
        merge(graph, mmp);
        return graph;
    }

    //-------------------------------------------------------------------
    public static MapGraph parse(String xml, String zoneId) throws IOException, SerializationException {
        MUDMappingProtocol mmp = read(xml);
        MapGraph graph = new MapGraph(zoneId != null ? zoneId : "default");
        merge(graph, mmp);
        return graph;
    }

    //-------------------------------------------------------------------
    /**
     * Merges the MMP structure into the given WorldMap, routing rooms into their
     * respective zone graphs (based on MMPArea id/name or the defaultZoneId).
     */
    public static MapGraph merge(WorldMap worldMap, MUDMappingProtocol mmp, String defaultZoneId) {
        if (worldMap == null || mmp == null) {
            return null;
        }

        Map<String, String> envMap = new HashMap<>();
        if (mmp.getEnvironments() != null) {
            for (MMPEnvironment env : mmp.getEnvironments()) {
                if (env.getId() != null && env.getName() != null) {
                    envMap.put(env.getId(), env.getName());
                }
            }
        }

        Map<String, String> areaMap = new HashMap<>();
        if (mmp.getAreas() != null) {
            for (MMPArea area : mmp.getAreas()) {
                if (area.getId() != null && area.getName() != null) {
                    areaMap.put(area.getId(), area.getName());
                }
            }
        }

        logger.log(Level.INFO, "MMPMapAdapter.merge into WorldMap: {0} rooms, defaultZone={1}",
                mmp.getRooms() != null ? mmp.getRooms().size() : 0, defaultZoneId);

        MapGraph primaryGraph = null;

        if (mmp.getRooms() != null) {
            for (MMPRoom mmpRoom : mmp.getRooms()) {
                String zoneId = defaultZoneId;
                if (mmpRoom.getArea() != null && !mmpRoom.getArea().isBlank()) {
                    zoneId = areaMap.getOrDefault(mmpRoom.getArea(), mmpRoom.getArea());
                }
                if (zoneId == null || zoneId.isBlank()) {
                    zoneId = "default";
                }

                MapGraph zoneGraph = worldMap.getOrCreateZoneGraph(zoneId);
                if (primaryGraph == null) {
                    primaryGraph = zoneGraph;
                }

                mergeRoom(zoneGraph, mmpRoom, envMap, zoneId);
            }
        }

        if (primaryGraph == null && defaultZoneId != null) {
            primaryGraph = worldMap.getOrCreateZoneGraph(defaultZoneId);
        }

        logger.log(Level.INFO, "MMPMapAdapter.merge finished. Primary zone={0} now has {1} rooms (currentRoom={2})",
                primaryGraph != null ? primaryGraph.getZoneId() : "null",
                primaryGraph != null ? primaryGraph.size() : 0,
                primaryGraph != null && primaryGraph.getCurrentRoom() != null ? primaryGraph.getCurrentRoom().getId() : "null");

        return primaryGraph;
    }

    //-------------------------------------------------------------------
    /**
     * Merges the MMP structure directly into a single MapGraph.
     */
    public static void merge(MapGraph graph, MUDMappingProtocol mmp) {
        if (graph == null || mmp == null || mmp.getRooms() == null) {
            return;
        }

        Map<String, String> envMap = new HashMap<>();
        if (mmp.getEnvironments() != null) {
            for (MMPEnvironment env : mmp.getEnvironments()) {
                if (env.getId() != null && env.getName() != null) {
                    envMap.put(env.getId(), env.getName());
                }
            }
        }

        String zoneId = graph.getZoneId();
        for (MMPRoom mmpRoom : mmp.getRooms()) {
            mergeRoom(graph, mmpRoom, envMap, zoneId);
        }
    }

    //-------------------------------------------------------------------
    private static void mergeRoom(MapGraph graph, MMPRoom mmpRoom, Map<String, String> envMap, String zoneId) {
        if (mmpRoom == null || mmpRoom.getId() == null) {
            return;
        }

        String roomId = mmpRoom.getId();
        String vnumId = null;
        if (roomId.contains("/")) {
            String[] parts = roomId.split("/");
            if (parts.length == 3) {
                try {
                    int w = Integer.parseInt(parts[0]);
                    int z = Integer.parseInt(parts[1]);
                    int r = Integer.parseInt(parts[2]);
                    vnumId = String.valueOf(w * 1000000 + z * 1000 + r);
                } catch (NumberFormatException ignored) {}
            }
        }

        RoomNode room = graph.getRoom(roomId);
        boolean wasCurrent = false;
        boolean wasVisited = false;

        // Reconcile with numeric VNUM node if previously created by GMCP Room.Info
        if (room == null && vnumId != null) {
            RoomNode vnumNode = graph.getRoom(vnumId);
            if (vnumNode != null) {
                wasCurrent = vnumNode.isCurrent();
                wasVisited = vnumNode.isVisited();
                graph.removeRoom(vnumId);
                logger.log(Level.INFO, "Reconciled existing numeric RoomNode {0} -> MMP slash ID {1} (current={2}, visited={3})",
                        vnumId, roomId, wasCurrent, wasVisited);
            }
        }

        if (room == null) {
            room = new RoomNode(roomId);
            if (wasVisited) room.setVisited(true);
            if (wasCurrent) {
                room.setCurrent(true);
            }
        }

        if (mmpRoom.getTitle() != null) {
            room.setName(mmpRoom.getTitle());
        }

        if (mmpRoom.getEnvironment() != null) {
            String terrain = envMap.getOrDefault(mmpRoom.getEnvironment(), mmpRoom.getEnvironment());
            room.setTerrain(terrain);
        }

        if (zoneId != null) {
            room.setZone(zoneId);
        }

        if (mmpRoom.getCoord() != null) {
            int z = (mmpRoom.getCoord().getZ() != null) ? mmpRoom.getCoord().getZ() : 0;
            room.setCoord(new Coord3D(mmpRoom.getCoord().getX(), mmpRoom.getCoord().getY(), z));
            graph.setServerLayout(true);
        }

        if (mmpRoom.getExits() != null) {
            for (MMPExit exit : mmpRoom.getExits()) {
                if (exit.getDirection() != null) {
                    Direction dir = Direction.parse(exit.getDirection());
                    if (dir != null) {
                        ExitLink link = new ExitLink(roomId, exit.getTarget(), dir);
                        room.addExit(link);
                    }
                }
            }
        }

        graph.upsertRoom(room);
        if (wasCurrent || room.isCurrent()) {
            graph.setCurrentRoom(roomId);
        }
    }
}
