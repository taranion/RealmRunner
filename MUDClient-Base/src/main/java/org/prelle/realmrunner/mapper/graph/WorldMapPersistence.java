package org.prelle.realmrunner.mapper.graph;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.prelle.realmrunner.mapper.graph.TerrainPalette.TerrainDefinition;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

/**
 * Lossless JSON persistence for {@link WorldMap} and per-zone {@link MapGraph} files.
 * <p>
 * Layout under the world's {@code maps/} directory:
 * <pre>
 * maps/
 * ├── world.json            # format version, zone file index, server terrain palette
 * └── zones/
 *     ├── 30.json           # MapGraph for zone "30"
 *     └── academy.json      # MapGraph for zone "academy"
 * </pre>
 * Transient runtime state ({@code current}, {@code route}, {@code destination},
 * {@code occupants}) is intentionally excluded on save so loaded maps stay clean.
 */
public class WorldMapPersistence {

    private static final Logger logger = System.getLogger("mud.client.mapper.persistence");

    public static final int FORMAT_VERSION = 1;
    public static final String WORLD_FILE = "world.json";
    public static final String ZONES_DIR = "zones";
    public static final String RAW_DIR = "raw";
    public static final String ATTR_AUTHORITATIVE_EXITS = "authoritativeExits";

    /**
     * Minimal raw room snapshot (no coordinates, no inferred exits) suitable
     * as a standalone test fixture for layout algorithms.
     */
    public static class RawZoneDto {
        public String zoneId;
        public List<RawRoomDto> rooms = new ArrayList<>();
    }

    public static class RawRoomDto {
        public String id;
        public String name;
        public String terrain;
        public Map<String, String> exits = new LinkedHashMap<>();

        public RawRoomDto() {}

        public RawRoomDto(String id, String name, Map<String, String> exits) {
            this(id, name, null, exits);
        }

        public RawRoomDto(String id, String name, String terrain, Map<String, String> exits) {
            this.id = id;
            this.name = name;
            this.terrain = (terrain != null && !terrain.isBlank()) ? terrain.trim() : null;
            if (exits != null) {
                this.exits.putAll(exits);
            }
        }
    }

    private static final Pattern SAFE_ZONE_ID = Pattern.compile("^[A-Za-z0-9._-]+$");
    private static final Pattern UNSAFE_CHARS = Pattern.compile("[^A-Za-z0-9._-]+");

    private static final Gson GSON = new GsonBuilder()
            .setPrettyPrinting()
            .disableHtmlEscaping()
            .create();

    //-------------------------------------------------------------------
    // DTOs for clean, versioned JSON serialization
    //-------------------------------------------------------------------
    static class WorldFileDto {
        int version = FORMAT_VERSION;
        String currentZoneId;
        boolean terrainServerDefined;
        List<TerrainDto> terrains = new ArrayList<>();
        Map<String, String> zoneFiles = new LinkedHashMap<>();
        /** Server area id to zone id, see {@link WorldMap#resolveAreaZone} */
        Map<String, String> areaZones = new LinkedHashMap<>();
    }

    static class TerrainDto {
        String id;
        String label;
        String colorHex;
        String tileUrl;
    }

    static class ZoneFileDto {
        int version = FORMAT_VERSION;
        String zoneId;
        CoordDto zoneAnchor;
        int serverYSign = -1;
        boolean serverYSignKnown;
        boolean serverLayout;
        List<RoomDto> rooms = new ArrayList<>();
    }

    static class CoordDto {
        int x;
        int y;
        int z;

        CoordDto() {}

        CoordDto(Coord3D c) {
            this.x = c.x();
            this.y = c.y();
            this.z = c.z();
        }

        Coord3D toCoord3D() {
            return new Coord3D(x, y, z);
        }
    }

    static class RoomDto {
        String id;
        String name;
        String zone;
        String terrain;
        Boolean indoors;
        CoordDto coord;
        boolean visited;
        boolean authoritativeExits;
        List<String> aliases = new ArrayList<>();
        Map<String, Object> attributes = new LinkedHashMap<>();
        List<ExitDto> exits = new ArrayList<>();
    }

    static class ExitDto {
        String direction;
        String toRoomId;
        String customCommand;
        String doorState;
        boolean bidirectional = true;
        boolean oneWay;
        boolean inferred;
        int weight = 1;
    }

    //-------------------------------------------------------------------
    private WorldMapPersistence() {
    }

    //-------------------------------------------------------------------
    /**
     * Save the entire {@link WorldMap} (metadata, terrain palette, and all zones).
     */
    public static void save(WorldMap worldMap, Path mapsDir) throws IOException {
        if (worldMap == null || mapsDir == null) return;
        Collection<MapGraph> graphs = worldMap.getAllZoneGraphs();
        List<String> zoneIds = new ArrayList<>(graphs.size());
        for (MapGraph g : graphs) {
            if (g.getZoneId() != null && !g.getZoneId().isBlank()) {
                zoneIds.add(g.getZoneId());
            }
        }
        saveZones(worldMap, mapsDir, zoneIds, true);
    }

    //-------------------------------------------------------------------
    /**
     * Save only the specified dirty zones (plus {@code world.json} when requested
     * or when any saved zone is not yet indexed in {@code world.json}).
     */
    public static void saveZones(
            WorldMap worldMap,
            Path mapsDir,
            Collection<String> dirtyZoneIds,
            boolean saveWorldMeta) throws IOException {
        if (worldMap == null || mapsDir == null) return;

        Path zonesDir = mapsDir.resolve(ZONES_DIR);
        Files.createDirectories(zonesDir);

        // Build deterministic zoneId -> filename index across all zones in worldMap
        Map<String, String> zoneFiles = buildZoneFileIndex(worldMap);

        int savedCount = 0;
        if (dirtyZoneIds != null) {
            for (String zoneId : dirtyZoneIds) {
                MapGraph graph = worldMap.getZoneGraph(zoneId);
                if (graph == null || graph.isEmpty()) continue;
                String fileName = zoneFiles.get(zoneId);
                if (fileName == null) {
                    fileName = zoneFileName(zoneId);
                    zoneFiles.put(zoneId, fileName);
                }
                saveZone(graph, zonesDir.resolve(fileName));
                savedCount++;
            }
        }

        Path worldFile = mapsDir.resolve(WORLD_FILE);
        if (saveWorldMeta || savedCount > 0 || !Files.exists(worldFile)) {
            WorldFileDto dto = new WorldFileDto();
            dto.version = FORMAT_VERSION;
            dto.currentZoneId = worldMap.getCurrentZoneId();
            dto.zoneFiles.putAll(zoneFiles);
            new java.util.TreeMap<>(worldMap.getAreaZones()).forEach(dto.areaZones::put);

            TerrainPalette palette = worldMap.getTerrainPalette();
            dto.terrainServerDefined = palette.hasServerDefinitions();
            if (dto.terrainServerDefined) {
                for (TerrainDefinition def : palette.getServerDefinitions().values()) {
                    TerrainDto t = new TerrainDto();
                    t.id = def.id();
                    t.label = def.label();
                    t.colorHex = def.colorHex();
                    t.tileUrl = def.tileUrl();
                    dto.terrains.add(t);
                }
            }
            writeJsonAtomic(worldFile, dto);
        }

        if (savedCount > 0) {
            logger.log(Level.INFO, "Saved {0} map zone(s) to {1}", savedCount, mapsDir.toAbsolutePath());
        }
    }

    //-------------------------------------------------------------------
    /**
     * Save a single {@link MapGraph} zone to the given JSON file atomically.
     */
    public static void saveZone(MapGraph graph, Path zoneFile) throws IOException {
        if (graph == null || zoneFile == null) return;

        ZoneFileDto dto = new ZoneFileDto();
        dto.version = FORMAT_VERSION;
        dto.zoneId = graph.getZoneId();
        if (graph.getZoneAnchor() != null) {
            dto.zoneAnchor = new CoordDto(graph.getZoneAnchor());
        }
        dto.serverYSign = graph.getServerYSign();
        dto.serverYSignKnown = graph.isServerYSignKnown();
        dto.serverLayout = graph.isServerLayout();

        // Snapshot rooms sorted by id for stable, diff-friendly output
        List<RoomNode> rooms = new ArrayList<>(graph.getRooms());
        rooms.sort((a, b) -> {
            String ia = a.getId() != null ? a.getId() : "";
            String ib = b.getId() != null ? b.getId() : "";
            return ia.compareTo(ib);
        });

        for (RoomNode room : rooms) {
            RoomDto r = new RoomDto();
            r.id = room.getId();
            r.name = room.getName();
            r.zone = room.getZone();
            r.terrain = room.getTerrain();
            r.indoors = room.getIndoors();
            if (room.getCoord() != null) {
                r.coord = new CoordDto(room.getCoord());
            }
            r.visited = room.isVisited();
            r.authoritativeExits = Boolean.TRUE.equals(room.getAttribute(ATTR_AUTHORITATIVE_EXITS));

            List<String> sortedAliases = new ArrayList<>(room.getAliases());
            sortedAliases.sort(String::compareTo);
            r.aliases.addAll(sortedAliases);

            // Persist only simple serializable user attributes (skip transient runtime objects)
            for (Map.Entry<String, Object> attr : room.getAttributes().entrySet()) {
                String key = attr.getKey();
                Object val = attr.getValue();
                if (ATTR_AUTHORITATIVE_EXITS.equals(key) || RoomOccupant.ATTRIBUTE.equals(key)) {
                    continue;
                }
                if (val instanceof String || val instanceof Number || val instanceof Boolean) {
                    r.attributes.put(key, val);
                }
            }

            // Standard exits (EnumMap order) + custom exits
            for (ExitLink link : room.getAllExits()) {
                ExitDto e = new ExitDto();
                e.direction = (link.getDirection() != null) ? link.getDirection().name() : Direction.OTHER.name();
                e.toRoomId = link.getToRoomId();
                e.customCommand = link.getCustomCommand();
                e.doorState = (link.getDoorState() != null) ? link.getDoorState().name() : DoorState.NONE.name();
                e.bidirectional = link.isBidirectional();
                e.oneWay = link.isOneWay();
                e.inferred = link.isInferred();
                e.weight = link.getWeight();
                r.exits.add(e);
            }
            dto.rooms.add(r);
        }

        writeJsonAtomic(zoneFile, dto);
    }

    //-------------------------------------------------------------------
    /**
     * Load a previously saved {@link WorldMap} from {@code mapsDir}.
     * Corrupt or missing zone files are skipped with a warning.
     *
     * @return {@code true} if at least one zone or terrain palette was loaded
     */
    public static boolean load(WorldMap worldMap, Path mapsDir) {
        if (worldMap == null || mapsDir == null) return false;
        Path worldFile = mapsDir.resolve(WORLD_FILE);
        if (!Files.exists(worldFile)) {
            return false;
        }

        WorldFileDto dto;
        try (Reader reader = Files.newBufferedReader(worldFile, StandardCharsets.UTF_8)) {
            dto = GSON.fromJson(reader, WorldFileDto.class);
        } catch (Exception e) {
            logger.log(Level.WARNING, "Failed to read map index {0}: {1}", worldFile, e.getMessage());
            return false;
        }
        if (dto == null) return false;

        boolean loadedAny = false;
        if (dto.areaZones != null) {
            dto.areaZones.forEach(worldMap::setZoneForArea);
            worldMap.consumeAreaZonesDirty();
        }
        if (dto.terrainServerDefined && dto.terrains != null && !dto.terrains.isEmpty()) {
            TerrainPalette palette = worldMap.getTerrainPalette();
            for (TerrainDto t : dto.terrains) {
                if (t != null && t.id != null && !t.id.isBlank()) {
                    palette.putDefinition(new TerrainDefinition(t.id, t.label, t.colorHex, t.tileUrl));
                }
            }
            loadedAny = true;
        }

        Path zonesDir = mapsDir.resolve(ZONES_DIR);
        int loadedZones = 0;
        int totalRooms = 0;
        if (dto.zoneFiles != null) {
            for (Map.Entry<String, String> entry : dto.zoneFiles.entrySet()) {
                String zoneId = entry.getKey();
                String fileName = entry.getValue();
                if (zoneId == null || zoneId.isBlank() || fileName == null || fileName.isBlank()) {
                    continue;
                }
                Path zoneFile = zonesDir.resolve(fileName);
                if (!Files.exists(zoneFile)) {
                    logger.log(Level.WARNING, "Missing zone map file {0} for zone {1}", zoneFile, zoneId);
                    continue;
                }
                try {
                    MapGraph graph = worldMap.getOrCreateZoneGraph(zoneId);
                    loadZone(graph, zoneFile);
                    loadedZones++;
                    totalRooms += graph.size();
                    loadedAny = true;
                } catch (Exception e) {
                    logger.log(Level.WARNING, "Failed to load zone map {0}: {1}", zoneFile, e.getMessage());
                }
            }
        }

        if (dto.currentZoneId != null && worldMap.hasZone(dto.currentZoneId)) {
            worldMap.setCurrentZoneId(dto.currentZoneId);
        }

        if (loadedZones > 0) {
            logger.log(Level.INFO, "Loaded {0} map zone(s) ({1} rooms) from {2}",
                    loadedZones, totalRooms, mapsDir.toAbsolutePath());
        }
        return loadedAny;
    }

    //-------------------------------------------------------------------
    /**
     * Load a single {@link MapGraph} zone from the given JSON file without
     * triggering auto-layout, preserving the saved coordinates verbatim.
     */
    public static void loadZone(MapGraph graph, Path zoneFile) throws IOException {
        if (graph == null || zoneFile == null) return;

        ZoneFileDto dto;
        try (Reader reader = Files.newBufferedReader(zoneFile, StandardCharsets.UTF_8)) {
            dto = GSON.fromJson(reader, ZoneFileDto.class);
        }
        if (dto == null) return;

        if (dto.zoneId != null && !dto.zoneId.isBlank()) {
            graph.setZoneId(dto.zoneId);
        }
        if (dto.zoneAnchor != null) {
            graph.setZoneAnchor(dto.zoneAnchor.toCoord3D());
        }
        if (dto.serverYSign == 1 || dto.serverYSign == -1) {
            graph.setServerYSign(dto.serverYSign);
        }
        graph.setServerYSignKnown(dto.serverYSignKnown);
        graph.setServerLayout(dto.serverLayout);

        if (dto.rooms == null) return;
        for (RoomDto r : dto.rooms) {
            if (r == null || r.id == null || r.id.isBlank()) continue;
            RoomNode node = new RoomNode(r.id);
            node.setName(r.name);
            node.setZone(r.zone);
            node.setTerrain(r.terrain);
            node.setIndoors(r.indoors);
            if (r.coord != null) {
                node.setCoord(r.coord.toCoord3D());
            }
            node.setVisited(r.visited);
            if (r.authoritativeExits) {
                node.setAttribute(ATTR_AUTHORITATIVE_EXITS, Boolean.TRUE);
            }
            if (r.aliases != null) {
                for (String alias : r.aliases) {
                    node.addAlias(alias);
                }
            }
            if (r.attributes != null) {
                for (Map.Entry<String, Object> attr : r.attributes.entrySet()) {
                    if (attr.getKey() != null && attr.getValue() != null) {
                        node.setAttribute(attr.getKey(), attr.getValue());
                    }
                }
            }
            if (r.exits != null) {
                for (ExitDto e : r.exits) {
                    if (e == null) continue;
                    Direction dir = parseDirectionEnum(e.direction);
                    ExitLink link = new ExitLink(r.id, e.toRoomId, dir);
                    link.setCustomCommand(e.customCommand);
                    link.setDoorState(parseDoorState(e.doorState));
                    link.setBidirectional(e.bidirectional);
                    link.setOneWay(e.oneWay);
                    link.setInferred(e.inferred);
                    link.setWeight(e.weight);
                    node.addExit(link);
                }
            }
            graph.upsertRoom(node);
        }
    }

    //-------------------------------------------------------------------
    /**
     * Resolve the raw snapshot file path for a zone under {@code mapsDir/raw/}.
     */
    public static Path rawZoneFile(Path mapsDir, String zoneId) {
        return mapsDir.resolve(RAW_DIR).resolve(zoneFileName(zoneId));
    }

    //-------------------------------------------------------------------
    /**
     * Atomically save a minimal raw zone snapshot (only room id, name, and server exits).
     */
    public static void saveRawZone(RawZoneDto rawZone, Path rawFile) throws IOException {
        if (rawZone == null || rawFile == null) return;
        writeJsonAtomic(rawFile, rawZone);
    }

    //-------------------------------------------------------------------
    /**
     * Load a previously saved raw zone snapshot, or {@code null} if missing/unreadable.
     */
    public static RawZoneDto loadRawZone(Path rawFile) {
        if (rawFile == null || !Files.exists(rawFile)) return null;
        try (Reader reader = Files.newBufferedReader(rawFile, StandardCharsets.UTF_8)) {
            return GSON.fromJson(reader, RawZoneDto.class);
        } catch (Exception e) {
            logger.log(Level.WARNING, "Failed to read raw zone file {0}: {1}", rawFile, e.getMessage());
            return null;
        }
    }

    //-------------------------------------------------------------------
    private static Map<String, String> buildZoneFileIndex(WorldMap worldMap) {
        Map<String, String> index = new LinkedHashMap<>();
        List<MapGraph> graphs = new ArrayList<>(worldMap.getAllZoneGraphs());
        graphs.sort((a, b) -> {
            String ia = a.getZoneId() != null ? a.getZoneId() : "";
            String ib = b.getZoneId() != null ? b.getZoneId() : "";
            return ia.compareTo(ib);
        });
        Set<String> usedFiles = new java.util.HashSet<>();
        for (MapGraph g : graphs) {
            if (g.isEmpty() || g.getZoneId() == null || g.getZoneId().isBlank()) continue;
            String fileName = zoneFileName(g.getZoneId());
            if (!usedFiles.add(fileName.toLowerCase(Locale.ROOT))) {
                fileName = safeSlug(g.getZoneId()) + "_" + shortHash(g.getZoneId()) + ".json";
                usedFiles.add(fileName.toLowerCase(Locale.ROOT));
            }
            index.put(g.getZoneId(), fileName);
        }
        return index;
    }

    //-------------------------------------------------------------------
    static String zoneFileName(String zoneId) {
        if (SAFE_ZONE_ID.matcher(zoneId).matches()) {
            return zoneId + ".json";
        }
        return safeSlug(zoneId) + "_" + shortHash(zoneId) + ".json";
    }

    private static String safeSlug(String zoneId) {
        String slug = UNSAFE_CHARS.matcher(zoneId.trim()).replaceAll("_");
        slug = slug.replaceAll("^_+|_+$", "");
        if (slug.isEmpty()) slug = "zone";
        if (slug.length() > 48) slug = slug.substring(0, 48);
        return slug;
    }

    private static String shortHash(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, 4);
        } catch (NoSuchAlgorithmException e) {
            return Integer.toHexString(input.hashCode());
        }
    }

    private static Direction parseDirectionEnum(String raw) {
        if (raw == null || raw.isBlank()) return Direction.OTHER;
        try {
            return Direction.valueOf(raw);
        } catch (IllegalArgumentException e) {
            return Direction.parse(raw);
        }
    }

    private static DoorState parseDoorState(String raw) {
        if (raw == null || raw.isBlank()) return DoorState.NONE;
        try {
            return DoorState.valueOf(raw);
        } catch (IllegalArgumentException e) {
            return DoorState.NONE;
        }
    }

    private static void writeJsonAtomic(Path target, Object value) throws IOException {
        Path parent = target.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Path tmp = target.resolveSibling(target.getFileName().toString() + ".tmp");
        try (Writer writer = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
            GSON.toJson(value, writer);
        }
        try {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
