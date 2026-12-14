package org.prelle.mudclient.jfx.frame;

import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.web.WebView;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Layout container for docked, tabbed and floating MUD frames.
 * <p>
 * Docking model:
 * <ul>
 *   <li>A docked frame without parent always splits the <em>remaining terminal area</em>
 *       (the console). The order of the split operations therefore defines the layout:
 *       a frame docked first spans the full height/width of what was left at that time.</li>
 *   <li>A docked frame with a parent splits that parent's area instead, allowing nesting.</li>
 *   <li>A frame of type {@link FramePosition#TAB} does not split, but adds another tab
 *       to its parent (converting the parent into a {@link TabPane} if necessary).</li>
 * </ul>
 * Removing frames collapses split/tab containers that are left with a single child.
 * The central StackPane hosts the console (layer 0) and floating overlay panels (layer 1).
 */
public class MUDDockPane extends BorderPane {

    private static final Logger logger = System.getLogger("realmrunner.frame");

    private static final double DEFAULT_RATIO = 0.25;
    private static final double MAX_RATIO = 0.8;

    private final Node consoleNode;
    private final StackPane consoleStack;
    private final StackPane floatingOverlay;

    /** Root of the docking tree (console stack, a SplitPane or a TabPane) */
    private Node rootNode;

    private final Map<String, Node> activeFloatingNodes = new HashMap<>();
    /** Frame ID -> content node of docked or tabbed frames */
    private final Map<String, Node> activeDockNodes = new LinkedHashMap<>();
    /** Content node -> Tab, for frames living inside a TabPane */
    private final Map<Node, Tab> activeTabs = new HashMap<>();
    /** Frame ID -> title, required when a frame becomes the first tab of a TabPane */
    private final Map<String, String> frameTitles = new HashMap<>();

    public MUDDockPane(Node consoleNode) {
        this.consoleNode = consoleNode;
        getStyleClass().add("mud-dock-pane");

        floatingOverlay = new StackPane();
        floatingOverlay.setPickOnBounds(false);

        consoleStack = new StackPane(consoleNode, floatingOverlay);
        consoleStack.setMinSize(100, 100);
        SplitPane.setResizableWithParent(consoleStack, true);

        rootNode = consoleStack;
        setCenter(rootNode);
    }

    //-------------------------------------------------------------------
    // Public API
    //-------------------------------------------------------------------

    /** @return the current root of the docking tree */
    public Node getRootNode() {
        return rootNode;
    }

    /** @return the node holding console and floating overlay - the "remaining terminal area" */
    public Node getConsoleArea() {
        return consoleStack;
    }

    public Node getConsoleNode() {
        return consoleNode;
    }

    /** @return the content node of a docked/tabbed frame, or null */
    public Node getDockNode(String frameId) {
        return activeDockNodes.get(frameId);
    }

    /**
     * Docks a frame by splitting the remaining terminal area.
     */
    public void addDockFrame(FramePosition position, MUDFrame frame) {
        if (position == FramePosition.TAB) {
            logger.log(Level.WARNING, "Tab frame {0} without parent - docking it RIGHT instead", frame.getId());
            position = FramePosition.RIGHT;
        }
        Node node = frame.getContentNode();
        activeDockNodes.put(frame.getId(), node);
        frameTitles.put(frame.getId(), frame.getTitle());
        splitArea(consoleStack, node, position, sizeFor(frame, position));
    }

    /**
     * Splits the area of an existing frame (or adds a tab to it, if align is TAB).
     * Falls back to splitting the terminal area if the parent is unknown.
     */
    public void splitExistingFrame(String parentId, MUDFrame childFrame, FramePosition align, Integer size) {
        Node parentNode = activeDockNodes.get(parentId);
        if (parentNode == null) {
            logger.log(Level.WARNING, "Parent frame {0} of {1} is not docked - splitting terminal area",
                    parentId, childFrame.getId());
            addDockFrame(align, childFrame);
            return;
        }

        Node childNode = childFrame.getContentNode();
        activeDockNodes.put(childFrame.getId(), childNode);
        frameTitles.put(childFrame.getId(), childFrame.getTitle());

        if (align == FramePosition.TAB) {
            addTab(parentId, parentNode, childFrame);
            return;
        }

        // When the parent lives inside a TabPane, split the whole TabPane
        Tab parentTab = activeTabs.get(parentNode);
        Node target = (parentTab != null && parentTab.getTabPane() != null) ? parentTab.getTabPane() : parentNode;
        splitArea(target, childNode, align, (size != null && size > 0) ? size : sizeFor(childFrame, align));
    }

    public void removeDockFrame(MUDFrame frame) {
        Node node = activeDockNodes.remove(frame.getId());
        frameTitles.remove(frame.getId());
        if (node == null) return;

        Tab tab = activeTabs.remove(node);
        if (tab != null) {
            TabPane tabPane = tab.getTabPane();
            tab.setContent(null);
            if (tabPane != null) {
                tabPane.getTabs().remove(tab);
                if (tabPane.getTabs().size() == 1) {
                    // Collapse: the remaining tab replaces the TabPane
                    Tab last = tabPane.getTabs().getFirst();
                    Node lastContent = last.getContent();
                    last.setContent(null);
                    tabPane.getTabs().clear();
                    activeTabs.remove(lastContent);
                    replaceNode(tabPane, lastContent);
                } else if (tabPane.getTabs().isEmpty()) {
                    removeNode(tabPane);
                }
            }
            return;
        }

        removeNode(node);
    }

    //-------------------------------------------------------------------
    // Tree manipulation
    //-------------------------------------------------------------------

    private static Integer sizeFor(MUDFrame frame, FramePosition position) {
        return (position == FramePosition.TOP || position == FramePosition.BOTTOM)
                ? frame.getHeight() : frame.getWidth();
    }

    /**
     * Replaces {@code target} in the tree by a new SplitPane containing
     * {@code newNode} on the requested side and {@code target} on the other.
     */
    private void splitArea(Node target, Node newNode, FramePosition side, Integer size) {
        boolean vertical = (side == FramePosition.TOP || side == FramePosition.BOTTOM);
        boolean leading = (side == FramePosition.TOP || side == FramePosition.LEFT);

        if (vertical) {
            applyDimensions(newNode, null, size);
        } else {
            applyDimensions(newNode, size, null);
        }
        SplitPane.setResizableWithParent(newNode, false);

        SplitPane split = new SplitPane();
        split.setOrientation(vertical ? Orientation.VERTICAL : Orientation.HORIZONTAL);
        split.getStyleClass().add(vertical ? "mud-dock-split-v" : "mud-dock-split-h");
        split.setStyle("-fx-background-insets: 0; -fx-padding: 0;");
        // Keep resizing behaviour of the node being replaced
        SplitPane.setResizableWithParent(split, isResizableWithParent(target));

        replaceNode(target, split);
        if (leading) {
            split.getItems().addAll(newNode, target);
        } else {
            split.getItems().addAll(target, newNode);
        }
        keepFrameSize(split, newNode, leading, size);
    }

    private static boolean isResizableWithParent(Node node) {
        Boolean value = SplitPane.isResizableWithParent(node);
        return value == null || value;
    }

    private void addTab(String parentId, Node parentNode, MUDFrame childFrame) {
        Node childNode = childFrame.getContentNode();
        Tab parentTab = activeTabs.get(parentNode);
        TabPane tabPane = (parentTab != null) ? parentTab.getTabPane() : null;
        if (tabPane == null) {
            tabPane = new TabPane();
            tabPane.getStyleClass().add("mud-dock-tabs");
            tabPane.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
            SplitPane.setResizableWithParent(tabPane, isResizableWithParent(parentNode));
            replaceNode(parentNode, tabPane);
            parentTab = new Tab(parentTitle(parentId), parentNode);
            activeTabs.put(parentNode, parentTab);
            tabPane.getTabs().add(parentTab);
        }
        Tab tab = new Tab(childFrame.getTitle(), childNode);
        activeTabs.put(childNode, tab);
        tabPane.getTabs().add(tab);
    }

    private String parentTitle(String parentId) {
        return frameTitles.getOrDefault(parentId, parentId);
    }

    /** Removes a node from its SplitPane and collapses the SplitPane if only one item remains */
    private void removeNode(Node node) {
        SplitPane container = findContainer(rootNode, node);
        if (container == null) {
            if (rootNode == node) {
                logger.log(Level.WARNING, "Refusing to remove root node");
            }
            return;
        }
        container.getItems().remove(node);
        if (container.getItems().size() == 1) {
            Node remaining = container.getItems().getFirst();
            container.getItems().clear();
            replaceNode(container, remaining);
        } else if (container.getItems().isEmpty()) {
            removeNode(container);
        }
    }

    /** Replaces {@code oldNode} by {@code newNode} at the same place in the tree */
    private void replaceNode(Node oldNode, Node newNode) {
        if (oldNode == rootNode) {
            rootNode = newNode;
            setCenter(newNode);
            return;
        }
        SplitPane split = findContainer(rootNode, oldNode);
        if (split != null) {
            int idx = split.getItems().indexOf(oldNode);
            double[] dividers = split.getDividerPositions();
            split.getItems().set(idx, newNode);
            split.setDividerPositions(dividers);
            return;
        }
        TabPane tabPane = findTabContainer(rootNode, oldNode);
        if (tabPane != null) {
            for (Tab tab : tabPane.getTabs()) {
                if (tab.getContent() == oldNode) {
                    tab.setContent(newNode);
                    activeTabs.remove(oldNode);
                    activeTabs.put(newNode, tab);
                    return;
                }
            }
        }
        logger.log(Level.WARNING, "Node to replace not found in docking tree: {0}", oldNode);
    }

    /**
     * Finds the SplitPane directly holding {@code node}. The model is walked instead of using
     * {@code getParent()}, since SplitPane skins wrap their items in internal containers.
     */
    private static SplitPane findContainer(Node current, Node node) {
        if (current instanceof SplitPane split) {
            for (Node item : split.getItems()) {
                if (item == node) return split;
                SplitPane found = findContainer(item, node);
                if (found != null) return found;
            }
        } else if (current instanceof TabPane tabs) {
            for (Tab tab : tabs.getTabs()) {
                SplitPane found = findContainer(tab.getContent(), node);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static TabPane findTabContainer(Node current, Node node) {
        if (current instanceof SplitPane split) {
            for (Node item : split.getItems()) {
                TabPane found = findTabContainer(item, node);
                if (found != null) return found;
            }
        } else if (current instanceof TabPane tabs) {
            for (Tab tab : tabs.getTabs()) {
                if (tab.getContent() == node) return tabs;
                TabPane found = findTabContainer(tab.getContent(), node);
                if (found != null) return found;
            }
        }
        return null;
    }

    /**
     * Keeps the frame of a two-item split at a fixed pixel size.
     * <p>
     * The divider position is a ratio, so it is recomputed whenever the split changes its size.
     * A one-time computation is not sufficient, because nested splits receive several
     * intermediate sizes during the first layout passes. When the user drags the divider,
     * the resulting size becomes the new target size.
     * Without a requested size, the frame gets {@link #DEFAULT_RATIO} of the first real size.
     */
    private static void keepFrameSize(SplitPane split, Node frameNode, boolean leading, Integer size) {
        boolean vertical = split.getOrientation() == Orientation.VERTICAL;
        double[] target = { (size != null && size > 0) ? size : -1 };

        Runnable apply = () -> {
            double total = vertical ? split.getHeight() : split.getWidth();
            if (total <= 0) return;
            if (target[0] <= 0) {
                target[0] = total * DEFAULT_RATIO;
            }
            double ratio = Math.min(MAX_RATIO, target[0] / total);
            double pos = leading ? ratio : 1.0 - ratio;
            double[] current = split.getDividerPositions();
            if (current.length == 0 || Math.abs(current[0] - pos) > 1e-4) {
                split.setDividerPosition(0, pos);
            }
        };

        (vertical ? split.heightProperty() : split.widthProperty()).addListener((obs, oldV, newV) -> apply.run());
        apply.run();

        // Remember sizes the user chose by dragging this split's divider
        split.addEventFilter(MouseEvent.MOUSE_RELEASED, ev -> {
            if (!isOwnDivider(split, ev.getTarget())) return;
            Platform.runLater(() -> {
                Bounds bounds = frameNode.getLayoutBounds();
                double px = vertical ? bounds.getHeight() : bounds.getWidth();
                if (px > 0) {
                    target[0] = px;
                }
            });
        });
    }

    /** @return true if the event target is a divider of exactly this SplitPane (not a nested one) */
    private static boolean isOwnDivider(SplitPane split, Object target) {
        Node node = (target instanceof Node n) ? n : null;
        while (node != null && !node.getStyleClass().contains("split-pane-divider")) {
            node = node.getParent();
        }
        if (node == null) return false;
        Node owner = node.getParent();
        while (owner != null && !(owner instanceof SplitPane)) {
            owner = owner.getParent();
        }
        return owner == split;
    }

    private static void applyDimensions(Node node, Integer width, Integer height) {
        if (height != null && height > 0) {
            if (node instanceof Region r) {
                r.setPrefHeight(height);
                r.setMinHeight(height);
            } else if (node instanceof WebView wv) {
                wv.setPrefHeight(height);
                wv.setMinHeight(height);
            }
        }
        if (width != null && width > 0) {
            if (node instanceof Region r) {
                r.setPrefWidth(width);
                r.setMinWidth(width);
            } else if (node instanceof WebView wv) {
                wv.setPrefWidth(width);
                wv.setMinWidth(width);
            }
        }
    }

    //-------------------------------------------------------------------
    // Floating frames
    //-------------------------------------------------------------------

    public void showFloating(String frameId, String title, Node content, Integer width, Integer height, Runnable onClose) {
        removeFloating(frameId);

        BorderPane card = new BorderPane();
        card.getStyleClass().add("mud-floating-frame");
        card.setStyle("-fx-background-color: -color-bg-default; -fx-border-color: -color-border-default; -fx-border-width: 1; -fx-effect: dropshadow(gaussian, rgba(0,0,0,0.6), 12, 0, 0, 3);");

        // Title bar
        HBox titleBar = new HBox(8);
        titleBar.setAlignment(Pos.CENTER_LEFT);
        titleBar.setStyle("-fx-background-color: -color-accent-emphasis; -fx-padding: 4 8;");

        Label lblTitle = new Label(title != null ? title : "Frame");
        lblTitle.setStyle("-fx-font-weight: bold; -fx-text-fill: -color-fg-emphasis;");
        HBox.setHgrow(lblTitle, Priority.ALWAYS);
        lblTitle.setMaxWidth(Double.MAX_VALUE);

        Button btnClose = new Button("✕");
        btnClose.setStyle("-fx-background-color: transparent; -fx-padding: 0 4; -fx-font-weight: bold; -fx-cursor: hand;");
        btnClose.setOnAction(e -> {
            removeFloating(frameId);
            if (onClose != null) {
                onClose.run();
            }
        });

        titleBar.getChildren().addAll(lblTitle, btnClose);
        card.setTop(titleBar);
        card.setCenter(content);

        card.setPrefWidth(width != null && width > 0 ? width : 450);
        card.setPrefHeight(height != null && height > 0 ? height : 350);
        card.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);

        StackPane.setAlignment(card, Pos.CENTER);
        floatingOverlay.setPickOnBounds(true);
        floatingOverlay.getChildren().add(card);
        activeFloatingNodes.put(frameId, card);
    }

    public void removeFloating(String frameId) {
        Node node = activeFloatingNodes.remove(frameId);
        if (node != null) {
            floatingOverlay.getChildren().remove(node);
            if (floatingOverlay.getChildren().isEmpty()) {
                floatingOverlay.setPickOnBounds(false);
            }
        }
    }
}
