package org.prelle.realmrunner.mapper.graph;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;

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
    /**
     * Monotonic counter bumped on structural/topology mutations (rooms, exits,
     * merges, flips, slices), but NOT when a solver applies computed coordinates.
     * Allows background constraint layout runs to detect and discard stale results.
     */
    private final AtomicLong layoutGeneration = new AtomicLong();

    private volatile String currentRoomId;
    private volatile String zoneId;
    private volatile Coord3D zoneAnchor;
    /**
     * Factor applied to server-provided Y coordinates. Our grid grows southwards,
     * most servers grow northwards (-1). Corrected once a north/south move was observed.
     */
    private volatile int serverYSign = -1;
    private volatile boolean serverYSignKnown;
    /**
     * True when room coordinates in this zone are provided authoritatively by
     * the server (e.g. via an attached MMP map or Room.Info grid coordinates).
     * Disables automatic and manual graph relayouts so those positions are preserved.
     */
    private volatile boolean serverLayout;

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

    public void setServerYSign(int sign) {
        if (sign == 1 || sign == -1) {
            this.serverYSign = sign;
        }
    }

    public boolean isServerYSignKnown() {
        return serverYSignKnown;
    }

    public void setServerYSignKnown(boolean known) {
        this.serverYSignKnown = known;
    }

    public boolean isServerLayout() {
        return serverLayout;
    }

    public void setServerLayout(boolean serverLayout) {
        this.serverLayout = serverLayout;
    }

    //-------------------------------------------------------------------
    public long getLayoutGeneration() {
        return layoutGeneration.get();
    }

    //-------------------------------------------------------------------
    /**
     * Mirror all rooms at the X axis, after the Y direction of server
     * coordinates turned out to be the other way round
     */
    public synchronized void flipY() {
        layoutGeneration.incrementAndGet();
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
        layoutGeneration.incrementAndGet();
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
    /**
     * Atomically apply new coordinates to a batch of rooms, keeping
     * {@code spatialIndex} consistent and notifying listeners once per changed room.
     */
    public synchronized void applyCoordinates(Map<RoomNode, Coord3D> newCoords) {
        applyCoordinatesInternal(newCoords, null);
    }

    //-------------------------------------------------------------------
    /**
     * Atomically apply new coordinates only if {@link #getLayoutGeneration()}
     * still equals {@code expectedGeneration} (and the graph is not server-laid-out).
     *
     * @return {@code true} if the coordinates were applied, {@code false} if stale/skipped
     */
    public synchronized boolean applyCoordinatesIfGenerationMatches(Map<RoomNode, Coord3D> newCoords, long expectedGeneration) {
        return applyCoordinatesInternal(newCoords, expectedGeneration);
    }

    //-------------------------------------------------------------------
    private boolean applyCoordinatesInternal(Map<RoomNode, Coord3D> newCoords, Long expectedGeneration) {
        if (newCoords == null || newCoords.isEmpty()) return false;
        if (expectedGeneration != null && (serverLayout || layoutGeneration.get() != expectedGeneration)) {
            return false;
        }
        List<RoomNode> changed = new ArrayList<>();
        for (Map.Entry<RoomNode, Coord3D> entry : newCoords.entrySet()) {
            RoomNode room = entry.getKey();
            Coord3D next = entry.getValue();
            if (room == null || !rooms.containsKey(room.getId())) continue;
            Coord3D old = room.getCoord();
            if (old != null) {
                spatialIndex.remove(old, room.getId());
            }
            if (!java.util.Objects.equals(old, next)) {
                changed.add(room);
            }
        }
        for (Map.Entry<RoomNode, Coord3D> entry : newCoords.entrySet()) {
            RoomNode room = entry.getKey();
            Coord3D next = entry.getValue();
            if (room == null || !rooms.containsKey(room.getId())) continue;
            room.setCoord(next);
            if (next != null) {
                spatialIndex.put(next, room.getId());
            }
        }
        for (RoomNode room : changed) {
            fireRoomUpdated(room);
        }
        return true;
    }

    //-------------------------------------------------------------------
    /**
     * Ensure {@code target} on its Z-level is unoccupied by slicing the grid
     * between the origin room and {@code target}, shifting the half-plane
     * containing {@code target} by one cell in {@code direction}.
     * <p>
     * For diagonal directions, the axis that shifts fewer rooms is chosen.
     *
     * @param target    Coordinate that needs to be vacated
     * @param direction Movement direction leading into {@code target}
     * @return {@code true} if rooms were shifted, {@code false} otherwise
     */
    public synchronized boolean makeSpaceAt(Coord3D target, Direction direction) {
        if (target == null || direction == null) return false;
        if (getRoomAt(target) == null) return false;

        int dx = Integer.signum(direction.getDx());
        int dy = Integer.signum(direction.getDy());
        if (dx == 0 && dy == 0) return false;

        List<RoomNode> toShift;
        int shiftX = 0;
        int shiftY = 0;

        if (dx != 0 && dy != 0) {
            List<RoomNode> alongX = collectHalfPlaneX(target, dx);
            List<RoomNode> alongY = collectHalfPlaneY(target, dy);
            if (alongX.size() <= alongY.size()) {
                toShift = alongX;
                shiftX = dx;
            } else {
                toShift = alongY;
                shiftY = dy;
            }
        } else if (dx != 0) {
            toShift = collectHalfPlaneX(target, dx);
            shiftX = dx;
        } else {
            toShift = collectHalfPlaneY(target, dy);
            shiftY = dy;
        }

        if (toShift.isEmpty()) return false;
        layoutGeneration.incrementAndGet();

        // Remove all old keys first so shifted rooms cannot collide in spatialIndex
        for (RoomNode room : toShift) {
            spatialIndex.remove(room.getCoord(), room.getId());
        }
        for (RoomNode room : toShift) {
            Coord3D next = room.getCoord().plus(shiftX, shiftY, 0);
            room.setCoord(next);
            spatialIndex.put(next, room.getId());
        }
        for (RoomNode room : toShift) {
            fireRoomUpdated(room);
        }
        return true;
    }

    //-------------------------------------------------------------------
    private List<RoomNode> collectHalfPlaneX(Coord3D target, int dx) {
        List<RoomNode> result = new ArrayList<>();
        for (RoomNode room : rooms.values()) {
            Coord3D c = room.getCoord();
            if (c != null && c.z() == target.z()) {
                if ((dx > 0 && c.x() >= target.x()) || (dx < 0 && c.x() <= target.x())) {
                    result.add(room);
                }
            }
        }
        return result;
    }

    //-------------------------------------------------------------------
    private List<RoomNode> collectHalfPlaneY(Coord3D target, int dy) {
        List<RoomNode> result = new ArrayList<>();
        for (RoomNode room : rooms.values()) {
            Coord3D c = room.getCoord();
            if (c != null && c.z() == target.z()) {
                if ((dy > 0 && c.y() >= target.y()) || (dy < 0 && c.y() <= target.y())) {
                    result.add(room);
                }
            }
        }
        return result;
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
        layoutGeneration.incrementAndGet();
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
        if (keep.getIndoors() == null) keep.setIndoors(drop.getIndoors());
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
        layoutGeneration.incrementAndGet();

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
            layoutGeneration.incrementAndGet();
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
                    layoutGeneration.incrementAndGet();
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
            layoutGeneration.incrementAndGet();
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
        layoutGeneration.incrementAndGet();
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
