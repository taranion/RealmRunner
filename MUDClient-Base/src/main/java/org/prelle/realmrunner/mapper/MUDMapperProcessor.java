package org.prelle.realmrunner.mapper;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import org.prelle.mud4j.gmcp.GMCPCommand;
import org.prelle.mud4j.gmcp.GMCPCommandEvent;
import org.prelle.mud4j.gmcp.Room.RoomInfo;
import org.prelle.mud4j.gmcp.nukefire.NukeFireMapLocal;
import org.prelle.mudevents.MUDEventPipeline;
import org.prelle.mudevents.MUDEventProcessor;
import org.prelle.mudevents.PipeEvent;
import org.prelle.mudevents.game.UserTypedEvent;
import org.prelle.mudevents.telnet.TelnetCommandEvent;
import org.prelle.realmrunner.mapper.graph.Direction;
import org.prelle.realmrunner.mapper.graph.MapGraph;
import org.prelle.realmrunner.mapper.graph.NukeFireMapAdapter;
import org.prelle.realmrunner.mapper.graph.RoomInfoAdapter;
import org.prelle.realmrunner.mapper.graph.RoomNode;
import org.prelle.realmrunner.mapper.graph.WorldMap;
import org.prelle.telnet.mud.MUDServerDataProtocol.MSDPSubscribeVariable;
import org.prelle.telnet.mud.MUDServerDataProtocol.MSDPVariablesEvent;

/**
 * Pipeline processor responsible for MUD mapping.
 * <p>
 * Decouples the mapping domain and graph management from the UI layer:
 * <ul>
 *   <li>Outbound (client -&gt; server): Monitors {@link UserTypedEvent}s to track movement
 *       commands (e.g. 'n', 's', 'e', 'w', 'u', 'd') to assist relative spatial mapping
 *       when MUDs do not transmit explicit exit links or coordinates.</li>
 *   <li>Inbound (server -&gt; client): Converts incoming GMCP room and map messages
 *       (e.g. {@link RoomInfo}, {@link NukeFireMapLocal}) into domain updates within
 *       the {@link WorldMap}, and injects {@link MapUpdateEvent} into the pipeline.</li>
 * </ul>
 */
public class MUDMapperProcessor implements MUDEventProcessor {

    private final static Logger logger = System.getLogger("mud.client.mapper");

    private final WorldMap worldMap;
    private final Set<String> subscribedMSDPVariables = new HashSet<>();
    private final MsdpRoomDraft msdpDraft = new MsdpRoomDraft();
    private final ScheduledExecutorService debounceScheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "MUDMapper-MSDP-Debounce");
        t.setDaemon(true);
        return t;
    });
    private ScheduledFuture<?> pendingFlushTask;
    private MUDEventPipeline pipeline;
    private volatile Direction pendingDirection;
    private volatile String lastZoneId;
    private volatile String lastRoomId;

    //-------------------------------------------------------------------
    public MUDMapperProcessor() {
        this(new WorldMap());
    }

    //-------------------------------------------------------------------
    public MUDMapperProcessor(WorldMap worldMap) {
        this.worldMap = Objects.requireNonNull(worldMap, "worldMap cannot be null");
    }

    //-------------------------------------------------------------------
    @Override
    public String getName() {
        return "MUDMapper";
    }

    //-------------------------------------------------------------------
    public WorldMap getWorldMap() {
        return worldMap;
    }

    //-------------------------------------------------------------------
    public MapGraph getActiveGraph() {
        return worldMap.getCurrentZoneGraph();
    }

    //-------------------------------------------------------------------
    public RoomNode getCurrentRoom() {
        MapGraph g = getActiveGraph();
        return (g != null) ? g.getCurrentRoom() : null;
    }

    //-------------------------------------------------------------------
    public Direction getPendingDirection() {
        return pendingDirection;
    }

    //-------------------------------------------------------------------
    public void setPendingDirection(Direction pendingDirection) {
        this.pendingDirection = pendingDirection;
    }

    //-------------------------------------------------------------------
    @Override
    public void setPipeline(MUDEventPipeline pipeline) {
        this.pipeline = pipeline;
    }

    //-------------------------------------------------------------------
    public MUDEventPipeline getPipeline() {
        return pipeline;
    }

    //-------------------------------------------------------------------
    public Set<String> getSubscribedMSDPVariables() {
        return Collections.unmodifiableSet(subscribedMSDPVariables);
    }

    //-------------------------------------------------------------------
    //-------------------------------------------------------------------
    public void clear() {
        synchronized (msdpDraft) {
            if (pendingFlushTask != null) {
                pendingFlushTask.cancel(false);
            }
            msdpDraft.clear();
        }
        worldMap.clear();
        lastZoneId = null;
        lastRoomId = null;
        pendingDirection = null;
        subscribedMSDPVariables.clear();
    }

    //-------------------------------------------------------------------
    public MapUpdateEvent flushMsdpDraft() {
        synchronized (msdpDraft) {
            if (pendingFlushTask != null && !pendingFlushTask.isDone()) {
                pendingFlushTask.cancel(false);
            }
            return flushMsdpDraftInternal();
        }
    }

    //-------------------------------------------------------------------
    @Override
    public List<PipeEvent> onSendToRemote(PipeEvent event) {
        if (event instanceof UserTypedEvent ute) {
            // Flush any pending room draft before user movement
            synchronized (msdpDraft) {
                if (msdpDraft.hasData()) {
                    if (pendingFlushTask != null && !pendingFlushTask.isDone()) {
                        pendingFlushTask.cancel(false);
                    }
                    flushMsdpDraftInternal();
                }
            }
            String text = ute.getText();
            if (text != null) {
                Direction dir = parseMovementCommand(text);
                if (dir != Direction.OTHER) {
                    this.pendingDirection = dir;
                    logger.log(Level.DEBUG, "Observed outbound movement command: {0} -> {1}", text, dir);
                }
            }
        }
        return List.of(event);
    }

    //-------------------------------------------------------------------
    @Override
    public List<PipeEvent> onReceiveFromRemote(PipeEvent event) {
        boolean isMsdpRoomEvent = false;
        MSDPVariablesEvent msdpEvent = null;
        if (event instanceof TelnetCommandEvent tce && tce.getWrapped() instanceof MSDPVariablesEvent mve) {
            msdpEvent = mve;
        } else if (event instanceof MSDPVariablesEvent mve) {
            msdpEvent = mve;
        }

        if (msdpEvent != null) {
            isMsdpRoomEvent = handleMSDPVariables(msdpEvent);
        }

        // If a non-MSDP-room event arrives (e.g. text / GMCP / prompt) and we have a pending MSDP draft, flush it immediately!
        MapUpdateEvent msdpUpdate = null;
        if (!isMsdpRoomEvent) {
            synchronized (msdpDraft) {
                if (msdpDraft.hasData()) {
                    if (pendingFlushTask != null && !pendingFlushTask.isDone()) {
                        pendingFlushTask.cancel(false);
                    }
                    msdpUpdate = flushMsdpDraftInternal();
                }
            }
        }

        GMCPCommand cmd = null;
        if (event instanceof GMCPCommandEvent gce) {
            cmd = gce.getCommand();
        } else if (event instanceof GMCPCommand c) {
            cmd = c;
        }

        MapUpdateEvent gmcpUpdate = null;
        if (cmd != null) {
            gmcpUpdate = processGMCPCommand(cmd);
        }

        List<PipeEvent> result = new ArrayList<>();
        result.add(event);
        if (msdpUpdate != null) {
            result.add(msdpUpdate);
        }
        if (gmcpUpdate != null) {
            result.add(gmcpUpdate);
        }
        return result;
    }

    //-------------------------------------------------------------------
    private void flushAndEmitAsync() {
        MapUpdateEvent updateEvent;
        synchronized (msdpDraft) {
            updateEvent = flushMsdpDraftInternal();
        }
        if (updateEvent != null && pipeline != null) {
            logger.log(Level.INFO, "Async MSDP debounce flush emitted MapUpdateEvent: room={0}, zone={1}",
                    updateEvent.getCurrentRoom() != null ? updateEvent.getCurrentRoom().getId() : null,
                    updateEvent.getActiveGraph() != null ? updateEvent.getActiveGraph().getZoneId() : null);
            pipeline.receiveFromRemote(this, updateEvent);
        }
    }

    //-------------------------------------------------------------------
    private MapUpdateEvent flushMsdpDraftInternal() {
        if (!msdpDraft.hasData()) {
            return null;
        }
        RoomInfo info = msdpDraft.toRoomInfo();
        msdpDraft.clear();
        if (info == null) {
            return null;
        }

        // If no VNUM was sent (e.g. only ROOM_EXITS updated after a door opened), enrich lastRoomId
        if ((info.getNum() == 0 && info.getId() == null) && lastRoomId != null) {
            try {
                info.setNum(Integer.parseInt(lastRoomId));
            } catch (NumberFormatException e) {
                info.setId(lastRoomId);
            }
            if (info.getZone() == null) {
                info.setZone(lastZoneId);
            }
        }

        logger.log(Level.INFO, "Flushing MSDP Room Draft: num={0}, name={1}, zone={2}, exits={3}",
                info.getNum(), info.getName(), info.getZone(), info.getExits());
        return handleRoomInfo(info);
    }

    //-------------------------------------------------------------------
    private boolean handleMSDPVariables(MSDPVariablesEvent mve) {
        if (mve == null || mve.getData() == null) {
            return false;
        }

        // 1. Check for REPORTABLE_VARIABLES to subscribe
        Object rep = mve.getData().get("REPORTABLE_VARIABLES");
        if (rep != null) {
            handleReportableVariables(mve, rep);
        }

        // 2. Check for room data
        boolean roomDataUpdated;
        synchronized (msdpDraft) {
            roomDataUpdated = updateMsdpRoomDraft(mve.getData());
            if (roomDataUpdated) {
                if (pendingFlushTask != null && !pendingFlushTask.isDone()) {
                    pendingFlushTask.cancel(false);
                }
                pendingFlushTask = debounceScheduler.schedule(this::flushAndEmitAsync, 30, TimeUnit.MILLISECONDS);
            }
        }

        return roomDataUpdated;
    }

    //-------------------------------------------------------------------
    private void handleReportableVariables(MSDPVariablesEvent mve, Object rep) {
        List<String> roomVars = new ArrayList<>();
        if (rep instanceof List<?> list) {
            for (Object item : list) {
                if (item != null) {
                    String name = item.toString().trim();
                    if (name.toUpperCase().startsWith("ROOM")) {
                        roomVars.add(name);
                    }
                }
            }
        } else if (rep instanceof String str) {
            String name = str.trim();
            if (name.toUpperCase().startsWith("ROOM")) {
                roomVars.add(name);
            }
        }

        List<String> toSubscribe = new ArrayList<>();
        for (String varName : roomVars) {
            if (subscribedMSDPVariables.add(varName)) {
                toSubscribe.add(varName);
            }
        }

        if (!toSubscribe.isEmpty()) {
            logger.log(Level.INFO, "Subscribing to MSDP room variables: {0}", toSubscribe);
            MSDPSubscribeVariable sub = new MSDPSubscribeVariable(mve.getOption(), toSubscribe);
            if (pipeline != null) {
                pipeline.sendToRemote(this, new TelnetCommandEvent(sub));
            }
        }
    }

    //-------------------------------------------------------------------
    private boolean updateMsdpRoomDraft(Map<String, Object> data) {
        if (data == null || data.isEmpty()) {
            return false;
        }
        boolean modified = false;

        // VNUM
        Object vnumVal = findValue(data, "ROOM_VNUM", "VNUM");
        if (vnumVal != null && !vnumVal.toString().isBlank()) {
            msdpDraft.vnum = vnumVal.toString().trim();
            msdpDraft.dirty = true;
            modified = true;
        }

        // NAME
        Object nameVal = findValue(data, "ROOM_NAME", "NAME");
        if (nameVal != null && !nameVal.toString().isBlank()) {
            msdpDraft.name = nameVal.toString().trim();
            msdpDraft.dirty = true;
            modified = true;
        }

        // AREA / ZONE
        Object zoneVal = findValue(data, "ROOM_AREA", "AREA", "AREA_NAME", "ROOM_ZONE", "ZONE");
        if (zoneVal != null && !zoneVal.toString().isBlank()) {
            msdpDraft.zone = zoneVal.toString().trim();
            msdpDraft.dirty = true;
            modified = true;
        }

        // TERRAIN
        Object terrainVal = findValue(data, "ROOM_TERRAIN", "TERRAIN");
        if (terrainVal != null && !terrainVal.toString().isBlank()) {
            msdpDraft.terrain = terrainVal.toString().trim();
            msdpDraft.dirty = true;
            modified = true;
        }

        // EXITS
        Object exitsVal = findValue(data, "ROOM_EXITS", "EXITS");
        if (exitsVal != null) {
            parseExits(exitsVal, msdpDraft.exits);
            msdpDraft.dirty = true;
            modified = true;
        }

        // Check if data contains direction keys directly (e.g. from flattened ROOM table: n=3007, s=3014, etc.)
        for (Map.Entry<String, Object> entry : data.entrySet()) {
            String key = entry.getKey();
            if (key == null) continue;
            Direction dir = Direction.parse(key.trim());
            if (dir != null && dir != Direction.OTHER) {
                Object val = entry.getValue();
                if (val != null && !val.toString().isBlank()) {
                    try {
                        int targetVnum = Integer.parseInt(val.toString().trim());
                        msdpDraft.exits.put(key.trim().toLowerCase(), targetVnum);
                        msdpDraft.dirty = true;
                        modified = true;
                    } catch (NumberFormatException ignored) {}
                }
            }
        }

        return modified;
    }

    //-------------------------------------------------------------------
    private Object findValue(Map<String, Object> data, String... candidateKeys) {
        for (String candidate : candidateKeys) {
            for (Map.Entry<String, Object> entry : data.entrySet()) {
                if (candidate.equalsIgnoreCase(entry.getKey())) {
                    return entry.getValue();
                }
            }
        }
        return null;
    }

    //-------------------------------------------------------------------
    private void parseExits(Object exitsObj, Map<String, Integer> targetMap) {
        if (exitsObj instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> e : map.entrySet()) {
                if (e.getKey() != null) {
                    String dir = e.getKey().toString().trim();
                    int target = 0;
                    if (e.getValue() != null) {
                        try {
                            target = Integer.parseInt(e.getValue().toString().trim());
                        } catch (NumberFormatException ignored) {}
                    }
                    targetMap.put(dir, target);
                }
            }
        } else if (exitsObj instanceof List<?> list) {
            for (Object item : list) {
                if (item != null) {
                    parseExitString(item.toString(), targetMap);
                }
            }
        } else if (exitsObj instanceof String str) {
            parseExitString(str, targetMap);
        }
    }

    //-------------------------------------------------------------------
    private void parseExitString(String str, Map<String, Integer> targetMap) {
        // Formats: "north=3007 east=3011 south=3014 west=3001" or "n=3007, e=3011" or "north, east, south"
        String[] tokens = str.split("[,\\s]+");
        for (String token : tokens) {
            token = token.trim();
            if (token.isEmpty()) continue;
            if (token.contains("=")) {
                String[] parts = token.split("=", 2);
                String dirName = parts[0].trim();
                int targetVnum = 0;
                try {
                    targetVnum = Integer.parseInt(parts[1].trim());
                } catch (NumberFormatException ignored) {}
                targetMap.put(dirName, targetVnum);
            } else {
                Direction d = Direction.parse(token);
                if (d != null && d != Direction.OTHER) {
                    targetMap.put(token, 0);
                }
            }
        }
    }

    //-------------------------------------------------------------------
    private static class MsdpRoomDraft {
        String vnum;
        String name;
        String zone;
        String terrain;
        Map<String, Integer> exits = new HashMap<>();
        boolean dirty = false;

        void clear() {
            vnum = null;
            name = null;
            zone = null;
            terrain = null;
            exits.clear();
            dirty = false;
        }

        boolean hasData() {
            return dirty && (vnum != null || !exits.isEmpty() || name != null);
        }

        RoomInfo toRoomInfo() {
            if (!hasData()) return null;
            RoomInfo info = new RoomInfo();
            if (vnum != null) {
                try {
                    info.setNum(Integer.parseInt(vnum));
                } catch (NumberFormatException e) {
                    info.setId(vnum);
                }
            }
            info.setName(name != null ? name : (vnum != null ? "Room " + vnum : "Unknown"));
            info.setZone(zone);
            info.setArea(zone);
            info.setTerrain(terrain);
            info.setExits(new HashMap<>(exits));
            return info;
        }
    }

    //-------------------------------------------------------------------
    private MapUpdateEvent processGMCPCommand(GMCPCommand cmd) {
        if (cmd instanceof NukeFireMapLocal localMap) {
            return handleNukeFireMap(localMap);
        } else if (cmd instanceof RoomInfo roomInfo) {
            return handleRoomInfo(roomInfo);
        }
        return null;
    }

    //-------------------------------------------------------------------
    private MapUpdateEvent handleNukeFireMap(NukeFireMapLocal localMap) {
        logger.log(Level.INFO, "Processing NukeFire.Map.Local (center={0}, zone={1})",
                localMap.getCenter(), localMap.getZone());

        Direction dir = this.pendingDirection;
        this.pendingDirection = null;

        MapGraph activeGraph = NukeFireMapAdapter.merge(worldMap, localMap);
        if (activeGraph == null) {
            return null;
        }

        String newZoneId = activeGraph.getZoneId();
        boolean zoneChanged = (lastZoneId != null && !lastZoneId.equals(newZoneId));
        this.lastZoneId = newZoneId;

        RoomNode current = activeGraph.getCurrentRoom();
        this.lastRoomId = (current != null) ? current.getId() : null;

        return new MapUpdateEvent(worldMap, activeGraph, current, zoneChanged, dir);
    }

    //-------------------------------------------------------------------
    private MapUpdateEvent handleRoomInfo(RoomInfo roomInfo) {
        logger.log(Level.INFO, "Processing Room.Info (num={0}, name={1}, zone={2})",
                roomInfo.getNum(), roomInfo.getName(), roomInfo.getZone());

        Direction dir = this.pendingDirection;
        this.pendingDirection = null;

        MapGraph activeGraph = RoomInfoAdapter.merge(worldMap, roomInfo, dir);
        if (activeGraph == null) {
            return null;
        }

        String newZoneId = activeGraph.getZoneId();
        boolean zoneChanged = (lastZoneId != null && !lastZoneId.equals(newZoneId));
        this.lastZoneId = newZoneId;

        RoomNode current = activeGraph.getCurrentRoom();
        this.lastRoomId = (current != null) ? current.getId() : null;

        return new MapUpdateEvent(worldMap, activeGraph, current, zoneChanged, dir);
    }

    //-------------------------------------------------------------------
    private Direction parseMovementCommand(String text) {
        String clean = text.trim();
        String lower = clean.toLowerCase();
        if (lower.startsWith("go ") || lower.startsWith("walk ")) {
            clean = clean.substring(clean.indexOf(' ') + 1).trim();
        }
        return Direction.parse(clean);
    }
}
