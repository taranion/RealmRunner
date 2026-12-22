package org.prelle.mudclient.jfx.welcome;

import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

import org.prelle.mudclient.jfx.shell.OverlayHost;

import com.graphicmud.Localization;

import atlantafx.base.theme.Styles;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.shape.SVGPath;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;

/**
 * A window with every world the user knows - played or configured -
 * most recently played first.
 */
@SuppressWarnings("deprecation")
public class AllWorldsWindow extends Stage {

	public static final String GEAR_SVG =
			"M19.14 12.94c.04-.31.06-.63.06-.94s-.02-.63-.06-.94l2.03-1.58a.5.5 0 0 0 .12-.64l-1.92-3.32a.5.5 0 0 0-.6-.22l-2.39.96a7.05 7.05 0 0 0-1.62-.94l-.36-2.54a.5.5 0 0 0-.5-.42h-3.84a.5.5 0 0 0-.5.42l-.36 2.54a7.05 7.05 0 0 0-1.62.94l-2.39-.96a.5.5 0 0 0-.6.22L2.71 8.84a.5.5 0 0 0 .12.64l2.03 1.58c-.04.31-.06.63-.06.94s.02.63.06.94l-2.03 1.58a.5.5 0 0 0-.12.64l1.92 3.32a.5.5 0 0 0 .6.22l2.39-.96c.5.39 1.05.71 1.62.94l.36 2.54a.5.5 0 0 0 .5.42h3.84a.5.5 0 0 0 .5-.42l.36-2.54a7.05 7.05 0 0 0 1.62-.94l2.39.96a.5.5 0 0 0 .6-.22l1.92-3.32a.5.5 0 0 0-.12-.64l-2.03-1.58zM12 15.5A3.5 3.5 0 1 1 12 8.5a3.5 3.5 0 0 1 0 7z";

	private final ObservableList<KnownWorld> allWorlds;
	private Button btnRescan;
	private Label lbScanStatus;

	//-------------------------------------------------------------------
	/**
	 * Opens the worlds list as an in-scene overlay when {@code overlayHost} is provided
	 * (Gamepad mode), or as a classic OS {@link Stage} on desktop.
	 */
	public static AllWorldsWindow showDialog(
			Window owner,
			OverlayHost overlayHost,
			List<KnownWorld> worlds,
			Consumer<KnownWorld> onConnect,
			Runnable onRescan,
			Consumer<KnownWorld> onSettings,
			Runnable onClosed) {
		if (overlayHost != null) {
			AllWorldsWindow holder = new AllWorldsWindow(worlds);
			VBox content = holder.buildContent(onConnect, onRescan, onSettings, overlayHost::closeTopOverlay);
			content.setPrefWidth(760);
			content.setPrefHeight(600);
			content.getStyleClass().add("gamepad-drawer");
			content.setOnKeyPressed(ev -> {
				if (ev.getCode() == KeyCode.ESCAPE) {
					overlayHost.closeTopOverlay();
					ev.consume();
				}
			});
			overlayHost.showOverlay(content, onClosed);
			return holder;
		}
		AllWorldsWindow win = new AllWorldsWindow(owner, worlds, onConnect, onRescan, onSettings);
		if (onClosed != null) {
			win.setOnHidden(_ -> onClosed.run());
		}
		win.show();
		return win;
	}

	//-------------------------------------------------------------------
	private AllWorldsWindow(List<KnownWorld> worlds) {
		this.allWorlds = FXCollections.observableArrayList(worlds);
	}

	//-------------------------------------------------------------------
	/**
	 * @param owner     Window to take the theme from
	 * @param worlds    Worlds to show
	 * @param onConnect Called (after the window closed) for the chosen world
	 */
	public AllWorldsWindow(Window owner, List<KnownWorld> worlds, Consumer<KnownWorld> onConnect) {
		this(owner, worlds, onConnect, null, null);
	}

	//-------------------------------------------------------------------
	/**
	 * @param owner     Window to take the theme from
	 * @param worlds    Worlds to show
	 * @param onConnect Called (after the window closed) for the chosen world
	 * @param onRescan  Optional action triggered by the Rescan button
	 */
	public AllWorldsWindow(Window owner, List<KnownWorld> worlds, Consumer<KnownWorld> onConnect, Runnable onRescan) {
		this(owner, worlds, onConnect, onRescan, null);
	}

	//-------------------------------------------------------------------
	/**
	 * @param owner      Window to take the theme from
	 * @param worlds     Worlds to show
	 * @param onConnect  Called (after the window closed) for the chosen world
	 * @param onRescan   Optional action triggered by the Rescan button
	 * @param onSettings Optional action triggered by a row's Settings button
	 */
	public AllWorldsWindow(Window owner, List<KnownWorld> worlds, Consumer<KnownWorld> onConnect,
			Runnable onRescan, Consumer<KnownWorld> onSettings) {
		initOwner(owner);
		initModality(Modality.WINDOW_MODAL);
		setTitle(Localization.getString("allworlds.title"));

		allWorlds = FXCollections.observableArrayList(worlds);
		VBox content = buildContent(onConnect, onRescan, onSettings, this::close);
		content.getStyleClass().add("app-layout");

		Scene scene = new Scene(content, 720, 720);
		WorldSettingsDialog.applyTheme(scene, content, owner);
		scene.setOnKeyPressed(ev -> { if (ev.getCode()==KeyCode.ESCAPE) close(); });
		setScene(scene);
	}

	//-------------------------------------------------------------------
	private VBox buildContent(
			Consumer<KnownWorld> onConnect,
			Runnable onRescan,
			Consumer<KnownWorld> onSettings,
			Runnable closeAction) {
		Label lbTitle = new Label(Localization.getString("allworlds.title"));
		lbTitle.getStyleClass().add(Styles.TITLE_3);
		lbScanStatus = new Label();
		lbScanStatus.getStyleClass().add("rescan-status");
		lbScanStatus.setVisible(false);
		lbScanStatus.setManaged(false);
		VBox titleBox = new VBox(2, lbTitle, lbScanStatus);

		btnRescan = new Button(Localization.getString("button.rescan"));
		btnRescan.getStyleClass().addAll(Styles.BUTTON_OUTLINED, Styles.SMALL);
		btnRescan.setTooltip(new Tooltip(Localization.getString("rescan.tooltip")));
		btnRescan.setVisible(onRescan != null);
		btnRescan.setManaged(onRescan != null);
		if (onRescan != null) {
			btnRescan.setOnAction(_ -> onRescan.run());
		}

		TextField tfFilter = new TextField();
		tfFilter.setPromptText(Localization.getString("prompt.filter"));
		Region spacer = new Region();
		HBox.setHgrow(spacer, Priority.ALWAYS);
		HBox header = new HBox(12, titleBox, spacer, btnRescan, tfFilter);
		header.setAlignment(Pos.CENTER_LEFT);

		FilteredList<KnownWorld> filtered = new FilteredList<>(allWorlds, _ -> true);
		ListView<KnownWorld> list = new ListView<>(filtered);
		list.setCellFactory(_ -> new KnownWorldCell(onSettings));
		VBox.setVgrow(list, Priority.ALWAYS);
		tfFilter.textProperty().addListener((_, _, text) -> {
			String needle = text==null ? "" : text.trim().toLowerCase(Locale.ROOT);
			filtered.setPredicate(w -> needle.isEmpty()
					|| w.name().toLowerCase(Locale.ROOT).contains(needle)
					|| w.address().toLowerCase(Locale.ROOT).contains(needle)
					|| (w.isMuddown() && "muddown".contains(needle))
					|| (w.genre() != null && w.genre().toLowerCase(Locale.ROOT).contains(needle))
					|| (w.language() != null && w.language().toLowerCase(Locale.ROOT).contains(needle)));
		});

		Runnable choose = () -> {
			KnownWorld w = list.getSelectionModel().getSelectedItem();
			if (w==null) return;
			closeAction.run();
			onConnect.accept(w);
		};
		list.setOnMouseClicked(ev -> {
			if (ev.getButton()==MouseButton.PRIMARY && ev.getClickCount()==2) choose.run();
		});
		list.setOnKeyPressed(ev -> {
			if (ev.getCode()==KeyCode.ENTER) choose.run();
		});

		Label lbHint = new Label(Localization.getString("allworlds.hint"));
		lbHint.getStyleClass().addAll(Styles.TEXT_MUTED, Styles.TEXT_SMALL);

		VBox content = new VBox(12, header, list, lbHint);
		content.setPadding(new Insets(20));
		return content;
	}

	//-------------------------------------------------------------------
	public static Button createSettingsButton(Runnable action) {
		SVGPath gear = new SVGPath();
		gear.setContent(GEAR_SVG);
		gear.setScaleX(0.7);
		gear.setScaleY(0.7);
		gear.getStyleClass().add("rr-icon-svg");

		Button btn = new Button();
		btn.setGraphic(gear);
		btn.setTooltip(new Tooltip(Localization.getString("button.settings.tooltip")));
		btn.setAccessibleText(Localization.getString("button.settings.tooltip"));
		btn.getStyleClass().addAll(Styles.FLAT, "rr-icon-button", "rr-settings-button");
		btn.setFocusTraversable(false);
		btn.addEventFilter(MouseEvent.MOUSE_CLICKED, MouseEvent::consume);
		btn.addEventFilter(KeyEvent.KEY_PRESSED, ev -> {
			if (ev.getCode() == KeyCode.ENTER || ev.getCode() == KeyCode.SPACE) {
				ev.consume();
				action.run();
			}
		});
		btn.setOnAction(ev -> {
			ev.consume();
			action.run();
		});
		return btn;
	}

	//-------------------------------------------------------------------
	public void updateWorlds(List<KnownWorld> worlds) {
		allWorlds.setAll(worlds);
	}

	//-------------------------------------------------------------------
	public void setScanState(boolean running, String statusText) {
		btnRescan.setDisable(running);
		boolean show = statusText != null && !statusText.isBlank();
		lbScanStatus.setText(show ? statusText : "");
		lbScanStatus.setVisible(show);
		lbScanStatus.setManaged(show);
	}

	//-------------------------------------------------------------------
	private static class KnownWorldCell extends ListCell<KnownWorld> {
		private final Consumer<KnownWorld> onSettings;

		KnownWorldCell(Consumer<KnownWorld> onSettings) {
			this.onSettings = onSettings;
		}

		@Override
		protected void updateItem(KnownWorld item, boolean empty) {
			super.updateItem(item, empty);
			setText(null);
			if (empty || item==null) {
				setGraphic(null);
				return;
			}
			Label lbName = new Label(item.name());
			lbName.getStyleClass().add("tile-name");
			Label lbAddr = new Label(item.address());
			lbAddr.getStyleClass().add("tile-meta");
			VBox details = new VBox(2, lbName, lbAddr);
			Node meta = WorldMetadataUI.createBadgesAndLinks(item);
			if (meta != null) details.getChildren().add(meta);

			Label lbPlayed = new Label(item.lastPlayedText()
					+ (item.timesPlayed()>1 ? " · "+item.timesPlayed()+"×" : ""));
			lbPlayed.getStyleClass().add("tile-meta");
			Region spacer = new Region();
			HBox.setHgrow(spacer, Priority.ALWAYS);
			HBox row = new HBox(12, WorldIcons.slot(item.name(), item.mssp(), 40), details, spacer, lbPlayed);
			if (onSettings != null) {
				row.getChildren().add(createSettingsButton(() -> onSettings.accept(item)));
			}
			row.setAlignment(Pos.CENTER_LEFT);
			setGraphic(row);
		}
	}

}
