package org.prelle.mudclient.jfx;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.prelle.mudclient.jfx.welcome.WorldMetadataUI;
import org.prelle.realmrunner.mssp.MSSPInfo;

import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.collections.transformation.SortedList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;

/**
 * Shows all MSSP properties received for a connection in a filterable,
 * sortable {@link TableView}. HTTP(S) URLs are rendered as clickable links
 * and {@code UPTIME} values display a formatted timestamp tooltip.
 */
public class MSSPView extends BorderPane {

	private static final DateTimeFormatter UPTIME_FORMAT = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM);

	record PropertyRow(String key, List<String> values) {
		String displayValue() {
			return String.join(", ", values);
		}
	}

	private final ObservableList<PropertyRow> rows = FXCollections.observableArrayList();
	private final FilteredList<PropertyRow> filtered = new FilteredList<>(rows, _ -> true);
	private final TableView<PropertyRow> table = new TableView<>();
	private final Label lbCount = new Label();
	private final TextField tfFilter = new TextField();

	//-------------------------------------------------------------------
	public MSSPView() {
		getStyleClass().add("mssp-view");
		initComponents();
		initLayout();
		initInteractivity();
	}

	//-------------------------------------------------------------------
	private void initComponents() {
		tfFilter.setPromptText("Filter properties ...");
		tfFilter.setPrefColumnCount(20);

		TableColumn<PropertyRow, String> colKey = new TableColumn<>("Property");
		colKey.setCellValueFactory(cdf -> new ReadOnlyStringWrapper(cdf.getValue().key()));
		colKey.setPrefWidth(220);

		TableColumn<PropertyRow, PropertyRow> colValue = new TableColumn<>("Value");
		colValue.setCellValueFactory(cdf -> new ReadOnlyObjectWrapper<>(cdf.getValue()));
		colValue.setCellFactory(_ -> new ValueCell());
		colValue.setComparator((a, b) -> a.displayValue().compareToIgnoreCase(b.displayValue()));
		colValue.setPrefWidth(600);

		table.getColumns().addAll(List.of(colKey, colValue));
		table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
		table.setPlaceholder(new Label("No MSSP data received."));

		SortedList<PropertyRow> sorted = new SortedList<>(filtered);
		sorted.comparatorProperty().bind(table.comparatorProperty());
		table.setItems(sorted);
		table.getSortOrder().add(colKey);
	}

	//-------------------------------------------------------------------
	private void initLayout() {
		Region spacer = new Region();
		HBox.setHgrow(spacer, Priority.ALWAYS);
		HBox toolbar = new HBox(10, lbCount, spacer, tfFilter);
		toolbar.setAlignment(Pos.CENTER_LEFT);
		toolbar.setPadding(new Insets(8, 10, 8, 10));
		setTop(toolbar);
		setCenter(table);
	}

	//-------------------------------------------------------------------
	private void initInteractivity() {
		tfFilter.textProperty().addListener((_, _, text) -> {
			String needle = text == null ? "" : text.trim().toLowerCase(Locale.ROOT);
			filtered.setPredicate(row -> needle.isEmpty()
					|| row.key().toLowerCase(Locale.ROOT).contains(needle)
					|| row.displayValue().toLowerCase(Locale.ROOT).contains(needle));
			updateCount();
		});

		table.setOnKeyPressed(ev -> {
			if (ev.isShortcutDown() && ev.getCode() == KeyCode.C) {
				PropertyRow selected = table.getSelectionModel().getSelectedItem();
				if (selected != null) {
					ClipboardContent content = new ClipboardContent();
					content.putString(selected.key() + "=" + selected.displayValue());
					Clipboard.getSystemClipboard().setContent(content);
				}
			}
		});
	}

	//-------------------------------------------------------------------
	public void setMSSPInfo(MSSPInfo info) {
		Runnable update = () -> {
			rows.clear();
			if (info != null) {
				for (Map.Entry<String, List<String>> entry : info.raw().entrySet()) {
					rows.add(new PropertyRow(entry.getKey(), entry.getValue()));
				}
			}
			updateCount();
		};
		if (Platform.isFxApplicationThread()) {
			update.run();
		} else {
			Platform.runLater(update);
		}
	}

	//-------------------------------------------------------------------
	private void updateCount() {
		int total = rows.size();
		int shown = filtered.size();
		if (total == shown) {
			lbCount.setText(total + (total == 1 ? " property" : " properties"));
		} else {
			lbCount.setText(shown + " / " + total + " properties");
		}
	}

	//-------------------------------------------------------------------
	private static final class ValueCell extends TableCell<PropertyRow, PropertyRow> {
		@Override
		protected void updateItem(PropertyRow item, boolean empty) {
			super.updateItem(item, empty);
			setTooltip(null);
			if (empty || item == null) {
				setText(null);
				setGraphic(null);
				return;
			}
			String display = item.displayValue();
			if (item.values().size() == 1 && WorldMetadataUI.isHttpUrl(display)) {
				Hyperlink link = new Hyperlink(display);
				link.setOnAction(_ -> WorldMetadataUI.openExternal(display));
				setText(null);
				setGraphic(link);
				return;
			}
			setGraphic(null);
			setText(display);
			if ("UPTIME".equals(item.key()) && item.values().size() == 1) {
				try {
					long epoch = Long.parseLong(display.trim());
					if (epoch > 0) {
						String formatted = Instant.ofEpochSecond(epoch)
								.atZone(ZoneId.systemDefault())
								.format(UPTIME_FORMAT);
						setTooltip(new Tooltip(formatted));
					}
				} catch (NumberFormatException ignored) {
				}
			}
		}
	}
}
