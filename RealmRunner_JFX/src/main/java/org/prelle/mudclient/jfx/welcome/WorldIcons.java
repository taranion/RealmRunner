package org.prelle.mudclient.jfx.welcome;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

import org.prelle.realmrunner.network.DataFileManager;

import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;

/**
 * Pictures for worlds. Every world gets a slot of the same size: its icon
 * if there is one in the world directory, otherwise a monogram - so names
 * always line up.
 */
public final class WorldIcons {

	//-------------------------------------------------------------------
	private WorldIcons() {
	}

	//-------------------------------------------------------------------
	/**
	 * @return The icon of the world (icon.png or icon.jpg in its directory), or NULL
	 */
	public static Image loadIcon(String world) {
		return loadImage(world, "icon");
	}

	//-------------------------------------------------------------------
	/**
	 * @return A wide picture for the hero banner (banner.png or banner.jpg), or NULL
	 */
	public static Image loadBanner(String world) {
		return loadImage(world, "banner");
	}

	//-------------------------------------------------------------------
	private static Image loadImage(String world, String baseName) {
		try {
			Path dir = DataFileManager.getWorldDir(world);
			for (String ext : new String[] {"png", "jpg", "jpeg"}) {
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
			slot.getChildren().add(monogram(world, size));
		}
		return slot;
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
