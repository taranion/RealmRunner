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
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.HexFormat;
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
import org.prelle.realmrunner.mapper.graph.MapGraphListener;
import org.prelle.realmrunner.mapper.graph.NukeFireMapAdapter;
import org.prelle.realmrunner.mapper.graph.RoomInfoAdapter;
import org.prelle.realmrunner.mapper.graph.RoomMapAdapter;
import org.prelle.realmrunner.mapper.graph.RoomNode;
import org.prelle.realmrunner.mapper.graph.WorldMap;
import org.prelle.realmrunner.mapper.graph.WorldMapPersistence;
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
    /** MMP URLs that did not deliver a usable map - not retried in this session */
    private final Set<String> failedMapUrls = Collections.synchronizedSet(new HashSet<>());
    private static final String MMP_CACHE_DIR = "mmp";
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

    // Persistence state (disabled when mapsDir is null)
    private volatile Path mapsDir;
    private final Set<String> dirtyZones = ConcurrentHashMap.newKeySet();
    private volatile boolean worldMetaDirty;
    private ScheduledFuture<?> autoSaveTask;
    private ScheduledFuture<?> quickSaveTask;
    private final Set<String> watchedZones = ConcurrentHashMap.newKeySet();
    private final Map<String, Map<String, WorldMapPersistence.RawRoomDto>> rawRoomsByZone = new ConcurrentHashMap<>();
    private final Set<String> dirtyRawZones = ConcurrentHashMap.newKeySet();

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
    /**
     * Enable automatic JSON persistence under {@code mapsDir}, loading any
     * previously saved world/zone files and starting periodic auto-save.
     */
    public synchronized void configurePersistence(Path mapsDir) {
        if (mapsDir == null) return;
        this.mapsDir = mapsDir;
        WorldMapPersistence.load(worldMap, mapsDir);
        for (MapGraph graph : worldMap.getAllZoneGraphs()) {
            ensureZoneListener(graph);
        }
        if (autoSaveTask != null) {
            autoSaveTask.cancel(false);
        }
        autoSaveTask = debounceScheduler.scheduleAtFixedRate(
                this::saveNow, 30, 30, TimeUnit.SECONDS);
    }

    //-------------------------------------------------------------------
    /**
     * Immediately persist all dirty zones and world metadata if persistence is configured.
     */
    public synchronized void saveNow() {
        Path dir = this.mapsDir;
        if (dir == null) return;
        for (MapGraph graph : worldMap.getAllZoneGraphs()) {
            String zid = graph.getZoneId();
            if (zid != null && watchedZones.add(zid)) {
                attachDirtyListener(graph, zid);
                if (!graph.isEmpty()) {
                    dirtyZones.add(zid);
                    worldMetaDirty = true;
                }
            }
        }
        if (dirtyZones.isEmpty() && !worldMetaDirty && dirtyRawZones.isEmpty()) return;

        List<String> toSave = new ArrayList<>(dirtyZones);
        boolean saveMeta = worldMetaDirty;
        dirtyZones.clear();
        worldMetaDirty = false;
        try {
            if (!toSave.isEmpty() || saveMeta) {
                WorldMapPersistence.saveZones(worldMap, dir, toSave, saveMeta);
            }
        } catch (Exception e) {
            // Re-mark dirty so the next cycle retries
            dirtyZones.addAll(toSave);
            if (saveMeta) worldMetaDirty = true;
            logger.log(Level.WARNING, "Failed to persist map data to {0}: {1}", dir, e.getMessage());
        }

        if (!dirtyRawZones.isEmpty()) {
            List<String> rawToSave = new ArrayList<>(dirtyRawZones);
            dirtyRawZones.clear();
            for (String zid : rawToSave) {
                Map<String, WorldMapPersistence.RawRoomDto> rooms = rawRoomsByZone.get(zid);
                if (rooms == null || rooms.isEmpty()) continue;
                WorldMapPersistence.RawZoneDto dto = new WorldMapPersistence.RawZoneDto();
                dto.zoneId = zid;
                synchronized (rooms) {
                    dto.rooms.addAll(rooms.values());
                }
                try {
                    WorldMapPersistence.saveRawZone(dto, WorldMapPersistence.rawZoneFile(dir, zid));
                } catch (Exception e) {
                    dirtyRawZones.add(zid);
                    logger.log(Level.WARNING, "Failed to persist raw zone {0}: {1}", zid, e.getMessage());
                }
            }
        }
    }

    //-------------------------------------------------------------------
    private void recordRawRoomInfo(String zoneId, RoomInfo roomInfo, String resolvedRoomId) {
        Path dir = this.mapsDir;
        if (dir == null || zoneId == null || zoneId.isBlank() || roomInfo == null || resolvedRoomId == null) {
            return;
        }
        Map<String, WorldMapPersistence.RawRoomDto> rooms = rawRoomsByZone.computeIfAbsent(zoneId, zid -> {
            Map<String, WorldMapPersistence.RawRoomDto> loaded = Collections.synchronizedMap(new LinkedHashMap<>());
            WorldMapPersistence.RawZoneDto existing = WorldMapPersistence.loadRawZone(WorldMapPersistence.rawZoneFile(dir, zid));
            if (existing != null && existing.rooms != null) {
                for (WorldMapPersistence.RawRoomDto r : existing.rooms) {
                    if (r != null && r.id != null && !r.id.isBlank()) {
                        loaded.put(r.id, r);
                    }
                }
            }
            return loaded;
        });

        Map<String, String> rawExits = new LinkedHashMap<>();
        if (roomInfo.getExits() != null) {
            for (Map.Entry<String, Long> entry : roomInfo.getExits().entrySet()) {
                String key = entry.getKey();
                String target = null;
                if (roomInfo.getIdexits() != null) {
                    String idExit = roomInfo.getIdexits().get(key);
                    if (idExit != null && !idExit.isBlank() && !"0".equals(idExit.trim())) {
                        target = idExit.trim();
                    }
                }
                if (target == null && entry.getValue() != null && entry.getValue() != 0L) {
                    target = String.valueOf(entry.getValue());
                }
                if (target != null) {
                    rawExits.put(key, target);
                }
            }
        }

        String terrain = roomInfo.getTerrain();
        if (terrain == null || terrain.isBlank()) {
            terrain = roomInfo.getEnvironment();
        }
        if (terrain != null && !terrain.isBlank()) {
            terrain = terrain.trim();
        } else {
            terrain = null;
        }

        WorldMapPersistence.RawRoomDto updated = new WorldMapPersistence.RawRoomDto(resolvedRoomId, roomInfo.getName(), terrain, rawExits);
        synchronized (rooms) {
            WorldMapPersistence.RawRoomDto prev = rooms.get(resolvedRoomId);
            if (prev == null
                    || !Objects.equals(prev.name, updated.name)
                    || !Objects.equals(prev.terrain, updated.terrain)
                    || !Objects.equals(prev.exits, updated.exits)) {
                rooms.put(resolvedRoomId, updated);
                dirtyRawZones.add(zoneId);
            }
        }
    }

    //-------------------------------------------------------------------
    /**
     * Flush any unsaved map data and stop background scheduling.
     */
    public synchronized void shutdown() {
        if (autoSaveTask != null) {
            autoSaveTask.cancel(false);
            autoSaveTask = null;
        }
        if (quickSaveTask != null) {
            quickSaveTask.cancel(false);
            quickSaveTask = null;
        }
        saveNow();
        debounceScheduler.shutdownNow();
    }

    //-------------------------------------------------------------------
    private void ensureZoneListener(MapGraph graph) {
        if (mapsDir == null || graph == null || graph.getZoneId() == null) return;
        String zoneId = graph.getZoneId();
        if (!watchedZones.add(zoneId)) return;
        attachDirtyListener(graph, zoneId);
    }

    //-------------------------------------------------------------------
    private void attachDirtyListener(MapGraph graph, String zoneId) {
        graph.addListener(new MapGraphListener() {
            @Override
            public void onRoomUpdated(RoomNode room) {
                dirtyZones.add(zoneId);
            }

            @Override
            public void onRoomRemoved(String roomId) {
                dirtyZones.add(zoneId);
            }

            @Override
            public void onGraphCleared() {
                dirtyZones.add(zoneId);
                worldMetaDirty = true;
            }
        });
    }

    //-------------------------------------------------------------------
    private void markZoneDirty(MapGraph graph) {
        if (mapsDir == null || graph == null || graph.getZoneId() == null) return;
        ensureZoneListener(graph);
        dirtyZones.add(graph.getZoneId());
    }

    //-------------------------------------------------------------------
    private synchronized void scheduleQuickSave() {
        if (mapsDir == null || debounceScheduler.isShutdown()) return;
        if (quickSaveTask != null && !quickSaveTask.isDone()) {
            quickSaveTask.cancel(false);
        }
        quickSaveTask = debounceScheduler.schedule(this::saveNow, 2, TimeUnit.SECONDS);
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
        failedMapUrls.clear();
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
        if ((info.getNum() == 0L && info.getId() == null) && lastRoomId != null) {
            try {
                info.setNum(Long.parseLong(lastRoomId));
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
                    long targetVnum = 0L;
                    try {
                        targetVnum = Long.parseLong(val.toString().trim());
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
    private void parseExits(Object exitsObj, Map<String, Long> targetMap) {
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
    private static long parseVnum(Object val) {
        if (val == null) {
            return 0L;
        }
        try {
            return Long.parseLong(val.toString().trim());
        } catch (NumberFormatException e) {
            return 0L;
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
    private void parseExitString(String str, Map<String, Long> targetMap) {
        // Formats: "north=3007 east=3011 south=3014 west=3001" or "n=3007, e=3011" or "north, east, south"
        String[] tokens = str.split("[,\\s]+");
        for (String token : tokens) {
            token = token.trim();
            if (token.isEmpty()) continue;
            if (token.contains("=")) {
                String[] parts = token.split("=", 2);
                String dirName = parts[0].trim();
                long targetVnum = 0L;
                try {
                    targetVnum = Long.parseLong(parts[1].trim());
                } catch (NumberFormatException ignored) {}
                targetMap.put(dirName, targetVnum);
            } else {
                Direction d = Direction.parse(token);
                if (d != null && d != Direction.OTHER) {
                    targetMap.put(token, 0L);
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
        Map<String, Long> exits = new HashMap<>();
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
                    info.setNum(Long.parseLong(vnum));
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
        } else if (cmd instanceof org.prelle.mud4j.gmcp.Client.Map clientMap) {
            // IRE: URL of the MMP map of the whole world
            loadMmpMapAsync(clientMap.getUrl(), worldMap.getCurrentZoneId());
            return null;
        } else if (cmd instanceof org.prelle.mud4j.gmcp.mudforge.MudForgeMapView view) {
            return handleMudForge(mudForgeEntities.apply(view), view.getDoors(), view.getKinds());
        } else if (cmd instanceof org.prelle.mud4j.gmcp.mudforge.MudForgeMapUpdate upd) {
            return handleMudForge(mudForgeEntities.apply(upd), upd.getDoors(), upd.getKinds());
        } else if (cmd.getCommandName() != null && cmd.getCommandName().equalsIgnoreCase("mudstd.room.terrain")) {
            return handleMudStdRoomTerrain(cmd.getPayload());
        }
        return null;
    }

    //-------------------------------------------------------------------
    private MapUpdateEvent handleMudStdRoomTerrain(String payload) {
        if (!worldMap.getTerrainPalette().loadMudStdJson(payload)) {
            return null;
        }
        worldMetaDirty = true;
        MapGraph graph = worldMap.getCurrentZoneGraph();
        RoomNode current = (graph != null) ? graph.getCurrentRoom() : null;
        return new MapUpdateEvent(worldMap, graph, current, false, null);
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
        if ((doors != null && !doors.isEmpty()) || (kinds != null && !kinds.isEmpty())) {
            markZoneDirty(graph);
        }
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
        markZoneDirty(graph);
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
        markZoneDirty(activeGraph);
        if (zoneChanged) {
            worldMetaDirty = true;
            scheduleQuickSave();
        }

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
        markZoneDirty(activeGraph);
        if (zoneChanged || worldMap.consumeAreaZonesDirty()) {
            worldMetaDirty = true;
            scheduleQuickSave();
        }

        RoomNode current = activeGraph.getCurrentRoom();
        this.lastRoomId = (current != null) ? current.getId() : null;
        recordRawRoomInfo(newZoneId, roomInfo, this.lastRoomId);

        // Check for attached MMP zone map
        if (roomInfo.getMap() != null && !roomInfo.getMap().isBlank()) {
            loadMmpMapAsync(roomInfo.getMap(), newZoneId);
        }

        return new MapUpdateEvent(worldMap, activeGraph, current, zoneChanged, dir);
    }

    //-------------------------------------------------------------------
    /**
     * Normalizes the {@code map} attribute of a {@code Room.Info} packet into a
     * loadable URL or path. IRE games send {@code "<url> <x> <y>"} - a URL without
     * scheme followed by the room's coordinates on that map. The coordinates are
     * stripped and a missing scheme is completed with {@code https://}.
     *
     * @return the normalized URL, or {@code null} if nothing usable remains
     */
    static String normalizeMmpUrl(String mapUrl) {
        if (mapUrl == null || mapUrl.isBlank()) {
            return null;
        }
        String url = mapUrl.trim().split("\\s+", 2)[0];
        if (url.startsWith("//")) {
            return "https:" + url;
        }
        if (url.startsWith("/") || url.matches("(?i)^[a-z][a-z0-9+.-]*:.*")) {
            return url;
        }
        return "https://" + url;
    }

    //-------------------------------------------------------------------
    /**
     * Load an MMP map in the background and merge it into the world map. Every
     * URL is tried only once per session - IRE's Room.Info "map" field, for
     * example, points to a web page instead of an MMP document. Downloads are
     * cached in the maps directory and revalidated with If-Modified-Since.
     */
    private void loadMmpMapAsync(String mapUrl, String defaultZoneId) {
        String cleanUrl = normalizeMmpUrl(mapUrl);
        if (cleanUrl == null) {
            return;
        }
        if (loadedMapUrls.contains(cleanUrl) || failedMapUrls.contains(cleanUrl) || !pendingMapUrls.add(cleanUrl)) {
            return;
        }

        logger.log(Level.INFO, "Initiating asynchronous MMP download from: {0}", cleanUrl);

        URI uri;
        try {
            uri = URI.create(cleanUrl);
        } catch (IllegalArgumentException e) {
            mmpFailed(cleanUrl, "invalid URL: " + e.getMessage());
            return;
        }

        String scheme = uri.getScheme();
        if ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme)) {
            Path cacheFile = mmpCacheFile(cleanUrl);
            HttpRequest.Builder builder = HttpRequest.newBuilder(uri)
                    .GET()
                    .timeout(Duration.ofSeconds(60))
                    .header("User-Agent", "RealmRunner/0.0.1");
            try {
                if (cacheFile != null && Files.exists(cacheFile)) {
                    builder.header("If-Modified-Since", DateTimeFormatter.RFC_1123_DATE_TIME.format(
                            Files.getLastModifiedTime(cacheFile).toInstant().atZone(ZoneOffset.UTC)));
                }
            } catch (IOException e) {
                logger.log(Level.DEBUG, "Cannot read MMP cache timestamp of {0}: {1}", cacheFile, e.getMessage());
            }

            httpClient.sendAsync(builder.build(), HttpResponse.BodyHandlers.ofByteArray())
                    .thenAccept(response -> {
                        try {
                            if (response.statusCode() == 304 && cacheFile != null && Files.exists(cacheFile)) {
                                logger.log(Level.INFO, "MMP map {0} unchanged - using cached copy", cleanUrl);
                                try (InputStream in = Files.newInputStream(cacheFile)) {
                                    applyMmp(cleanUrl, MMPMapAdapter.read(in), defaultZoneId);
                                }
                            } else if (response.statusCode() == 200) {
                                byte[] data = response.body();
                                // Parse first, so only valid maps end up in the cache
                                MUDMappingProtocol mmp = MMPMapAdapter.read(new ByteArrayInputStream(data));
                                storeMmpCache(cacheFile, data, response.headers().firstValue("Last-Modified").orElse(null));
                                applyMmp(cleanUrl, mmp, defaultZoneId);
                            } else {
                                mmpFailed(cleanUrl, "HTTP " + response.statusCode());
                            }
                        } catch (Exception e) {
                            mmpFailed(cleanUrl, e.getMessage());
                        }
                    })
                    .exceptionally(ex -> {
                        mmpFailed(cleanUrl, String.valueOf(ex.getMessage()));
                        return null;
                    });
        } else if ("file".equalsIgnoreCase(scheme) || cleanUrl.startsWith("/")) {
            try {
                Path path = "file".equalsIgnoreCase(scheme) ? Path.of(uri) : Path.of(cleanUrl);
                if (!Files.exists(path)) {
                    mmpFailed(cleanUrl, "file not found");
                    return;
                }
                try (InputStream in = Files.newInputStream(path)) {
                    applyMmp(cleanUrl, MMPMapAdapter.read(in), defaultZoneId);
                }
            } catch (Exception e) {
                mmpFailed(cleanUrl, e.getMessage());
            }
        } else {
            mmpFailed(cleanUrl, "unsupported URL scheme");
        }
    }

    //-------------------------------------------------------------------
    private void applyMmp(String url, MUDMappingProtocol mmp, String defaultZoneId) {
        MapGraph graph = MMPMapAdapter.merge(worldMap, mmp, defaultZoneId);
        loadedMapUrls.add(url);
        pendingMapUrls.remove(url);
        worldMap.consumeAreaZonesDirty();
        worldMetaDirty = true; // area zones and terrain colors
        markZoneDirty(graph);
        scheduleQuickSave();
        logger.log(Level.INFO, "Loaded MMP map from {0} ({1} rooms, {2} zones)",
                url, mmp.getRooms() != null ? mmp.getRooms().size() : 0, worldMap.getZoneCount());

        // Show the zone the player is in - not just the first area of the map
        MapGraph shown = (worldMap.getCurrentZoneId() != null) ? worldMap.getCurrentZoneGraph() : null;
        if (shown == null || shown.isEmpty()) {
            shown = graph;
        }
        if (pipeline != null && shown != null) {
            logger.log(Level.INFO, "Dispatching MapUpdateEvent downstream for zone {0} ({1} rooms, currentRoom={2})",
                    shown.getZoneId(), shown.size(), shown.getCurrentRoom() != null ? shown.getCurrentRoom().getId() : "null");
            pipeline.receiveFromRemote(this, new MapUpdateEvent(worldMap, shown, shown.getCurrentRoom(), false, null));
        }
    }

    //-------------------------------------------------------------------
    private void mmpFailed(String url, String reason) {
        pendingMapUrls.remove(url);
        failedMapUrls.add(url);
        logger.log(Level.WARNING, "No MMP map from {0} ({1}) - not retrying in this session", url, reason);
    }

    //-------------------------------------------------------------------
    /**
     * @return cache file for a downloaded MMP map, or {@code null} without persistence
     */
    private Path mmpCacheFile(String url) {
        Path dir = this.mapsDir;
        if (dir == null) {
            return null;
        }
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(url.getBytes(StandardCharsets.UTF_8));
            return dir.resolve(MMP_CACHE_DIR).resolve(HexFormat.of().formatHex(digest, 0, 8) + ".xml");
        } catch (NoSuchAlgorithmException e) {
            return null;
        }
    }

    //-------------------------------------------------------------------
    private void storeMmpCache(Path cacheFile, byte[] data, String lastModified) {
        if (cacheFile == null) {
            return;
        }
        try {
            Files.createDirectories(cacheFile.getParent());
            Path tmp = cacheFile.resolveSibling(cacheFile.getFileName() + ".tmp");
            Files.write(tmp, data);
            Files.move(tmp, cacheFile, StandardCopyOption.REPLACE_EXISTING);
            if (lastModified != null) {
                try {
                    Instant time = ZonedDateTime.parse(lastModified, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
                    Files.setLastModifiedTime(cacheFile, FileTime.from(time));
                } catch (DateTimeParseException e) {
                    logger.log(Level.DEBUG, "Unparseable Last-Modified header: {0}", lastModified);
                }
            }
        } catch (IOException e) {
            logger.log(Level.WARNING, "Failed to cache MMP map in {0}: {1}", cacheFile, e.getMessage());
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
