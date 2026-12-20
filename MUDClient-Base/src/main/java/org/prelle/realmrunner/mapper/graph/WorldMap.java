package org.prelle.realmrunner.mapper.graph;

import java.util.Collection;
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
    public void clear() {
        zoneGraphs.clear();
        terrainPalette.clear();
        currentZoneId = null;
    }
}
