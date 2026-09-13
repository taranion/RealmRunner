package org.prelle.realmrunner.mapper;

import org.prelle.mudevents.PipeEvent;
import org.prelle.realmrunner.mapper.graph.Direction;
import org.prelle.realmrunner.mapper.graph.MapGraph;
import org.prelle.realmrunner.mapper.graph.RoomNode;
import org.prelle.realmrunner.mapper.graph.WorldMap;

/**
 * Domain pipeline event emitted when the MUD world map or player position is updated.
 * Decouples map visualization components (such as GUI MapView) from raw server protocols (e.g. GMCP).
 */
public class MapUpdateEvent implements PipeEvent {

    private final WorldMap worldMap;
    private final MapGraph activeGraph;
    private final RoomNode currentRoom;
    private final boolean zoneChanged;
    private final Direction movementDirection;

    //-------------------------------------------------------------------
    public MapUpdateEvent(WorldMap worldMap, MapGraph activeGraph, RoomNode currentRoom, boolean zoneChanged, Direction movementDirection) {
        this.worldMap = worldMap;
        this.activeGraph = activeGraph;
        this.currentRoom = currentRoom;
        this.zoneChanged = zoneChanged;
        this.movementDirection = movementDirection;
    }

    //-------------------------------------------------------------------
    public WorldMap getWorldMap() {
        return worldMap;
    }

    //-------------------------------------------------------------------
    public MapGraph getActiveGraph() {
        return activeGraph;
    }

    //-------------------------------------------------------------------
    public RoomNode getCurrentRoom() {
        return currentRoom;
    }

    //-------------------------------------------------------------------
    public boolean isZoneChanged() {
        return zoneChanged;
    }

    //-------------------------------------------------------------------
    public Direction getMovementDirection() {
        return movementDirection;
    }

    //-------------------------------------------------------------------
    @Override
    public String toString() {
        return "MapUpdateEvent[zone=" + (activeGraph != null ? activeGraph.getZoneId() : null)
                + ", room=" + (currentRoom != null ? currentRoom.getId() : null)
                + ", zoneChanged=" + zoneChanged
                + ", dir=" + movementDirection + "]";
    }
}
