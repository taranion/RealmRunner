package org.prelle.realmrunner.mapper.graph;

import java.util.Collection;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Manages zone-specific MapGraphs for the MUD world.
 * Isolates each zone into its own graph to keep maps manageable and performant,
 * while allowing cross-zone boundary rooms to be drawn on the active zone map.
 */
public class WorldMap {

    private final Map<String, MapGraph> zoneGraphs = new ConcurrentHashMap<>();
    private final TerrainPalette terrainPalette = new TerrainPalette();
    private volatile String currentZoneId;
    /**
     * Server area id (e.g. IRE area number from MMP maps and Room.Info coords)
     * to zone id. Lets rooms from GMCP and from MMP maps end up in the same zone
     * even when the area names differ, and keeps areas sharing a name apart.
     */
    private final Map<String, String> areaZones = new ConcurrentHashMap<>();
    private volatile boolean areaZonesDirty;

    //-------------------------------------------------------------------
    public WorldMap() {
    }

    //-------------------------------------------------------------------
    public TerrainPalette getTerrainPalette() {
        return terrainPalette;
    }

    //-------------------------------------------------------------------
    public MapGraph getZoneGraph(String zoneId) {
        if (zoneId == null) return null;
        return zoneGraphs.get(zoneId);
    }

    //-------------------------------------------------------------------
    public MapGraph getOrCreateZoneGraph(String zoneId) {
        if (zoneId == null || zoneId.isBlank()) {
            zoneId = "default";
        }
        final String zid = zoneId;
        return zoneGraphs.computeIfAbsent(zid, MapGraph::new);
    }

    //-------------------------------------------------------------------
    public MapGraph getCurrentZoneGraph() {
        return (currentZoneId != null) ? getOrCreateZoneGraph(currentZoneId) : null;
    }

    //-------------------------------------------------------------------
    public String getCurrentZoneId() {
        return currentZoneId;
    }

    public void setCurrentZoneId(String currentZoneId) {
        this.currentZoneId = currentZoneId;
    }

    //-------------------------------------------------------------------
    public boolean hasZone(String zoneId) {
        return zoneId != null && zoneGraphs.containsKey(zoneId);
    }

    //-------------------------------------------------------------------
    public int getZoneCount() {
        return zoneGraphs.size();
    }

    //-------------------------------------------------------------------
    public Collection<MapGraph> getAllZoneGraphs() {
        return Collections.unmodifiableCollection(zoneGraphs.values());
    }

    //-------------------------------------------------------------------
    public static String fallbackAreaZoneName(String areaId) {
        return "Area " + areaId;
    }

    //-------------------------------------------------------------------
    public String getZoneForArea(String areaId) {
        return (areaId != null) ? areaZones.get(areaId) : null;
    }

    //-------------------------------------------------------------------
    public void setZoneForArea(String areaId, String zoneId) {
        if (areaId == null || zoneId == null) return;
        if (!zoneId.equals(areaZones.put(areaId, zoneId))) {
            areaZonesDirty = true;
        }
    }

    //-------------------------------------------------------------------
    public Map<String, String> getAreaZones() {
        return Collections.unmodifiableMap(areaZones);
    }

    //-------------------------------------------------------------------
    /**
     * @return {@code true} once after the area to zone mapping changed
     */
    public boolean consumeAreaZonesDirty() {
        boolean dirty = areaZonesDirty;
        areaZonesDirty = false;
        return dirty;
    }

    //-------------------------------------------------------------------
    /**
     * Determine the zone for a server area. An area seen before keeps its zone.
     * New areas are named after the area name; areas without a usable name get
     * {@code "Area <id>"}, and a name already used by another area gets the id
     * appended. A placeholder zone {@code "Area <id>"} is renamed as soon as a
     * usable name becomes known.
     *
     * @param areaId   Server area id
     * @param areaName Area name as reported by the server, may be null
     * @return Zone id, or {@code null} if {@code areaId} is null
     */
    public synchronized String resolveAreaZone(String areaId, String areaName) {
        if (areaId == null || areaId.isBlank()) {
            return null;
        }
        String name = usableAreaName(areaName);
        String fallback = fallbackAreaZoneName(areaId);
        String known = areaZones.get(areaId);
        if (known != null && (name == null || !known.equals(fallback))) {
            return known;
        }
        String zoneId = (name != null) ? name : fallback;
        if (isZoneNameUsedByOtherArea(zoneId, areaId)) {
            zoneId = zoneId + " [" + areaId + "]";
        }
        if (known != null && !known.equals(zoneId)) {
            renameZone(known, zoneId);
        }
        setZoneForArea(areaId, zoneId);
        return zoneId;
    }

    //-------------------------------------------------------------------
    private static String usableAreaName(String areaName) {
        if (areaName == null) return null;
        String trimmed = areaName.trim();
        if (trimmed.isEmpty() || trimmed.equalsIgnoreCase("(unnamed)")) {
            return null;
        }
        return trimmed;
    }

    //-------------------------------------------------------------------
    private boolean isZoneNameUsedByOtherArea(String zoneId, String areaId) {
        for (Map.Entry<String, String> entry : areaZones.entrySet()) {
            if (entry.getValue().equals(zoneId) && !entry.getKey().equals(areaId)) {
                return true;
            }
        }
        return false;
    }

    //-------------------------------------------------------------------
    /**
     * Rename a zone. If a zone with the new id exists already, the rooms of the
     * old zone are merged into it.
     */
    public synchronized void renameZone(String oldZoneId, String newZoneId) {
        if (oldZoneId == null || newZoneId == null || oldZoneId.equals(newZoneId)) {
            return;
        }
        MapGraph old = zoneGraphs.remove(oldZoneId);
        if (old != null) {
            MapGraph target = zoneGraphs.get(newZoneId);
            if (target == null) {
                old.setZoneId(newZoneId);
                for (RoomNode room : old.getRooms()) {
                    room.setZone(newZoneId);
                }
                zoneGraphs.put(newZoneId, old);
            } else {
                String currentRoomId = old.getCurrentRoomId();
                for (RoomNode room : new ArrayList<>(old.getRooms())) {
                    room.setZone(newZoneId);
                    target.upsertRoom(room);
                }
                if (currentRoomId != null) {
                    target.setCurrentRoom(currentRoomId);
                }
                if (old.isServerLayout()) {
                    target.setServerLayout(true);
                }
            }
        }
        for (Map.Entry<String, String> entry : areaZones.entrySet()) {
            if (entry.getValue().equals(oldZoneId)) {
                entry.setValue(newZoneId);
                areaZonesDirty = true;
            }
        }
        if (oldZoneId.equals(currentZoneId)) {
            currentZoneId = newZoneId;
        }
    }

    //-------------------------------------------------------------------
    public void clear() {
        zoneGraphs.clear();
        terrainPalette.clear();
        areaZones.clear();
        areaZonesDirty = false;
        currentZoneId = null;
    }
}
