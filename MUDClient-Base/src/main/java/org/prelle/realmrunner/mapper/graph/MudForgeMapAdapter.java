package org.prelle.realmrunner.mapper.graph;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import org.prelle.mud4j.gmcp.mudforge.MudForgeDoors;
import org.prelle.mud4j.gmcp.mudforge.MudForgeMapEntity;
import org.prelle.mud4j.gmcp.mudforge.MudForgeRoomKind;
import org.prelle.realmrunner.gmcp.MudForgeEntityTracker;

/**
 * Transfers MudForge.Map data (creatures/players per room, doors, room kinds)
 * onto the rooms of a map graph. Rooms are addressed by their Room.Info number,
 * which the graph knows as id or alias.
 */
public class MudForgeMapAdapter {

    //-------------------------------------------------------------------
    /**
     * Refresh the occupant markers of the given rooms
     */
    public static void updateOccupants(MapGraph graph, MudForgeEntityTracker tracker, Collection<Integer> rooms) {
        if (graph == null || tracker == null || rooms == null) return;
        for (Integer num : rooms) {
            RoomNode room = graph.getRoom(String.valueOf(num));
            if (room == null) continue;
            List<RoomOccupant> occupants = new ArrayList<>();
            for (MudForgeMapEntity e : tracker.inRoom(num)) {
                occupants.add(toOccupant(e));
            }
            if (occupants.isEmpty()) {
                room.setAttribute(RoomOccupant.ATTRIBUTE, null);
            } else {
                room.setAttribute(RoomOccupant.ATTRIBUTE, List.copyOf(occupants));
            }
            graph.upsertRoom(room);
        }
    }

    //-------------------------------------------------------------------
    static RoomOccupant toOccupant(MudForgeMapEntity e) {
        RoomOccupant.Kind kind;
        if (e.isInGroup()) {
            kind = RoomOccupant.Kind.GROUP;
        } else if (e.isPlayer()) {
            kind = RoomOccupant.Kind.PLAYER;
        } else if (e.isAggressive() || e.isFighting()) {
            kind = RoomOccupant.Kind.HOSTILE;
        } else if (e.isShop()) {
            kind = RoomOccupant.Kind.SHOP;
        } else {
            kind = RoomOccupant.Kind.CREATURE;
        }
        return new RoomOccupant(e.getName(), kind, e.getRank() > 0);
    }

    //-------------------------------------------------------------------
    /**
     * Set door states on the exits of the rooms. A side only counts where an exit exists.
     */
    public static void applyDoors(MapGraph graph, List<MudForgeDoors> doors) {
        if (graph == null || doors == null) return;
        for (MudForgeDoors d : doors) {
            RoomNode room = graph.getRoom(String.valueOf(d.room()));
            if (room == null) continue;
            for (MudForgeDoors.Side side : MudForgeDoors.Side.values()) {
                ExitLink link = room.getExit(Direction.valueOf(side.name()));
                if (link == null) continue;
                int state = d.stateOf(side);
                link.setDoorState(DoorState.values()[state]);
            }
            graph.upsertRoom(room);
        }
    }

    //-------------------------------------------------------------------
    public static void applyKinds(MapGraph graph, List<MudForgeRoomKind> kinds) {
        if (graph == null || kinds == null) return;
        for (MudForgeRoomKind k : kinds) {
            RoomNode room = graph.getRoom(String.valueOf(k.room()));
            if (room == null) continue;
            if (k.kind() == null || k.kind().isBlank()) {
                room.setAttribute(RoomOccupant.ATTRIBUTE_KIND, null);
            } else {
                room.setAttribute(RoomOccupant.ATTRIBUTE_KIND, k.kind());
            }
        }
    }
}
