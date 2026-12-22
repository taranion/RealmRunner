package org.prelle.mudclient.jfx.gamepad;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;

/**
 * Compact bottom controller hint bar displayed in {@code GAMEPAD} mode.
 *
 * <p>During active sessions it also hosts a selectable quick-action bar
 * navigated with the right analog stick ({@code QUICK_PREV} / {@code QUICK_NEXT})
 * and confirmed with button {@code A}.
 */
public class GamepadActionBar extends HBox {

	public record QuickItem(String label, String command) {
	}

	public static final List<QuickItem> DEFAULT_QUICK_ITEMS = List.of(
			new QuickItem("Look", "look"),
			new QuickItem("Inv", "inv"),
			new QuickItem("Eq", "eq"),
			new QuickItem("Score", "score"),
			new QuickItem("Map", "map"),
			new QuickItem("Rest", "rest"));

	private final Label lbTarget = new Label();
	private final Label lbInputMode = new Label("LINE");
	private final Label lbConfirmText = new Label("Auswählen");
	private final HBox quickBarBox = new HBox(4);
	private final List<QuickItem> quickItems = new ArrayList<>(DEFAULT_QUICK_ITEMS);
	private final List<Label> quickPills = new ArrayList<>();
	private int selectedQuickIndex = 0;
	private Consumer<String> onQuickAction;

	private final HBox hintInput;
	private final HBox hintQuick;
	private final HBox hintMap;

	public GamepadActionBar() {
		super(10);
		setAlignment(Pos.CENTER_LEFT);
		getStyleClass().add("gamepad-action-bar");

		lbTarget.getStyleClass().add("gamepad-action-label");
		lbInputMode.getStyleClass().add("gamepad-glyph");

		quickBarBox.setAlignment(Pos.CENTER_LEFT);
		rebuildQuickPills();

		Region spacer = new Region();
		HBox.setHgrow(spacer, Priority.ALWAYS);

		HBox hintConfirm = hint("A", lbConfirmText);
		hintInput = hint("X", "Eingabe");
		hintQuick = hint("Y", "Quick");
		hintMap = hint("View", "Karte");
		HBox hintMenu = hint("≡", "Menü");

		getChildren().addAll(
				lbInputMode,
				quickBarBox,
				lbTarget,
				spacer,
				hintConfirm,
				hintInput,
				hintQuick,
				hintMap,
				hintMenu);
		setSessionActive(false);
	}

	public void setOnQuickAction(Consumer<String> onQuickAction) {
		this.onQuickAction = onQuickAction;
	}

	private void rebuildQuickPills() {
		quickBarBox.getChildren().clear();
		quickPills.clear();
		for (int i = 0; i < quickItems.size(); i++) {
			QuickItem item = quickItems.get(i);
			Label pill = new Label(item.label());
			pill.getStyleClass().add("gamepad-quick-pill");
			int idx = i;
			pill.setOnMouseClicked(_ -> {
				selectedQuickIndex = idx;
				updateQuickPillSelection();
				triggerSelectedQuickAction();
			});
			quickPills.add(pill);
			quickBarBox.getChildren().add(pill);
		}
		updateQuickPillSelection();
	}

	private void updateQuickPillSelection() {
		for (int i = 0; i < quickPills.size(); i++) {
			Label pill = quickPills.get(i);
			if (i == selectedQuickIndex) {
				if (!pill.getStyleClass().contains("gamepad-quick-pill-selected")) {
					pill.getStyleClass().add("gamepad-quick-pill-selected");
				}
			} else {
				pill.getStyleClass().remove("gamepad-quick-pill-selected");
			}
		}
	}

	public void selectNextQuickAction() {
		if (quickItems.isEmpty()) return;
		selectedQuickIndex = (selectedQuickIndex + 1) % quickItems.size();
		updateQuickPillSelection();
	}

	public void selectPreviousQuickAction() {
		if (quickItems.isEmpty()) return;
		selectedQuickIndex = (selectedQuickIndex - 1 + quickItems.size()) % quickItems.size();
		updateQuickPillSelection();
	}

	public String getSelectedQuickCommand() {
		if (quickItems.isEmpty() || selectedQuickIndex < 0 || selectedQuickIndex >= quickItems.size()) {
			return null;
		}
		return quickItems.get(selectedQuickIndex).command();
	}

	public boolean triggerSelectedQuickAction() {
		String cmd = getSelectedQuickCommand();
		if (cmd == null || cmd.isBlank() || onQuickAction == null) {
			return false;
		}
		onQuickAction.accept(cmd);
		return true;
	}

	/**
	 * Shows session-only hints (quickbar, Input, Quick, Map, mode badge) only while a MUD session tab is active.
	 */
	public void setSessionActive(boolean active) {
		lbConfirmText.setText(active ? "Aktion" : "Auswählen");
		lbInputMode.setVisible(active);
		lbInputMode.setManaged(active);
		quickBarBox.setVisible(active);
		quickBarBox.setManaged(active);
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
