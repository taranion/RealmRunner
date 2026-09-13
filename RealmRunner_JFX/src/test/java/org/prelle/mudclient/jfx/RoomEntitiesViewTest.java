package org.prelle.mudclient.jfx;

import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.prelle.mud4j.gmcp.mudstandards.room.GMCPRoomEntities;
import org.prelle.mud4j.gmcp.mudstandards.room.GMCPRoomEntities.ActionColor;
import org.prelle.mud4j.gmcp.mudstandards.room.GMCPRoomEntities.EntityAction;
import org.prelle.mud4j.gmcp.mudstandards.room.GMCPRoomEntities.EntityType;
import org.prelle.mud4j.gmcp.mudstandards.room.GMCPRoomEntities.TransmittedEntity;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

public class RoomEntitiesViewTest {

    @BeforeAll
    public static void initJFX() {
        try {
            Platform.startup(() -> {});
        } catch (IllegalStateException ignored) {
            // Already initialized
        }
    }

    @Test
    public void testRoomEntitiesRenderingAndActions() throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<String> clickedCommand = new AtomicReference<>();

        Platform.runLater(() -> {
            try {
                RoomEntitiesView view = new RoomEntitiesView();
                view.setCommandSender(clickedCommand::set);

                String sampleJson = "{\"data\":["
                        + "{\"name\":\"Rusty\",\"icon_url\":\"http://eden-test.rpgframework.de:4080/symbolicon/mobs_6.png\",\"type\":\"mobile\",\"actions\":[{\"name\":\"Attack\",\"command\":\"Attack rusty\",\"emoji\":\"⚔️\"},{\"name\":\"Examine\",\"command\":\"examine rusty\",\"emoji\":\"👁️\"}]},"
                        + "{\"name\":\"an old bowl\",\"icon_url\":\"http://eden-test.rpgframework.de:4080/symbolicon/assets_42.png\",\"type\":\"item\",\"actions\":[{\"name\":\"Examine\",\"command\":\"examine bowl\",\"emoji\":\"👁️\"}]},"
                        + "{\"name\":\"a wooden bucket\",\"icon_url\":\"http://eden-test.rpgframework.de:4080/symbolicon/assets_47.png\",\"type\":\"item\",\"actions\":[{\"name\":\"Examine\",\"command\":\"examine bucket\",\"emoji\":\"👁️\"}]},"
                        + "{\"name\":\"a well\",\"icon_url\":\"http://eden-test.rpgframework.de:4080/symbolicon/assets_30.png\",\"type\":\"item\",\"actions\":[{\"name\":\"Examine\",\"command\":\"examine well\",\"emoji\":\"👁️\"}]}"
                        + "]}";

                view.handleEntitiesJson(sampleJson);

                // Check structure
                ScrollPane scrollPane = (ScrollPane) view.getChildren().get(1);
                VBox entityList = (VBox) scrollPane.getContent();
                assertEquals(4, entityList.getChildren().size());

                // First card: Rusty
                HBox card0 = (HBox) entityList.getChildren().get(0);
                VBox details0 = (VBox) card0.getChildren().get(1);
                Label name0 = (Label) details0.getChildren().get(0);
                assertEquals("Rusty", name0.getText());

                FlowPane actions0 = (FlowPane) details0.getChildren().get(1);
                assertEquals(2, actions0.getChildren().size());

                Button btnAttack = (Button) actions0.getChildren().get(0);
                assertTrue(btnAttack.getText().contains("Attack"));
                assertTrue(btnAttack.getText().contains("⚔️"));

                // Fire attack button
                btnAttack.fire();
                assertEquals("Attack rusty", clickedCommand.get());

                // Test clear
                view.clear();
                assertEquals(1, entityList.getChildren().size());
                Label placeholder = (Label) entityList.getChildren().get(0);
                assertEquals("Nothing of interest here.", placeholder.getText());

            } finally {
                latch.countDown();
            }
        });

        assertTrue(latch.await(5, TimeUnit.SECONDS));
    }
}
