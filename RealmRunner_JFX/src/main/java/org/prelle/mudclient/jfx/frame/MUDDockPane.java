package org.prelle.mudclient.jfx.frame;

import javafx.application.Platform;
import javafx.collections.ListChangeListener;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.SplitPane;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.web.WebView;

import java.util.HashMap;
import java.util.Map;

/**
 * Layout container hosting:
 * - Nested SplitPanes for TOP, BOTTOM, LEFT, RIGHT docking.
 * - Dynamic addition/removal of split areas (0 frames = removed from SplitPane).
 * - Dimension-aware splitting (height for TOP/BOTTOM, width for LEFT/RIGHT).
 * - Recursive frame splitting (splitting an existing frame by ID).
 * - Central StackPane hosting console (Layer 0) and floating overlay panels (Layer 1).
 */
public class MUDDockPane extends BorderPane {

    private final Node consoleNode;
    private final StackPane consoleStack;
    private final StackPane floatingOverlay;

    private final SplitPane splitVertical;
    private final SplitPane splitHorizontal;

    private final SplitPane topPane;
    private final SplitPane bottomPane;
    private final SplitPane leftPane;
    private final SplitPane rightPane;

    private final Map<String, Node> activeFloatingNodes = new HashMap<>();
    private final Map<String, Node> activeDockNodes = new HashMap<>();
    private final Map<String, SplitPane> activeSubSplits = new HashMap<>();

    public MUDDockPane(Node consoleNode) {
        this.consoleNode = consoleNode;
        getStyleClass().add("mud-dock-pane");

        // 1. Central Console Stack
        floatingOverlay = new StackPane();
        floatingOverlay.setPickOnBounds(false);

        consoleStack = new StackPane(consoleNode, floatingOverlay);
        consoleStack.setMinSize(100, 100);
        SplitPane.setResizableWithParent(consoleStack, true);

        // 2. Dock Panes for the 4 directions
        topPane = createSideSplitPane(Orientation.VERTICAL);
        bottomPane = createSideSplitPane(Orientation.VERTICAL);
        leftPane = createSideSplitPane(Orientation.HORIZONTAL);
        rightPane = createSideSplitPane(Orientation.HORIZONTAL);

        // 3. Inner Horizontal SplitPane [LEFT, consoleStack, RIGHT]
        splitHorizontal = new SplitPane();
        splitHorizontal.setOrientation(Orientation.HORIZONTAL);
        splitHorizontal.getStyleClass().add("mud-dock-split-h");
        splitHorizontal.getItems().add(consoleStack);
        SplitPane.setResizableWithParent(splitHorizontal, true);

        // 4. Outer Vertical SplitPane [TOP, splitHorizontal, BOTTOM]
        splitVertical = new SplitPane();
        splitVertical.setOrientation(Orientation.VERTICAL);
        splitVertical.getStyleClass().add("mud-dock-split-v");
        splitVertical.getItems().add(splitHorizontal);
        SplitPane.setResizableWithParent(splitVertical, true);

        setupDockListeners();

        setCenter(splitVertical);
    }

    private SplitPane createSideSplitPane(Orientation orientation) {
        SplitPane sp = new SplitPane();
        sp.setOrientation(orientation);
        sp.setStyle("-fx-background-insets: 0; -fx-padding: 0;");
        SplitPane.setResizableWithParent(sp, false);
        return sp;
    }

    private void setupDockListeners() {
        // Left
        leftPane.getItems().addListener((ListChangeListener<Node>) c -> {
            boolean hasItems = !leftPane.getItems().isEmpty();
            boolean isAttached = splitHorizontal.getItems().contains(leftPane);
            if (hasItems && !isAttached) {
                splitHorizontal.getItems().add(0, leftPane);
                adjustDivider(splitHorizontal, leftPane, 0, true);
            } else if (!hasItems && isAttached) {
                splitHorizontal.getItems().remove(leftPane);
            }
        });

        // Right
        rightPane.getItems().addListener((ListChangeListener<Node>) c -> {
            boolean hasItems = !rightPane.getItems().isEmpty();
            boolean isAttached = splitHorizontal.getItems().contains(rightPane);
            if (hasItems && !isAttached) {
                splitHorizontal.getItems().add(rightPane);
                int idx = splitHorizontal.getItems().size() - 2;
                adjustDivider(splitHorizontal, rightPane, idx, false);
            } else if (!hasItems && isAttached) {
                splitHorizontal.getItems().remove(rightPane);
            }
        });

        // Top
        topPane.getItems().addListener((ListChangeListener<Node>) c -> {
            boolean hasItems = !topPane.getItems().isEmpty();
            boolean isAttached = splitVertical.getItems().contains(topPane);
            if (hasItems && !isAttached) {
                splitVertical.getItems().add(0, topPane);
                adjustDivider(splitVertical, topPane, 0, true);
            } else if (!hasItems && isAttached) {
                splitVertical.getItems().remove(topPane);
            }
        });

        // Bottom
        bottomPane.getItems().addListener((ListChangeListener<Node>) c -> {
            boolean hasItems = !bottomPane.getItems().isEmpty();
            boolean isAttached = splitVertical.getItems().contains(bottomPane);
            if (hasItems && !isAttached) {
                splitVertical.getItems().add(bottomPane);
                int idx = splitVertical.getItems().size() - 2;
                adjustDivider(splitVertical, bottomPane, idx, false);
            } else if (!hasItems && isAttached) {
                splitVertical.getItems().remove(bottomPane);
            }
        });
    }

    private void adjustDivider(SplitPane parentSplit, SplitPane sidePane, int dividerIndex, boolean isLeading) {
        if (dividerIndex < 0) return;
        Platform.runLater(() -> {
            double totalSize = (parentSplit.getOrientation() == Orientation.VERTICAL)
                    ? parentSplit.getHeight() : parentSplit.getWidth();
            double targetSize = (parentSplit.getOrientation() == Orientation.VERTICAL)
                    ? sidePane.prefHeight(-1) : sidePane.prefWidth(-1);

            if (totalSize > 0 && targetSize > 0) {
                double ratio = Math.min(0.6, targetSize / totalSize);
                if (isLeading) {
                    parentSplit.setDividerPosition(dividerIndex, ratio);
                } else {
                    parentSplit.setDividerPosition(dividerIndex, 1.0 - ratio);
                }
            } else {
                parentSplit.setDividerPosition(dividerIndex, isLeading ? 0.25 : 0.75);
            }
        });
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
            SplitPane.setResizableWithParent(node, false);
        }
        if (width != null && width > 0) {
            if (node instanceof Region r) {
                r.setPrefWidth(width);
                r.setMinWidth(width);
            } else if (node instanceof WebView wv) {
                wv.setPrefWidth(width);
                wv.setMinWidth(width);
            }
            SplitPane.setResizableWithParent(node, false);
        }
    }

    public SplitPane getSidePane(FramePosition position) {
        return switch (position) {
            case TOP -> topPane;
            case BOTTOM -> bottomPane;
            case LEFT -> leftPane;
            case RIGHT -> rightPane;
            default -> null;
        };
    }

    public void addDockFrame(FramePosition position, MUDFrame frame) {
        Node node = frame.getContentNode();
        activeDockNodes.put(frame.getId(), node);

        if (position == FramePosition.TOP || position == FramePosition.BOTTOM) {
            applyDimensions(node, null, frame.getHeight());
        } else if (position == FramePosition.LEFT || position == FramePosition.RIGHT) {
            applyDimensions(node, frame.getWidth(), null);
        }

        SplitPane target = getSidePane(position);
        if (target != null) {
            target.getItems().add(node);
        }
    }

    public void removeDockFrame(MUDFrame frame) {
        Node node = activeDockNodes.remove(frame.getId());
        if (node != null) {
            topPane.getItems().remove(node);
            bottomPane.getItems().remove(node);
            leftPane.getItems().remove(node);
            rightPane.getItems().remove(node);

            SplitPane subSplit = activeSubSplits.remove(frame.getId());
            if (subSplit != null) {
                subSplit.getItems().remove(node);
            }
        }
    }

    public void splitExistingFrame(String parentId, MUDFrame childFrame, FramePosition align, Integer size) {
        Node parentNode = activeDockNodes.get(parentId);
        if (parentNode == null) {
            addDockFrame(align, childFrame);
            return;
        }

        Parent container = parentNode.getParent();
        if (!(container instanceof SplitPane parentSplitPane)) {
            addDockFrame(align, childFrame);
            return;
        }

        int index = parentSplitPane.getItems().indexOf(parentNode);
        if (index < 0) {
            addDockFrame(align, childFrame);
            return;
        }

        SplitPane subSplit = new SplitPane();
        Orientation ori = (align == FramePosition.TOP || align == FramePosition.BOTTOM)
                ? Orientation.VERTICAL : Orientation.HORIZONTAL;
        subSplit.setOrientation(ori);
        subSplit.setStyle("-fx-background-insets: 0; -fx-padding: 0;");

        Node childNode = childFrame.getContentNode();
        activeDockNodes.put(childFrame.getId(), childNode);

        if (ori == Orientation.VERTICAL) {
            applyDimensions(childNode, null, size);
        } else {
            applyDimensions(childNode, size, null);
        }

        if (align == FramePosition.TOP || align == FramePosition.LEFT) {
            subSplit.getItems().addAll(childNode, parentNode);
        } else {
            subSplit.getItems().addAll(parentNode, childNode);
        }

        parentSplitPane.getItems().set(index, subSplit);
        activeSubSplits.put(childFrame.getId(), subSplit);
    }

    public void showFloating(String frameId, String title, Node content, Integer width, Integer height, Runnable onClose) {
        removeFloating(frameId);

        BorderPane card = new BorderPane();
        card.getStyleClass().add("mud-floating-frame");
        card.setStyle("-fx-background-color: -fx-background; -fx-border-color: -fx-box-border; -fx-border-width: 1; -fx-effect: dropshadow(gaussian, rgba(0,0,0,0.6), 12, 0, 0, 3);");

        // Title bar
        HBox titleBar = new HBox(8);
        titleBar.setAlignment(Pos.CENTER_LEFT);
        titleBar.setStyle("-fx-background-color: -fx-accent; -fx-padding: 4 8;");

        Label lblTitle = new Label(title != null ? title : "Frame");
        lblTitle.setStyle("-fx-font-weight: bold; -fx-text-fill: -fx-accent-text;");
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

    public Node getConsoleNode() {
        return consoleNode;
    }
}
