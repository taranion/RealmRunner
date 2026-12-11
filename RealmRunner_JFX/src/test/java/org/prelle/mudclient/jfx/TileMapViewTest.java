package org.prelle.mudclient.jfx;

import com.graphicmud.map.PositionOnMap;
import com.graphicmud.map.ViewportMap;
import com.graphicmud.symbol.Symbol;
import com.graphicmud.symbol.SymbolSet;
import javafx.application.Platform;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.prelle.mud4j.gmcp.tilemap.TilemapInfo;

import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

public class TileMapViewTest {

    @BeforeAll
    public static void initJFX() {
        try {
            Platform.startup(() -> {});
        } catch (IllegalStateException ignored) {
            // Already initialized
        }
    }

    @Test
    public void testTilemapDataProcessing() throws Exception {
        CountDownLatch latch = new CountDownLatch(1);

        Platform.runLater(() -> {
            try {
                TileMapView view = new TileMapView();

                // 1. Register synthetic SymbolSets in SymbolManager
                SymbolSet terrainSet = new SymbolSet("terrain");
                terrainSet.setTileSize(32);
                for (int i = 0; i < 50; i++) {
                    Symbol sym = new Symbol(i, "Grass_" + i);
                    sym.setSet(terrainSet);
                    terrainSet.addSymbol(sym);
                }
                view.getSymbolManager().registerSymbolSet(terrainSet);

                SymbolSet mobsSet = new SymbolSet("mobs");
                mobsSet.setTileSize(32);
                for (int i = 0; i < 50; i++) {
                    Symbol sym = new Symbol(i, "Bee_" + i);
                    sym.setSet(mobsSet);
                    mobsSet.addSymbol(sym);
                }
                view.getSymbolManager().registerSymbolSet(mobsSet);

                // 2. Feed TilemapInfo (ranges: 0 -> terrain, 100 -> mobs)
                TilemapInfo info = new TilemapInfo("area", 32, 32, 3, 3, Map.of(0, "terrain", 100, "mobs"));
                view.handleTilemapInfo(info);

                // 3. Feed 3x3 TilemapUpdate: cell (1, 1) has grass (code 5) and bee (code 102)
                int[][][] mapData = new int[3][3][];
                for (int y = 0; y < 3; y++) {
                    for (int x = 0; x < 3; x++) {
                        mapData[y][x] = new int[]{1}; // base grass
                    }
                }
                mapData[1][1] = new int[]{5, 102}; // grass #5 + bee #2

                view.updateMapData(mapData);

                ViewportMap currentMap = view.getCurrentMap();
                assertNotNull(currentMap);
                assertEquals(3, currentMap.getWidth());
                assertEquals(3, currentMap.getHeight());

                PositionOnMap centerTile = currentMap.get(1, 1);
                assertNotNull(centerTile);
                assertNotNull(centerTile.getBackgroundSymbol());
                assertEquals(5, centerTile.getBackgroundSymbol().getId());
                assertEquals("terrain", centerTile.getBackgroundSymbol().getSet().getId());

                assertEquals(1, centerTile.getForegroundSymbol().size());
                Symbol fg = centerTile.getForegroundSymbol().get(0);
                assertEquals(2, fg.getId());
                assertEquals("mobs", fg.getSet().getId());

            } catch (Throwable t) {
                FxTestUtil.record(t);

            } finally {
                latch.countDown();
            }
        });

        assertTrue(latch.await(5, TimeUnit.SECONDS));

        FxTestUtil.rethrow();
    }
}
