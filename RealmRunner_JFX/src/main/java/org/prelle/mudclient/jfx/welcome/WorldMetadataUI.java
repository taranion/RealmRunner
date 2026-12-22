package org.prelle.mudclient.jfx.welcome;

import java.awt.Desktop;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.net.URI;
import java.util.Locale;

import com.graphicmud.Localization;

import atlantafx.base.theme.Styles;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.FlowPane;

/**
 * Shared UI helpers for displaying MSSP metadata (genre, language, TLS port,
 * website and Discord links) on world cards and list rows.
 */
public final class WorldMetadataUI {

	private static final Logger logger = System.getLogger(WorldMetadataUI.class.getPackageName());

	//-------------------------------------------------------------------
	private WorldMetadataUI() {
	}

	//-------------------------------------------------------------------
	/**
	 * Compact row of badges for tiles and list entries. Returns NULL if the
	 * world has no displayable MSSP badges.
	 */
	public static Node createBadges(KnownWorld world) {
		// Wraps instead of cutting off the badges in narrow tiles
		FlowPane row = new FlowPane(5, 3);
		row.getStyleClass().add("mssp-meta-row");
		row.setAlignment(Pos.CENTER_LEFT);
		populateBadges(row, world);
		return row.getChildren().isEmpty() ? null : row;
	}

	//-------------------------------------------------------------------
	/**
	 * Richer row with badges and clickable external links (Website, Discord)
	 * for the hero card. Returns NULL if nothing is available.
	 */
	public static Node createBadgesAndLinks(KnownWorld world) {
		FlowPane row = new FlowPane(6, 4);
		row.getStyleClass().add("mssp-meta-row");
		row.setAlignment(Pos.CENTER_LEFT);
		populateBadges(row, world);
		if (isHttpUrl(world.website())) {
			row.getChildren().add(externalLink(Localization.getString("mssp.website"), world.website()));
		}
		if (isHttpUrl(world.discord())) {
			row.getChildren().add(externalLink(Localization.getString("mssp.discord"), world.discord()));
		}
		return row.getChildren().isEmpty() ? null : row;
	}

	//-------------------------------------------------------------------
	private static void populateBadges(javafx.scene.layout.Pane target, KnownWorld world) {
		if (world.isMuddown()) {
			Label lb = new Label(Localization.getString("feature.muddown"));
			lb.getStyleClass().addAll("feature-badge", "muddown-badge");
			lb.setTooltip(new Tooltip(Localization.getString("feature.muddown.tooltip")));
			target.getChildren().add(lb);
		}
		if (world.genre() != null) {
			Label lb = new Label(world.genre());
			lb.getStyleClass().add("mssp-badge");
			target.getChildren().add(lb);
		}
		if (world.language() != null) {
			Label lb = new Label(world.language());
			lb.getStyleClass().add("mssp-badge");
			target.getChildren().add(lb);
		}
		world.sslPort().ifPresent(port -> {
			Label lb = new Label(Localization.getString("finder.tls"));
			lb.getStyleClass().addAll("feature-badge", "tls-badge");
			lb.setTooltip(new Tooltip(String.format(Localization.getString("mssp.tlsPort"), port)));
			target.getChildren().add(lb);
		});
	}

	//-------------------------------------------------------------------
	private static Button externalLink(String label, String url) {
		Button btn = new Button(label);
		btn.getStyleClass().addAll(Styles.BUTTON_OUTLINED, Styles.SMALL, "mssp-link");
		btn.setTooltip(new Tooltip(url));
		btn.setFocusTraversable(false);
		// Prevent clicks on external links from launching the world card
		btn.addEventFilter(MouseEvent.MOUSE_CLICKED, MouseEvent::consume);
		btn.setOnAction(ev -> {
			ev.consume();
			openExternal(url);
		});
		return btn;
	}

	//-------------------------------------------------------------------
	public static boolean isHttpUrl(String raw) {
		if (raw == null || raw.isBlank()) return false;
		try {
			URI uri = URI.create(raw.trim());
			String scheme = uri.getScheme() != null ? uri.getScheme().toLowerCase(Locale.ROOT) : "";
			return ("http".equals(scheme) || "https".equals(scheme)) && uri.getHost() != null;
		} catch (IllegalArgumentException e) {
			return false;
		}
	}

	//-------------------------------------------------------------------
	public static void openExternal(String raw) {
		Thread.ofVirtual().name("OpenExternalLink").start(() -> {
			try {
				if (!Desktop.isDesktopSupported()) {
					logger.log(Level.WARNING, "Cannot open {0} - no desktop support", raw);
					return;
				}
				Desktop.getDesktop().browse(URI.create(raw.trim()));
			} catch (Exception e) {
				logger.log(Level.WARNING, "Failed opening " + raw, e);
			}
		});
	}
}
