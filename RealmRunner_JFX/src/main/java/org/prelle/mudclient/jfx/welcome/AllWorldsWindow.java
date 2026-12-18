package org.prelle.mudclient.jfx.welcome;

import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

import com.graphicmud.Localization;

import atlantafx.base.theme.Styles;
import javafx.collections.FXCollections;
import javafx.collections.transformation.FilteredList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;

/**
 * A window with every world the user knows - played or configured -
 * most recently played first.
 */
@SuppressWarnings("deprecation")
public class AllWorldsWindow extends Stage {

	//-------------------------------------------------------------------
	/**
	 * @param owner     Window to take the theme from
	 * @param worlds    Worlds to show
	 * @param onConnect Called (after the window closed) for the chosen world
	 */
	public AllWorldsWindow(Window owner, List<KnownWorld> worlds, Consumer<KnownWorld> onConnect) {
		initOwner(owner);
		initModality(Modality.WINDOW_MODAL);
		setTitle(Localization.getString("allworlds.title"));

		Label lbTitle = new Label(Localization.getString("allworlds.title"));
		lbTitle.getStyleClass().add(Styles.TITLE_3);
		TextField tfFilter = new TextField();
		tfFilter.setPromptText(Localization.getString("prompt.filter"));
		Region spacer = new Region();
		HBox.setHgrow(spacer, Priority.ALWAYS);
		HBox header = new HBox(12, lbTitle, spacer, tfFilter);
		header.setAlignment(Pos.CENTER_LEFT);

		FilteredList<KnownWorld> filtered = new FilteredList<>(FXCollections.observableArrayList(worlds), _ -> true);
		ListView<KnownWorld> list = new ListView<>(filtered);
		list.setCellFactory(_ -> new KnownWorldCell());
		VBox.setVgrow(list, Priority.ALWAYS);
		tfFilter.textProperty().addListener((_, _, text) -> {
			String needle = text==null ? "" : text.trim().toLowerCase(Locale.ROOT);
			filtered.setPredicate(w -> needle.isEmpty()
					|| w.name().toLowerCase(Locale.ROOT).contains(needle)
					|| w.address().toLowerCase(Locale.ROOT).contains(needle));
		});

		Runnable choose = () -> {
			KnownWorld w = list.getSelectionModel().getSelectedItem();
			if (w==null) return;
			close();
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
		content.getStyleClass().add("app-layout");

		Scene scene = new Scene(content, 640, 720);
		// Same look as the main window
		if (owner!=null && owner.getScene()!=null) {
			Scene main = owner.getScene();
			scene.getStylesheets().setAll(main.getStylesheets());
			if (main.getRoot()!=null) {
				main.getRoot().getStyleClass().stream()
					.filter(s -> s.startsWith("theme-"))
					.forEach(content.getStyleClass()::add);
			}
			scene.getPreferences().setColorScheme(main.getPreferences().getColorScheme());
		}
		scene.setOnKeyPressed(ev -> { if (ev.getCode()==KeyCode.ESCAPE) close(); });
		setScene(scene);
	}

	//-------------------------------------------------------------------
	private static class KnownWorldCell extends ListCell<KnownWorld> {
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
			Label lbPlayed = new Label(item.lastPlayedText()
					+ (item.timesPlayed()>1 ? " · "+item.timesPlayed()+"×" : ""));
			lbPlayed.getStyleClass().add("tile-meta");
			Region spacer = new Region();
			HBox.setHgrow(spacer, Priority.ALWAYS);
			HBox row = new HBox(12, WorldIcons.slot(item.name(), 36), new VBox(2, lbName, lbAddr), spacer, lbPlayed);
			row.setAlignment(Pos.CENTER_LEFT);
			setGraphic(row);
		}
	}

}
