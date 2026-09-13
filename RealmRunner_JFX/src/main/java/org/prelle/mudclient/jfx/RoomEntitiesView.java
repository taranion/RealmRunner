package org.prelle.mudclient.jfx;

import atlantafx.base.theme.Styles;
import com.google.gson.Gson;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import org.prelle.mud4j.gmcp.mudstandards.room.GMCPRoomEntities;
import org.prelle.mud4j.gmcp.mudstandards.room.GMCPRoomEntities.ActionColor;
import org.prelle.mud4j.gmcp.mudstandards.room.GMCPRoomEntities.EntityAction;
import org.prelle.mud4j.gmcp.mudstandards.room.GMCPRoomEntities.EntityType;
import org.prelle.mud4j.gmcp.mudstandards.room.GMCPRoomEntities.TransmittedEntity;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Native JavaFX component for displaying entities (mobiles, items, players)
 * in the current room from the GMCP mudstd.room.entities package.
 */
public class RoomEntitiesView extends VBox {

    private final static Logger logger = System.getLogger("realmrunner.room.entities");

    private static final Map<String, Image> ICON_CACHE = new ConcurrentHashMap<>();
    private final Gson gson = new Gson();

    private final VBox entityList;
    private final Label placeholderLabel;
    private Consumer<String> commandSender;

    public RoomEntitiesView() {
        getStyleClass().add("room-entities-view");
        setSpacing(4);

        Label titleLabel = new Label("Your Surrounding");
        titleLabel.getStyleClass().add("room-entities-title");
        titleLabel.setMaxWidth(Double.MAX_VALUE);
        titleLabel.setAlignment(Pos.CENTER);

        entityList = new VBox(6);
        entityList.getStyleClass().add("room-entities-list");
        entityList.setPadding(new Insets(4));

        placeholderLabel = new Label("Waiting for server data...");
        placeholderLabel.getStyleClass().add("room-entity-placeholder");
        entityList.getChildren().add(placeholderLabel);

        ScrollPane scrollPane = new ScrollPane(entityList);
        scrollPane.getStyleClass().add("room-entities-scroll");
        scrollPane.setFitToWidth(true);
        scrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        VBox.setVgrow(scrollPane, Priority.ALWAYS);

        getChildren().addAll(titleLabel, scrollPane);
    }

    public void setCommandSender(Consumer<String> commandSender) {
        this.commandSender = commandSender;
    }

    public void clear() {
        if (!Platform.isFxApplicationThread()) {
            Platform.runLater(this::clear);
            return;
        }
        entityList.getChildren().clear();
        placeholderLabel.setText("Nothing of interest here.");
        entityList.getChildren().add(placeholderLabel);
    }

    public void handleEntities(GMCPRoomEntities entities) {
        if (entities == null || entities.getData() == null) {
            clear();
            return;
        }
        renderEntities(entities.getData());
    }

    public void handleEntitiesJson(String json) {
        try {
            GMCPRoomEntities entities = gson.fromJson(json, GMCPRoomEntities.class);
            handleEntities(entities);
        } catch (Exception e) {
            logger.log(Level.WARNING, "Failed to parse mudstd.room.entities JSON: " + json, e);
        }
    }

    private void renderEntities(List<TransmittedEntity> entities) {
        if (!Platform.isFxApplicationThread()) {
            Platform.runLater(() -> renderEntities(entities));
            return;
        }

        entityList.getChildren().clear();

        if (entities.isEmpty()) {
            placeholderLabel.setText("Nothing of interest here.");
            entityList.getChildren().add(placeholderLabel);
            return;
        }

        for (TransmittedEntity entity : entities) {
            entityList.getChildren().add(createEntityCard(entity));
        }
    }

    private HBox createEntityCard(TransmittedEntity entity) {
        HBox card = new HBox(8);
        card.setAlignment(Pos.TOP_LEFT);
        card.getStyleClass().add("room-entity-card");

        // 1. Icon (left)
        StackPane iconBox = new StackPane();
        iconBox.getStyleClass().add("room-entity-icon-box");

        String iconUrl = entity.getIcon_url();
        if (iconUrl != null && !iconUrl.isBlank()) {
            Image img = ICON_CACHE.computeIfAbsent(iconUrl, url -> new Image(url, 32, 32, true, true, true));
            ImageView imgView = new ImageView(img);
            imgView.setFitWidth(32);
            imgView.setFitHeight(32);
            imgView.setPreserveRatio(true);
            imgView.setSmooth(true);

            if (img.isError()) {
                iconBox.getChildren().add(createFallbackIcon(entity.getType()));
            } else {
                iconBox.getChildren().add(imgView);
                 img.errorProperty().addListener((_, _, hasErr) -> {
                    if (hasErr) {
                        Platform.runLater(() -> {
                            iconBox.getChildren().clear();
                            iconBox.getChildren().add(createFallbackIcon(entity.getType()));
                        });
                    }
                });
            }
        } else {
            iconBox.getChildren().add(createFallbackIcon(entity.getType()));
        }

        // 2. Details (right)
        VBox details = new VBox(4);
        details.setAlignment(Pos.TOP_LEFT);
        HBox.setHgrow(details, Priority.ALWAYS);
        details.setMinWidth(0);

        Label nameLabel = new Label(entity.getName() != null ? entity.getName() : "Unknown");
        nameLabel.getStyleClass().add("room-entity-name");
        nameLabel.setWrapText(true);
        details.getChildren().add(nameLabel);

        if (entity.getActions() != null && entity.getActions().length > 0) {
            FlowPane actionsPane = new FlowPane(4, 4);
            actionsPane.setAlignment(Pos.CENTER_LEFT);

            for (EntityAction action : entity.getActions()) {
                if (action == null) continue;

                Button btn = new Button();
                String labelText = (action.getEmoji() != null && !action.getEmoji().isBlank() ? action.getEmoji() + " " : "")
                        + (action.getName() != null ? action.getName() : "");
                btn.setText(labelText);
                btn.getStyleClass().addAll("room-entity-action-btn", Styles.SMALL);

                if (action.getColor() == ActionColor.DANGER) {
                    btn.getStyleClass().add(Styles.DANGER);
                } else if (action.getColor() == ActionColor.SUCCESS) {
                    btn.getStyleClass().add(Styles.SUCCESS);
                }

                if (action.getCommand() != null && !action.getCommand().isBlank()) {
                    btn.setTooltip(new Tooltip(action.getCommand()));
                    btn.setOnAction(e -> {
                        logger.log(Level.INFO, "Action clicked for {0}: {1}", entity.getName(), action.getCommand());
                        if (commandSender != null) {
                            commandSender.accept(action.getCommand());
                        }
                    });
                }

                actionsPane.getChildren().add(btn);
            }
            details.getChildren().add(actionsPane);
        }

        card.getChildren().addAll(iconBox, details);
        HBox.setMargin(iconBox, new Insets(4, 0, 4, 0));
        return card;
    }

    private Label createFallbackIcon(EntityType type) {
        Label label = new Label();
        label.getStyleClass().add("room-entity-icon-fallback");

        if (type == null) {
            label.setText("❓");
        } else {
            switch (type) {
                case MOBILE -> label.setText("👤");
                case ITEM -> label.setText("📦");
                case PLAYER -> label.setText("🧙");
                default -> label.setText("❓");
            }
        }
        return label;
    }
}
