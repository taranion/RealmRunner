package org.prelle.realmrunner.mapper.graph;

/**
 * State of a door or barrier on an exit link.
 */
public enum DoorState {
    NONE,
    OPEN,
    CLOSED,
    LOCKED;

    public boolean isPassable() {
        return this == NONE || this == OPEN;
    }

    public boolean isClosedOrLocked() {
        return this == CLOSED || this == LOCKED;
    }
}
