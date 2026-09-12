package org.prelle.realmrunner.mapper.graph;

/**
 * Listener for changes in the MapGraph.
 */
public interface MapGraphListener {

    /**
     * Called when a room was added or updated in the graph.
     */
    default void onRoomUpdated(RoomNode room) {}

    /**
     * Called when a room was removed from the graph.
     */
    default void onRoomRemoved(String roomId) {}

    /**
     * Called when the active player position changed.
     */
    default void onCurrentRoomChanged(RoomNode previous, RoomNode current) {}

    /**
     * Called when the entire graph was cleared.
     */
    default void onGraphCleared() {}
}
