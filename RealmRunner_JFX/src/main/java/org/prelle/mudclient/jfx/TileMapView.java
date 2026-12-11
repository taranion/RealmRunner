package org.prelle.mudclient.jfx;

import com.google.gson.Gson;
import com.graphicmud.map.PositionOnMap;
import com.graphicmud.map.SymbolMap;
import com.graphicmud.map.SymbolMapping;
import com.graphicmud.map.ViewportMap;
import com.graphicmud.symbol.DefaultSymbolManager;
import com.graphicmud.symbol.Symbol;
import com.graphicmud.symbol.SymbolSet;
import com.graphicmud.symbol.jfx.JavaFXTileGraphicLoader;
import javafx.application.Platform;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.image.Image;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import org.prelle.mud4j.gmcp.tilemap.TilemapInfo;
import org.prelle.mud4j.gmcp.tilemap.TilemapUpdate;
import org.prelle.mud4j.gmcp.tilemap.TilesetDefinition;
import org.prelle.mud4j.gmcp.tilemap.Tilesets;

import java.io.FileInputStream;
import java.io.IOException;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;

/**
 * Native JavaFX renderer for mudstd.tilemap.
 * Uses GraphicMUD's DefaultSymbolManager and JavaFXTileGraphicLoader
 * to render ViewportMap (SymbolMap) instances onto a Canvas.
 */
public class TileMapView extends StackPane {

    private final static Logger logger = System.getLogger("realmrunner.tilemap");

    private final Canvas canvas;
    private final JavaFXTileGraphicLoader graphicLoader;
    private final DefaultSymbolManager symbolManager;
    private final Path cacheDir;
    private final HttpClient httpClient;
    private final Gson gson = new Gson();

    private SymbolMapping symbolMapping;
    private ViewportMap currentMap;
    private TilemapInfo lastInfo;
    private int[][][] lastData;

    private int tileWidth = 32;
    private int tileHeight = 32;
    private int mapWidth = 11;
    private int mapHeight = 11;

    private BiConsumer<String, String> gmcpSender;

    //-------------------------------------------------------------------
    public TileMapView(DefaultSymbolManager symMan) {
        getStyleClass().add("tilemap-view");
        setMinSize(352, 352);
        setPrefSize(352, 352);

        cacheDir = Path.of(System.getProperty("user.home"), ".realmrunner", "cache", "symbols");
        try {
            Files.createDirectories(cacheDir);
        } catch (IOException e) {
            logger.log(Level.ERROR, "Failed to create symbols cache directory", e);
        }

        httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();

        graphicLoader = new JavaFXTileGraphicLoader();
        graphicLoader.setSymbolDir(cacheDir);
        symbolManager = symMan;

        canvas = new Canvas(352, 352);
        getChildren().add(canvas);

        widthProperty().addListener((obs, o, n) -> {
            if (n.doubleValue() > 0) {
                canvas.setWidth(n.doubleValue());
                drawMap();
            }
        });
        heightProperty().addListener((obs, o, n) -> {
            if (n.doubleValue() > 0) {
                canvas.setHeight(n.doubleValue());
                drawMap();
            }
        });

        // Initial draw
        Platform.runLater(this::drawMap);
    }

    //-------------------------------------------------------------------
    public TileMapView() {
        getStyleClass().add("tilemap-view");
        setMinSize(352, 352);
        setPrefSize(352, 352);

        cacheDir = Path.of(System.getProperty("user.home"), ".realmrunner", "cache", "symbols");
        try {
            Files.createDirectories(cacheDir);
        } catch (IOException e) {
            logger.log(Level.ERROR, "Failed to create symbols cache directory", e);
        }

        httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();

        graphicLoader = new JavaFXTileGraphicLoader();
        graphicLoader.setSymbolDir(cacheDir);
        symbolManager = new DefaultSymbolManager(cacheDir, graphicLoader);

        canvas = new Canvas(352, 352);
        getChildren().add(canvas);

        widthProperty().addListener((obs, o, n) -> {
            if (n.doubleValue() > 0) {
                canvas.setWidth(n.doubleValue());
                drawMap();
            }
        });
        heightProperty().addListener((obs, o, n) -> {
            if (n.doubleValue() > 0) {
                canvas.setHeight(n.doubleValue());
                drawMap();
            }
        });

        // Initial draw
        Platform.runLater(this::drawMap);
    }

    //-------------------------------------------------------------------
    public void setGMCPSender(BiConsumer<String, String> gmcpSender) {
        this.gmcpSender = gmcpSender;
    }

    //-------------------------------------------------------------------
    public void requestTilemap() {
        if (gmcpSender != null) {
            logger.log(Level.INFO, "Sending Core.Supports.Add mudstd.tilemap 1 and mudstd.tilemap.request");
            gmcpSender.accept("Core.Supports.Add", "[\"mudstd.tilemap 1\"]");
            gmcpSender.accept("mudstd.tilemap.request", "{}");
        }
    }

    //-------------------------------------------------------------------
    public void handleTilesets(Tilesets tilesets) {
        if (tilesets == null) return;
        handleTilesetsMap(tilesets);
    }

    //-------------------------------------------------------------------
    public void handleTilesetsJson(String json) {
        if (json == null || json.isBlank()) return;
        try {
            Tilesets tilesets = gson.fromJson(json, Tilesets.class);
            handleTilesets(tilesets);
        } catch (Exception e) {
            logger.log(Level.ERROR, "Error deserializing Tilesets JSON", e);
        }
    }

    //-------------------------------------------------------------------
    public void handleTilesetsMap(Map<String, TilesetDefinition> tilesets) {
        CompletableFuture.runAsync(() -> {
            for (Map.Entry<String, TilesetDefinition> entry : tilesets.entrySet()) {
                String key = entry.getKey();
                TilesetDefinition def = entry.getValue();
                try {
                    loadAndRegisterTileset(key, def);
                } catch (Exception e) {
                    logger.log(Level.ERROR, "Failed to load tileset: " + key, e);
                }
            }
            logger.log(Level.INFO, "Finished loading {0} tilesets", tilesets.size());
            Platform.runLater(() -> {
                if (lastInfo != null) {
                    handleTilemapInfo(lastInfo);
                }
                if (lastData != null) {
                    updateMapData(lastData);
                } else {
                    drawMap();
                }
            });
        });
    }

    //-------------------------------------------------------------------
    private void loadAndRegisterTileset(String key, TilesetDefinition def) throws Exception {
        String urlStr = def.getUrl();
        if (urlStr == null || urlStr.isBlank()) return;

        String rawFileName = urlStr.substring(urlStr.lastIndexOf('/') + 1);
        String fileName = rawFileName.replace(" ", "_");
        Path localPath = cacheDir.resolve(fileName);

        if (!Files.exists(localPath) || Files.size(localPath) == 0) {
            logger.log(Level.INFO, "Downloading tileset from {0} to {1}", urlStr, localPath);
            String encodedUrl = urlStr.replace(" ", "%20");
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(encodedUrl))
                    .GET()
                    .build();
            HttpResponse<Path> response = httpClient.send(request, HttpResponse.BodyHandlers.ofFile(localPath));
            if (response.statusCode() >= 400) {
                logger.log(Level.ERROR, "HTTP error {0} downloading tileset {1}", response.statusCode(), urlStr);
                Files.deleteIfExists(localPath);
                return;
            }
        }

        Image img = new Image(new FileInputStream(localPath.toFile()));
        int sizeX = def.getSizeX() > 0 ? def.getSizeX() : 32;
        int sizeY = def.getSizeY() > 0 ? def.getSizeY() : 32;
        int cols = Math.max(1, (int) (img.getWidth() / sizeX));
        int rows = Math.max(1, (int) (img.getHeight() / sizeY));
        int totalTiles = cols * rows;

        SymbolSet set = new SymbolSet(key);
        set.setTitle(key);
        set.setTileSize(sizeX);
        set.setImageFile(fileName);

        for (int i = 0; i < totalTiles; i++) {
            Symbol sym = new Symbol(i);
            sym.setSet(set);
            set.addSymbol(sym);
        }

        graphicLoader.loadSymbolImages(set);
        symbolManager.registerSymbolSet(set);
        logger.log(Level.INFO, "Registered tileset ''{0}'' with {1} symbols ({2}x{3} tiles)", key, totalTiles, cols, rows);
    }

    //-------------------------------------------------------------------
    public void handleTilemapInfo(TilemapInfo info) {
        if (info == null) return;
        this.lastInfo = info;
        this.tileWidth = info.getTileWidth() > 0 ? info.getTileWidth() : 32;
        this.tileHeight = info.getTileHeight() > 0 ? info.getTileHeight() : 32;
        this.mapWidth = info.getMapWidth() > 0 ? info.getMapWidth() : 11;
        this.mapHeight = info.getMapHeight() > 0 ? info.getMapHeight() : 11;

        SymbolMapping mapping = new SymbolMapping();
        if (info.getRange() != null && !info.getRange().isEmpty()) {
            List<Integer> starts = new ArrayList<>();
            for (Object k : info.getRange().keySet()) {
                if (k instanceof Number num) {
                    starts.add(num.intValue());
                } else if (k instanceof String str) {
                    try {
                        starts.add(Integer.parseInt(str));
                    } catch (NumberFormatException ignored) {}
                }
            }
            Collections.sort(starts);

            for (int i = 0; i < starts.size(); i++) {
                int start = starts.get(i);
                Object val = info.getRange().get(start);
                if (val == null) {
                    val = info.getRange().get(String.valueOf(start));
                }
                String setId = String.valueOf(val);
                SymbolSet set = symbolManager.getSymbolSet(setId);
                if (set != null) {
                    int length = (i + 1 < starts.size()) ? (starts.get(i + 1) - start) : set.size();
                    mapping.add(set, start, length);
                    logger.log(Level.INFO, "Mapped range start={0}, length={1} -> set={2}", start, length, setId);
                } else {
                    logger.log(Level.WARNING, "SymbolSet not found for id={0} at range start={1}", setId, start);
                }
            }
        }

        this.symbolMapping = mapping;
        logger.log(Level.INFO, "Updated SymbolMapping with {0} ranges", mapping.getRanges().size());
        if (lastData != null) {
            updateMapData(lastData);
        } else {
            Platform.runLater(this::drawMap);
        }
    }

    //-------------------------------------------------------------------
    public void handleTilemapInfoJson(String json) {
        if (json == null || json.isBlank()) return;
        try {
            TilemapInfo info = gson.fromJson(json, TilemapInfo.class);
            handleTilemapInfo(info);
        } catch (Exception e) {
            logger.log(Level.ERROR, "Error deserializing TilemapInfo JSON", e);
        }
    }

    //-------------------------------------------------------------------
    public void handleTilemapUpdate(TilemapUpdate update) {
        if (update == null || update.getData() == null) return;
        updateMapData(update.getData());
    }

    //-------------------------------------------------------------------
    public void handleTilemapUpdateJson(String json) {
        if (json == null || json.isBlank()) return;
        try {
            TilemapUpdate update = gson.fromJson(json, TilemapUpdate.class);
            handleTilemapUpdate(update);
        } catch (Exception e) {
            logger.log(Level.ERROR, "Error deserializing TilemapUpdate JSON", e);
        }
    }

    //-------------------------------------------------------------------
    public void updateMapData(int[][][] data) {
        if (data == null || data.length == 0) return;
        this.lastData = data;
        if (symbolMapping == null) {
            logger.log(Level.WARNING, "updateMapData received but symbolMapping is not ready yet, stored for replay");
            return;
        }

        int h = data.length;
        int w = data[0].length;

        SymbolMap map = new SymbolMap(w, h, symbolMapping);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int[] codes = data[y][x];
                PositionOnMap pos = map.get(x, y);
                if (codes != null && codes.length > 0) {
                    Symbol bg = symbolMapping.getSymbol(codes[0]);
                    pos.setBackgroundSymbol(bg);
                    for (int c = 1; c < codes.length; c++) {
                        Symbol fg = symbolMapping.getSymbol(codes[c]);
                        if (fg != null) {
                            pos.addForegroundSymbol(fg);
                        }
                    }
                }
            }
        }

        this.currentMap = map;
        Platform.runLater(this::drawMap);
    }

    //-------------------------------------------------------------------
    public void drawMap() {
        GraphicsContext gc = canvas.getGraphicsContext2D();
        double cw = canvas.getWidth() > 0 ? canvas.getWidth() : getWidth();
        double ch = canvas.getHeight() > 0 ? canvas.getHeight() : getHeight();
        if (cw <= 0) cw = 352;
        if (ch <= 0) ch = 352;

        if (canvas.getWidth() != cw) canvas.setWidth(cw);
        if (canvas.getHeight() != ch) canvas.setHeight(ch);

        // Clear canvas with transparency so the theme background shines through outside the map
        gc.clearRect(0, 0, cw, ch);

        if (currentMap == null || symbolMapping == null) {
            return;
        }

        int cols = currentMap.getWidth();
        int rows = currentMap.getHeight();
        int tw = tileWidth > 0 ? tileWidth : 32;
        int th = tileHeight > 0 ? tileHeight : 32;

        double mapPixelW = cols * tw;
        double mapPixelH = rows * th;

        // Auto-fit scale if canvas is smaller, or center
        double scale = Math.min(1.0, Math.min(cw / mapPixelW, ch / mapPixelH));
        double drawTw = tw * scale;
        double drawTh = th * scale;

        double offsetX = Math.max(0, (cw - (cols * drawTw)) / 2.0);
        double offsetY = Math.max(0, (ch - (rows * drawTh)) / 2.0);

        // Fill background only within map boundary
        gc.setFill(Color.BLACK);
        gc.fillRect(offsetX, offsetY, cols * drawTw, rows * drawTh);

        for (int y = 0; y < rows; y++) {
            for (int x = 0; x < cols; x++) {
                PositionOnMap pos = currentMap.get(x, y);
                if (pos == null) continue;

                double dx = offsetX + (x * drawTw);
                double dy = offsetY + (y * drawTh);

                // 1. Background Symbol
                Symbol bg = pos.getBackgroundSymbol();
                if (bg != null) {
                    WritableImage bgFrame = getFrame(bg);
                    if (bgFrame != null) {
                        gc.drawImage(bgFrame, dx, dy, drawTw, drawTh);
                    }
                }

                // 2. Foreground Symbols (Entities, Mobs, Items, Player)
                for (Symbol fg : pos.getForegroundSymbol()) {
                    if (fg != null) {
                        WritableImage fgFrame = getFrame(fg);
                        if (fgFrame != null) {
                            gc.drawImage(fgFrame, dx, dy, drawTw, drawTh);
                        }
                    }
                }
            }
        }
    }

    //-------------------------------------------------------------------
    private WritableImage getFrame(Symbol sym) {
        if (sym == null || sym.getImage() == null) return null;
        Object uiInternal = sym.getImage().getUiInternal();
        if (uiInternal instanceof WritableImage[] frames && frames.length > 0) {
            return frames[0];
        }
        return null;
    }

    //-------------------------------------------------------------------
    public ViewportMap getCurrentMap() {
        return currentMap;
    }

    //-------------------------------------------------------------------
    public DefaultSymbolManager getSymbolManager() {
        return symbolManager;
    }

    //-------------------------------------------------------------------
    public JavaFXTileGraphicLoader getGraphicLoader() {
        return graphicLoader;
    }
}
