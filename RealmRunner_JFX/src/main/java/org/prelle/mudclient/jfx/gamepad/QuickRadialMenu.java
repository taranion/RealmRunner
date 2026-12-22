package org.prelle.mudclient.jfx.gamepad;

import java.util.List;
import java.util.function.Consumer;

import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.VBox;

/**
 * In-scene quick command overlay (mapped to button {@code Y} / {@code F9}).
 */
public class QuickRadialMenu extends VBox {

	public record QuickEntry(String label, String command) {
	}

	public static final List<QuickEntry> DEFAULT_ENTRIES = List.of(
			new QuickEntry("Look", "look"),
			new QuickEntry("Inventory", "inv"),
			new QuickEntry("Equipment", "eq"),
			new QuickEntry("Score", "score"),
			new QuickEntry("Who", "who"),
			new QuickEntry("Map", "map"),
			new QuickEntry("Rest", "rest"),
			new QuickEntry("Help", "help"));

	public QuickRadialMenu(List<QuickEntry> entries, Consumer<String> onCommand, Runnable onClose) {
		super(12);
		setAlignment(Pos.CENTER);
		getStyleClass().add("gamepad-quick-grid");

		Label title = new Label("Quick Commands");
		title.getStyleClass().add("gamepad-drawer-title");

		GridPane grid = new GridPane();
		grid.setHgap(10);
		grid.setVgap(10);
		grid.setAlignment(Pos.CENTER);

		List<QuickEntry> items = (entries == null || entries.isEmpty()) ? DEFAULT_ENTRIES : entries;
		int cols = 4;
		for (int i = 0; i < items.size(); i++) {
			QuickEntry entry = items.get(i);
			Button btn = new Button(entry.label());
			btn.getStyleClass().add("gamepad-quick-item");
			btn.setOnAction(_ -> {
				if (onClose != null) {
					onClose.run();
				}
				if (onCommand != null) {
					onCommand.accept(entry.command());
				}
			});
			grid.add(btn, i % cols, i / cols);
		}

		Label hint = new Label("[A] Ausführen   [B / ESC] Schließen");
		hint.getStyleClass().add("gamepad-hint-label");

		getChildren().addAll(title, grid, hint);
	}
}
