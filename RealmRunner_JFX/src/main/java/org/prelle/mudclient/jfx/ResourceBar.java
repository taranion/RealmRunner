package org.prelle.mudclient.jfx;

import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.util.Duration;
import org.prelle.mudevents.Resource;
import org.prelle.mudevents.ResourceDefinition;

/**
 * Multi-segment resource progress bar representing:
 * [/// BLOCKED ///] [==== CURRENT ====][--- EXHAUSTED ---][ LEER/SCHADEN ]
 *
 * - BLOCKED is positioned at the far left (x=0) with a hatched/striped pattern.
 * - 1-2px gap between BLOCKED and CURRENT when both are present.
 * - CURRENT in solid color.
 * - EXHAUSTED in lighter/translucent color.
 * - Remainder represents empty / damaged track.
 * - Label displays exclusively "current / max".
 * - Tooltip displays full numeric breakdown.
 */
public class ResourceBar extends VBox {

    private final String key;
    private String displayName;
    private String shortName;
    private String colorHex;

    private final Label lblName;
    private final ResourceTrackPane trackPane;
    private final Tooltip tooltip;

    private double max;
    private double current;
    private double blocked;
    private double exhausted;
    private double damage;

    public ResourceBar(String key, String displayName, String shortName, String colorHex) {
        this.key = key;
        this.displayName = displayName != null ? displayName : key.toUpperCase();
        this.shortName = shortName != null ? shortName : this.displayName;
        this.colorHex = colorHex != null ? colorHex : "#e53935";

        // Name above the track, so long names are not cut off
        getStyleClass().add("resource-bar");
        setAlignment(Pos.CENTER_LEFT);
        setSpacing(2);
        setPrefWidth(220);
        setMinWidth(130);

        lblName = new Label(this.displayName);
        lblName.getStyleClass().add("resource-bar-name");

        trackPane = new ResourceTrackPane();
        trackPane.getStyleClass().add("resource-bar-track");
        trackPane.setPrefHeight(16);
        trackPane.setMinHeight(16);
        trackPane.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(this, Priority.ALWAYS);

        tooltip = new Tooltip();
        tooltip.setShowDelay(Duration.millis(150));
        Tooltip.install(this, tooltip);

        applyColors();
        updateTooltip();

        getChildren().addAll(lblName, trackPane);
    }

    public String getKey() {
        return key;
    }

    public String getDisplayName() {
        return displayName;
    }

    public void setDefinition(ResourceDefinition def) {
        if (def == null) return;
        if (def.getName() != null) {
            this.displayName = def.getName();
            lblName.setText(this.displayName);
        }
        if (def.getShortName() != null) {
            this.shortName = def.getShortName();
        }
        if (def.getRgb() != null && !def.getRgb().isBlank()) {
            this.colorHex = def.getRgb();
            applyColors();
        }
        updateTooltip();
    }

    public void update(double current, double max) {
        this.max = Math.max(0, max);
        this.current = Math.max(0, current);
        this.blocked = 0;
        this.exhausted = 0;
        this.damage = Math.max(0, this.max - this.current);

        updateLabelsAndLayout();
    }

    public void update(int max, int current, int blocked, int exhausted, int damage) {
        this.max = Math.max(0, max);
        this.current = Math.max(0, current);
        this.blocked = Math.max(0, blocked);
        this.exhausted = Math.max(0, exhausted);
        this.damage = Math.max(0, damage > 0 ? damage : (this.max - this.current - this.blocked - this.exhausted));

        updateLabelsAndLayout();
    }

    public void update(Resource resource) {
        if (resource == null) return;
        if (resource.getDefinition() != null) {
            setDefinition(resource.getDefinition());
        }
        update(resource.getMax(), resource.getCurrent(), resource.getBlocked(), resource.getExhausted(), resource.getDamage());
    }

    private void updateLabelsAndLayout() {
        if (max > 0) {
            trackPane.lblValue.setText(String.format("%d / %d", (long) current, (long) max));
        } else {
            trackPane.lblValue.setText(String.format("%d", (long) current));
        }
        updateTooltip();
        trackPane.requestLayout();
    }

    private void updateTooltip() {
        StringBuilder sb = new StringBuilder();
        sb.append(displayName);
        if (shortName != null && !shortName.isBlank() && !shortName.equalsIgnoreCase(displayName)) {
            sb.append(" (").append(shortName).append(")");
        }
        sb.append(String.format("%nAktuell: %d / %d", (long) current, (long) max));
        if (blocked > 0) {
            sb.append(String.format("%nBlockiert: %d", (long) blocked));
        }
        if (exhausted > 0) {
            sb.append(String.format("%nErschöpft: %d", (long) exhausted));
        }
        if (damage > 0) {
            sb.append(String.format("%nSchaden/Verlust: %d", (long) damage));
        }
        sb.append(String.format("%nMaximum: %d", (long) max));
        tooltip.setText(sb.toString());
    }

    private void applyColors() {
        Color baseColor;
        try {
            baseColor = Color.web(colorHex);
        } catch (Exception e) {
            baseColor = Color.web("#e53935");
        }

        // The server's color, toned down a little: fully saturated colors
        // (pure green, pure blue) shout next to the themed panels
        baseColor = Color.hsb(baseColor.getHue(),
                Math.min(baseColor.getSaturation(), 0.72),
                Math.min(Math.max(baseColor.getBrightness(), 0.45), 0.80));
        Color top = baseColor.deriveColor(0, 0.85, 1.18, 1);

        int r = (int) Math.round(baseColor.getRed() * 255);
        int g = (int) Math.round(baseColor.getGreen() * 255);
        int b = (int) Math.round(baseColor.getBlue() * 255);
        int tr = (int) Math.round(top.getRed() * 255);
        int tg = (int) Math.round(top.getGreen() * 255);
        int tb = (int) Math.round(top.getBlue() * 255);

        // Current fill: slight top light, rounded like the track
        trackPane.currentFill.setStyle(String.format(
                "-fx-background-color: linear-gradient(to bottom, rgb(%d, %d, %d) 0%%, rgb(%d, %d, %d) 100%%); -fx-background-radius: 6;",
                tr, tg, tb, r, g, b));

        // Exhausted: translucent/lighter fill
        trackPane.exhaustedFill.setStyle(String.format("-fx-background-color: rgba(%d, %d, %d, 0.45); -fx-background-radius: 6;", r, g, b));

        // Blocked: hatched diagonal stripes
        trackPane.blockedFill.setStyle(String.format(
                "-fx-background-color: linear-gradient(from 0px 0px to 4px 4px, repeat, rgba(%d, %d, %d, 0.75) 0%%, rgba(%d, %d, %d, 0.75) 70%%, rgba(30, 30, 30, 0.85) 70%%, rgba(30, 30, 30, 0.85) 100%%); -fx-background-radius: 6;",
                r, g, b, r, g, b
        ));
    }

    private class ResourceTrackPane extends Pane {
        private final Region blockedFill = new Region();
        private final Region currentFill = new Region();
        private final Region exhaustedFill = new Region();
        private final Label lblValue = new Label("- / -");

        public ResourceTrackPane() {
            lblValue.getStyleClass().add("resource-bar-value");
            lblValue.setAlignment(Pos.CENTER);
            getChildren().addAll(blockedFill, currentFill, exhaustedFill, lblValue);
        }

        @Override
        protected void layoutChildren() {
            double w = getWidth();
            double h = getHeight();
            if (w <= 0 || h <= 0) return;

            double totalMax = max > 0 ? max : 1.0;

            // 1. Blocked fill at the far left (x=0)
            double wBlocked = (blocked > 0 && max > 0) ? Math.min(w, w * (blocked / totalMax)) : 0.0;

            // 2. 1-2px gap between blocked and current
            double gap = (wBlocked > 0 && current > 0) ? 2.0 : 0.0;
            double curX = wBlocked + gap;

            // 3. Current fill in solid color
            double wCurrent = (current > 0 && max > 0) ? Math.min(Math.max(0, w - curX), w * (current / totalMax)) : (max <= 0 ? w : 0.0);

            // 4. Exhausted fill adjacent to current
            double exhX = curX + wCurrent;
            double wExhausted = (exhausted > 0 && max > 0) ? Math.min(Math.max(0, w - exhX), w * (exhausted / totalMax)) : 0.0;

            blockedFill.resizeRelocate(0, 0, wBlocked, h);
            currentFill.resizeRelocate(curX, 0, wCurrent, h);
            exhaustedFill.resizeRelocate(exhX, 0, wExhausted, h);

            // 5. Center label over the full track
            double labelPrefH = lblValue.prefHeight(-1);
            lblValue.resizeRelocate(0, (h - labelPrefH) / 2, w, labelPrefH);
        }
    }
}
