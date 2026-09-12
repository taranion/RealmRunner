package org.prelle.realmrunner.mapper.graph;

import org.prelle.mud4j.gmcp.nukefire.NukeFireMapLocal;

/**
 * Ingestion adapter to convert and merge NukeFire.Map.Local GMCP payloads into a MapGraph.
 * Translates server-relative local batches into stable world coordinates.
 */
public class NukeFireMapAdapter {

    //-------------------------------------------------------------------
    public static MapGraph merge(WorldMap worldMap, NukeFireMapLocal localMap) {
        if (worldMap == null || localMap == null) {
            return null;
        }

        // Determine the player's current zone
        String zoneId = (localMap.getZone() != 0) ? String.valueOf(localMap.getZone()) : null;
        if (zoneId == null && localMap.getRooms() != null) {
            for (NukeFireMapLocal.Room r : localMap.getRooms()) {
                if (r.isCurrent() || r.getVnum() == localMap.getCenter()) {
                    zoneId = String.valueOf(r.getZone());
                    break;
                }
            }
        }
        if (zoneId == null) {
            zoneId = "default";
        }

        MapGraph zoneGraph = worldMap.getOrCreateZoneGraph(zoneId);
        worldMap.setCurrentZoneId(zoneId);

        merge(zoneGraph, localMap);
        return zoneGraph;
    }

    //-------------------------------------------------------------------
    public static void merge(MapGraph graph, NukeFireMapLocal localMap) {
        if (graph == null || localMap == null) {
            return;
        }

        // Determine world coordinate offset to anchor the relative batch into world space
        Coord3D worldOffset = null;
        String centerId = String.valueOf(localMap.getCenter());
        RoomNode knownCenter = (localMap.getCenter() != 0) ? graph.getRoom(centerId) : null;

        if (knownCenter != null && knownCenter.getCoord() != null) {
            // Find relative coords of center in this incoming batch (usually 0, 0, 0)
            int relCenterX = 0;
            int relCenterY = 0;
            int relCenterZ = 0;
            if (localMap.getRooms() != null) {
                for (NukeFireMapLocal.Room r : localMap.getRooms()) {
                    if (r.getVnum() == localMap.getCenter()) {
                        relCenterX = r.getX();
                        relCenterY = r.getY();
                        relCenterZ = r.getZ();
                        break;
                    }
                }
            }
            worldOffset = new Coord3D(
                knownCenter.getCoord().x() - relCenterX,
                knownCenter.getCoord().y() - relCenterY,
                knownCenter.getCoord().z() - relCenterZ
            );
        } else {
            // Check if any other room in this batch is already known in the graph
            if (localMap.getRooms() != null) {
                for (NukeFireMapLocal.Room r : localMap.getRooms()) {
                    RoomNode known = graph.getRoom(String.valueOf(r.getVnum()));
                    if (known != null && known.getCoord() != null) {
                        worldOffset = new Coord3D(
                            known.getCoord().x() - r.getX(),
                            known.getCoord().y() - r.getY(),
                            known.getCoord().z() - r.getZ()
                        );
                        break;
                    }
                }
            }
        }

        // If no rooms from this batch are known yet, anchor center at (0, 0, 0)
        if (worldOffset == null) {
            worldOffset = Coord3D.ZERO;
        }

        // 1. Process rooms
        if (localMap.getRooms() != null) {
            for (NukeFireMapLocal.Room r : localMap.getRooms()) {
                String roomId = String.valueOf(r.getVnum());
                RoomNode room = graph.getRoom(roomId);
                if (room == null) {
                    room = new RoomNode(roomId);
                }

                room.setName(r.getName());
                room.setZone(String.valueOf(r.getZone()));
                room.setTerrain(r.getTerrain());
                room.setCoord(new Coord3D(
                    r.getX() + worldOffset.x(),
                    r.getY() + worldOffset.y(),
                    r.getZ() + worldOffset.z()
                ));
                room.setCurrent(r.isCurrent());
                room.setRoute(r.isRoute());
                room.setDestination(r.isDestination());
                room.setVisited(true);

                graph.upsertRoom(room);
            }
        }

        // 2. Process links
        if (localMap.getLinks() != null) {
            for (NukeFireMapLocal.Link l : localMap.getLinks()) {
                String fromId = String.valueOf(l.getFrom());
                String toId = String.valueOf(l.getTo());
                Direction dir = Direction.parse(l.getDirection());

                ExitLink link = new ExitLink(fromId, toId, dir);
                link.setBidirectional(l.isBidirectional());
                link.setRoute(l.isRoute());

                if (l.isLocked()) {
                    link.setDoorState(DoorState.LOCKED);
                } else if (l.isClosed()) {
                    link.setDoorState(DoorState.CLOSED);
                } else {
                    link.setDoorState(DoorState.NONE);
                }

                graph.upsertLink(link);
            }
        }

        // 3. Update current player room if center is specified
        if (localMap.getCenter() != 0) {
            graph.setCurrentRoom(String.valueOf(localMap.getCenter()));
        }
    }
}
