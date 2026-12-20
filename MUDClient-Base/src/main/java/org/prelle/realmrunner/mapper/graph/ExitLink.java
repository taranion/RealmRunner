package org.prelle.realmrunner.mapper.graph;

import java.util.Objects;

/**
 * Represents a connection/exit from one room to another.
 * If toRoomId is null, this represents an unresolved / unexplored exit ("stub").
 */
public class ExitLink {

    private String fromRoomId;
    private String toRoomId;
    private Direction direction;
    private String customCommand;
    private DoorState doorState = DoorState.NONE;
    private boolean bidirectional = true;
    private boolean route;
    private boolean oneWay;
    /** True if this exit was inferred as a reciprocal link rather than reported by the server */
    private boolean inferred;
    private int weight = 1;

    //-------------------------------------------------------------------
    public ExitLink() {
    }

    //-------------------------------------------------------------------
    public ExitLink(String fromRoomId, String toRoomId, Direction direction) {
        this.fromRoomId = fromRoomId;
        this.toRoomId = toRoomId;
        this.direction = direction;
    }

    //-------------------------------------------------------------------
    public static ExitLink stub(Direction direction) {
        return new ExitLink(null, null, direction);
    }

    public static ExitLink stub(String fromRoomId, Direction direction) {
        return new ExitLink(fromRoomId, null, direction);
    }

    //-------------------------------------------------------------------
    public boolean isStub() {
        return toRoomId == null || toRoomId.isBlank();
    }

    //-------------------------------------------------------------------
    public boolean isClosed() {
        return doorState == DoorState.CLOSED || doorState == DoorState.LOCKED;
    }

    //-------------------------------------------------------------------
    public boolean isLocked() {
        return doorState == DoorState.LOCKED;
    }

    //-------------------------------------------------------------------
    public String getFromRoomId() {
        return fromRoomId;
    }

    public void setFromRoomId(String fromRoomId) {
        this.fromRoomId = fromRoomId;
    }

    public String getToRoomId() {
        return toRoomId;
    }

    public void setToRoomId(String toRoomId) {
        this.toRoomId = toRoomId;
    }

    public Direction getDirection() {
        return direction;
    }

    public void setDirection(Direction direction) {
        this.direction = direction;
    }

    public String getCustomCommand() {
        return customCommand;
    }

    public void setCustomCommand(String customCommand) {
        this.customCommand = customCommand;
    }

    public DoorState getDoorState() {
        return doorState;
    }

    public void setDoorState(DoorState doorState) {
        this.doorState = (doorState != null) ? doorState : DoorState.NONE;
    }

    public boolean isBidirectional() {
        return bidirectional;
    }

    public void setBidirectional(boolean bidirectional) {
        this.bidirectional = bidirectional;
    }

    public boolean isRoute() {
        return route;
    }

    public void setRoute(boolean route) {
        this.route = route;
    }

    public boolean isOneWay() {
        return oneWay;
    }

    public void setOneWay(boolean oneWay) {
        this.oneWay = oneWay;
    }

    public boolean isInferred() {
        return inferred;
    }

    public void setInferred(boolean inferred) {
        this.inferred = inferred;
    }

    public int getWeight() {
        return weight;
    }

    public void setWeight(int weight) {
        this.weight = weight;
    }

    //-------------------------------------------------------------------
    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        ExitLink exitLink = (ExitLink) o;
        return Objects.equals(fromRoomId, exitLink.fromRoomId) &&
               Objects.equals(toRoomId, exitLink.toRoomId) &&
               direction == exitLink.direction;
    }

    //-------------------------------------------------------------------
    @Override
    public int hashCode() {
        return Objects.hash(fromRoomId, toRoomId, direction);
    }

    //-------------------------------------------------------------------
    @Override
    public String toString() {
        return "ExitLink{" +
               "from='" + fromRoomId + '\'' +
               ", to='" + toRoomId + '\'' +
               ", dir=" + direction +
               ", door=" + doorState +
               ", stub=" + isStub() +
               '}';
    }
}
