package org.prelle.realmrunner.mapper.graph;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Represents a single room node in the MUD world map graph.
 */
public class RoomNode {

    private String id;
    private String name;
    private String zone;
    private String terrain;
    /** Indoor flag reported by the server - {@code null} when unknown */
    private Boolean indoors;
    private Coord3D coord;
    private boolean visited;
    private boolean current;
    private boolean route;
    private boolean destination;

    private final Map<Direction, ExitLink> exits = new EnumMap<>(Direction.class);
    private final List<ExitLink> customExits = new ArrayList<>();
    private final Map<String, Object> attributes = new HashMap<>();
    /**
     * Other identifiers the server uses for this room (e.g. a numeric "num"
     * besides a path-like "id"). Resolved by {@link MapGraph#getRoom(String)}.
     */
    private final Set<String> aliases = ConcurrentHashMap.newKeySet();

    //-------------------------------------------------------------------
    public RoomNode() {
    }

    //-------------------------------------------------------------------
    public RoomNode(String id) {
        this.id = id;
    }

    //-------------------------------------------------------------------
    public RoomNode(String id, String name, Coord3D coord) {
        this.id = id;
        this.name = name;
        this.coord = coord;
    }

    //-------------------------------------------------------------------
    /** Use {@link MapGraph#addAlias(RoomNode, String)} for rooms already in a graph */
    public void addAlias(String alias) {
        if (alias != null && !alias.isBlank() && !alias.equals(id)) {
            aliases.add(alias);
        }
    }

    public Set<String> getAliases() {
        return Collections.unmodifiableSet(aliases);
    }

    /** @return TRUE if the id or one of the aliases matches */
    public boolean isKnownAs(String key) {
        return key != null && (key.equals(id) || aliases.contains(key));
    }

    //-------------------------------------------------------------------
    public void addExit(ExitLink exit) {
        if (exit == null) return;
        exit.setFromRoomId(this.id);
        if (exit.getDirection() != null && exit.getDirection() != Direction.OTHER) {
            exits.put(exit.getDirection(), exit);
        } else {
            customExits.removeIf(e -> Objects.equals(e.getCustomCommand(), exit.getCustomCommand()));
            customExits.add(exit);
        }
    }

    //-------------------------------------------------------------------
    public void removeExit(Direction direction) {
        if (direction != null && direction != Direction.OTHER) {
            exits.remove(direction);
        }
    }

    //-------------------------------------------------------------------
    public ExitLink getExit(Direction direction) {
        if (direction == null || direction == Direction.OTHER) return null;
        return exits.get(direction);
    }

    //-------------------------------------------------------------------
    public boolean hasExit(Direction direction) {
        return direction != null && exits.containsKey(direction);
    }

    //-------------------------------------------------------------------
    public Map<Direction, ExitLink> getStandardExits() {
        return Collections.unmodifiableMap(exits);
    }

    //-------------------------------------------------------------------
    public List<ExitLink> getCustomExits() {
        return Collections.unmodifiableList(customExits);
    }

    //-------------------------------------------------------------------
    public Collection<ExitLink> getAllExits() {
        List<ExitLink> all = new ArrayList<>(exits.values());
        all.addAll(customExits);
        return Collections.unmodifiableCollection(all);
    }

    //-------------------------------------------------------------------
    public void setAttribute(String key, Object value) {
        if (value == null) {
            attributes.remove(key);
        } else {
            attributes.put(key, value);
        }
    }

    //-------------------------------------------------------------------
    @SuppressWarnings("unchecked")
    public <T> T getAttribute(String key) {
        return (T) attributes.get(key);
    }

    //-------------------------------------------------------------------
    public Map<String, Object> getAttributes() {
        return Collections.unmodifiableMap(attributes);
    }

    //-------------------------------------------------------------------
    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getZone() {
        return zone;
    }

    public void setZone(String zone) {
        this.zone = zone;
    }

    public String getTerrain() {
        return terrain;
    }

    public void setTerrain(String terrain) {
        this.terrain = terrain;
    }

    /**
     * @return the indoor flag as reported by the server, or {@code null} if unknown
     */
    public Boolean getIndoors() {
        return indoors;
    }

    public void setIndoors(Boolean indoors) {
        this.indoors = indoors;
    }

    /**
     * A room counts as indoors if the server flagged it as such, or - lacking
     * such a flag - if its terrain is called "inside"/"indoors".
     */
    public boolean isIndoors() {
        if (indoors != null) {
            return indoors;
        }
        return terrain != null
                && (terrain.equalsIgnoreCase("inside") || terrain.equalsIgnoreCase("indoors") || terrain.equalsIgnoreCase("indoor"));
    }

    public Coord3D getCoord() {
        return coord;
    }

    public void setCoord(Coord3D coord) {
        this.coord = coord;
    }

    public boolean isVisited() {
        return visited;
    }

    public void setVisited(boolean visited) {
        this.visited = visited;
    }

    public boolean isCurrent() {
        return current;
    }

    public void setCurrent(boolean current) {
        this.current = current;
    }

    public boolean isRoute() {
        return route;
    }

    public void setRoute(boolean route) {
        this.route = route;
    }

    public boolean isDestination() {
        return destination;
    }

    public void setDestination(boolean destination) {
        this.destination = destination;
    }

    //-------------------------------------------------------------------
    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        RoomNode roomNode = (RoomNode) o;
        return Objects.equals(id, roomNode.id);
    }

    //-------------------------------------------------------------------
    @Override
    public int hashCode() {
        return Objects.hash(id);
    }

    //-------------------------------------------------------------------
    @Override
    public String toString() {
        return "RoomNode{" +
               "id='" + id + '\'' +
               ", name='" + name + '\'' +
               ", coord=" + coord +
               ", terrain='" + terrain + '\'' +
               ", exits=" + exits.keySet() +
               '}';
    }
}
