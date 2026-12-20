package org.prelle.realmrunner.mapper.graph;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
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

    private static final Logger logger = System.getLogger(RoomInfoAdapter.class.getPackageName());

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
            String areaId = ireAreaId(roomInfo);
            zoneId = (areaId != null) ? worldMap.resolveAreaZone(areaId, roomInfo.getArea()) : roomInfo.getArea();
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
			if (roomInfo.getCoord() != null && graph.getZoneAnchor() == null && ireAreaId(roomInfo) == null) {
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
			String terrain = roomInfo.getTerrain();
			if (terrain == null || terrain.isBlank()) {
			    terrain = roomInfo.getEnvironment();
			}
			boolean wasInside = room.isIndoors();
			if (terrain != null && !terrain.isBlank()) {
			    room.setTerrain(terrain.trim());
			}
			Boolean indoors = detectIndoors(roomInfo);
			if (indoors != null) {
			    room.setIndoors(indoors);
			}
			boolean insideChanged = (room.isIndoors() != wasInside);
			room.setCurrent(true);
			room.setVisited(true);

			// 1. Determine room coordinate in the local zone grid
			RoomNode prevBeforeMerge = graph.getCurrentRoom();
			boolean topologyChanged = insideChanged;
			Coord3D coord = room.getCoord();
			Direction derivedDir = null;
			if (coord == null) {
			    topologyChanged = true;
			    // Check if we can derive coordinate from previous room
			    RoomNode prevRoom = prevBeforeMerge;
			    if (prevRoom != null && prevRoom.getCoord() != null && !prevRoom.getId().equals(roomId)) {
			        // A. Did previous room have an exit leading to this room?
			        for (ExitLink link : prevRoom.getAllExits()) {
			            if (roomId.equals(link.getToRoomId()) && link.getDirection() != null && link.getDirection().getDelta() != null) {
			                derivedDir = link.getDirection();
			                coord = prevRoom.getCoord().plus(derivedDir.getDelta());
			                break;
			            }
			        }
			        // B. If not, does this room have an exit back to previous room?
			        if (coord == null && roomInfo.getExits() != null) {
			            for (Map.Entry<String, Long> entry : roomInfo.getExits().entrySet()) {
			                if (entry.getValue() != null && entry.getValue() != 0L && prevRoom.isKnownAs(String.valueOf(entry.getValue()))) {
			                    Direction dir = Direction.parse(entry.getKey());
			                    if (dir != null && dir.opposite() != null && dir.opposite().getDelta() != null) {
			                        derivedDir = dir.opposite();
			                        coord = prevRoom.getCoord().plus(derivedDir.getDelta());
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
			                        derivedDir = dir.opposite();
			                        coord = prevRoom.getCoord().plus(derivedDir.getDelta());
			                        break;
			                    }
			                }
			            }
			        }
			        // C. Derive from pending user movement direction
			        if (coord == null && pendingDirection != null && pendingDirection != Direction.OTHER && pendingDirection.getDelta() != null) {
			            derivedDir = pendingDirection;
			            coord = prevRoom.getCoord().plus(derivedDir.getDelta());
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
			boolean serverPlaced = roomInfo.getGridCoord() != null;
			if (serverPlaced) {
			    graph.setServerLayout(true);
			    coord = toGridCoord(graph, roomInfo, room, roomId, pendingDirection);
			    // An unvisited placeholder guessed at this position is now wrong
			    RoomNode occupant = graph.getRoomAt(coord);
			    if (occupant != null && !occupant.getId().equals(roomId) && !occupant.isVisited()) {
			        graph.moveRoom(occupant, null);
			    }
			    graph.moveRoom(room, null); // drop old index entry, re-added on upsert
			} else if (derivedDir != null && !graph.isServerLayout()) {
			    // Relative placement collided with another room: slice the grid instead of overwriting
			    RoomNode occupant = graph.getRoomAt(coord);
			    if (occupant != null && !occupant.getId().equals(roomId)) {
			        graph.makeSpaceAt(coord, derivedDir);
			    }
			}
			room.setCoord(coord);

			// 2. Process exits & create neighbor placeholders
			if (roomInfo.getExits() != null) {
			    boolean hasAuthoritativeExits = !roomInfo.getExits().isEmpty();
			    java.util.Set<Direction> reportedDirs = java.util.EnumSet.noneOf(Direction.class);
			    for (Map.Entry<String, Long> exitEntry : roomInfo.getExits().entrySet()) {
			        Direction dir = Direction.parse(exitEntry.getKey());
			        if (dir == null) continue;
			        if (dir != Direction.OTHER) {
			            reportedDirs.add(dir);
			        }

			        Long targetVnum = exitEntry.getValue();
			        String rawId = (roomInfo.getIdexits() != null) ? roomInfo.getIdexits().get(exitEntry.getKey()) : null;
			        List<String> targetKeys = roomKeys(graph, (targetVnum != null) ? targetVnum : 0L, rawId);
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
			            ExitLink existingLink = room.getExit(dir);
			            if (existingLink == null || existingLink.isStub() || !targetId.equals(existingLink.getToRoomId())) {
			                topologyChanged = true;
			            }
			            if (existingLink != null && existingLink.isInferred()
			                    && existingLink.getToRoomId() != null
			                    && !targetId.equals(existingLink.getToRoomId())) {
			                markIncomingOneWay(graph, room, dir, existingLink.getToRoomId());
			            }
			            ExitLink link = new ExitLink(roomId, targetId, dir);
			            room.addExit(link);

			            Coord3D curCoord = (room.getCoord() != null) ? room.getCoord() : coord;
			            if (targetRoom == null) {
			                topologyChanged = true;
			                targetRoom = new RoomNode(targetId);
			                for (String key : targetKeys) {
			                    targetRoom.addAlias(key);
			                }
			                targetRoom.setZone(room.getZone());
			                if (dir.getDelta() != null) {
			                    Coord3D targetCoord = curCoord.plus(dir.getDelta());
			                    RoomNode existingAtTarget = graph.getRoomAt(targetCoord);
			                    if (existingAtTarget != null && !existingAtTarget.getId().equals(targetId) && !serverPlaced && !graph.isServerLayout()) {
			                        graph.makeSpaceAt(targetCoord, dir);
			                        existingAtTarget = graph.getRoomAt(targetCoord);
			                    }
			                    if (existingAtTarget == null || existingAtTarget.getId().equals(targetId)) {
			                        targetRoom.setCoord(targetCoord);
			                    }
			                }
			                targetRoom.setVisited(false);
			                graph.upsertRoom(targetRoom);
			            } else if (targetRoom.getCoord() == null && dir.getDelta() != null) {
			                topologyChanged = true;
			                Coord3D targetCoord = curCoord.plus(dir.getDelta());
			                RoomNode existingAtTarget = graph.getRoomAt(targetCoord);
			                if (existingAtTarget != null && !existingAtTarget.getId().equals(targetId) && !serverPlaced && !graph.isServerLayout()) {
			                    graph.makeSpaceAt(targetCoord, dir);
			                    existingAtTarget = graph.getRoomAt(targetCoord);
			                }
			                if (existingAtTarget == null || existingAtTarget.getId().equals(targetId)) {
			                    graph.moveRoom(targetRoom, targetCoord);
			                }
			            }

			            // Reciprocal / one-way reconciliation
			            Direction opp = dir.opposite();
			            boolean targetAuthoritative = Boolean.TRUE.equals(targetRoom.getAttribute("authoritativeExits"));
			            if (opp != null && opp != Direction.OTHER) {
			                ExitLink rev = targetRoom.getExit(opp);
			                if (rev == null) {
			                    if (targetAuthoritative) {
			                        // Target room's real exits are known and lack this return path -> one-way!
			                        link.setBidirectional(false);
			                        link.setOneWay(true);
			                    } else {
			                        ExitLink inferred = new ExitLink(targetId, roomId, opp);
			                        inferred.setInferred(true);
			                        targetRoom.addExit(inferred);
			                        topologyChanged = true;
			                    }
			                } else if (!rev.isStub() && !rev.isInferred() && room.isKnownAs(rev.getToRoomId())) {
			                    link.setBidirectional(true);
			                    link.setOneWay(false);
			                    rev.setBidirectional(true);
			                    rev.setOneWay(false);
			                } else if (targetAuthoritative && !room.isKnownAs(rev.getToRoomId())) {
			                    link.setBidirectional(false);
			                    link.setOneWay(true);
			                }
			            }
			        } else {
			            // Stub exit - only add if no exit link already exists
			            if (room.getExit(dir) == null) {
			                room.addExit(ExitLink.stub(roomId, dir));
			            }
			        }
			    }

			    // Remove previously inferred reciprocal exits that this room's real exit list disproves
			    if (hasAuthoritativeExits) {
			        room.setAttribute("authoritativeExits", Boolean.TRUE);
			        List<Direction> toRemove = new ArrayList<>();
			        for (Map.Entry<Direction, ExitLink> entry : room.getStandardExits().entrySet()) {
			            ExitLink existing = entry.getValue();
			            if (existing.isInferred() && !reportedDirs.contains(entry.getKey())) {
			                toRemove.add(entry.getKey());
			                // Mark the incoming exit from that neighbor as one-way
			                if (existing.getToRoomId() != null) {
			                    markIncomingOneWay(graph, room, entry.getKey(), existing.getToRoomId());
			                }
			            }
			        }
			        for (Direction d : toRemove) {
			            room.removeExit(d);
			            topologyChanged = true;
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

			// Diagnose movement/exit mismatch (e.g. player moved WEST and skipped a room)
			if (pendingDirection != null && prevBeforeMerge != null && !prevBeforeMerge.getId().equals(roomId)) {
			    ExitLink expected = prevBeforeMerge.getExit(pendingDirection);
			    if (expected != null && !expected.isStub() && expected.getToRoomId() != null) {
			        RoomNode expectedRoom = graph.getRoom(expected.getToRoomId());
			        if (!room.isKnownAs(expected.getToRoomId())
			                && (expectedRoom == null || !expectedRoom.getId().equals(roomId))) {
			            logger.log(Level.INFO,
			                    "Move {0} from {1} ({2}) landed in {3} ({4}), but exit pointed to {5}",
			                    pendingDirection, prevBeforeMerge.getId(), prevBeforeMerge.getName(),
			                    roomId, room.getName(), expected.getToRoomId());
			        }
			    }
			}

			// 4. Rebalance relative layouts via Choco if overlaps exist, or when topology changed and edges are misaligned
			Coord3D finalCoord = room.getCoord();
			if (!serverPlaced && !graph.isServerLayout() && finalCoord != null
			        && (ConstraintGraphLayout.hasOverlapOnLevel(graph, finalCoord.z())
			            || (topologyChanged && ConstraintGraphLayout.needsRelayout(graph, finalCoord.z())))) {
			    ConstraintGraphLayout.relayoutLevel(graph, finalCoord.z());
			}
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
     * IRE games send {@code "coords": "<area>,<x>,<y>,<z>"} without a zone. The
     * area number is the same as in their MMP maps and links both.
     *
     * @return the IRE area id, or {@code null} if this is no IRE style Room.Info
     */
    static String ireAreaId(RoomInfo roomInfo) {
        if (roomInfo.getZone() != null && !roomInfo.getZone().isBlank()) {
            return null; // e.g. Aardwolf: coord id is not an area
        }
        if (roomInfo.getCoord() == null || roomInfo.getGridCoord() != null) {
            return null; // object form "coords":{"x":..} is a grid position
        }
        int id = roomInfo.getCoord().getId();
        return (id > 0) ? String.valueOf(id) : null;
    }

    //-------------------------------------------------------------------
    /**
     * Determines whether the server reports the room as indoors. IRE games put
     * this into {@code details} (e.g. {@code ["indoors"]}) while {@code environment}
     * describes the terrain; Aardwolf sends {@code "outside": 0|1}.
     *
     * @return {@code TRUE}/{@code FALSE} if the server says so, {@code null} if unknown
     */
    static Boolean detectIndoors(RoomInfo roomInfo) {
        if (roomInfo.getDetails() != null) {
            for (String detail : roomInfo.getDetails()) {
                if (detail == null) continue;
                switch (detail.trim().toLowerCase()) {
                    case "indoors", "indoor", "inside" -> { return Boolean.TRUE; }
                    case "outdoors", "outdoor", "outside" -> { return Boolean.FALSE; }
                    default -> { }
                }
            }
        }
        if (roomInfo.getOutside() != null) {
            return roomInfo.getOutside() == 0;
        }
        return null;
    }

    //-------------------------------------------------------------------
    /**
     * Collect all identifiers a server uses for one room. A textual id (like a path)
     * is preferred as the primary id, otherwise the number - in the "w/z/r" notation
     * if the graph already uses it (e.g. from an MMP map).
     * @param num   Numeric room id, 0 if unknown
     * @param id    Textual room id, may be numeric or NULL
     * @return Distinct keys, preferred first. Empty if nothing is known.
     */
    static List<String> roomKeys(MapGraph graph, long num, String id) {
        List<String> keys = new ArrayList<>();
        String text = (id != null && !id.isBlank() && !"0".equals(id.trim())) ? id.trim() : null;
        if (text != null && !NUMERIC.matcher(text).matches()) {
            keys.add(text);
        }
        long n = num;
        if (n == 0L && text != null && NUMERIC.matcher(text).matches()) {
            try { n = Long.parseLong(text); } catch (NumberFormatException e) { keys.add(text); }
        }
        if (n != 0L) {
            String plain = String.valueOf(n);
            long w = n / 1000000L;
            String slash = (w > 0L) ? (w + "/" + ((n % 1000000L) / 1000L) + "/" + (n % 1000L)) : null;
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

    //-------------------------------------------------------------------
    private static void markIncomingOneWay(MapGraph graph, RoomNode room, Direction returnDir, String fromRoomId) {
        RoomNode fromRoom = graph.getRoom(fromRoomId);
        Direction opp = returnDir.opposite();
        if (fromRoom != null && opp != null) {
            ExitLink incoming = fromRoom.getExit(opp);
            if (incoming != null && room.isKnownAs(incoming.getToRoomId())) {
                incoming.setBidirectional(false);
                incoming.setOneWay(true);
            }
        }
    }
}
