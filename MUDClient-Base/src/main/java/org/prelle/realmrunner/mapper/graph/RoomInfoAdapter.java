package org.prelle.realmrunner.mapper.graph;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.prelle.mud4j.gmcp.Room.RoomInfo;

/**
 * Ingestion adapter to convert and merge standard GMCP Room.Info payloads
 * (e.g. from Aardwolf or IRE MUDs) into a MapGraph and WorldMap.
 * Handles incremental relative mapping when server coordinates are static or area-level.
 */
public class RoomInfoAdapter {

    //-------------------------------------------------------------------
    public static MapGraph merge(WorldMap worldMap, RoomInfo roomInfo) {
        return merge(worldMap, roomInfo, null);
    }

    //-------------------------------------------------------------------
    public static MapGraph merge(WorldMap worldMap, RoomInfo roomInfo, Direction pendingDirection) {
        if (worldMap == null || roomInfo == null) {
            return null;
        }

        // Determine zone
        String zoneId = roomInfo.getZone();
        if (zoneId == null || zoneId.isBlank()) {
            zoneId = roomInfo.getArea();
        }
        if (zoneId == null || zoneId.isBlank()) {
            zoneId = "default";
        }

        MapGraph zoneGraph = worldMap.getOrCreateZoneGraph(zoneId);
        worldMap.setCurrentZoneId(zoneId);

        merge(zoneGraph, roomInfo, pendingDirection);
        return zoneGraph;
    }

    //-------------------------------------------------------------------
    public static void merge(MapGraph graph, RoomInfo roomInfo) {
        merge(graph, roomInfo, null);
    }

    //-------------------------------------------------------------------
    public static void merge(MapGraph graph, RoomInfo roomInfo, Direction pendingDirection) {
        try {
			if (graph == null || roomInfo == null) {
			    return;
			}

			// All identifiers the server uses for this room - first one is preferred for new rooms
			List<String> keys = roomKeys(graph, roomInfo.getNum(), roomInfo.getId());
			if (keys.isEmpty()) {
			    keys = List.of("0");
			}

			// Record zone anchor if provided by server (e.g. Aardwolf world coordinates of this area)
			if (roomInfo.getCoord() != null && graph.getZoneAnchor() == null) {
			    graph.setZoneAnchor(new Coord3D(roomInfo.getCoord().getX(), roomInfo.getCoord().getY(), roomInfo.getCoord().getZ()));
			}

			RoomNode room = graph.findRoom(keys);
			if (room == null) {
			    room = new RoomNode(keys.get(0));
			    for (String key : keys) {
			        room.addAlias(key);
			    }
			} else {
			    // Also merges nodes that were created for the same room under another id
			    for (String key : keys) {
			        graph.addAlias(room, key);
			    }
			}
			String roomId = room.getId();

			room.setName(roomInfo.getName());
			if (roomInfo.getZone() != null && !roomInfo.getZone().isBlank()) {
			    room.setZone(roomInfo.getZone());
			} else if (graph.getZoneId() != null) {
			    room.setZone(graph.getZoneId());
			}
			if (roomInfo.getTerrain() != null) {
			    room.setTerrain(roomInfo.getTerrain());
			}
			room.setCurrent(true);
			room.setVisited(true);

			// 1. Determine room coordinate in the local zone grid
			Coord3D coord = room.getCoord();
			if (coord == null) {
			    // Check if we can derive coordinate from previous room
			    RoomNode prevRoom = graph.getCurrentRoom();
			    if (prevRoom != null && prevRoom.getCoord() != null && !prevRoom.getId().equals(roomId)) {
			        // A. Did previous room have an exit leading to this room?
			        for (ExitLink link : prevRoom.getAllExits()) {
			            if (roomId.equals(link.getToRoomId()) && link.getDirection() != null && link.getDirection().getDelta() != null) {
			                coord = prevRoom.getCoord().plus(link.getDirection().getDelta());
			                break;
			            }
			        }
			        // B. If not, does this room have an exit back to previous room?
			        if (coord == null && roomInfo.getExits() != null) {
			            for (Map.Entry<String, Integer> entry : roomInfo.getExits().entrySet()) {
			                if (entry.getValue() != null && entry.getValue() != 0 && prevRoom.isKnownAs(String.valueOf(entry.getValue()))) {
			                    Direction dir = Direction.parse(entry.getKey());
			                    if (dir != null && dir.opposite() != null && dir.opposite().getDelta() != null) {
			                        coord = prevRoom.getCoord().plus(dir.opposite().getDelta());
			                        break;
			                    }
			                }
			            }
			        }
			        if (coord == null && roomInfo.getIdexits() != null) {
			            for (Map.Entry<String, String> entry : roomInfo.getIdexits().entrySet()) {
			                if (entry.getValue() != null && prevRoom.isKnownAs(entry.getValue())) {
			                    Direction dir = Direction.parse(entry.getKey());
			                    if (dir != null && dir.opposite() != null && dir.opposite().getDelta() != null) {
			                        coord = prevRoom.getCoord().plus(dir.opposite().getDelta());
			                        break;
			                    }
			                }
			            }
			        }
			        // C. Derive from pending user movement direction
			        if (coord == null && pendingDirection != null && pendingDirection != Direction.OTHER && pendingDirection.getDelta() != null) {
			            coord = prevRoom.getCoord().plus(pendingDirection.getDelta());
			            if (prevRoom.getExit(pendingDirection) == null || prevRoom.getExit(pendingDirection).isStub()) {
			                prevRoom.addExit(new ExitLink(prevRoom.getId(), roomId, pendingDirection));
			            }
			            Direction opp = pendingDirection.opposite();
			            if (opp != null && opp != Direction.OTHER && (room.getExit(opp) == null || room.getExit(opp).isStub())) {
			                room.addExit(new ExitLink(roomId, prevRoom.getId(), opp));
			            }
			        }
			    }

			    // If still null: first room in zone graph, or isolated/teleport room
			    if (coord == null) {
			        if (graph.isEmpty()) {
			            coord = Coord3D.ZERO;
			        } else {
			            // Find an unoccupied coordinate
			            coord = Coord3D.ZERO;
			            while (graph.getRoomAt(coord) != null && !graph.getRoomAt(coord).getId().equals(roomId)) {
			                coord = coord.plus(1, 0, 0);
			            }
			        }
			    }
			}
			// 1b. Server sends the position of the room itself - it wins over derived positions
			if (roomInfo.getGridCoord() != null) {
			    coord = toGridCoord(graph, roomInfo, room, roomId, pendingDirection);
			    // An unvisited placeholder guessed at this position is now wrong
			    RoomNode occupant = graph.getRoomAt(coord);
			    if (occupant != null && !occupant.getId().equals(roomId) && !occupant.isVisited()) {
			        graph.moveRoom(occupant, null);
			    }
			    graph.moveRoom(room, null); // drop old index entry, re-added on upsert
			}
			room.setCoord(coord);

			// 2. Process exits & create neighbor placeholders
			if (roomInfo.getExits() != null) {
			    for (Map.Entry<String, Integer> exitEntry : roomInfo.getExits().entrySet()) {
			        Direction dir = Direction.parse(exitEntry.getKey());
			        if (dir == null) continue;

			        Integer targetVnum = exitEntry.getValue();
			        String rawId = (roomInfo.getIdexits() != null) ? roomInfo.getIdexits().get(exitEntry.getKey()) : null;
			        List<String> targetKeys = roomKeys(graph, (targetVnum != null) ? targetVnum : 0, rawId);
			        String targetId = targetKeys.isEmpty() ? null : targetKeys.get(0);
			        if (targetId != null && !targetId.isBlank()) {
			            // Ensure target room exists in graph (placeholder if not yet visited)
			            RoomNode targetRoom = graph.findRoom(targetKeys);
			            if (targetRoom != null) {
			                for (String key : targetKeys) {
			                    graph.addAlias(targetRoom, key);
			                }
			                targetId = targetRoom.getId();
			            }
			            ExitLink link = new ExitLink(roomId, targetId, dir);
			            room.addExit(link);

			            if (targetRoom == null) {
			                targetRoom = new RoomNode(targetId);
			                for (String key : targetKeys) {
			                    targetRoom.addAlias(key);
			                }
			                targetRoom.setZone(room.getZone());
			                if (dir.getDelta() != null) {
			                    Coord3D targetCoord = coord.plus(dir.getDelta());
			                    RoomNode existingAtTarget = graph.getRoomAt(targetCoord);
			                    if (existingAtTarget == null || existingAtTarget.getId().equals(targetId)) {
			                        targetRoom.setCoord(targetCoord);
			                    }
			                }
			                targetRoom.setVisited(false);
			                graph.upsertRoom(targetRoom);
			            } else if (targetRoom.getCoord() == null && dir.getDelta() != null) {
			                Coord3D targetCoord = coord.plus(dir.getDelta());
			                RoomNode existingAtTarget = graph.getRoomAt(targetCoord);
			                if (existingAtTarget == null || existingAtTarget.getId().equals(targetId)) {
			                    targetRoom.setCoord(targetCoord);
			                }
			            }

			            // Reciprocal exit
			            Direction opp = dir.opposite();
			            if (opp != null && targetRoom.getExit(opp) == null) {
			                targetRoom.addExit(new ExitLink(targetId, roomId, opp));
			            }
			        } else {
			            // Stub exit - only add if no exit link already exists
			            if (room.getExit(dir) == null) {
			                room.addExit(ExitLink.stub(roomId, dir));
			            }
			        }
			    }
			}

			// Also ensure stub exits from directions list if not already registered
			if (roomInfo.getDirections() != null) {
			    for (String dirStr : roomInfo.getDirections()) {
			        Direction dir = Direction.parse(dirStr);
			        if (dir != null && room.getExit(dir) == null) {
			            room.addExit(ExitLink.stub(roomId, dir));
			        }
			    }
			}

			// 3. Upsert room and set current
			graph.upsertRoom(room);
			graph.setCurrentRoom(roomId);
		} catch (Exception e) {
			// TODO Auto-generated catch block
			e.printStackTrace();
		}
    }

    //-------------------------------------------------------------------
    /**
     * Convert the server grid coordinate into our grid. The Y direction is
     * learned from the first move with a north/south component.
     */
    private static Coord3D toGridCoord(MapGraph graph, RoomInfo roomInfo, RoomNode room, String roomId, Direction pendingDirection) {
        RoomInfo.RoomCoord sc = roomInfo.getGridCoord();
        Coord3D coord = new Coord3D(sc.x(), graph.getServerYSign() * sc.y(), sc.z());
        if (graph.isServerYSignKnown()) {
            return coord;
        }
        RoomNode prevRoom = graph.getCurrentRoom();
        if (prevRoom == null || prevRoom.getCoord() == null || prevRoom.getId().equals(roomId)) {
            return coord;
        }
        // Direction of the move that brought us here
        Direction moved = null;
        for (ExitLink link : prevRoom.getAllExits()) {
            if (roomId.equals(link.getToRoomId())) {
                moved = link.getDirection();
                break;
            }
        }
        if (moved == null) {
            moved = pendingDirection;
        }
        if (moved == null || moved.getDelta() == null || moved.getDelta().y() == 0) {
            return coord;
        }
        int dy = coord.y() - prevRoom.getCoord().y();
        if (dy == 0) {
            return coord;
        }
        if (Integer.signum(dy) != Integer.signum(moved.getDelta().y())) {
            graph.flipY();
            coord = new Coord3D(coord.x(), -coord.y(), coord.z());
        }
        graph.setServerYSignKnown(true);
        return coord;
    }

    //-------------------------------------------------------------------
    private final static java.util.regex.Pattern SLASH_ID = java.util.regex.Pattern.compile("\\d+/\\d+/\\d+");
    private final static java.util.regex.Pattern NUMERIC = java.util.regex.Pattern.compile("-?\\d+");

    //-------------------------------------------------------------------
    /**
     * Collect all identifiers a server uses for one room. A textual id (like a path)
     * is preferred as the primary id, otherwise the number - in the "w/z/r" notation
     * if the graph already uses it (e.g. from an MMP map).
     * @param num   Numeric room id, 0 if unknown
     * @param id    Textual room id, may be numeric or NULL
     * @return Distinct keys, preferred first. Empty if nothing is known.
     */
    static List<String> roomKeys(MapGraph graph, int num, String id) {
        List<String> keys = new ArrayList<>();
        String text = (id != null && !id.isBlank() && !"0".equals(id.trim())) ? id.trim() : null;
        if (text != null && !NUMERIC.matcher(text).matches()) {
            keys.add(text);
        }
        int n = num;
        if (n == 0 && text != null && NUMERIC.matcher(text).matches()) {
            try { n = Integer.parseInt(text); } catch (NumberFormatException e) { keys.add(text); }
        }
        if (n != 0) {
            String plain = String.valueOf(n);
            int w = n / 1000000;
            String slash = (w > 0) ? (w + "/" + ((n % 1000000) / 1000) + "/" + (n % 1000)) : null;
            boolean useSlash = slash != null && (graph.getRoom(slash) != null
                    || (graph.getRoom(plain) == null
                        && graph.getRooms().stream().anyMatch(r -> SLASH_ID.matcher(r.getId()).matches())));
            if (useSlash) {
                keys.add(slash);
            }
            keys.add(plain);
        }
        return keys.stream().distinct().toList();
    }
}
