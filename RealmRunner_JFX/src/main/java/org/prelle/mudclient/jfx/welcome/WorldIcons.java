package org.prelle.mudclient.jfx.welcome;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

import org.prelle.realmrunner.mssp.MSSPInfo;
import org.prelle.realmrunner.network.DataFileManager;

import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.scene.shape.SVGPath;

/**
 * Pictures for worlds. Every world gets a slot of the same size: its icon
 * if there is one in the world directory (e.g. downloaded from MSSP {@code ICON}),
 * otherwise a genre-based default emblem (when MSSP {@code GENRE} is known),
 * otherwise a monogram - so names always line up.
 */
public final class WorldIcons {

	/** Simple 24x24 vector emblems for official MSSP genres */
	private record GenreStyle(String svgPath, Color color) {}

	private static final GenreStyle GENRE_FANTASY = new GenreStyle(
			"M12 2L4 5v6.09c0 5.05 3.41 9.76 8 10.91 4.59-1.15 8-5.86 8-10.91V5l-8-3zm0 2.18l6 2.25v4.66c0 4.02-2.55 7.77-6 8.81-3.45-1.04-6-4.79-6-8.81V6.43l6-2.25zM12 7l-1.5 3.5L7 12l3.5 1.5L12 17l1.5-3.5L17 12l-3.5-1.5L12 7z",
			Color.web("#6b4c9a"));
	private static final GenreStyle GENRE_SCIFI = new GenreStyle(
			"M12 2C9.5 6 8 9.5 8 13l-3 3 1.5 1.5L9.5 16h5l3 1.5L19 16l-3-3c0-3.5-1.5-7-4-11zm0 5.5a1.5 1.5 0 1 1 0 3 1.5 1.5 0 0 1 0-3zM10 18l2 4 2-4h-4z",
			Color.web("#1f6feb"));
	private static final GenreStyle GENRE_HORROR = new GenreStyle(
			"M12 2a7 7 0 0 0-7 7c0 2.76 1.6 5.15 3.93 6.29L9 19h6l.07-3.71A6.99 6.99 0 0 0 19 9a7 7 0 0 0-7-7zm-2.5 9a1.5 1.5 0 1 1 0-3 1.5 1.5 0 0 1 0 3zm5 0a1.5 1.5 0 1 1 0-3 1.5 1.5 0 0 1 0 3zM9.5 21h5v1h-5v-1z",
			Color.web("#6e2b3b"));
	private static final GenreStyle GENRE_HISTORICAL = new GenreStyle(
			"M4 4h16v2H4V4zm2 3h2v10H6V7zm5 0h2v10h-2V7zm5 0h2v10h-2V7zM3 18h18v2H3v-2z",
			Color.web("#8c6239"));
	private static final GenreStyle GENRE_MODERN = new GenreStyle(
			"M3 21V7l6-3v17H3zm7 0V3l5 2v16h-5zm6 0v-9l5-2v11h-5z",
			Color.web("#2f6f7e"));
	private static final GenreStyle GENRE_MYSTERY = new GenreStyle(
			"M10.5 3a7.5 7.5 0 1 0 4.65 13.38L19.78 21 21 19.78l-4.62-4.63A7.5 7.5 0 0 0 10.5 3zm0 2a5.5 5.5 0 1 1 0 11 5.5 5.5 0 0 1 0-11z",
			Color.web("#48566a"));
	private static final GenreStyle GENRE_ROMANCE = new GenreStyle(
			"M12 21.35l-1.45-1.32C5.4 15.36 2 12.28 2 8.5 2 5.42 4.42 3 7.5 3c1.74 0 3.41.81 4.5 2.09C13.09 3.81 14.76 3 16.5 3 19.58 3 22 5.42 22 8.5c0 3.78-3.4 6.86-8.55 11.54L12 21.35z",
			Color.web("#b5486e"));
	private static final GenreStyle GENRE_SPIRITUAL = new GenreStyle(
			"M12 3l1.9 5.8H20l-4.95 3.6 1.9 5.8L12 14.6l-4.95 3.6 1.9-5.8L4 8.8h6.1L12 3z",
			Color.web("#9a7b2c"));

	//-------------------------------------------------------------------
	private WorldIcons() {
	}

	//-------------------------------------------------------------------
	/**
	 * @return The icon of the world (icon.png/jpg/jpeg/gif/bmp in its directory), or NULL
	 */
	public static Image loadIcon(String world) {
		return loadImage(world, "icon");
	}

	//-------------------------------------------------------------------
	/**
	 * @return A wide picture for the hero banner (banner.png/jpg/jpeg/gif/bmp), or NULL
	 */
	public static Image loadBanner(String world) {
		return loadImage(world, "banner");
	}

	//-------------------------------------------------------------------
	private static Image loadImage(String world, String baseName) {
		try {
			Path dir = DataFileManager.getWorldDir(world);
			for (String ext : new String[] {"png", "jpg", "jpeg", "gif", "bmp"}) {
				Path p = dir.resolve(baseName+"."+ext);
				if (Files.exists(p)) {
					return new Image(p.toUri().toString(), true);
				}
			}
		} catch (IOException | RuntimeException e) {
			System.getLogger(WorldIcons.class.getName()).log(System.Logger.Level.DEBUG, "No "+baseName+" for "+world+": "+e);
		}
		return null;
	}

	//-------------------------------------------------------------------
	/**
	 * A square slot with the icon of the world or its monogram
	 */
	public static Node slot(String world, double size) {
		return slot(world, null, size);
	}

	//-------------------------------------------------------------------
	/**
	 * A square slot with the icon of the world, a genre-based emblem (if MSSP
	 * reports a recognized genre), or its monogram.
	 */
	public static Node slot(String world, MSSPInfo mssp, double size) {
		StackPane slot = new StackPane();
		slot.getStyleClass().add("rr-icon-slot");
		slot.setMinSize(size, size);
		slot.setPrefSize(size, size);
		slot.setMaxSize(size, size);
		Image icon = loadIcon(world);
		if (icon!=null) {
			ImageView iv = new ImageView(icon);
			iv.setFitWidth(size);
			iv.setFitHeight(size);
			iv.setPreserveRatio(true);
			iv.setSmooth(true);
			slot.getChildren().add(iv);
		} else {
			String genre = (mssp != null) ? mssp.genre() : null;
			slot.getChildren().add(fallback(world, genre, size));
		}
		return slot;
	}

	//-------------------------------------------------------------------
	/**
	 * Fallback artwork when no local icon/banner exists: a vector genre emblem
	 * if {@code genre} matches a known MSSP genre, otherwise the world's monogram.
	 */
	public static Node fallback(String world, String genre, double size) {
		GenreStyle style = genreStyle(genre);
		if (style == null) {
			return monogram(world, size);
		}
		SVGPath svg = new SVGPath();
		svg.setContent(style.svgPath());
		svg.setFill(Color.WHITE);
		double scale = (size * 0.56) / 24.0;
		svg.setScaleX(scale);
		svg.setScaleY(scale);

		StackPane badge = new StackPane(svg);
		badge.getStyleClass().add("rr-genre-icon");
		badge.setMinSize(size, size);
		badge.setPrefSize(size, size);
		badge.setMaxSize(size, size);
		Color c = style.color();
		badge.setStyle(String.format(Locale.ROOT,
				"-fx-background-color: rgb(%d,%d,%d); -fx-background-radius: %.0f;",
				(int)(c.getRed()*255), (int)(c.getGreen()*255), (int)(c.getBlue()*255), size*0.22));
		return badge;
	}

	//-------------------------------------------------------------------
	static GenreStyle genreStyle(String genre) {
		if (genre == null || genre.isBlank()) return null;
		String g = genre.trim().toLowerCase(Locale.ROOT);
		if (g.contains("fantasy")) return GENRE_FANTASY;
		if (g.contains("science") || g.contains("sci-fi") || g.contains("scifi") || g.contains("cyber") || g.contains("space")) return GENRE_SCIFI;
		if (g.contains("horror") || g.contains("gothic")) return GENRE_HORROR;
		if (g.contains("histor") || g.contains("medieval")) return GENRE_HISTORICAL;
		if (g.contains("modern") || g.contains("urban")) return GENRE_MODERN;
		if (g.contains("mystery") || g.contains("detective") || g.contains("crime")) return GENRE_MYSTERY;
		if (g.contains("romance")) return GENRE_ROMANCE;
		if (g.contains("spiritual")) return GENRE_SPIRITUAL;
		return null;
	}

	//-------------------------------------------------------------------
	/**
	 * First letter of the name on a color derived from the name - the same
	 * world always gets the same color.
	 */
	public static Label monogram(String world, double size) {
		String letter = world==null || world.isBlank() ? "?" : world.substring(0, 1).toUpperCase(Locale.ROOT);
		Label lb = new Label(letter);
		lb.getStyleClass().add("rr-monogram");
		lb.setAlignment(Pos.CENTER);
		lb.setMinSize(size, size);
		lb.setPrefSize(size, size);
		lb.setMaxSize(size, size);
		// Inline style: a programmatic Background would be replaced as soon as
		// a stylesheet sets any background property (e.g. the radius)
		Color c = colorFor(world);
		lb.setStyle(String.format(Locale.ROOT,
				"-fx-font-size: %dpx; -fx-background-color: rgb(%d,%d,%d); -fx-background-radius: %.0f;",
				Math.round(size*0.48), (int)(c.getRed()*255), (int)(c.getGreen()*255), (int)(c.getBlue()*255), size*0.22));
		return lb;
	}

	//-------------------------------------------------------------------
	static Color colorFor(String world) {
		int hash = world==null ? 0 : world.toLowerCase(Locale.ROOT).hashCode();
		double hue = Math.floorMod(hash, 360);
		return Color.hsb(hue, 0.50, 0.62);
	}

}
