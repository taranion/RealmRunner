package org.prelle.mudclient.jfx.gamepad;

import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;

/**
 * Compact bottom controller hint bar displayed in {@code GAMEPAD} mode.
 * Shows the currently targeted entity (for "Target & Act") alongside button glyphs.
 */
public class GamepadActionBar extends HBox {

	private final Label lbTarget = new Label();
	private final Label lbInputMode = new Label("LINE");
	private final Label lbConfirmText = new Label("Auswählen");
	private final HBox hintInput;
	private final HBox hintQuick;
	private final HBox hintMap;

	public GamepadActionBar() {
		super(12);
		setAlignment(Pos.CENTER_LEFT);
		getStyleClass().add("gamepad-action-bar");

		lbTarget.getStyleClass().add("gamepad-action-label");
		lbInputMode.getStyleClass().add("gamepad-glyph");
		Region spacer = new Region();
		HBox.setHgrow(spacer, Priority.ALWAYS);

		HBox hintConfirm = hint("A", lbConfirmText);
		hintInput = hint("X", "Eingabe");
		hintQuick = hint("Y", "Quick");
		hintMap = hint("View", "Karte");
		HBox hintMenu = hint("≡", "Menü");

		getChildren().addAll(
				lbInputMode,
				lbTarget,
				spacer,
				hintConfirm,
				hintInput,
				hintQuick,
				hintMap,
				hintMenu);
		setSessionActive(false);
	}

	/**
	 * Shows session-only hints (Input, Quick, Map, mode badge) only while a MUD session tab is active.
	 */
	public void setSessionActive(boolean active) {
		lbConfirmText.setText(active ? "Aktion" : "Auswählen");
		lbInputMode.setVisible(active);
		lbInputMode.setManaged(active);
		setNodeVisible(hintInput, active);
		setNodeVisible(hintQuick, active);
		setNodeVisible(hintMap, active);
		if (!active) {
			lbTarget.setText("");
		}
	}

	/**
	 * Updates the mode indicator between {@code CHAR} (cursor keys) and {@code LINE} (commands).
	 */
	public void setCharacterMode(boolean characterMode) {
		lbInputMode.setText(characterMode ? "CHAR" : "LINE");
	}

	public void setTargetText(String text) {
		lbTarget.setText(text != null ? text : "");
	}

	private static void setNodeVisible(HBox node, boolean visible) {
		node.setVisible(visible);
		node.setManaged(visible);
	}

	private HBox hint(String glyph, String label) {
		Label lbText = new Label(label);
		return hint(glyph, lbText);
	}

	private HBox hint(String glyph, Label lbText) {
		Label lbGlyph = new Label(glyph);
		lbGlyph.getStyleClass().add("gamepad-glyph");
		lbText.getStyleClass().add("gamepad-action-label");
		HBox pair = new HBox(5, lbGlyph, lbText);
		pair.setAlignment(Pos.CENTER_LEFT);
		return pair;
	}
}
