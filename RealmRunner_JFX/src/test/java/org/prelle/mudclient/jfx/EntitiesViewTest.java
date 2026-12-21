package org.prelle.mudclient.jfx;

import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.prelle.mud4j.gmcp.CharItems.CharItemsList;
import org.prelle.mud4j.gmcp.CharItems.CharItemsPackage.LocationType;
import org.prelle.mud4j.gmcp.mudstandards.room.GMCPRoomEntities;
import org.prelle.mudevents.game.EntityListAddEvent;
import org.prelle.mudevents.game.EntityListEvent;
import org.prelle.mudevents.game.EntityListRemoveEvent;
import org.prelle.mudevents.game.EntityListScope;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

public class EntitiesViewTest {

    @BeforeAll
    public static void initJFX() {
        try {
            Platform.startup(() -> {});
        } catch (IllegalStateException ignored) {
            // Already initialized
        }
    }

    @Test
    public void testRoomEntitiesInEntitiesView() throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<String> clickedCommand = new AtomicReference<>();

        Platform.runLater(() -> {
            try {
                RoomEntitiesView view = new RoomEntitiesView();
                view.setCommandSender(clickedCommand::set);

                String sampleRoomJson = "["
                        + "{\"name\":\"Rusty\",\"icon_url\":\"http://eden-test.rpgframework.de:4080/symbolicon/mobs_6.png\",\"type\":\"mobile\",\"actions\":[{\"name\":\"Attack\",\"command\":\"Attack rusty\",\"emoji\":\"⚔️\"},{\"name\":\"Examine\",\"command\":\"examine rusty\",\"emoji\":\"👁️\"}]},"
                        + "{\"name\":\"an old bowl\",\"icon_url\":\"http://eden-test.rpgframework.de:4080/symbolicon/assets_42.png\",\"type\":\"item\",\"actions\":[{\"name\":\"Examine\",\"command\":\"examine bowl\",\"emoji\":\"👁️\"}]}"
                        + "]";

                view.handleEntitiesJson(sampleRoomJson);

                // Check title
                Label title = (Label) view.getChildren().get(0);
                assertEquals("Your Surroundings", title.getText());

                // Check list
                ScrollPane scrollPane = (ScrollPane) view.getChildren().get(1);
                VBox entityList = (VBox) scrollPane.getContent();
                assertEquals(2, entityList.getChildren().size());

                HBox card0 = (HBox) entityList.getChildren().get(0);
                VBox details0 = (VBox) card0.getChildren().get(1);
                Label name0 = (Label) details0.getChildren().get(0);
                assertEquals("Rusty", name0.getText());

                FlowPane actions0 = (FlowPane) details0.getChildren().get(1);
                assertEquals(2, actions0.getChildren().size());

                Button btnAttack = (Button) actions0.getChildren().get(0);
                assertTrue(btnAttack.getText().contains("Attack"));
                btnAttack.fire();
                assertEquals("Attack rusty", clickedCommand.get());

            } catch (Throwable t) {
                FxTestUtil.record(t);

            } finally {
                latch.countDown();
            }
        });

        assertTrue(latch.await(5, TimeUnit.SECONDS));

        FxTestUtil.rethrow();
    }

    @Test
    public void testInventoryInEntitiesView() throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<String> clickedCommand = new AtomicReference<>();

        Platform.runLater(() -> {
            try {
                EntitiesView inventoryView = new EntitiesView();
                inventoryView.setEmptyPlaceholderText("Inventory is empty.");
                inventoryView.setCommandSender(clickedCommand::set);

                String sampleInvJson = "{\"location\":\"inv\",\"items\":["
                        + "{\"name\":\"a small cup\",\"icon_url\":\"http://eden-test.rpgframework.de:4080/symbolicon/assets_43.png\",\"type\":\"item\",\"actions\":[{\"name\":\"Examine\",\"command\":\"examine cup\",\"emoji\":\"👁️\"}]}"
                        + "]}";

                inventoryView.handleEntitiesJson(sampleInvJson);

                // Inventory has no title by default
                ScrollPane scrollPane = (ScrollPane) inventoryView.getChildren().get(0);
                VBox entityList = (VBox) scrollPane.getContent();
                assertEquals(1, entityList.getChildren().size());

                HBox card0 = (HBox) entityList.getChildren().get(0);
                VBox details0 = (VBox) card0.getChildren().get(1);
                Label name0 = (Label) details0.getChildren().get(0);
                assertEquals("a small cup", name0.getText());

                FlowPane actions0 = (FlowPane) details0.getChildren().get(1);
                assertEquals(1, actions0.getChildren().size());

                Button btnExamine = (Button) actions0.getChildren().get(0);
                assertTrue(btnExamine.getText().contains("Examine"));
                assertTrue(btnExamine.getText().contains("👁️"));

                btnExamine.fire();
                assertEquals("examine cup", clickedCommand.get());

                // Clear
                inventoryView.clear();
                assertEquals(1, entityList.getChildren().size());
                Label placeholder = (Label) entityList.getChildren().get(0);
                assertEquals("Inventory is empty.", placeholder.getText());

            } catch (Throwable t) {
                FxTestUtil.record(t);

            } finally {
                latch.countDown();
            }
        });

        assertTrue(latch.await(5, TimeUnit.SECONDS));

        FxTestUtil.rethrow();
    }

    @Test
    public void testInventoryIncrementalUpdates() throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<String> clickedCommand = new AtomicReference<>();

        Platform.runLater(() -> {
            try {
                EntitiesView inventoryView = new EntitiesView();
                inventoryView.setEmptyPlaceholderText("Inventory is empty.");
                inventoryView.setCommandSender(clickedCommand::set);

                // 1. Initial list with 1 item
                String initialJson = "{\"location\":\"inv\",\"items\":["
                        + "{\"id\":\"101\",\"name\":\"iron dagger\",\"icon_url\":\"http://test/dagger.png\",\"type\":\"item\",\"actions\":[{\"name\":\"Wield\",\"command\":\"wield dagger\"}]}"
                        + "]}";
                inventoryView.handleGMCP("char.items.list", initialJson);

                ScrollPane scrollPane = (ScrollPane) inventoryView.getChildren().get(0);
                VBox entityList = (VBox) scrollPane.getContent();
                assertEquals(1, entityList.getChildren().size());

                // 2. Add an item: gold ring (id 102)
                String addJson = "{\"location\":\"inv\",\"item\":{\"id\":\"102\",\"name\":\"gold ring\",\"icon_url\":\"http://test/ring.png\",\"type\":\"item\",\"actions\":[{\"name\":\"Wear\",\"command\":\"wear ring\"}]}}";
                inventoryView.handleGMCP("char.items.add", addJson);
                assertEquals(2, entityList.getChildren().size());

                HBox card1 = (HBox) entityList.getChildren().get(1);
                VBox details1 = (VBox) card1.getChildren().get(1);
                Label name1 = (Label) details1.getChildren().get(0);
                assertEquals("gold ring", name1.getText());

                // 3. Update the ring to "glowing gold ring"
                String updateJson = "{\"location\":\"inv\",\"item\":{\"id\":\"102\",\"name\":\"glowing gold ring\",\"icon_url\":\"http://test/ring.png\",\"type\":\"item\",\"actions\":[{\"name\":\"Wear\",\"command\":\"wear ring\"}]}}";
                inventoryView.handleGMCP("char.items.update", updateJson);
                assertEquals(2, entityList.getChildren().size());
                HBox updatedCard1 = (HBox) entityList.getChildren().get(1);
                VBox updatedDetails1 = (VBox) updatedCard1.getChildren().get(1);
                Label updatedName1 = (Label) updatedDetails1.getChildren().get(0);
                assertEquals("glowing gold ring", updatedName1.getText());

                // 4. Remove dagger (id 101)
                String removeJson = "{\"location\":\"inv\",\"item\":{\"id\":\"101\",\"name\":\"iron dagger\"}}";
                inventoryView.handleGMCP("char.items.remove", removeJson);
                assertEquals(1, entityList.getChildren().size());

                HBox remainingCard = (HBox) entityList.getChildren().get(0);
                VBox remainingDetails = (VBox) remainingCard.getChildren().get(1);
                Label remainingName = (Label) remainingDetails.getChildren().get(0);
                assertEquals("glowing gold ring", remainingName.getText());

                // 5. Remove last item -> returns to placeholder
                String removeLastJson = "{\"location\":\"inv\",\"item\":{\"id\":\"102\",\"name\":\"glowing gold ring\"}}";
                inventoryView.handleGMCP("char.items.remove", removeLastJson);
                assertEquals(1, entityList.getChildren().size());
                Label placeholder = (Label) entityList.getChildren().get(0);
                assertEquals("Inventory is empty.", placeholder.getText());

            } catch (Throwable t) {
                FxTestUtil.record(t);

            } finally {
                latch.countDown();
            }
        });

        assertTrue(latch.await(5, TimeUnit.SECONDS));

        FxTestUtil.rethrow();
    }

    @Test
    public void testActiveEffectsView() throws Exception {
        CountDownLatch latch = new CountDownLatch(1);

        Platform.runLater(() -> {
            try {
                ActiveEffectsView effectsView = new ActiveEffectsView();
                assertEquals(352, effectsView.getMinHeight());
                assertEquals(352, effectsView.getPrefWidth());

                Label title = (Label) effectsView.getChildren().get(0);
                assertEquals("Active Effects", title.getText());

                effectsView.clear();
            } catch (Throwable t) {
                FxTestUtil.record(t);
            } finally {
                latch.countDown();
            }
        });

        assertTrue(latch.await(5, TimeUnit.SECONDS));

        FxTestUtil.rethrow();
    }

    @Test
    public void testDirectDomainEntityEvents() throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        Platform.runLater(() -> {
            try {
                EntitiesView view = new EntitiesView("Test Room");
                org.prelle.mudevents.game.EntityAction action = new org.prelle.mudevents.game.EntityAction("Pet", "pet dog", "🐕");
                org.prelle.mudevents.game.EntityItem dog = new org.prelle.mudevents.game.EntityItem("dog1", "Friendly Dog", "http://test/dog.png", "mobile", "dog",List.of(action));

                view.handleEntities(List.of(dog));
                ScrollPane scrollPane = (ScrollPane) view.getChildren().get(1);
                VBox entityList = (VBox) scrollPane.getContent();
                assertEquals(1, entityList.getChildren().size());

                // Add cat
                org.prelle.mudevents.game.EntityItem cat = new org.prelle.mudevents.game.EntityItem("cat1", "Sleepy Cat", "http://test/cat.png", "mobile", "cat",List.of());
                view.addEntity(cat);
                assertEquals(2, entityList.getChildren().size());

                // Update cat
                org.prelle.mudevents.game.EntityItem awakeCat = new org.prelle.mudevents.game.EntityItem("cat1", "Awake Cat", "http://test/cat.png", "mobile", "cat",List.of());
                view.updateEntity(awakeCat);
                assertEquals(2, entityList.getChildren().size());

                // Remove dog
                view.removeEntity("dog1", "Friendly Dog");
                assertEquals(1, entityList.getChildren().size());
            } catch (Throwable t) {
                FxTestUtil.record(t);
            } finally {
                latch.countDown();
            }
        });
        assertTrue(latch.await(5, TimeUnit.SECONDS));
        FxTestUtil.rethrow();
    }

    @Test
    public void testDomainEntityEventsViaHandlerMethods() throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        Platform.runLater(() -> {
            try {
                EntitiesView view = new EntitiesView("Surroundings");
                org.prelle.mudevents.game.EntityAction act = new org.prelle.mudevents.game.EntityAction("Inspect", "inspect orb", "🔮");
                org.prelle.mudevents.game.EntityItem item1 = new org.prelle.mudevents.game.EntityItem("orb1", "Glowing Orb", "http://test/orb.png", "item", "orb",List.of(act));

                // 1. handleEntityList
                view.handleEntityList(new EntityListEvent(EntityListScope.ROOM, List.of(item1)));
                ScrollPane scrollPane = (ScrollPane) view.getChildren().get(1);
                VBox entityList = (VBox) scrollPane.getContent();
                assertEquals(1, entityList.getChildren().size());

                // 2. handleEntityAdd
                org.prelle.mudevents.game.EntityItem item2 = new org.prelle.mudevents.game.EntityItem("sword1", "Silver Sword", "http://test/sword.png", "item", "sword",List.of());
                view.handleEntityAdd(new EntityListAddEvent(EntityListScope.ROOM, item2));
                assertEquals(2, entityList.getChildren().size());

                // 3. handleEntityRemove
                view.handleEntityRemove(new EntityListRemoveEvent(EntityListScope.ROOM, "orb1", "Glowing Orb"));
                assertEquals(1, entityList.getChildren().size());

                // Check remaining item
                HBox card = (HBox) entityList.getChildren().get(0);
                VBox details = (VBox) card.getChildren().get(1);
                Label name = (Label) details.getChildren().get(0);
                assertEquals("Silver Sword", name.getText());
            } catch (Throwable t) {
                FxTestUtil.record(t);
            } finally {
                latch.countDown();
            }
        });
        assertTrue(latch.await(5, TimeUnit.SECONDS));
        FxTestUtil.rethrow();
    }

    @Test
    public void testMUDSessionUserInterfaceJFXRightColumn() throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        Platform.runLater(() -> {
            try {
                MUDSessionUserInterfaceJFX ui = new MUDSessionUserInterfaceJFX();
                assertNotNull(ui.getActiveEffectsView());
                assertEquals(352, ui.getActiveEffectsView().getMinHeight());

                assertNotNull(ui.getInventoryView());

                // Send Inventory EntityListEvent via onReceiveFromRemote
                org.prelle.mudevents.game.EntityItem invItem = new org.prelle.mudevents.game.EntityItem(
                        "item_gem", "Ruby Gem", "http://test/gem.png", "item", "gem",List.of()
                );
                ui.onReceiveFromRemote(new EntityListEvent(EntityListScope.INVENTORY, List.of(invItem)));

                ScrollPane scroll = (ScrollPane) ui.getInventoryView().getChildren().get(0);
                VBox list = (VBox) scroll.getContent();
                assertEquals(1, list.getChildren().size());

                HBox card = (HBox) list.getChildren().get(0);
                VBox details = (VBox) card.getChildren().get(1);
                Label nameLabel = (Label) details.getChildren().get(0);
                assertEquals("Ruby Gem", nameLabel.getText());

                // Test Add item
                org.prelle.mudevents.game.EntityItem secondItem = new org.prelle.mudevents.game.EntityItem(
                        "item_potion", "Healing Potion", "http://test/pot.png", "item", "potion",List.of()
                );
                ui.onReceiveFromRemote(new EntityListAddEvent(EntityListScope.INVENTORY, secondItem));
                assertEquals(2, list.getChildren().size());

                // Test Remove item
                ui.onReceiveFromRemote(new EntityListRemoveEvent(EntityListScope.INVENTORY, "item_gem", "Ruby Gem"));
                assertEquals(1, list.getChildren().size());

                HBox remainingCard = (HBox) list.getChildren().get(0);
                VBox remainingDetails = (VBox) remainingCard.getChildren().get(1);
                Label remainingName = (Label) remainingDetails.getChildren().get(0);
                assertEquals("Healing Potion", remainingName.getText());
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
