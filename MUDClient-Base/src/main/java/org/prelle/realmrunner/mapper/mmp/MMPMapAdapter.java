package org.prelle.realmrunner.mapper.mmp;

import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.io.StringReader;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.util.HashMap;
import java.util.Map;

import org.prelle.realmrunner.mapper.graph.Coord3D;
import org.prelle.realmrunner.mapper.graph.Direction;
import org.prelle.realmrunner.mapper.graph.DoorState;
import org.prelle.realmrunner.mapper.graph.ExitLink;
import org.prelle.realmrunner.mapper.graph.MapGraph;
import org.prelle.realmrunner.mapper.graph.RoomNode;
import org.prelle.realmrunner.mapper.graph.TerrainPalette;
import org.prelle.realmrunner.mapper.graph.TerrainPalette.TerrainDefinition;
import org.prelle.realmrunner.mapper.graph.WorldMap;
import org.prelle.realmrunner.mapper.mmp.MUDMappingProtocol.MMPArea;
import org.prelle.realmrunner.mapper.mmp.MUDMappingProtocol.MMPEnvironment;
import org.prelle.realmrunner.mapper.mmp.MUDMappingProtocol.MMPExit;
import org.prelle.realmrunner.mapper.mmp.MUDMappingProtocol.MMPRoom;

/**
 * Adapter to parse and convert MUD Mapping Protocol (MMP) XML maps
 * into {@link MapGraph} and {@link WorldMap} instances.
 */
public class MMPMapAdapter {

    private final static Logger logger = System.getLogger("mud.client.mapper.mmp");

    //-------------------------------------------------------------------
    public static MUDMappingProtocol read(InputStream in) throws IOException {
        MUDMappingProtocol mmp = MMPReader.read(in);
        logParsed(mmp, "InputStream");
        return mmp;
    }

    //-------------------------------------------------------------------
    public static MUDMappingProtocol read(Reader reader) throws IOException {
        MUDMappingProtocol mmp = MMPReader.read(reader);
        logParsed(mmp, "Reader");
        return mmp;
    }

    //-------------------------------------------------------------------
    public static MUDMappingProtocol read(String xml) throws IOException {
        MUDMappingProtocol mmp = MMPReader.read(new StringReader(xml != null ? xml : ""));
        logParsed(mmp, "String (" + (xml != null ? xml.length() : 0) + " chars)");
        return mmp;
    }

    //-------------------------------------------------------------------
    private static void logParsed(MUDMappingProtocol mmp, String source) {
        logger.log(Level.INFO, "Parsed MMP from {0}: {1} rooms, {2} areas, {3} environments",
                source,
                mmp.getRooms() != null ? mmp.getRooms().size() : 0,
                mmp.getAreas() != null ? mmp.getAreas().size() : 0,
                mmp.getEnvironments() != null ? mmp.getEnvironments().size() : 0);
    }

    //-------------------------------------------------------------------
    public static MapGraph parse(InputStream in, String zoneId) throws IOException {
        MUDMappingProtocol mmp = read(in);
        MapGraph graph = new MapGraph(zoneId != null ? zoneId : "default");
        merge(graph, mmp);
        return graph;
    }

    //-------------------------------------------------------------------
    public static MapGraph parse(String xml, String zoneId) throws IOException {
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

        // Area id -> zone id. Linked via the area id, since names may be missing
        // ("(unnamed)"), shared by several areas or differ from GMCP Room.Info
        Map<String, String> areaMap = new HashMap<>();
        if (mmp.getAreas() != null) {
            for (MMPArea area : mmp.getAreas()) {
                if (area.getId() != null && !area.getId().isBlank()) {
                    areaMap.put(area.getId(), worldMap.resolveAreaZone(area.getId(), area.getName()));
                }
            }
        }
        int ySign = detectYSign(mmp);

        applyEnvironmentColors(worldMap.getTerrainPalette(), mmp);

        logger.log(Level.INFO, "MMPMapAdapter.merge into WorldMap: {0} rooms, defaultZone={1}",
                mmp.getRooms() != null ? mmp.getRooms().size() : 0, defaultZoneId);

        MapGraph primaryGraph = null;

        if (mmp.getRooms() != null) {
            for (MMPRoom mmpRoom : mmp.getRooms()) {
                String zoneId = defaultZoneId;
                if (mmpRoom.getArea() != null && !mmpRoom.getArea().isBlank()) {
                    zoneId = areaMap.computeIfAbsent(mmpRoom.getArea(), id -> worldMap.resolveAreaZone(id, null));
                }
                if (zoneId == null || zoneId.isBlank()) {
                    zoneId = "default";
                }

                MapGraph zoneGraph = worldMap.getOrCreateZoneGraph(zoneId);
                if (primaryGraph == null) {
                    primaryGraph = zoneGraph;
                }

                applyYSign(zoneGraph, ySign);
                mergeRoom(zoneGraph, mmpRoom, envMap, zoneId, ySign);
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
        int ySign = detectYSign(mmp);
        applyYSign(graph, ySign);
        for (MMPRoom mmpRoom : mmp.getRooms()) {
            mergeRoom(graph, mmpRoom, envMap, zoneId, ySign);
        }
    }

    //-------------------------------------------------------------------
    /**
     * Determine the orientation of the Y axis from the exits. Our grid has
     * north at y-1 (like GraphicMUD), IRE maps have north at y+1.
     *
     * @return factor to multiply MMP y coordinates with: 1 or -1
     */
    static int detectYSign(MUDMappingProtocol mmp) {
        if (mmp.getRooms() == null) return 1;
        Map<String, MMPRoom> byId = new HashMap<>();
        for (MMPRoom room : mmp.getRooms()) {
            if (room.getId() != null && room.getCoord() != null) {
                byId.put(room.getId(), room);
            }
        }
        int votes = 0;
        for (MMPRoom room : byId.values()) {
            if (room.getExits() == null) continue;
            for (MMPExit exit : room.getExits()) {
                Direction dir = Direction.parse(exit.getDirection());
                if (dir == null || dir.getDelta() == null || dir.getDelta().y() == 0) continue;
                MMPRoom target = byId.get(exit.getTarget());
                if (target == null || !java.util.Objects.equals(target.getArea(), room.getArea())) continue;
                int dy = target.getCoord().getY() - room.getCoord().getY();
                if (dy == 0) continue;
                votes += (Integer.signum(dy) == Integer.signum(dir.getDelta().y())) ? 1 : -1;
            }
        }
        return (votes < 0) ? -1 : 1;
    }

    //-------------------------------------------------------------------
    private static void applyYSign(MapGraph graph, int ySign) {
        if (!graph.isServerYSignKnown()) {
            graph.setServerYSign(ySign);
            graph.setServerYSignKnown(true);
        }
    }

    //-------------------------------------------------------------------
    /**
     * Register the environments of the map as terrain colors. Rooms get the
     * environment name as terrain, so the name is the terrain id.
     * {@code htmlcolor} (IRE) is preferred over the xterm 256 color index in
     * {@code color}.
     *
     * @return number of environments with a usable color
     */
    static int applyEnvironmentColors(TerrainPalette palette, MUDMappingProtocol mmp) {
        if (palette == null || mmp.getEnvironments() == null) {
            return 0;
        }
        int count = 0;
        for (MMPEnvironment env : mmp.getEnvironments()) {
            if (env.getName() == null || env.getName().isBlank()) continue;
            String hex = environmentColor(env);
            if (hex == null) continue;
            palette.putDefinition(new TerrainDefinition(env.getName().trim(), env.getName().trim(), hex, null));
            count++;
        }
        if (count > 0) {
            logger.log(Level.INFO, "Registered {0} terrain colors from MMP environments", count);
        }
        return count;
    }

    //-------------------------------------------------------------------
    static String environmentColor(MMPEnvironment env) {
        String hex = TerrainPalette.normalizeHexColor(env.getHtmlcolor());
        if (hex != null) {
            return hex;
        }
        String color = env.getColor();
        if (color == null || color.isBlank()) {
            return null;
        }
        try {
            return TerrainPalette.ansi256ToHex(Integer.parseInt(color.trim()));
        } catch (NumberFormatException e) {
            return TerrainPalette.normalizeHexColor(color);
        }
    }

    //-------------------------------------------------------------------
    private static DoorState toDoorState(Integer door) {
        if (door == null) return DoorState.NONE;
        return switch (door) {
            case 1 -> DoorState.OPEN;
            case 2 -> DoorState.CLOSED;
            case 3 -> DoorState.LOCKED;
            default -> DoorState.NONE;
        };
    }

    //-------------------------------------------------------------------
    private static void mergeRoom(MapGraph graph, MMPRoom mmpRoom, Map<String, String> envMap, String zoneId, int ySign) {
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
            room.setCoord(new Coord3D(mmpRoom.getCoord().getX(), ySign * mmpRoom.getCoord().getY(), z));
            graph.setServerLayout(true);
        }

        if (mmpRoom.getExits() != null) {
            for (MMPExit exit : mmpRoom.getExits()) {
                if (exit.getDirection() != null) {
                    Direction dir = Direction.parse(exit.getDirection());
                    if (dir != null) {
                        ExitLink link = new ExitLink(roomId, exit.getTarget(), dir);
                        link.setDoorState(toDoorState(exit.getDoor()));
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
