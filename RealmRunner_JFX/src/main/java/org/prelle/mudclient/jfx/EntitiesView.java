package org.prelle.mudclient.jfx;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

import org.prelle.mud4j.gmcp.CharItems.CharItemsAdd;
import org.prelle.mud4j.gmcp.CharItems.CharItemsList;
import org.prelle.mud4j.gmcp.CharItems.CharItemsRemove;
import org.prelle.mud4j.gmcp.CharItems.CharItemsUpdate;
import org.prelle.mud4j.gmcp.mudstandards.TransmittedEntity;
import org.prelle.mud4j.gmcp.mudstandards.room.GMCPRoomEntities;
import org.prelle.mudevents.game.EntityAction;
import org.prelle.mudevents.game.EntityItem;
import org.prelle.mudevents.game.EntityListAddEvent;
import org.prelle.mudevents.game.EntityListEvent;
import org.prelle.mudevents.game.EntityListRemoveEvent;

import com.google.gson.Gson;

import atlantafx.base.theme.Styles;
import javafx.application.Platform;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

/**
 * Universal JavaFX component for displaying entity cards (mobiles, items, players)
 * with icons, names, and interaction buttons. Used for Room Entities ("Your Surrounding")
 * and the Inventory tab.
 */
public class EntitiesView extends VBox {

    private final static Logger logger = System.getLogger("realmrunner.entities");

    private static final Map<String, Image> ICON_CACHE = new ConcurrentHashMap<>();
    private final Gson gson = new Gson();

    private final Label titleLabel;
    private final VBox entityList;
    private final Label placeholderLabel;
    private Consumer<String> commandSender;

    private String emptyPlaceholderText = "Nothing of interest here.";
    private String waitingPlaceholderText = "Waiting for server data...";

    private final List<EntityItem> currentItems = new ArrayList<>();
    private final ObjectProperty<EntityItem> selectedEntity = new SimpleObjectProperty<>();
    private int selectedIndex = -1;
    private boolean showDefaultActions = true;

    public EntitiesView() {
        this(null);
    }

    public EntitiesView(String title) {
        getStyleClass().addAll("entities-view", "room-entities-view");
        setSpacing(4);

        titleLabel = new Label();
        titleLabel.getStyleClass().addAll("entities-title", "room-entities-title");
        titleLabel.setMaxWidth(Double.MAX_VALUE);
        titleLabel.setAlignment(Pos.CENTER_LEFT);

        if (title != null && !title.isBlank()) {
            titleLabel.setText(title);
            getChildren().add(titleLabel);
        }

        entityList = new VBox(6);
        entityList.getStyleClass().addAll("entities-list", "room-entities-list");
        entityList.setPadding(new Insets(4));

        placeholderLabel = new Label(waitingPlaceholderText);
        placeholderLabel.getStyleClass().addAll("entity-placeholder", "room-entity-placeholder");
        entityList.getChildren().add(placeholderLabel);

        ScrollPane scrollPane = new ScrollPane(entityList);
        scrollPane.getStyleClass().addAll("entities-scroll", "room-entities-scroll");
        scrollPane.setFitToWidth(true);
        scrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        VBox.setVgrow(scrollPane, Priority.ALWAYS);

        getChildren().add(scrollPane);
    }

    public void setTitle(String title) {
        if (!Platform.isFxApplicationThread()) {
            Platform.runLater(() -> setTitle(title));
            return;
        }
        if (title != null && !title.isBlank()) {
            titleLabel.setText(title);
            if (!getChildren().contains(titleLabel)) {
                getChildren().add(0, titleLabel);
            }
        } else {
            getChildren().remove(titleLabel);
        }
    }

    public void setEmptyPlaceholderText(String text) {
        this.emptyPlaceholderText = text;
    }

    public void setWaitingPlaceholderText(String text) {
        this.waitingPlaceholderText = text;
        if (placeholderLabel != null && placeholderLabel.getText().equals("Waiting for server data...")) {
            placeholderLabel.setText(text);
        }
    }

    public void setCommandSender(Consumer<String> commandSender) {
        this.commandSender = commandSender;
    }

    public void clear() {
        if (!Platform.isFxApplicationThread()) {
            Platform.runLater(this::clear);
            return;
        }
        currentItems.clear();
        selectedIndex = -1;
        selectedEntity.set(null);
        entityList.getChildren().clear();
        placeholderLabel.setText(emptyPlaceholderText);
        entityList.getChildren().add(placeholderLabel);
    }

    public ReadOnlyObjectProperty<EntityItem> selectedEntityProperty() {
        return selectedEntity;
    }

    public EntityItem getSelectedEntity() {
        return selectedEntity.get();
    }

    public void setShowDefaultActions(boolean showDefaultActions) {
        this.showDefaultActions = showDefaultActions;
    }

    public void selectNext() {
        if (currentItems.isEmpty()) {
            setSelectedIndex(-1);
            return;
        }
        int next = (selectedIndex + 1) % currentItems.size();
        setSelectedIndex(next);
    }

    public void selectPrevious() {
        if (currentItems.isEmpty()) {
            setSelectedIndex(-1);
            return;
        }
        int prev = (selectedIndex <= 0) ? currentItems.size() - 1 : selectedIndex - 1;
        setSelectedIndex(prev);
    }

    public void setSelectedIndex(int index) {
        if (currentItems.isEmpty() || index < 0 || index >= currentItems.size()) {
            selectedIndex = -1;
            selectedEntity.set(null);
        } else {
            selectedIndex = index;
            selectedEntity.set(currentItems.get(index));
        }
        updateSelectionStyles();
    }

    public List<EntityAction> getSelectedActions() {
        return resolveActions(selectedEntity.get());
    }

    public boolean triggerPrimaryAction() {
        List<EntityAction> actions = getSelectedActions();
        if (actions.isEmpty()) {
            return false;
        }
        return triggerAction(actions.get(0));
    }

    public boolean triggerAction(EntityAction action) {
        if (action == null || action.command() == null || action.command().isBlank() || commandSender == null) {
            return false;
        }
        commandSender.accept(action.command());
        return true;
    }

    /**
     * Resolves actions for an entity: server-provided actions always take priority.
     * If none are provided, sensible defaults are generated:
     * {@code look} and {@code examine} for all entities, {@code get} for items,
     * and {@code attack} for mobiles.
     */
    public static List<EntityAction> resolveActions(EntityItem entity) {
        if (entity == null) {
            return List.of();
        }
        if (entity.actions() != null && !entity.actions().isEmpty()) {
            return entity.actions();
        }
        String target = resolveTargetKeyword(entity);
        if (target.isBlank()) {
            return List.of();
        }
        List<EntityAction> defaults = new ArrayList<>();
        defaults.add(new EntityAction("Look", "look " + target, "👁", "normal"));
        defaults.add(new EntityAction("Examine", "examine " + target, "🔍", "normal"));
        String type = entity.type() != null ? entity.type().toLowerCase() : "";
        if (type.contains("mobile") || type.contains("mob") || type.contains("npc")) {
            defaults.add(new EntityAction("Attack", "attack " + target, "⚔", "danger"));
        } else if (!type.contains("player") && !type.contains("wielded") && !type.contains("worn")) {
            defaults.add(new EntityAction("Get", "get " + target, "✋", "success"));
        }
        return defaults;
    }

    private static String resolveTargetKeyword(EntityItem entity) {
        if (entity.keyword() != null && !entity.keyword().isBlank()) {
            return entity.keyword().trim();
        }
        if (entity.name() != null && !entity.name().isBlank()) {
            return entity.name().trim();
        }
        return "";
    }

    private void updateSelectionStyles() {
        for (int i = 0; i < entityList.getChildren().size(); i++) {
            Node node = entityList.getChildren().get(i);
            if (node.getStyleClass().contains("entity-card")) {
                if (i == selectedIndex) {
                    if (!node.getStyleClass().contains("entity-card-selected")) {
                        node.getStyleClass().add("entity-card-selected");
                    }
                } else {
                    node.getStyleClass().remove("entity-card-selected");
                }
            }
        }
    }

    public void addEntity(EntityItem item) {
        if (item == null) return;
        if (!Platform.isFxApplicationThread()) {
            Platform.runLater(() -> addEntity(item));
            return;
        }
        if (item.id() != null && !item.id().isBlank()) {
            for (int i = 0; i < currentItems.size(); i++) {
                if (item.id().equals(currentItems.get(i).id())) {
                    currentItems.set(i, item);
                    renderCurrentItems();
                    return;
                }
            }
        }
        currentItems.add(item);
        renderCurrentItems();
    }

    public void removeEntity(String id, String name) {
        if (!Platform.isFxApplicationThread()) {
            Platform.runLater(() -> removeEntity(id, name));
            return;
        }
        boolean removed = false;
        if (id != null && !id.isBlank()) {
            removed = currentItems.removeIf(e -> id.equals(e.id()));
        }
        if (!removed && name != null && !name.isBlank()) {
            for (int i = 0; i < currentItems.size(); i++) {
                if (name.equalsIgnoreCase(currentItems.get(i).name())) {
                    currentItems.remove(i);
                    removed = true;
                    break;
                }
            }
        }
        if (removed) {
            renderCurrentItems();
        }
    }

    public void updateEntity(EntityItem item) {
        if (item == null) return;
        if (!Platform.isFxApplicationThread()) {
            Platform.runLater(() -> updateEntity(item));
            return;
        }
        boolean updated = false;
        if (item.id() != null && !item.id().isBlank()) {
            for (int i = 0; i < currentItems.size(); i++) {
                if (item.id().equals(currentItems.get(i).id())) {
                    currentItems.set(i, item);
                    updated = true;
                    break;
                }
            }
        }
        if (!updated && item.name() != null && !item.name().isBlank()) {
            for (int i = 0; i < currentItems.size(); i++) {
                if (item.name().equalsIgnoreCase(currentItems.get(i).name())) {
                    currentItems.set(i, item);
                    updated = true;
                    break;
                }
            }
        }
        if (updated) {
            renderCurrentItems();
        } else {
            addEntity(item);
        }
    }

    private EntityItem fromTransmittedEntity(TransmittedEntity e) {
        if (e == null) return null;
        List<EntityAction> actions = new ArrayList<>();
        if (e.getActions() != null) {
            for (org.prelle.mud4j.gmcp.mudstandards.EntityAction act : e.getActions()) {
                if (act == null) continue;
                actions.add(new EntityAction(
                        act.getName(),
                        act.getCommand(),
                        act.getEmoji(),
                        act.getColor() != null ? act.getColor().name().toLowerCase() : "normal"
                ));
            }
        }
        return new EntityItem(
                e.getId(),
                e.getName(),
                e.getIcon_url(),
                e.getType() != null ? e.getType().name().toLowerCase() : "item",
                e.getKeyword(),
                actions
        );
    }

    public void handleCharItemsAdd(CharItemsAdd add) {
        if (add == null || add.getItem() == null) return;
        addEntity(fromTransmittedEntity(add.getItem()));
    }

    public void handleCharItemsRemove(CharItemsRemove remove) {
        if (remove == null || remove.getItem() == null) return;
        removeEntity(remove.getItem().getId(), remove.getItem().getName());
    }

    public void handleCharItemsUpdate(CharItemsUpdate update) {
        if (update == null || update.getItem() == null) return;
        updateEntity(fromTransmittedEntity(update.getItem()));
    }

    public void handleRoomEntities(GMCPRoomEntities entities) {
        if (entities == null) {
            clear();
            return;
        }
        List<EntityItem> items = new ArrayList<>();
        for (TransmittedEntity e : entities) {
            if (e == null) continue;
            List<EntityAction> actions = new ArrayList<>();
            if (e.getActions() != null) {
                for (org.prelle.mud4j.gmcp.mudstandards.EntityAction act : e.getActions()) {
                    if (act == null) continue;
                    actions.add(new EntityAction(
                            act.getName(),
                            act.getCommand(),
                            act.getEmoji(),
                            act.getColor() != null ? act.getColor().name().toLowerCase() : "normal"
                    ));
                }
            }
            items.add(new EntityItem(
                    null,
                    e.getName(),
                    e.getIcon_url(),
                    e.getType() != null ? e.getType().name().toLowerCase() : "item",
                    e.getKeyword(),
                    actions
            ));
        }
        renderEntities(items);
    }

    public void handleCharItemsList(CharItemsList charItems) {
        if (charItems == null || charItems.getItems() == null) {
            clear();
            return;
        }
        List<EntityItem> items = new ArrayList<>();
        for (TransmittedEntity e : charItems.getItems()) {
            if (e == null) continue;
            items.add(fromTransmittedEntity(e));
        }
        renderEntities(items);
    }

    public void handleEntities(List<EntityItem> items) {
        renderEntities(items);
    }

    public void handleEntityList(EntityListEvent event) {
        if (event == null || event.entities() == null) {
            clear();
            return;
        }
        renderEntities(event.entities());
    }

    public void handleEntityAdd(EntityListAddEvent event) {
        if (event == null || event.item() == null) return;
        addEntity(event.item());
    }

    public void handleEntityRemove(EntityListRemoveEvent event) {
        if (event == null) return;
        removeEntity(event.id(), event.name());
    }

    public void handleGMCP(String commandName, String payload) {
        if (commandName == null || payload == null) return;
        String lower = commandName.toLowerCase();
        try {
            if (lower.equals("char.items.list")) {
                CharItemsList list = gson.fromJson(payload, CharItemsList.class);
                handleCharItemsList(list);
            } else if (lower.equals("char.items.add")) {
                CharItemsAdd add = gson.fromJson(payload, CharItemsAdd.class);
                handleCharItemsAdd(add);
            } else if (lower.equals("char.items.remove")) {
                CharItemsRemove remove = gson.fromJson(payload, CharItemsRemove.class);
                handleCharItemsRemove(remove);
            } else if (lower.equals("char.items.update")) {
                CharItemsUpdate update = gson.fromJson(payload, CharItemsUpdate.class);
                handleCharItemsUpdate(update);
            } else if (lower.equals("mudstd.room.entities")) {
                GMCPRoomEntities entities = gson.fromJson(payload, GMCPRoomEntities.class);
                handleRoomEntities(entities);
            }
        } catch (Exception e) {
            logger.log(Level.WARNING, "Failed to handle GMCP command " + commandName + ": " + payload, e);
        }
    }

    public void handleEntitiesJson(String json) {
        try {
            GMCPRoomEntities entities = gson.fromJson(json, GMCPRoomEntities.class);
            if (entities != null) {
                handleRoomEntities(entities);
                return;
            }
        } catch (Exception ignored) {}

        try {
            CharItemsList charItems = gson.fromJson(json, CharItemsList.class);
            if (charItems != null && charItems.getItems() != null) {
                handleCharItemsList(charItems);
                return;
            }
        } catch (Exception e) {
            logger.log(Level.WARNING, "Failed to parse entities JSON: " + json, e);
        }
    }

    private void renderCurrentItems() {
        if (!Platform.isFxApplicationThread()) {
            Platform.runLater(this::renderCurrentItems);
            return;
        }

        entityList.getChildren().clear();

        if (currentItems.isEmpty()) {
            selectedIndex = -1;
            selectedEntity.set(null);
            placeholderLabel.setText(emptyPlaceholderText);
            entityList.getChildren().add(placeholderLabel);
            return;
        }

        if (selectedIndex >= currentItems.size()) {
            selectedIndex = currentItems.size() - 1;
        }
        selectedEntity.set(selectedIndex >= 0 ? currentItems.get(selectedIndex) : null);

        for (int i = 0; i < currentItems.size(); i++) {
            entityList.getChildren().add(createEntityCard(currentItems.get(i), i));
        }
    }

    private void renderEntities(List<EntityItem> entities) {
        if (!Platform.isFxApplicationThread()) {
            Platform.runLater(() -> renderEntities(entities));
            return;
        }

        currentItems.clear();
        if (entities != null) {
            currentItems.addAll(entities);
        }
        renderCurrentItems();
    }

    private HBox createEntityCard(EntityItem entity, int index) {
        HBox card = new HBox(8);
        card.setAlignment(Pos.TOP_LEFT);
        card.getStyleClass().addAll("entity-card", "room-entity-card");
        if (index == selectedIndex) {
            card.getStyleClass().add("entity-card-selected");
        }
        card.addEventHandler(MouseEvent.MOUSE_CLICKED, _ -> setSelectedIndex(index));

        // 1. Icon (left) 32x32
        StackPane iconBox = new StackPane();
        iconBox.getStyleClass().addAll("entity-icon-box", "room-entity-icon-box");

        String iconUrl = entity.iconUrl();
        if (iconUrl != null && !iconUrl.isBlank()) {
            Image img = ICON_CACHE.computeIfAbsent(iconUrl, url -> new Image(url, 32, 32, true, true, true));
            ImageView imgView = new ImageView(img);
            imgView.setFitWidth(32);
            imgView.setFitHeight(32);
            imgView.setPreserveRatio(true);
            imgView.setSmooth(true);

            if (img.isError()) {
                iconBox.getChildren().add(createFallbackIcon(entity.type()));
            } else {
                iconBox.getChildren().add(imgView);
                img.errorProperty().addListener((obs, oldV, hasErr) -> {
                    if (hasErr) {
                        Platform.runLater(() -> {
                            iconBox.getChildren().clear();
                            iconBox.getChildren().add(createFallbackIcon(entity.type()));
                        });
                    }
                });
            }
        } else {
            iconBox.getChildren().add(createFallbackIcon(entity.type()));
        }

        // 2. Details (right)
        VBox details = new VBox(4);
        details.setAlignment(Pos.TOP_LEFT);
        HBox.setHgrow(details, Priority.ALWAYS);
        details.setMinWidth(0);

        Label nameLabel = new Label(entity.name() != null ? entity.name() : "Unknown");
        nameLabel.getStyleClass().addAll("entity-name", "room-entity-name");
        nameLabel.setWrapText(true);
        details.getChildren().add(nameLabel);

        List<EntityAction> actions = showDefaultActions
                ? resolveActions(entity)
                : (entity.actions() != null ? entity.actions() : List.of());
        if (!actions.isEmpty()) {
            FlowPane actionsPane = new FlowPane(4, 4);
            actionsPane.setAlignment(Pos.CENTER_LEFT);

            for (EntityAction action : actions) {
                if (action == null) continue;

                Button btn = new Button();
                String labelText = (action.emoji() != null && !action.emoji().isBlank() ? action.emoji() + " " : "")
                        + (action.name() != null ? action.name() : "");
                btn.setText(labelText);
                btn.getStyleClass().addAll("entity-action-btn", "room-entity-action-btn", Styles.SMALL);

                String color = action.color() != null ? action.color().toLowerCase() : "";
                if ("danger".equals(color)) {
                    btn.getStyleClass().add(Styles.DANGER);
                } else if ("success".equals(color)) {
                    btn.getStyleClass().add(Styles.SUCCESS);
                }

                if (action.command() != null && !action.command().isBlank()) {
                    btn.setTooltip(new Tooltip(action.command()));
                    btn.setOnAction(e -> {
                        logger.log(Level.INFO, "Action clicked for {0}: {1}", entity.name(), action.command());
                        setSelectedIndex(index);
                        triggerAction(action);
                    });
                }

                actionsPane.getChildren().add(btn);
            }
            details.getChildren().add(actionsPane);
        }

        card.getChildren().addAll(iconBox, details);
        card.setAlignment(Pos.CENTER);
        return card;
    }

    private Label createFallbackIcon(String type) {
        Label label = new Label();
        label.getStyleClass().addAll("entity-icon-fallback", "room-entity-icon-fallback");

        if (type == null) {
            label.setText("❓");
        } else {
            String lower = type.toLowerCase();
            if (lower.contains("mobile") || lower.contains("mob")) {
                label.setText("👤");
            } else if (lower.contains("wielded")) {
                label.setText("✋");
            } else if (lower.contains("worn")) {
                label.setText("🧍");
            } else if (lower.contains("item")) {
                label.setText("📦");
            } else if (lower.contains("player")) {
                label.setText("🧙");
            } else {
                label.setText("❓");
            }
        }
        return label;
    }
}
