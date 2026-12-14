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
    /** Alternative room identifier to primary room id */
    private final Map<String, String> aliasIndex = new ConcurrentHashMap<>();
    private final List<MapGraphListener> listeners = new CopyOnWriteArrayList<>();

    private volatile String currentRoomId;
    private volatile String zoneId;
    private volatile Coord3D zoneAnchor;
    /**
     * Factor applied to server-provided Y coordinates. Our grid grows southwards,
     * most servers grow northwards (-1). Corrected once a north/south move was observed.
     */
    private volatile int serverYSign = -1;
    private volatile boolean serverYSignKnown;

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
    public int getServerYSign() {
        return serverYSign;
    }

    public boolean isServerYSignKnown() {
        return serverYSignKnown;
    }

    public void setServerYSignKnown(boolean known) {
        this.serverYSignKnown = known;
    }

    //-------------------------------------------------------------------
    /**
     * Mirror all rooms at the X axis, after the Y direction of server
     * coordinates turned out to be the other way round
     */
    public synchronized void flipY() {
        serverYSign = -serverYSign;
        spatialIndex.clear();
        for (RoomNode room : rooms.values()) {
            Coord3D c = room.getCoord();
            if (c != null) {
                c = new Coord3D(c.x(), -c.y(), c.z());
                room.setCoord(c);
                spatialIndex.putIfAbsent(c, room.getId());
            }
        }
        for (RoomNode room : rooms.values()) {
            fireRoomUpdated(room);
        }
    }

    //-------------------------------------------------------------------
    /**
     * Change the coordinate of a room and keep the spatial index consistent
     * @param coord New coordinate, or NULL to make the room unplaced
     */
    public synchronized void moveRoom(RoomNode room, Coord3D coord) {
        if (room == null) return;
        Coord3D old = room.getCoord();
        if (old != null) {
            spatialIndex.remove(old, room.getId());
        }
        room.setCoord(coord);
        if (coord != null && rooms.containsKey(room.getId())) {
            spatialIndex.put(coord, room.getId());
        }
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
    /**
     * @param roomId Primary id or any alias of the room
     */
    public RoomNode getRoom(String roomId) {
        if (roomId == null) return null;
        RoomNode room = rooms.get(roomId);
        if (room == null) {
            String primary = aliasIndex.get(roomId);
            if (primary != null) {
                room = rooms.get(primary);
            }
        }
        return room;
    }

    //-------------------------------------------------------------------
    /**
     * @return The first room known under one of the given ids or aliases, or NULL
     */
    public RoomNode findRoom(Collection<String> keys) {
        if (keys == null) return null;
        for (String key : keys) {
            RoomNode room = getRoom(key);
            if (room != null) return room;
        }
        return null;
    }

    //-------------------------------------------------------------------
    /**
     * Register an alternative identifier for a room. If the alias currently
     * names a different room, that room is merged into this one.
     */
    public synchronized void addAlias(RoomNode room, String alias) {
        if (room == null || alias == null || alias.isBlank() || alias.equals(room.getId())) return;
        RoomNode other = getRoom(alias);
        if (other != null && other != room) {
            mergeInto(room, other);
            return;
        }
        room.addAlias(alias);
        if (rooms.containsKey(room.getId())) {
            aliasIndex.put(alias, room.getId());
        }
    }

    //-------------------------------------------------------------------
    /**
     * Two nodes turned out to be the same room (e.g. one created from a path,
     * one from a number). Keep the first, move exits, aliases and incoming links.
     */
    public synchronized void mergeInto(RoomNode keep, RoomNode drop) {
        if (keep == null || drop == null || keep == drop) return;
        String dropId = drop.getId();
        boolean wasCurrent = dropId.equals(currentRoomId);
        removeRoom(dropId);
        // Identity
        keep.addAlias(dropId);
        aliasIndex.put(dropId, keep.getId());
        for (String alias : drop.getAliases()) {
            keep.addAlias(alias);
            aliasIndex.put(alias, keep.getId());
        }
        // Properties the kept node does not know yet
        if (keep.getName() == null) keep.setName(drop.getName());
        if (keep.getZone() == null) keep.setZone(drop.getZone());
        if (keep.getTerrain() == null) keep.setTerrain(drop.getTerrain());
        if (keep.getCoord() == null && drop.getCoord() != null) moveRoom(keep, drop.getCoord());
        if (drop.isVisited()) keep.setVisited(true);
        // Exits
        for (ExitLink link : drop.getAllExits()) {
            if (link.getDirection() != null && link.getDirection() != Direction.OTHER) {
                ExitLink mine = keep.getExit(link.getDirection());
                if (mine != null && !mine.isStub()) continue;
            }
            link.setFromRoomId(keep.getId());
            keep.addExit(link);
        }
        // Incoming links
        for (RoomNode room : rooms.values()) {
            for (ExitLink link : room.getAllExits()) {
                if (dropId.equals(link.getToRoomId())) {
                    link.setToRoomId(keep.getId());
                }
            }
        }
        if (wasCurrent) {
            setCurrentRoom(keep.getId());
        }
        fireRoomUpdated(keep);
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

        RoomNode current = (roomId != null) ? getRoom(roomId) : null;
        if (current != null) {
            roomId = current.getId();
        }
        currentRoomId = roomId;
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
        for (String alias : room.getAliases()) {
            aliasIndex.put(alias, room.getId());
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
            aliasIndex.values().removeIf(roomId::equals);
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
        aliasIndex.clear();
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
