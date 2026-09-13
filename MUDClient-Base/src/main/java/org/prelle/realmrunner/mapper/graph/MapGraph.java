package org.prelle.realmrunner.mapper.graph;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Thread-safe graph container holding all known rooms, links, spatial indices,
 * and player tracking for the MUD world map.
 */
public class MapGraph {

    private final Map<String, RoomNode> rooms = new ConcurrentHashMap<>();
    private final Map<Coord3D, String> spatialIndex = new ConcurrentHashMap<>();
    private final List<MapGraphListener> listeners = new CopyOnWriteArrayList<>();

    private volatile String currentRoomId;
    private volatile String zoneId;
    private volatile Coord3D zoneAnchor;

    //-------------------------------------------------------------------
    public MapGraph() {
    }

    //-------------------------------------------------------------------
    public MapGraph(String zoneId) {
        this.zoneId = zoneId;
    }

    //-------------------------------------------------------------------
    public String getZoneId() {
        return zoneId;
    }

    public void setZoneId(String zoneId) {
        this.zoneId = zoneId;
    }

    //-------------------------------------------------------------------
    public Coord3D getZoneAnchor() {
        return zoneAnchor;
    }

    public void setZoneAnchor(Coord3D zoneAnchor) {
        this.zoneAnchor = zoneAnchor;
    }

    //-------------------------------------------------------------------
    public void addListener(MapGraphListener listener) {
        if (listener != null && !listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    //-------------------------------------------------------------------
    public void removeListener(MapGraphListener listener) {
        if (listener != null) {
            listeners.remove(listener);
        }
    }

    //-------------------------------------------------------------------
    public RoomNode getRoom(String roomId) {
        if (roomId == null) return null;
        return rooms.get(roomId);
    }

    //-------------------------------------------------------------------
    public RoomNode getRoomAt(Coord3D coord) {
        if (coord == null) return null;
        String id = spatialIndex.get(coord);
        return (id != null) ? rooms.get(id) : null;
    }

    //-------------------------------------------------------------------
    public Collection<RoomNode> getRooms() {
        return Collections.unmodifiableCollection(rooms.values());
    }

    //-------------------------------------------------------------------
    public int size() {
        return rooms.size();
    }

    //-------------------------------------------------------------------
    public boolean isEmpty() {
        return rooms.isEmpty();
    }

    //-------------------------------------------------------------------
    public List<RoomNode> getRoomsAtZ(int z) {
        List<RoomNode> result = new ArrayList<>();
        for (RoomNode room : rooms.values()) {
            if (room.getCoord() != null && room.getCoord().z() == z) {
                result.add(room);
            }
        }
        return result;
    }

    //-------------------------------------------------------------------
    public List<RoomNode> getRoomsInRadius(Coord3D center, int radius) {
        if (center == null) return Collections.emptyList();
        List<RoomNode> result = new ArrayList<>();
        for (RoomNode room : rooms.values()) {
            if (room.getCoord() != null && room.getCoord().manhattanDistance(center) <= radius) {
                result.add(room);
            }
        }
        return result;
    }

    //-------------------------------------------------------------------
    public RoomNode getCurrentRoom() {
        String id = currentRoomId;
        return (id != null) ? rooms.get(id) : null;
    }

    public String getCurrentRoomId() {
        return currentRoomId;
    }

    //-------------------------------------------------------------------
    public void setCurrentRoom(String roomId) {
        if (roomId == null && currentRoomId == null) return;
        if (roomId != null && roomId.equals(currentRoomId)) return;

        RoomNode previous = (currentRoomId != null) ? rooms.get(currentRoomId) : null;
        if (previous != null) {
            previous.setCurrent(false);
        }

        currentRoomId = roomId;
        RoomNode current = (roomId != null) ? rooms.get(roomId) : null;
        if (current != null) {
            current.setCurrent(true);
            current.setVisited(true);
        }

        fireCurrentRoomChanged(previous, current);
    }

    //-------------------------------------------------------------------
    public void upsertRoom(RoomNode room) {
        if (room == null || room.getId() == null) return;

        RoomNode existing = rooms.put(room.getId(), room);
        if (existing != null && existing.getCoord() != null && !existing.getCoord().equals(room.getCoord())) {
            spatialIndex.remove(existing.getCoord(), existing.getId());
        }
        if (room.getCoord() != null) {
            spatialIndex.put(room.getCoord(), room.getId());
        }

        if (room.isCurrent()) {
            setCurrentRoom(room.getId());
        }

        fireRoomUpdated(room);
    }

    //-------------------------------------------------------------------
    public void upsertLink(ExitLink link) {
        if (link == null || link.getFromRoomId() == null) return;

        RoomNode fromRoom = rooms.get(link.getFromRoomId());
        if (fromRoom != null) {
            fromRoom.addExit(link);
            fireRoomUpdated(fromRoom);
        }

        // If bidirectional, ensure reciprocal exit exists on target room if known
        if (link.isBidirectional() && link.getToRoomId() != null && link.getDirection() != null) {
            RoomNode toRoom = rooms.get(link.getToRoomId());
            if (toRoom != null) {
                Direction opposite = link.getDirection().opposite();
                ExitLink reciprocal = toRoom.getExit(opposite);
                if (reciprocal == null) {
                    reciprocal = new ExitLink(toRoom.getId(), fromRoom != null ? fromRoom.getId() : link.getFromRoomId(), opposite);
                    reciprocal.setBidirectional(true);
                    reciprocal.setDoorState(link.getDoorState());
                    reciprocal.setRoute(link.isRoute());
                    toRoom.addExit(reciprocal);
                    fireRoomUpdated(toRoom);
                }
            }
        }
    }

    //-------------------------------------------------------------------
    public RoomNode removeRoom(String roomId) {
        if (roomId == null) return null;
        RoomNode removed = rooms.remove(roomId);
        if (removed != null) {
            if (removed.getCoord() != null) {
                spatialIndex.remove(removed.getCoord(), roomId);
            }
            if (roomId.equals(currentRoomId)) {
                setCurrentRoom(null);
            }
            fireRoomRemoved(roomId);
        }
        return removed;
    }

    //-------------------------------------------------------------------
    public void clear() {
        rooms.clear();
        spatialIndex.clear();
        currentRoomId = null;
        fireGraphCleared();
    }

    //-------------------------------------------------------------------
    private void fireRoomUpdated(RoomNode room) {
        for (MapGraphListener listener : listeners) {
            try {
                listener.onRoomUpdated(room);
            } catch (Exception ignored) {}
        }
    }

    private void fireRoomRemoved(String roomId) {
        for (MapGraphListener listener : listeners) {
            try {
                listener.onRoomRemoved(roomId);
            } catch (Exception ignored) {}
        }
    }

    private void fireCurrentRoomChanged(RoomNode previous, RoomNode current) {
        for (MapGraphListener listener : listeners) {
            try {
                listener.onCurrentRoomChanged(previous, current);
            } catch (Exception ignored) {}
        }
    }

    private void fireGraphCleared() {
        for (MapGraphListener listener : listeners) {
            try {
                listener.onGraphCleared();
            } catch (Exception ignored) {}
        }
    }
}
