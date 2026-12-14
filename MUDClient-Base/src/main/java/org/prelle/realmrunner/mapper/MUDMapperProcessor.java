package org.prelle.realmrunner.mapper;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import java.io.InputStream;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.time.Duration;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509ExtendedTrustManager;

import org.prelle.mud4j.gmcp.GMCPCommand;
import org.prelle.mud4j.gmcp.GMCPCommandEvent;
import org.prelle.mud4j.gmcp.Room.RoomInfo;
import org.prelle.mud4j.gmcp.Room.RoomMap;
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
import org.prelle.realmrunner.mapper.graph.RoomMapAdapter;
import org.prelle.realmrunner.mapper.graph.RoomNode;
import org.prelle.realmrunner.mapper.graph.WorldMap;
import org.prelle.realmrunner.mapper.mmp.MMPMapAdapter;
import org.prelle.realmrunner.mapper.mmp.MUDMappingProtocol;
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

    static {
        System.setProperty("jdk.internal.httpclient.disableHostnameVerification", "true");
    }

    private final WorldMap worldMap;
    private final Set<String> subscribedMSDPVariables = new HashSet<>();
    private final Set<String> loadedMapUrls = Collections.synchronizedSet(new HashSet<>());
    private final Set<String> pendingMapUrls = Collections.synchronizedSet(new HashSet<>());
    private final HttpClient httpClient = HttpClient.newBuilder()
            .sslContext(createTrustAllSSLContext())
            .sslParameters(createTrustAllSSLParameters())
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(10))
            .build();
    private final MsdpRoomDraft msdpDraft = new MsdpRoomDraft();
    /**
     * Set once the server sent GMCP Room.Info in this session. GMCP room data is
     * richer (area, exit targets), so MSDP room variables are ignored from then on -
     * otherwise the delayed MSDP flush would overwrite the GMCP room (e.g. with a
     * "default" zone and no exits).
     */
    private volatile boolean gmcpRoomInfoReceived = false;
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
    private static SSLContext createTrustAllSSLContext() {
        try {
            TrustManager[] trustAllCerts = new TrustManager[]{
                new X509ExtendedTrustManager() {
                    @Override
                    public X509Certificate[] getAcceptedIssuers() {
                        return new X509Certificate[0];
                    }
                    @Override
                    public void checkClientTrusted(X509Certificate[] certs, String authType) {}
                    @Override
                    public void checkServerTrusted(X509Certificate[] certs, String authType) {}
                    @Override
                    public void checkClientTrusted(X509Certificate[] certs, String authType, Socket socket) {}
                    @Override
                    public void checkServerTrusted(X509Certificate[] certs, String authType, Socket socket) {}
                    @Override
                    public void checkClientTrusted(X509Certificate[] certs, String authType, SSLEngine engine) {}
                    @Override
                    public void checkServerTrusted(X509Certificate[] certs, String authType, SSLEngine engine) {}
                }
            };
            SSLContext sslContext = SSLContext.getInstance("TLS");
            sslContext.init(null, trustAllCerts, new SecureRandom());
            return sslContext;
        } catch (Exception e) {
            throw new RuntimeException("Failed to initialize trust-all SSLContext", e);
        }
    }

    //-------------------------------------------------------------------
    private static SSLParameters createTrustAllSSLParameters() {
        SSLParameters params = new SSLParameters();
        params.setEndpointIdentificationAlgorithm("");
        return params;
    }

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
        mudForgeEntities.clear();
        lastZoneId = null;
        lastRoomId = null;
        pendingDirection = null;
        gmcpRoomInfoReceived = false;
        subscribedMSDPVariables.clear();
        loadedMapUrls.clear();
        pendingMapUrls.clear();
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
        if (gmcpRoomInfoReceived) {
            logger.log(Level.DEBUG, "Ignoring MSDP room data (vnum={0}) - GMCP Room.Info is preferred", msdpDraft.vnum);
            msdpDraft.clear();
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

        // MSDP often lacks the area - stay in the current zone instead of switching to "default"
        if ((info.getZone() == null || info.getZone().isBlank()) && lastZoneId != null) {
            info.setZone(lastZoneId);
            info.setArea(lastZoneId);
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
    private boolean updateMsdpRoomDraft(Map<String, Object> rawData) {
        if (rawData == null || rawData.isEmpty()) {
            return false;
        }
        // Some MUDs send all room data as one table: ROOM { VNUM, NAME, AREA, TERRAIN, EXITS, ... }
        // Merge its entries so they are found like the flat ROOM_xxx variables.
        Map<String, Object> data = new LinkedHashMap<>(rawData);
        if (findValue(rawData, "ROOM") instanceof Map<?, ?> roomTable) {
            for (Map.Entry<?, ?> e : roomTable.entrySet()) {
                if (e.getKey() != null) {
                    data.putIfAbsent(e.getKey().toString(), e.getValue());
                }
            }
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
        Object terrainVal = findValue(data, "ROOM_TERRAIN", "TERRAIN", "ROOM_ENVIRONMENT", "ENVIRONMENT", "ROOM_SECTOR", "SECTOR");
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

        // Check if data contains direction keys directly (e.g. from servers sending flattened exits: n=3007, s=3014, etc.)
        for (Map.Entry<String, Object> entry : rawData.entrySet()) {
            String key = entry.getKey();
            if (key == null) continue;
            Direction dir = Direction.parse(key.trim());
            if (dir != null && dir != Direction.OTHER) {
                Object val = entry.getValue();
                if (val != null && !(val instanceof Map) && !(val instanceof List) && !val.toString().isBlank()) {
                    int targetVnum = 0;
                    try {
                        targetVnum = Integer.parseInt(val.toString().trim());
                    } catch (NumberFormatException e) {
                        // Not a room number, but e.g. a door state ("O" = open, "C" = closed):
                        // the exit exists, its target is unknown
                    }
                    msdpDraft.exits.put(key.trim().toLowerCase(), targetVnum);
                    msdpDraft.dirty = true;
                    modified = true;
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
            // Table: direction -> target. The target may be a room number, a door state
            // ("O"/"C" - target unknown) or a nested table like { VNUM: 3007, DOOR: "closed" }
            for (Map.Entry<?, ?> e : map.entrySet()) {
                if (e.getKey() != null) {
                    String dir = e.getKey().toString().trim();
                    Object val = e.getValue();
                    if (val instanceof Map<?, ?> exitTable) {
                        val = findValue(toStringMap(exitTable), "VNUM", "ROOM_VNUM", "TO", "TARGET", "ID", "ROOM");
                    }
                    targetMap.put(dir, parseVnum(val));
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
    /** @return Room number, or 0 if the value is not numeric (e.g. a door state) */
    private static int parseVnum(Object val) {
        if (val == null) {
            return 0;
        }
        try {
            return Integer.parseInt(val.toString().trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    //-------------------------------------------------------------------
    private static Map<String, Object> toStringMap(Map<?, ?> map) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (Map.Entry<?, ?> e : map.entrySet()) {
            if (e.getKey() != null) {
                result.put(e.getKey().toString(), e.getValue());
            }
        }
        return result;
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
            gmcpRoomInfoReceived = true;
            MapUpdateEvent upd = handleRoomInfo(roomInfo);
            // Rooms just created may already have MudForge occupants
            if (upd != null && mudForgeEntities.isActive()) {
                org.prelle.realmrunner.mapper.graph.MudForgeMapAdapter.updateOccupants(
                        worldMap.getCurrentZoneGraph(), mudForgeEntities, mudForgeEntities.occupiedRooms());
            }
            return upd;
        } else if (cmd instanceof RoomMap roomMap) {
            return handleRoomMap(roomMap);
        } else if (cmd instanceof org.prelle.mud4j.gmcp.mudforge.MudForgeMapView view) {
            return handleMudForge(mudForgeEntities.apply(view), view.getDoors(), view.getKinds());
        } else if (cmd instanceof org.prelle.mud4j.gmcp.mudforge.MudForgeMapUpdate upd) {
            return handleMudForge(mudForgeEntities.apply(upd), upd.getDoors(), upd.getKinds());
        }
        return null;
    }

    //-------------------------------------------------------------------
    private final org.prelle.realmrunner.gmcp.MudForgeEntityTracker mudForgeEntities = new org.prelle.realmrunner.gmcp.MudForgeEntityTracker();

    //-------------------------------------------------------------------
    /**
     * MudForge.Map.View/Update: creatures and players per room, doors, room kinds
     */
    private MapUpdateEvent handleMudForge(java.util.Set<Integer> changedRooms,
            java.util.List<org.prelle.mud4j.gmcp.mudforge.MudForgeDoors> doors,
            java.util.List<org.prelle.mud4j.gmcp.mudforge.MudForgeRoomKind> kinds) {
        MapGraph graph = worldMap.getCurrentZoneGraph();
        if (graph == null) {
            return null;
        }
        org.prelle.realmrunner.mapper.graph.MudForgeMapAdapter.updateOccupants(graph, mudForgeEntities, changedRooms);
        org.prelle.realmrunner.mapper.graph.MudForgeMapAdapter.applyDoors(graph, doors);
        org.prelle.realmrunner.mapper.graph.MudForgeMapAdapter.applyKinds(graph, kinds);
        return new MapUpdateEvent(worldMap, graph, graph.getCurrentRoom(), false, null);
    }

    //-------------------------------------------------------------------
    /**
     * Room.Map is only a supplementary source: it adds names and exits
     * to rooms already known from Room.Info, but never moves the player.
     */
    private MapUpdateEvent handleRoomMap(RoomMap roomMap) {
        logger.log(Level.DEBUG, "Processing Room.Map (area={0}, rooms={1})",
                roomMap.getArea(), roomMap.getRooms() != null ? roomMap.getRooms().size() : 0);
        MapGraph graph = RoomMapAdapter.merge(worldMap, roomMap);
        if (graph == null) {
            return null;
        }
        return new MapUpdateEvent(worldMap, graph, graph.getCurrentRoom(), false, null);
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

        // Check for attached MMP zone map
        if (roomInfo.getMap() != null && !roomInfo.getMap().isBlank()) {
            loadMmpMapAsync(roomInfo.getMap(), newZoneId);
        }

        return new MapUpdateEvent(worldMap, activeGraph, current, zoneChanged, dir);
    }

    //-------------------------------------------------------------------
    private void loadMmpMapAsync(String mapUrl, String defaultZoneId) {
        if (mapUrl == null || mapUrl.isBlank()) {
            return;
        }
        String cleanUrl = mapUrl.trim();
        if (loadedMapUrls.contains(cleanUrl) || !pendingMapUrls.add(cleanUrl)) {
            return;
        }

        logger.log(Level.INFO, "Initiating asynchronous MMP download from: {0}", cleanUrl);

        try {
            URI uri = URI.create(cleanUrl);
            if ("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme())) {
                HttpRequest request = HttpRequest.newBuilder(uri)
                        .GET()
                        .timeout(Duration.ofSeconds(15))
                        .header("User-Agent", "RealmRunner/0.0.1")
                        .build();

                httpClient.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                        .thenAccept(response -> {
                            if (response.statusCode() == 200) {
                                try {
                                    MUDMappingProtocol mmp = MMPMapAdapter.read(response.body());
                                    MapGraph graph = MMPMapAdapter.merge(worldMap, mmp, defaultZoneId);
                                    loadedMapUrls.add(cleanUrl);
                                    pendingMapUrls.remove(cleanUrl);
                                    logger.log(Level.INFO, "Successfully loaded MMP map from {0} ({1} rooms in zone {2})",
                                            cleanUrl, mmp.getRooms() != null ? mmp.getRooms().size() : 0, graph != null ? graph.getZoneId() : defaultZoneId);
                                    if (pipeline != null && graph != null) {
                                        logger.log(Level.INFO, "Dispatching MapUpdateEvent downstream for zone {0} ({1} rooms, currentRoom={2})",
                                                graph.getZoneId(), graph.size(), graph.getCurrentRoom() != null ? graph.getCurrentRoom().getId() : "null");
                                        pipeline.receiveFromRemote(this, new MapUpdateEvent(worldMap, graph, graph.getCurrentRoom(), false, null));
                                    } else {
                                        logger.log(Level.WARNING, "Cannot dispatch MapUpdateEvent: pipeline={0}, graph={1}", pipeline, graph);
                                    }
                                } catch (Exception e) {
                                    pendingMapUrls.remove(cleanUrl);
                                    logger.log(Level.WARNING, "Failed to parse MMP XML from " + cleanUrl, e);
                                }
                            } else {
                                pendingMapUrls.remove(cleanUrl);
                                logger.log(Level.WARNING, "Failed to download MMP from {0}: HTTP {1}", cleanUrl, response.statusCode());
                            }
                        })
                        .exceptionally(ex -> {
                            pendingMapUrls.remove(cleanUrl);
                            logger.log(Level.WARNING, "Error downloading MMP from " + cleanUrl, ex);
                            return null;
                        });
            } else if ("file".equalsIgnoreCase(uri.getScheme()) || cleanUrl.startsWith("/")) {
                try {
                    Path path = "file".equalsIgnoreCase(uri.getScheme()) ? Path.of(uri) : Path.of(cleanUrl);
                    if (Files.exists(path)) {
                        try (InputStream in = Files.newInputStream(path)) {
                            MUDMappingProtocol mmp = MMPMapAdapter.read(in);
                            MapGraph graph = MMPMapAdapter.merge(worldMap, mmp, defaultZoneId);
                            loadedMapUrls.add(cleanUrl);
                            pendingMapUrls.remove(cleanUrl);
                            logger.log(Level.INFO, "Loaded local MMP map from {0} ({1} rooms)", cleanUrl, mmp.getRooms() != null ? mmp.getRooms().size() : 0);
                            if (pipeline != null && graph != null) {
                                logger.log(Level.INFO, "Dispatching MapUpdateEvent downstream for local MMP zone {0} ({1} rooms, currentRoom={2})",
                                        graph.getZoneId(), graph.size(), graph.getCurrentRoom() != null ? graph.getCurrentRoom().getId() : "null");
                                pipeline.receiveFromRemote(this, new MapUpdateEvent(worldMap, graph, graph.getCurrentRoom(), false, null));
                            }
                        }
                    } else {
                        pendingMapUrls.remove(cleanUrl);
                        logger.log(Level.WARNING, "MMP file not found: {0}", path);
                    }
                } catch (Exception e) {
                    pendingMapUrls.remove(cleanUrl);
                    logger.log(Level.WARNING, "Error reading local MMP file " + cleanUrl, e);
                }
            } else {
                pendingMapUrls.remove(cleanUrl);
                logger.log(Level.WARNING, "Unsupported MMP URL scheme: {0}", cleanUrl);
            }
        } catch (Exception e) {
            pendingMapUrls.remove(cleanUrl);
            logger.log(Level.WARNING, "Invalid MMP URL: " + cleanUrl, e);
        }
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
