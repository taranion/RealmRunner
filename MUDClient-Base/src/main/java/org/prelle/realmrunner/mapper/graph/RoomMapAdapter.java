package org.prelle.realmrunner.mapper.graph;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import org.prelle.mud4j.gmcp.Room.RoomMap;
import org.prelle.mud4j.gmcp.Room.RoomMap.MapRoom;

/**
 * Supplementary ingestion of the (non-standard) GMCP <code>Room.Map</code> package.
 * <p>
 * <code>Room.Map</code> does not carry room IDs, only a walking path from the
 * current room to each listed room. Rooms are therefore resolved by walking
 * that path along exits already known from <code>Room.Info</code>. Resolved rooms
 * without a name receive the name from the map. When the last step of a path
 * leads into the unknown, a stub exit is added so the connection becomes visible.
 * <p>
 * Rooms are never created from <code>Room.Map</code> alone, since without an ID
 * they could not be matched once they are entered later.
 */
public class RoomMapAdapter {

	private final static Logger logger = System.getLogger(RoomMapAdapter.class.getPackageName());

	private final static String UNKNOWN_NAME = "?";

	//-------------------------------------------------------------------
	/**
	 * @return The graph that was modified, or NULL if nothing changed
	 */
	public static MapGraph merge(WorldMap worldMap, RoomMap map) {
		if (worldMap == null || map == null || map.getRooms() == null) {
			return null;
		}
		String zoneId = (map.getArea() != null && !map.getArea().isBlank())
				? map.getArea()
				: worldMap.getCurrentZoneId();
		if (zoneId == null) {
			return null;
		}
		MapGraph graph = worldMap.getZoneGraph(zoneId);
		if (graph == null) {
			// Room.Info did not yet create this zone - nothing to attach to
			return null;
		}
		return merge(graph, map) ? graph : null;
	}

	//-------------------------------------------------------------------
	/**
	 * @return TRUE if the graph was modified
	 */
	public static boolean merge(MapGraph graph, RoomMap map) {
		RoomNode current = graph.getCurrentRoom();
		if (current == null) {
			return false;
		}

		// Sanity check: the map must describe the room we believe to be in.
		// Otherwise Room.Map and Room.Info are out of sync and paths would be resolved wrongly.
		for (MapRoom mRoom : map.getRooms()) {
			if (mRoom.isHere() && hasName(mRoom) && current.getName() != null
					&& !current.getName().equals(mRoom.getName())) {
				logger.log(Level.WARNING, "Room.Map is centered on ''{0}'', but current room is ''{1}'' - ignoring",
						mRoom.getName(), current.getName());
				return false;
			}
		}

		List<MapRoom> sorted = new ArrayList<>(map.getRooms());
		sorted.sort(Comparator.comparingInt(r -> (r.getPath() == null) ? 0 : r.getPath().size()));

		boolean changed = false;
		for (MapRoom mRoom : sorted) {
			changed |= mergeRoom(graph, current, mRoom);
		}
		return changed;
	}

	//-------------------------------------------------------------------
	private static boolean mergeRoom(MapGraph graph, RoomNode current, MapRoom mRoom) {
		List<String> path = (mRoom.getPath() != null) ? mRoom.getPath() : List.of();
		RoomNode node = current;
		for (int i = 0; i < path.size(); i++) {
			Direction dir = Direction.parse(path.get(i));
			if (dir == null || dir == Direction.OTHER) {
				return false;
			}
			ExitLink exit = node.getExit(dir);
			RoomNode next = (exit != null && !exit.isStub()) ? graph.getRoom(exit.getToRoomId()) : null;
			if (next == null) {
				// Only the final step may be unknown: then the map tells us there is an exit
				if (i == path.size() - 1 && exit == null) {
					node.addExit(ExitLink.stub(node.getId(), dir));
					return true;
				}
				return false;
			}
			node = next;
		}

		if (mRoom.isKnown() && hasName(mRoom) && (node.getName() == null || node.getName().isBlank())) {
			node.setName(mRoom.getName());
			return true;
		}
		return false;
	}

	//-------------------------------------------------------------------
	private static boolean hasName(MapRoom mRoom) {
		return mRoom.getName() != null && !mRoom.getName().isBlank() && !UNKNOWN_NAME.equals(mRoom.getName().trim());
	}

}
