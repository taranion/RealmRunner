package org.prelle.mudclient.jfx;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import org.prelle.realmrunner.mapper.graph.Coord3D;
import org.prelle.realmrunner.mapper.graph.Direction;
import org.prelle.realmrunner.mapper.graph.ExitLink;
import org.prelle.realmrunner.mapper.graph.MapGraph;
import org.prelle.realmrunner.mapper.graph.MapGraphListener;
import org.prelle.realmrunner.mapper.graph.RoomNode;
import org.prelle.realmrunner.mapper.graph.RoomOccupant;

import javafx.application.Platform;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.IntegerProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.geometry.Insets;
import javafx.geometry.Point2D;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.TextAlignment;

/**
 * High-performance JavaFX Canvas-based MUD map visualization component.
 * Supports zoom, pan, Z-level filtering, terrain styling, GPS routes, and interactive room inspection.
 */
public class MapView extends StackPane {

    private final static Logger logger = System.getLogger(MapView.class.getPackageName());

    private static final double BASE_ROOM_SIZE = 28.0;
    private static final double BASE_GRID_STEP = 64.0;

    // Canvas
    private final Canvas canvas;

    // State & Properties
    private final ObjectProperty<MapGraph> mapGraph = new SimpleObjectProperty<>();
    private final IntegerProperty currentZ = new SimpleIntegerProperty(0);
    private final BooleanProperty autoCenter = new SimpleBooleanProperty(true);
    private final DoubleProperty zoom = new SimpleDoubleProperty(1.0);

    // Camera in world units
    private double cameraX = 0.0;
    private double cameraY = 0.0;

    // Drag state
    private double dragStartX;
    private double dragStartY;
    private double cameraStartX;
    private double cameraStartY;

    // Hover state
    private RoomNode hoveredRoom;

    // HUD overlays
    private final Label lblStatus;
    private final Label lblHover;
    /** Time and weather, if the server reports it (MudForge.Map.Env) */
    private final Label lblEnv;
    private final Button btnZoomIn;
    private final Button btnZoomOut;
    private final Button btnCenter;
    private final Button btnFloorUp;
    private final Button btnFloorDown;

    private final MapGraphListener graphListener = new MapGraphListener() {
        @Override
        public void onRoomUpdated(RoomNode room) {
            Platform.runLater(() -> {
                if (room != null && room.isCurrent() && autoCenter.get()) {
                    centerOnRoom(room);
                }
                redraw();
                updateHud();
            });
        }

        @Override
        public void onCurrentRoomChanged(RoomNode previous, RoomNode current) {
            Platform.runLater(() -> {
                if (current != null && autoCenter.get()) {
                    centerOnRoom(current);
                }
                redraw();
                updateHud();
            });
        }

        @Override
        public void onRoomRemoved(String roomId) {
            Platform.runLater(() -> {
                redraw();
                updateHud();
            });
        }

        @Override
        public void onGraphCleared() {
            Platform.runLater(() -> {
                redraw();
                updateHud();
            });
        }
    };

    //-------------------------------------------------------------------
    public MapView() {
        this(new MapGraph());
    }

    //-------------------------------------------------------------------
    public MapView(MapGraph graph) {
        getStyleClass().add("mud-map-view");
        var css = MapView.class.getResource("/org/prelle/mudclient/jfx/realmrunner.css");
        if (css != null && !getStylesheets().contains(css.toExternalForm())) {
            getStylesheets().add(css.toExternalForm());
        }

        canvas = new Canvas(280, 280);
        // Bind canvas size to parent region
        canvas.widthProperty().bind(widthProperty());
        canvas.heightProperty().bind(heightProperty());

        widthProperty().addListener((_, _, _) -> redraw());
        heightProperty().addListener((_, _, _) -> redraw());
        zoom.addListener((_, _, _) -> redraw());
        currentZ.addListener((_, _, _) -> {
            redraw();
            updateHud();
        });

        // HUD Labels
        lblStatus = new Label("Floor: 0 | Rooms: 0");
        lblStatus.getStyleClass().add("map-hud-label");

        lblHover = new Label();
        lblHover.getStyleClass().add("map-hover-label");
        lblHover.setVisible(false);

        lblEnv = new Label();
        lblEnv.getStyleClass().add("map-hud-label");
        lblEnv.setVisible(false);
        lblEnv.setManaged(false);

        // HUD Buttons
        btnZoomIn = createHudButton("+", "Zoom In", _ -> adjustZoom(1.2));
        btnZoomOut = createHudButton("-", "Zoom Out", _ -> adjustZoom(0.83));
        btnCenter = createHudButton("⊙", "Center on Player", _ -> {
            autoCenter.set(true);
            centerOnPlayer();
        });
        btnFloorUp = createHudButton("▲", "Floor Up (Z+1)", _ -> currentZ.set(currentZ.get() + 1));
        btnFloorDown = createHudButton("▼", "Floor Down (Z-1)", _ -> currentZ.set(currentZ.get() - 1));

        HBox topButtons = new HBox(3, btnFloorDown, btnFloorUp, btnCenter, btnZoomOut, btnZoomIn);
        topButtons.setAlignment(Pos.CENTER_RIGHT);
        topButtons.setPickOnBounds(false);

        VBox hudTop = new VBox(4, topButtons, lblHover);
        hudTop.setAlignment(Pos.TOP_RIGHT);
        hudTop.setPickOnBounds(false);
        StackPane.setAlignment(hudTop, Pos.TOP_RIGHT);
        StackPane.setMargin(hudTop, new Insets(6));

        StackPane.setAlignment(lblStatus, Pos.BOTTOM_LEFT);
        StackPane.setMargin(lblStatus, new Insets(6));

        // Top left: the bottom edge is taken by the status line, top right by the buttons
        StackPane.setAlignment(lblEnv, Pos.TOP_LEFT);
        StackPane.setMargin(lblEnv, new Insets(6));

        getChildren().addAll(canvas, hudTop, lblStatus, lblEnv);

        initInteractivity();
        setMapGraph(graph);

        // Redraw on theme switch (PrimerDark / PrimerLight)
        MUDClientMain.darkModeProperty().addListener((_, _, _) -> redraw());
    }

    //-------------------------------------------------------------------
    private Button createHudButton(String text, String tooltipText, javafx.event.EventHandler<javafx.event.ActionEvent> handler) {
        Button btn = new Button(text);
        btn.getStyleClass().add("map-hud-button");
        btn.setTooltip(new Tooltip(tooltipText));
        btn.setOnAction(handler);
        btn.setFocusTraversable(false);
        return btn;
    }

    //-------------------------------------------------------------------
    private void initInteractivity() {
        // Drag to pan
        setOnMousePressed(e -> {
            if (e.getButton() == MouseButton.PRIMARY) {
                dragStartX = e.getX();
                dragStartY = e.getY();
                cameraStartX = cameraX;
                cameraStartY = cameraY;
                setCursor(Cursor.CLOSED_HAND);
            }
        });

        setOnMouseDragged(e -> {
            if (e.getButton() == MouseButton.PRIMARY) {
                autoCenter.set(false);
                double dx = e.getX() - dragStartX;
                double dy = e.getY() - dragStartY;
                cameraX = cameraStartX - dx / zoom.get();
                cameraY = cameraStartY - dy / zoom.get();
                redraw();
            }
        });

        setOnMouseReleased(e -> setCursor(Cursor.DEFAULT));

        // Scroll to zoom
        setOnScroll(e -> {
            double factor = (e.getDeltaY() > 0) ? 1.15 : 0.87;
            adjustZoom(factor);
            e.consume();
        });

        // Hover for tooltips
        setOnMouseMoved(e -> {
            RoomNode room = findRoomAtScreen(e.getX(), e.getY());
            if (!Objects.equals(room, hoveredRoom)) {
                hoveredRoom = room;
                if (hoveredRoom != null) {
                    String activeZone = getActiveZoneId();
                    String zoneNote = (activeZone != null && hoveredRoom.getZone() != null && !activeZone.equals(hoveredRoom.getZone()))
                            ? " [Zone " + hoveredRoom.getZone() + " - Outside]"
                            : "";
                    List<RoomOccupant> occupants = hoveredRoom.getAttribute(RoomOccupant.ATTRIBUTE);
                    String who = (occupants == null || occupants.isEmpty()) ? ""
                            : "\n" + occupants.stream().map(RoomOccupant::name).collect(java.util.stream.Collectors.joining(", "));
                    String kind = hoveredRoom.getAttribute(RoomOccupant.ATTRIBUTE_KIND);
                    lblHover.setText(String.format("[%s] %s (%s)%s%s%s",
                            hoveredRoom.getId(),
                            hoveredRoom.getName() != null ? hoveredRoom.getName() : "Unknown",
                            hoveredRoom.getTerrain() != null ? hoveredRoom.getTerrain() : "",
                            kind != null ? " \u2013 " + kind : "",
                            zoneNote, who));
                    lblHover.setVisible(true);
                } else {
                    lblHover.setVisible(false);
                }
                redraw();
            }
        });

        setOnMouseExited(_ -> {
            if (hoveredRoom != null) {
                hoveredRoom = null;
                lblHover.setVisible(false);
                redraw();
            }
        });

        // Click on room to center
        setOnMouseClicked(e -> {
            if (e.getButton() == MouseButton.PRIMARY && e.getClickCount() == 1) {
                RoomNode room = findRoomAtScreen(e.getX(), e.getY());
                if (room != null) {
                    logger.log(Level.INFO, "Clicked room {0}: {1}", room.getId(), room.getName());
                }
            }
        });
    }

    //-------------------------------------------------------------------
    public void setMapGraph(MapGraph graph) {
        MapGraph old = mapGraph.get();
        if (old != null) {
            old.removeListener(graphListener);
        }
        mapGraph.set(graph);
        if (graph != null) {
            graph.addListener(graphListener);
            centerOnPlayer();
        }
        redraw();
        updateHud();
    }

    public MapGraph getMapGraph() {
        return mapGraph.get();
    }

    public ObjectProperty<MapGraph> mapGraphProperty() {
        return mapGraph;
    }

    public IntegerProperty currentZProperty() {
        return currentZ;
    }

    public DoubleProperty zoomProperty() {
        return zoom;
    }

    public BooleanProperty autoCenterProperty() {
        return autoCenter;
    }

    public boolean isAutoCenter() {
        return autoCenter.get();
    }

    public void setAutoCenter(boolean value) {
        autoCenter.set(value);
    }

    //-------------------------------------------------------------------
    public double getEffectiveGridStep() {
        MapGraph graph = mapGraph.get();
        if (graph == null || graph.isEmpty()) {
            return BASE_GRID_STEP;
        }
        double totalDistance = 0.0;
        int edgeCount = 0;
        for (RoomNode room : graph.getRooms()) {
            if (room.getCoord() == null) continue;
            for (ExitLink exit : room.getAllExits()) {
                if (exit.isStub()) continue;
                RoomNode target = graph.getRoom(exit.getToRoomId());
                if (target != null && target.getCoord() != null && target.getCoord().z() == room.getCoord().z()) {
                    double dx = target.getCoord().x() - room.getCoord().x();
                    double dy = target.getCoord().y() - room.getCoord().y();
                    double dist = Math.sqrt(dx * dx + dy * dy);
                    if (dist > 0.01) {
                        totalDistance += dist;
                        edgeCount++;
                    }
                }
            }
        }
        if (edgeCount == 0) {
            return BASE_GRID_STEP;
        }
        double avgDistance = totalDistance / edgeCount;
        if (avgDistance > 1.5) {
            return Math.max(8.0, BASE_GRID_STEP / avgDistance);
        }
        return BASE_GRID_STEP;
    }

    //-------------------------------------------------------------------
    public void centerOnPlayer() {
        MapGraph graph = mapGraph.get();
        if (graph != null) {
            RoomNode current = graph.getCurrentRoom();
            if (current != null) {
                centerOnRoom(current);
            }
        }
    }

    //-------------------------------------------------------------------
    public void centerOnRoom(RoomNode room) {
        if (room == null || room.getCoord() == null) return;
        currentZ.set(room.getCoord().z());
        double step = getEffectiveGridStep();
        cameraX = room.getCoord().x() * step;
        cameraY = room.getCoord().y() * step;
        redraw();
    }

    //-------------------------------------------------------------------
    public void adjustZoom(double factor) {
        double newZoom = Math.max(0.25, Math.min(3.5, zoom.get() * factor));
        zoom.set(newZoom);
    }

    //-------------------------------------------------------------------
    public void updateHud() {
        MapGraph graph = mapGraph.get();
        int totalRooms = (graph != null) ? graph.size() : 0;
        int z = currentZ.get();
        RoomNode cur = (graph != null) ? graph.getCurrentRoom() : null;
        String zoneStr = (cur != null && cur.getZone() != null) ? "Zone: " + cur.getZone() + " | " : "";
        lblStatus.setText(String.format("%sFloor: %d | Rooms: %d", zoneStr, z, totalRooms));
    }

    //-------------------------------------------------------------------
    private RoomNode findRoomAtScreen(double screenX, double screenY) {
        MapGraph graph = mapGraph.get();
        if (graph == null) return null;

        double z = zoom.get();
        double cx = getWidth() / 2.0;
        double cy = getHeight() / 2.0;
        double step = getEffectiveGridStep();

        double roomPixelSize = BASE_ROOM_SIZE * z;
        double halfSize = roomPixelSize / 2.0;

        for (RoomNode room : graph.getRoomsAtZ(currentZ.get())) {
            double rx = cx + (room.getCoord().x() * step - cameraX) * z;
            double ry = cy + (room.getCoord().y() * step - cameraY) * z;

            if (screenX >= rx - halfSize && screenX <= rx + halfSize &&
                screenY >= ry - halfSize && screenY <= ry + halfSize) {
                return room;
            }
        }
        return null;
    }

    //-------------------------------------------------------------------
    public void redraw() {
        double w = getWidth();
        double h = getHeight();
        if (w <= 0 || h <= 0) return;

        GraphicsContext gc = canvas.getGraphicsContext2D();
        gc.clearRect(0, 0, w, h);

        // 1. Transparent background adapts to active theme (PrimerDark / PrimerLight)
        boolean dark = MUDClientMain.isDarkMode();

        double z = zoom.get();
        double cx = w / 2.0;
        double cy = h / 2.0;

        // Subtle grid dots
        drawGridDots(gc, w, h, cx, cy, z, dark);

        MapGraph graph = mapGraph.get();
        if (graph == null || graph.size() == 0) {
            gc.setFill(dark ? Color.web("#8b949e") : Color.web("#656d76"));
            gc.setFont(Font.font("SansSerif", 12));
            gc.setTextAlign(TextAlignment.CENTER);
            gc.fillText("No map data available", cx, cy);
            return;
        }

        List<RoomNode> floorRooms = graph.getRoomsAtZ(currentZ.get());
        double roomPixelSize = BASE_ROOM_SIZE * z;
        double cornerRadius = 6.0 * z;

        double step = getEffectiveGridStep();

        // 2. Links / Exits Layer
        Set<String> drawnLinks = new HashSet<>();
        double halfSize = roomPixelSize / 2.0;

        for (RoomNode room : floorRooms) {
            double rx1 = cx + (room.getCoord().x() * step - cameraX) * z;
            double ry1 = cy + (room.getCoord().y() * step - cameraY) * z;

            for (ExitLink link : room.getAllExits()) {
                if (link.isStub()) {
                    // Draw short stub starting at room port
                    drawStub(gc, rx1, ry1, link.getDirection(), halfSize, z);
                    continue;
                }

                RoomNode target = graph.getRoom(link.getToRoomId());
                if (target == null || target.getCoord() == null) continue;

                // Same floor connection
                if (target.getCoord().z() == currentZ.get()) {
                    String linkKey = room.getId().compareTo(target.getId()) < 0
                            ? room.getId() + "-" + target.getId()
                            : target.getId() + "-" + room.getId();

                    if (!drawnLinks.contains(linkKey)) {
                        drawnLinks.add(linkKey);
                        double rx2 = cx + (target.getCoord().x() * step - cameraX) * z;
                        double ry2 = cy + (target.getCoord().y() * step - cameraY) * z;
                        boolean crossZone = (room.getZone() != null && target.getZone() != null && !room.getZone().equals(target.getZone()));

                        Direction dir1 = link.getDirection();
                        Direction dir2 = null;
                        for (ExitLink backLink : target.getAllExits()) {
                            if (room.getId().equals(backLink.getToRoomId())) {
                                dir2 = backLink.getDirection();
                                break;
                            }
                        }
                        if (dir2 == null && dir1 != null) {
                            dir2 = dir1.opposite();
                        }

                        drawLink(gc, rx1, ry1, dir1, rx2, ry2, dir2, halfSize, link, z, crossZone);
                    }
                }
            }
        }

        // 3. Rooms Layer
        for (RoomNode room : floorRooms) {
            double rx = cx + (room.getCoord().x() * step - cameraX) * z;
            double ry = cy + (room.getCoord().y() * step - cameraY) * z;

            // Frustum culling
            if (rx + roomPixelSize < 0 || rx - roomPixelSize > w || ry + roomPixelSize < 0 || ry - roomPixelSize > h) {
                continue;
            }

            drawRoom(gc, room, rx, ry, roomPixelSize, cornerRadius, z);
            drawOccupants(gc, room, rx, ry, roomPixelSize, z);
        }
    }

    //-------------------------------------------------------------------
    /**
     * Small colored dots along the bottom edge of a room for creatures and
     * players reported by the server. Bosses are drawn larger.
     */
    private void drawOccupants(GraphicsContext gc, RoomNode room, double rx, double ry, double size, double z) {
        List<RoomOccupant> occupants = room.getAttribute(RoomOccupant.ATTRIBUTE);
        if (occupants == null || occupants.isEmpty()) return;
        boolean dark = MUDClientMain.isDarkMode();
        int max = 5;
        double dot = Math.max(3.0, 4.0 * z);
        double gap = dot * 0.4;
        int count = Math.min(occupants.size(), max);
        double total = count * dot + (count - 1) * gap;
        double x = rx - total / 2.0;
        double y = ry + size / 2.0 - dot * 0.6;
        gc.save();
        for (int i = 0; i < count; i++) {
            RoomOccupant o = occupants.get(i);
            double d = o.boss() ? dot * 1.5 : dot;
            gc.setFill(switch (o.kind()) {
                case GROUP    -> dark ? Color.web("#3fb950") : Color.web("#1a7f37");
                case PLAYER   -> dark ? Color.web("#58a6ff") : Color.web("#0969da");
                case HOSTILE  -> dark ? Color.web("#f85149") : Color.web("#cf222e");
                case SHOP     -> dark ? Color.web("#d29922") : Color.web("#9a6700");
                case CREATURE -> dark ? Color.web("#c9d1d9") : Color.web("#57606a");
            });
            gc.fillOval(x + (dot - d) / 2.0, y - (d - dot) / 2.0, d, d);
            x += dot + gap;
        }
        if (occupants.size() > max) {
            gc.setFill(dark ? Color.web("#c9d1d9") : Color.web("#57606a"));
            gc.setFont(javafx.scene.text.Font.font(Math.max(8, 8 * z)));
            gc.fillText("+" + (occupants.size() - max), x, y + dot);
        }
        gc.restore();
    }

    //-------------------------------------------------------------------
    /**
     * Show time and weather in the map corner
     * @param text Text to show, or NULL to hide
     */
    public void setEnvironment(String text) {
        boolean show = text != null && !text.isBlank();
        lblEnv.setText(show ? text : "");
        lblEnv.setVisible(show);
        lblEnv.setManaged(show);
    }

    //-------------------------------------------------------------------
    private Point2D getPort(double rx, double ry, Direction dir, double halfSize) {
        if (dir == null) return new Point2D(rx, ry);
        return switch (dir) {
            case NORTH -> new Point2D(rx, ry - halfSize);
            case SOUTH -> new Point2D(rx, ry + halfSize);
            case WEST -> new Point2D(rx - halfSize, ry);
            case EAST -> new Point2D(rx + halfSize, ry);
            case NORTHWEST -> new Point2D(rx - halfSize, ry - halfSize);
            case NORTHEAST -> new Point2D(rx + halfSize, ry - halfSize);
            case SOUTHWEST -> new Point2D(rx - halfSize, ry + halfSize);
            case SOUTHEAST -> new Point2D(rx + halfSize, ry + halfSize);
            default -> new Point2D(rx, ry);
        };
    }

    private static boolean isHorizontal(Direction d) {
        return d == Direction.WEST || d == Direction.EAST;
    }

    private static boolean isVertical(Direction d) {
        return d == Direction.NORTH || d == Direction.SOUTH;
    }

    //-------------------------------------------------------------------
    private void drawGridDots(GraphicsContext gc, double w, double h, double cx, double cy, double z, boolean dark) {
        double baseStep = getEffectiveGridStep();
        double displayStep = baseStep * z;
        int factor = 1;
        while (displayStep * factor < 32.0) {
            factor *= (factor == 1) ? 5 : 2;
        }
        double step = displayStep * factor;
        if (step < 16) return; // Too dense to draw

        gc.setFill(dark ? Color.rgb(255, 255, 255, 0.12) : Color.rgb(0, 0, 0, 0.12));
        double startX = ((cx - cameraX * z) % step + step) % step;
        double startY = ((cy - cameraY * z) % step + step) % step;

        for (double x = startX; x < w; x += step) {
            for (double y = startY; y < h; y += step) {
                gc.fillOval(x - 1, y - 1, 2, 2);
            }
        }
    }

    //-------------------------------------------------------------------
    private void drawLink(GraphicsContext gc, double rx1, double ry1, Direction dir1,
                          double rx2, double ry2, Direction dir2, double halfSize,
                          ExitLink link, double z, boolean crossZone) {
        gc.save();
        gc.setLineCap(StrokeLineCap.ROUND);
        gc.setLineJoin(javafx.scene.shape.StrokeLineJoin.ROUND);
        if (crossZone) {
            gc.setGlobalAlpha(0.5);
            gc.setLineDashes(4.0 * z, 3.0 * z);
        }

        boolean dark = MUDClientMain.isDarkMode();
        if (link.isRoute()) {
            gc.setStroke(dark ? Color.web("#58a6ff") : Color.web("#0969da"));
            gc.setLineWidth(3.5 * z);
        } else {
            gc.setStroke(dark ? Color.web("#6e7681") : Color.web("#8c959f"));
            gc.setLineWidth(2.0 * z);
        }

        Point2D p1 = getPort(rx1, ry1, dir1, halfSize);
        Point2D p2 = getPort(rx2, ry2, dir2, halfSize);

        Point2D corner = null;
        if (dir1 != null && dir2 != null) {
            if (isHorizontal(dir1) && isVertical(dir2)) {
                corner = new Point2D(p2.getX(), p1.getY());
            } else if (isVertical(dir1) && isHorizontal(dir2)) {
                corner = new Point2D(p1.getX(), p2.getY());
            }
        }

        if (corner != null) {
            gc.strokeLine(p1.getX(), p1.getY(), corner.getX(), corner.getY());
            gc.strokeLine(corner.getX(), corner.getY(), p2.getX(), p2.getY());
        } else {
            gc.strokeLine(p1.getX(), p1.getY(), p2.getX(), p2.getY());
        }

        // Door markers
        if (link.isLocked() || link.isClosed()) {
            Point2D mid;
            if (corner != null) {
                double len1 = p1.distance(corner);
                double len2 = corner.distance(p2);
                if (len1 >= len2) {
                    mid = p1.midpoint(corner);
                } else {
                    mid = corner.midpoint(p2);
                }
            } else {
                mid = p1.midpoint(p2);
            }

            if (link.isLocked()) {
                gc.setFill(Color.web("#cf222e")); // Red
                gc.fillRect(mid.getX() - 3 * z, mid.getY() - 3 * z, 6 * z, 6 * z);
            } else if (link.isClosed()) {
                gc.setFill(Color.web("#d29922")); // Yellow/amber
                gc.fillRect(mid.getX() - 3 * z, mid.getY() - 3 * z, 6 * z, 6 * z);
            }
        }

        gc.restore();
    }

    //-------------------------------------------------------------------
    private void drawStub(GraphicsContext gc, double rx, double ry, Direction dir, double halfSize, double z) {
        if (dir == null || dir.getDelta() == null) return;
        gc.save();
        boolean dark = MUDClientMain.isDarkMode();
        Color stubColor = dark ? Color.web("#6e7681") : Color.web("#8c959f");
        gc.setStroke(stubColor);
        gc.setLineWidth(1.5 * z);

        Point2D start = getPort(rx, ry, dir, halfSize);
        double stubLength = 14.0 * z;
        double ex = start.getX() + dir.getDx() * stubLength;
        double ey = start.getY() + dir.getDy() * stubLength;

        gc.strokeLine(start.getX(), start.getY(), ex, ey);
        gc.setFill(stubColor);
        gc.fillOval(ex - 2 * z, ey - 2 * z, 4 * z, 4 * z);
        gc.restore();
    }

    //-------------------------------------------------------------------
    private String getActiveZoneId() {
        MapGraph graph = mapGraph.get();
        if (graph == null) return null;
        RoomNode cur = graph.getCurrentRoom();
        if (cur != null && cur.getZone() != null) {
            return cur.getZone();
        }
        return graph.getZoneId();
    }

    //-------------------------------------------------------------------
    private void drawRoom(GraphicsContext gc, RoomNode room, double rx, double ry, double size, double radius, double z) {
        gc.save();

        String activeZone = getActiveZoneId();
        boolean isExternalZone = (activeZone != null && room.getZone() != null && !activeZone.equals(room.getZone()));

        if (isExternalZone) {
            gc.setGlobalAlpha(0.40);
        }

        double x = rx - size / 2.0;
        double y = ry - size / 2.0;

        // Fill color by terrain
        Color terrainColor = getTerrainColor(room.getTerrain());
        gc.setFill(terrainColor);
        gc.fillRoundRect(x, y, size, size, radius, radius);

        // Room border & special state markers
        boolean isCurrent = room.isCurrent();
        boolean isDestination = room.isDestination();
        boolean isHovered = (room == hoveredRoom);
        boolean dark = MUDClientMain.isDarkMode();

        if (isCurrent) {
            // Golden border
            gc.setStroke(dark ? Color.web("#e5c07b") : Color.web("#b08800"));
            gc.setLineWidth(3.0 * z);
            gc.strokeRoundRect(x, y, size, size, radius, radius);

            // Center player diamond
            gc.setFill(dark ? Color.web("#ffd700") : Color.web("#b08800"));
            double dotSize = Math.max(4.0, 6.0 * z);
            gc.fillOval(rx - dotSize / 2.0, ry - dotSize / 2.0, dotSize, dotSize);
        } else if (isDestination) {
            // Bright red destination border
            gc.setStroke(Color.web("#e06c75"));
            gc.setLineWidth(2.5 * z);
            gc.strokeRoundRect(x, y, size, size, radius, radius);
        } else if (isHovered) {
            // Hovered highlight
            gc.setStroke(dark ? Color.WHITE : Color.BLACK);
            gc.setLineWidth(2.0 * z);
            gc.strokeRoundRect(x, y, size, size, radius, radius);
        } else if (isExternalZone) {
            // Dashed border for external rooms
            gc.setStroke(dark ? Color.web("#808896") : Color.web("#6e7781"));
            gc.setLineWidth(1.2 * z);
            gc.setLineDashes(4.0 * z, 3.0 * z);
            gc.strokeRoundRect(x, y, size, size, radius, radius);
        } else {
            // Normal border
            gc.setStroke(dark ? Color.web("#4b5263") : Color.web("#8c959f"));
            gc.setLineWidth(1.0 * z);
            gc.strokeRoundRect(x, y, size, size, radius, radius);
        }

        // Up/Down indicators
        if (room.hasExit(Direction.UP)) {
            gc.setFill(dark ? Color.web("#61afef") : Color.web("#0969da"));
            gc.setFont(Font.font("SansSerif", FontWeight.BOLD, Math.max(8.0, 9.0 * z)));
            gc.fillText("▲", x + size - 8 * z, y + 8 * z);
        }
        if (room.hasExit(Direction.DOWN)) {
            gc.setFill(dark ? Color.web("#98c379") : Color.web("#1a7f37"));
            gc.setFont(Font.font("SansSerif", FontWeight.BOLD, Math.max(8.0, 9.0 * z)));
            gc.fillText("▼", x + size - 8 * z, y + size - 2 * z);
        }

        // Room name label when zoomed in.
        // Rooms without a known name (e.g. unvisited neighbours) are shown as "?" -
        // their ID is only an internal key (may be a vnum or a string like
        // "frame:counting_room") and is shown in the hover info instead.
        if (z >= 0.75) {
            gc.setFill(dark ? Color.web("#dcdfe4") : Color.web("#1f2328"));
            gc.setFont(Font.font("SansSerif", Math.max(8.0, 9.0 * z)));
            gc.setTextAlign(TextAlignment.CENTER);
            String label = (room.getName() != null && !room.getName().isBlank())
                    ? room.getName()
                    : "?";
            if (isExternalZone && room.getZone() != null) {
                label = "[" + room.getZone() + "] " + label;
            }
            if (label.length() > 15) {
                label = label.substring(0, 13) + "..";
            }
            gc.fillText(label, rx, y + size + 10 * z);
        }

        gc.restore();
    }

    //-------------------------------------------------------------------
    private Color getTerrainColor(String terrain) {
        boolean dark = MUDClientMain.isDarkMode();
        if (terrain == null) return dark ? Color.web("#4b5263") : Color.web("#afb8c1");
        String clean = terrain.trim().toLowerCase();
        return switch (clean) {
            case "smooth" -> dark ? Color.web("#c678dd") : Color.web("#8250df"); // Purple / magenta from MUD
            case "inside" -> dark ? Color.web("#abb2bf") : Color.web("#d0d7de"); // Light stone / white from MUD
            case "city" -> dark ? Color.web("#5c6370") : Color.web("#8c959f");
            case "forest", "woods" -> dark ? Color.web("#2c6e49") : Color.web("#2da44e");
            case "field", "grass", "plains" -> dark ? Color.web("#4c956c") : Color.web("#4ac26b");
            case "water", "river", "lake", "ocean", "shallow water" -> dark ? Color.web("#2b6cb0") : Color.web("#0969da");
            case "road", "street", "path" -> dark ? Color.web("#78593a") : Color.web("#9a6700");
            case "mountain", "hills" -> dark ? Color.web("#654321") : Color.web("#7d4e00");
            case "desert", "wasteland" -> dark ? Color.web("#b7791f") : Color.web("#bf8700");
            case "swamp" -> dark ? Color.web("#314429") : Color.web("#2e6f40");
            case "air" -> dark ? Color.web("#4a5568") : Color.web("#8c959f");
            default -> dark ? Color.web("#abb2bf") : Color.web("#d0d7de");
        };
    }
}
