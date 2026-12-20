package org.prelle.realmrunner.mapper.graph;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * Resolves terrain / environment names reported by MUD servers to display colors.
 * <p>
 * Two mutually exclusive modes are supported:
 * <ul>
 *   <li><b>Built-in dictionary (default):</b> Used when the server has not sent
 *       {@code mudstd.room.terrain}. Matches common terrain and sector names across
 *       MUD engines (case-insensitive, separator-normalized, with token fallback).</li>
 *   <li><b>Server definitions ({@code mudstd.room.terrain}):</b> As soon as the server
 *       provides {@code mudstd.room.terrain} definitions, the built-in dictionary is
 *       completely ignored and only the server-supplied definitions are used.</li>
 * </ul>
 */
public class TerrainPalette {

    private static final Logger logger = System.getLogger("mud.client.mapper.terrain");

    private static final Pattern NON_ALNUM = Pattern.compile("[^a-z0-9]+");
    private static final Pattern HEX_COLOR = Pattern.compile("^#?([0-9A-Fa-f]{3}|[0-9A-Fa-f]{6}|[0-9A-Fa-f]{8})$");

    /**
     * Terrain definition as specified by {@code mudstd.room.terrain}.
     */
    public record TerrainDefinition(String id, String label, String colorHex, String tileUrl) {}

    /**
     * Color pair for dark and light UI themes in the built-in dictionary.
     */
    private record ThemeColor(String dark, String light) {
        String get(boolean darkMode) {
            return darkMode ? dark : light;
        }
    }

    // Palette categories (dark theme / light theme)
    private static final ThemeColor COL_SMOOTH     = new ThemeColor("#c678dd", "#8250df");
    private static final ThemeColor COL_INSIDE     = new ThemeColor("#abb2bf", "#d0d7de");
    private static final ThemeColor COL_CITY       = new ThemeColor("#5c6370", "#8c959f");
    private static final ThemeColor COL_ROAD       = new ThemeColor("#78593a", "#9a6700");
    private static final ThemeColor COL_FIELD      = new ThemeColor("#4c956c", "#4ac26b");
    private static final ThemeColor COL_FOREST     = new ThemeColor("#2c6e49", "#2da44e");
    private static final ThemeColor COL_JUNGLE     = new ThemeColor("#1e5631", "#1a7f37");
    private static final ThemeColor COL_HILLS      = new ThemeColor("#8d6e47", "#9e7339");
    private static final ThemeColor COL_MOUNTAIN   = new ThemeColor("#654321", "#7d4e00");
    private static final ThemeColor COL_CAVE       = new ThemeColor("#4a423d", "#6e655f");
    private static final ThemeColor COL_WATER      = new ThemeColor("#2b6cb0", "#0969da");
    private static final ThemeColor COL_DEEP_WATER = new ThemeColor("#1a4373", "#0550ae");
    private static final ThemeColor COL_UNDERWATER = new ThemeColor("#153e5c", "#0a3069");
    private static final ThemeColor COL_SWAMP      = new ThemeColor("#314429", "#2e6f40");
    private static final ThemeColor COL_DESERT     = new ThemeColor("#b7791f", "#bf8700");
    private static final ThemeColor COL_BEACH      = new ThemeColor("#c9a86a", "#d4b46a");
    private static final ThemeColor COL_SNOW       = new ThemeColor("#cbd5e1", "#e2e8f0");
    private static final ThemeColor COL_ICE        = new ThemeColor("#7dd3fc", "#38bdf8");
    private static final ThemeColor COL_AIR        = new ThemeColor("#4a5568", "#8c959f");
    private static final ThemeColor COL_LAVA       = new ThemeColor("#c53030", "#cf222e");
    private static final ThemeColor COL_TOXIC      = new ThemeColor("#6b8e23", "#7cb342");
    private static final ThemeColor COL_DARK       = new ThemeColor("#3b3347", "#5a4d6e");

    private static final Map<String, ThemeColor> BUILTIN_DICTIONARY = buildDefaultDictionary();

    private final Map<String, TerrainDefinition> serverDefinitions = new ConcurrentHashMap<>();
    private volatile boolean serverDefined = false;

    //-------------------------------------------------------------------
    private static Map<String, ThemeColor> buildDefaultDictionary() {
        Map<String, ThemeColor> map = new LinkedHashMap<>();

        // Special / existing mappings
        putAll(map, COL_SMOOTH, "smooth");

        // Indoor / buildings
        putAll(map, COL_INSIDE,
                "inside", "indoor", "indoors", "interior", "building", "house",
                "home", "room", "hall", "hallway", "corridor", "chamber", "shop",
                "store", "market stall", "inn", "tavern", "pub", "bar", "guild",
                "temple", "church", "shrine", "cathedral", "chapel", "library",
                "castle", "palace", "fortress", "keep", "tower", "dungeon",
                "basement", "cellar", "attic", "crypt", "tomb", "vault", "prison",
                "jail", "warehouse", "barn", "stable", "bank");

        // Urban / city
        putAll(map, COL_CITY,
                "city", "town", "village", "urban", "settlement", "square",
                "plaza", "market", "marketplace", "bazaar", "courtyard", "alley",
                "alleyway", "sidewalk", "dock", "docks", "harbor", "harbour",
                "port", "pier", "wharf", "ruins", "ruin", "fort", "camp", "outpost");

        // Roads / paths
        putAll(map, COL_ROAD,
                "road", "street", "path", "pathway", "trail", "track", "lane",
                "avenue", "highway", "bridge", "cobble", "cobblestone", "paved",
                "dirt road", "walkway", "pass", "causeway");

        // Fields / grassland
        putAll(map, COL_FIELD,
                "field", "fields", "grass", "grassland", "grasslands", "plain",
                "plains", "meadow", "meadows", "pasture", "prairie", "savanna",
                "savannah", "steppe", "farm", "farmland", "crop", "crops",
                "garden", "gardens", "park", "lawn", "yard", "clearing",
                "moor", "heath", "glade", "outdoor", "outdoors", "outside");

        // Forest / woods
        putAll(map, COL_FOREST,
                "forest", "forests", "wood", "woods", "woodland", "woodlands",
                "grove", "orchard", "thicket", "brush", "hedge", "taiga",
                "timber", "copse", "pine", "oak");

        // Jungle
        putAll(map, COL_JUNGLE,
                "jungle", "rainforest", "bamboo", "tropics", "tropical", "canopy");

        // Hills / highlands
        putAll(map, COL_HILLS,
                "hill", "hills", "hilly", "highland", "highlands", "foothill",
                "foothills", "ridge", "cliff", "cliffs", "bluff", "slope",
                "slopes", "mesa", "plateau", "crag");

        // Mountains / rock
        putAll(map, COL_MOUNTAIN,
                "mountain", "mountains", "mount", "peak", "peaks", "summit",
                "alpine", "rock", "rocks", "rocky", "stone", "boulder",
                "canyon", "ravine", "gorge", "valley", "quarry", "volcano",
                "volcanic", "scree");

        // Underground / caves
        putAll(map, COL_CAVE,
                "cave", "caves", "cavern", "caverns", "grotto", "mine", "mines",
                "tunnel", "tunnels", "underground", "underdark", "sewer", "sewers",
                "catacomb", "catacombs", "pit", "chasm", "subterranean", "deep earth");

        // Shallow / swimmable water
        putAll(map, COL_WATER,
                "water", "water swim", "swim", "swimmable", "shallow water",
                "shallow", "shallows", "river", "stream", "creek", "brook",
                "pond", "pool", "spring", "fountain", "afountain", "canal",
                "ford", "rapids", "waterfall", "basin", "well", "lake", "lakes");

        // Deep / non-swimmable water
        putAll(map, COL_DEEP_WATER,
                "water noswim", "noswim", "no swim", "water no swim", "deep water",
                "ocean", "sea", "bay", "open water", "sailing", "sail", "boat",
                "lagoon", "fjord", "strait", "sound", "deep sea", "high seas");

        // Underwater
        putAll(map, COL_UNDERWATER,
                "underwater", "under water", "submerged", "seafloor", "seabed",
                "ocean floor", "reef", "kelp", "abyss");

        // Swamp / wetlands
        putAll(map, COL_SWAMP,
                "swamp", "marsh", "marshes", "bog", "bogs", "fen", "mire",
                "wetland", "wetlands", "bayou", "quagmire", "mud", "muddy",
                "morass", "mangrove", "swampland");

        // Desert / arid
        putAll(map, COL_DESERT,
                "desert", "wasteland", "barren", "badlands", "arid", "dust",
                "dusty", "ash", "ashlands", "scrub", "scrubland", "cinder",
                "dune", "dunes", "oasis");

        // Beach / sand / coast
        putAll(map, COL_BEACH,
                "beach", "sand", "sands", "sandy", "coast", "coastal",
                "shore", "shoreline", "riverbank", "cove");

        // Snow / tundra
        putAll(map, COL_SNOW,
                "snow", "snowy", "snowfield", "tundra", "winter", "blizzard",
                "arctic", "polar", "frost", "frosty");

        // Ice
        putAll(map, COL_ICE,
                "ice", "icy", "frozen", "glacier", "glaciers", "permafrost");

        // Air / sky / elevated
        putAll(map, COL_AIR,
                "air", "sky", "flying", "flight", "cloud", "clouds", "aerial",
                "roof", "rooftop", "balcony", "ledge", "treetop", "void",
                "ether", "ethereal", "astral", "space", "heaven", "floating");

        // Lava / fire
        putAll(map, COL_LAVA,
                "lava", "magma", "fire", "flame", "flames", "hell", "inferno",
                "burning", "molten", "brimstone", "caldera");

        // Acid / poison
        putAll(map, COL_TOXIC,
                "acid", "poison", "toxic", "sludge", "blight", "plague", "radioactive");

        // Dark / shadow / graveyard
        putAll(map, COL_DARK,
                "dark", "darkness", "shadow", "shadows", "cursed", "corrupted",
                "haunted", "graveyard", "cemetery", "barrow", "necropolis", "nightmare");

        return Collections.unmodifiableMap(map);
    }

    //-------------------------------------------------------------------
    private static void putAll(Map<String, ThemeColor> map, ThemeColor color, String... keys) {
        for (String key : keys) {
            map.put(key, color);
        }
    }

    //-------------------------------------------------------------------
    /**
     * @return {@code true} if the server has supplied {@code mudstd.room.terrain}
     *         definitions (in which case the built-in dictionary is ignored).
     */
    public boolean hasServerDefinitions() {
        return serverDefined;
    }

    //-------------------------------------------------------------------
    public Map<String, TerrainDefinition> getServerDefinitions() {
        return Collections.unmodifiableMap(serverDefinitions);
    }

    //-------------------------------------------------------------------
    /**
     * Clear all server-supplied definitions and revert to the built-in dictionary.
     */
    public void clear() {
        serverDefinitions.clear();
        serverDefined = false;
    }

    //-------------------------------------------------------------------
    /**
     * Register a server-supplied terrain definition (from {@code mudstd.room.terrain}).
     * Once at least one definition is registered, the built-in dictionary is ignored.
     */
    public void putDefinition(TerrainDefinition definition) {
        if (definition == null || definition.id() == null || definition.id().isBlank()) {
            return;
        }
        serverDefinitions.put(definition.id().trim().toLowerCase(Locale.ROOT), definition);
        serverDefined = true;
    }

    //-------------------------------------------------------------------
    /**
     * Parse and apply a {@code mudstd.room.terrain} GMCP JSON payload.
     * Supports a JSON array of terrain objects (per spec), a JSON map of
     * {@code id -> object}, or a single terrain object containing {@code id}.
     *
     * @return {@code true} if at least one valid terrain definition was loaded
     */
    public boolean loadMudStdJson(String payload) {
        if (payload == null || payload.isBlank()) {
            return false;
        }
        try {
            JsonElement root = JsonParser.parseString(payload);
            Map<String, TerrainDefinition> parsed = new LinkedHashMap<>();

            if (root.isJsonArray()) {
                JsonArray arr = root.getAsJsonArray();
                for (JsonElement elem : arr) {
                    if (elem != null && elem.isJsonObject()) {
                        addParsedDefinition(parsed, null, elem.getAsJsonObject());
                    }
                }
            } else if (root.isJsonObject()) {
                JsonObject obj = root.getAsJsonObject();
                if (obj.has("id") && obj.get("id").isJsonPrimitive()) {
                    addParsedDefinition(parsed, null, obj);
                } else {
                    for (Map.Entry<String, JsonElement> entry : obj.entrySet()) {
                        if (entry.getValue() != null && entry.getValue().isJsonObject()) {
                            addParsedDefinition(parsed, entry.getKey(), entry.getValue().getAsJsonObject());
                        }
                    }
                }
            }

            if (parsed.isEmpty()) {
                return false;
            }

            serverDefinitions.putAll(parsed);
            serverDefined = true;
            logger.log(Level.INFO, "Loaded {0} mudstd.room.terrain definitions (total={1})",
                    parsed.size(), serverDefinitions.size());
            return true;
        } catch (Exception e) {
            logger.log(Level.WARNING, "Failed to parse mudstd.room.terrain payload: {0}", e.getMessage());
            return false;
        }
    }

    //-------------------------------------------------------------------
    private static void addParsedDefinition(Map<String, TerrainDefinition> target, String fallbackId, JsonObject obj) {
        String id = getString(obj, "id");
        if (id == null || id.isBlank()) {
            id = fallbackId;
        }
        if (id == null || id.isBlank()) {
            return;
        }
        String label = getString(obj, "label");
        String colorHex = normalizeHexColor(getString(obj, "color"));
        String tileUrl = getString(obj, "tile_url");

        TerrainDefinition def = new TerrainDefinition(id.trim(), label, colorHex, tileUrl);
        target.put(id.trim().toLowerCase(Locale.ROOT), def);
    }

    //-------------------------------------------------------------------
    private static String getString(JsonObject obj, String key) {
        if (!obj.has(key) || obj.get(key).isJsonNull()) {
            return null;
        }
        JsonElement elem = obj.get(key);
        return elem.isJsonPrimitive() ? elem.getAsString() : null;
    }

    //-------------------------------------------------------------------
    /**
     * Normalize a hex RGB/RGBA color string (with or without leading {@code #})
     * into {@code #RRGGBB} or {@code #RRGGBBAA} format.
     *
     * @return Normalized hex color string, or {@code null} if invalid
     */
    public static String normalizeHexColor(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.trim();
        var matcher = HEX_COLOR.matcher(trimmed);
        if (!matcher.matches()) {
            logger.log(Level.DEBUG, "Ignoring invalid hex color value: {0}", raw);
            return null;
        }
        String hex = matcher.group(1).toUpperCase(Locale.ROOT);
        if (hex.length() == 3) {
            return "#" + hex.charAt(0) + hex.charAt(0)
                       + hex.charAt(1) + hex.charAt(1)
                       + hex.charAt(2) + hex.charAt(2);
        }
        return "#" + hex;
    }

    //-------------------------------------------------------------------
    private static final String[] ANSI16 = {
            "#000000", "#800000", "#008000", "#808000", "#000080", "#800080", "#008080", "#C0C0C0",
            "#808080", "#FF0000", "#00FF00", "#FFFF00", "#0000FF", "#FF00FF", "#00FFFF", "#FFFFFF" };

    /**
     * Convert an xterm 256 color index (as used by MMP {@code color} attributes)
     * into {@code #RRGGBB}.
     *
     * @return Hex color string, or {@code null} if the index is out of range
     */
    public static String ansi256ToHex(int index) {
        if (index < 0 || index > 255) {
            return null;
        }
        if (index < 16) {
            return ANSI16[index];
        }
        int r, g, b;
        if (index < 232) {
            int i = index - 16;
            r = cubeLevel(i / 36);
            g = cubeLevel((i / 6) % 6);
            b = cubeLevel(i % 6);
        } else {
            r = g = b = 8 + 10 * (index - 232);
        }
        return String.format("#%02X%02X%02X", r, g, b);
    }

    private static int cubeLevel(int v) {
        return (v == 0) ? 0 : 55 + 40 * v;
    }

    //-------------------------------------------------------------------
    /**
     * Return the human-readable label defined by {@code mudstd.room.terrain}
     * for the given terrain id, if present.
     */
    public String getLabel(String terrain) {
        if (!serverDefined || terrain == null || terrain.isBlank()) {
            return null;
        }
        TerrainDefinition def = serverDefinitions.get(terrain.trim().toLowerCase(Locale.ROOT));
        return (def != null && def.label() != null && !def.label().isBlank()) ? def.label() : null;
    }

    //-------------------------------------------------------------------
    /**
     * Resolve a terrain/environment string to a normalized {@code #RRGGBB} hex color.
     * <p>
     * When {@code mudstd.room.terrain} definitions have been loaded, <b>only</b> those
     * definitions are consulted and the built-in dictionary is ignored.
     *
     * @param terrain  Terrain or environment hint from the server
     * @param darkMode Whether the UI is currently using a dark theme
     * @return Hex color string, or {@code null} if no matching color is defined
     */
    public String resolveColor(String terrain, boolean darkMode) {
        if (terrain == null || terrain.isBlank()) {
            return null;
        }

        // Strict mudstd.room.terrain mode: ignore built-in dictionary completely
        if (serverDefined) {
            TerrainDefinition def = serverDefinitions.get(terrain.trim().toLowerCase(Locale.ROOT));
            return (def != null) ? def.colorHex() : null;
        }

        // Built-in dictionary mode
        return resolveBuiltinColor(terrain, darkMode);
    }

    //-------------------------------------------------------------------
    private static String resolveBuiltinColor(String terrain, boolean darkMode) {
        String normalized = normalizeKey(terrain);
        if (normalized.isEmpty()) {
            return null;
        }

        // 1. Exact phrase match
        ThemeColor color = lookupExactOrSingular(normalized);
        if (color != null) {
            return color.get(darkMode);
        }

        // 2. Adjacent bigram match (right-to-left, e.g. "muddy water swim" -> "water swim")
        String[] tokens = normalized.split(" ");
        if (tokens.length >= 2) {
            for (int i = tokens.length - 2; i >= 0; i--) {
                color = lookupExactOrSingular(tokens[i] + " " + tokens[i + 1]);
                if (color != null) {
                    return color.get(darkMode);
                }
            }
        }

        // 3. Single token match (right-to-left, modifiers usually precede the terrain noun,
        //    e.g. "dark forest" -> "forest", "shallow river" -> "river")
        for (int i = tokens.length - 1; i >= 0; i--) {
            color = lookupExactOrSingular(tokens[i]);
            if (color != null) {
                return color.get(darkMode);
            }
        }

        return null;
    }

    //-------------------------------------------------------------------
    private static ThemeColor lookupExactOrSingular(String key) {
        ThemeColor color = BUILTIN_DICTIONARY.get(key);
        if (color != null) {
            return color;
        }
        if (key.length() > 3 && key.endsWith("s")) {
            return BUILTIN_DICTIONARY.get(key.substring(0, key.length() - 1));
        }
        return null;
    }

    //-------------------------------------------------------------------
    static String normalizeKey(String raw) {
        return NON_ALNUM.matcher(raw.toLowerCase(Locale.ROOT)).replaceAll(" ").trim();
    }
}
