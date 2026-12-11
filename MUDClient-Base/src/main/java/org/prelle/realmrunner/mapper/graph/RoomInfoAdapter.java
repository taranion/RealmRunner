package org.prelle.realmrunner.mapper.graph;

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

			String roomId = null;
			if (roomInfo.getNum() != 0) {
			    int num = roomInfo.getNum();
			    int w = num / 1000000;
			    int z = (num % 1000000) / 1000;
			    int r = num % 1000;
			    String slashId = (w > 0) ? (w + "/" + z + "/" + r) : null;
			    if (slashId != null && graph.getRoom(slashId) != null) {
			        roomId = slashId;
			    } else if (graph.getRoom(String.valueOf(num)) != null) {
			        roomId = String.valueOf(num);
			    } else if (slashId != null && graph.getRooms().stream().anyMatch(n -> n.getId().contains("/"))) {
			        roomId = slashId;
			    } else {
			        roomId = String.valueOf(num);
			    }
			} else if (roomInfo.getId() != null) {
			    roomId = roomInfo.getId();
			} else {
			    roomId = "0";
			}

			// Record zone anchor if provided by server (e.g. Aardwolf world coordinates of this area)
			if (roomInfo.getCoord() != null && graph.getZoneAnchor() == null) {
			    graph.setZoneAnchor(new Coord3D(roomInfo.getCoord().getX(), roomInfo.getCoord().getY(), roomInfo.getCoord().getZ()));
			}

			RoomNode room = graph.getRoom(roomId);
			if (room == null) {
			    room = new RoomNode(roomId);
			}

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
			                if (entry.getValue() != null && String.valueOf(entry.getValue()).equals(prevRoom.getId())) {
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
			                if (entry.getValue() != null && entry.getValue().equals(prevRoom.getId())) {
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
			room.setCoord(coord);

			// 2. Process exits & create neighbor placeholders
			if (roomInfo.getExits() != null) {
			    for (Map.Entry<String, Integer> exitEntry : roomInfo.getExits().entrySet()) {
			        Direction dir = Direction.parse(exitEntry.getKey());
			        if (dir == null) continue;

			        Integer targetVnum = exitEntry.getValue();
			        String targetId = null;
			        if (targetVnum != null && targetVnum != 0) {
			            int tNum = targetVnum;
			            int tw = tNum / 1000000;
			            int tz = (tNum % 1000000) / 1000;
			            int tr = tNum % 1000;
			            String tSlashId = (tw > 0) ? (tw + "/" + tz + "/" + tr) : null;
			            if (tSlashId != null && graph.getRoom(tSlashId) != null) {
			                targetId = tSlashId;
			            } else if (graph.getRoom(String.valueOf(targetVnum)) != null) {
			                targetId = String.valueOf(targetVnum);
			            } else if (tSlashId != null && graph.getRooms().stream().anyMatch(n -> n.getId().contains("/"))) {
			                targetId = tSlashId;
			            } else {
			                targetId = String.valueOf(targetVnum);
			            }
			        } else if (roomInfo.getIdexits() != null && roomInfo.getIdexits().get(exitEntry.getKey()) != null) {
			            String rawId = roomInfo.getIdexits().get(exitEntry.getKey());
			            if (rawId != null && !rawId.isBlank()) {
			                targetId = rawId;
			            }
			        }

			        if (targetId != null && !targetId.isBlank()) {
			            ExitLink link = new ExitLink(roomId, targetId, dir);
			            room.addExit(link);

			            // Ensure target room exists in graph (placeholder if not yet visited)
			            RoomNode targetRoom = graph.getRoom(targetId);
			            if (targetRoom == null) {
			                targetRoom = new RoomNode(targetId);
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
}
