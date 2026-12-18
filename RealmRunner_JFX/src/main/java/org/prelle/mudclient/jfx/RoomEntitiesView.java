package org.prelle.mudclient.jfx;

import org.prelle.mud4j.gmcp.mudstandards.room.GMCPRoomEntities;

/**
 * Native JavaFX component for displaying entities (mobiles, items, players)
 * in the current room from the GMCP mudstd.room.entities package and
 * domain EntityList events.
 */
public class RoomEntitiesView extends EntitiesView {

    public RoomEntitiesView() {
        super("Your Surroundings");
        setWaitingPlaceholderText("Waiting for server data...");
        setEmptyPlaceholderText("Nothing of interest here.");
    }

    public void handleEntities(GMCPRoomEntities entities) {
        handleRoomEntities(entities);
    }
}
