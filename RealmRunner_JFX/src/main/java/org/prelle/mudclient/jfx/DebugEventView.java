package org.prelle.mudclient.jfx;

import java.time.format.DateTimeFormatter;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import org.prelle.realmrunner.debug.PipeEventFormatter;
import org.prelle.realmrunner.debug.PipeEventRecorder;
import org.prelle.realmrunner.debug.PipeEventRecorder.Entry;

import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.scene.Cursor;
import javafx.scene.control.CheckBox;
import javafx.scene.control.IndexedCell;
import javafx.scene.control.Label;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.skin.VirtualFlow;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/**
 * Shows the last events recorded by a {@link PipeEventRecorder}: a table
 * with one line per event. The content cell of each event can be expanded
 * to show its complete, copyable details (e.g. formatted GMCP JSON).
 * <p>
 * The view only updates while it is showing. It keeps its scroll position,
 * or follows new events if it was scrolled to the end.
 */
public class DebugEventView extends BorderPane {

	private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss.SSS");
	private static final String MONOSPACE = "-fx-font-family: monospace;";

	/** Scroll position: following the newest events, or showing a certain event at the top */
	private record ScrollState(boolean atBottom, Entry firstVisible) {}

	private final ObservableList<Entry> items = FXCollections.observableArrayList();
	private final TableView<Entry> table = new TableView<>(items);
	/** Numbers of the entries whose content cell is expanded */
	private final Set<Long> expanded = new HashSet<>();
	private final CheckBox cbText = new CheckBox("Show text events");

	/** TRUE while an update is waiting for the FX thread */
	private final AtomicBoolean refreshPending = new AtomicBoolean();
	private PipeEventRecorder recorder;
	private boolean showing;
	/** Scroll position when the view was hidden */
	private ScrollState hiddenState;
	/** Number of the newest entry shown */
	private long lastNumber;

	//-------------------------------------------------------------------
	public DebugEventView() {
		initComponents();
		initLayout();
		initInteractivity();
	}

	//-------------------------------------------------------------------
	private void initComponents() {
		TableColumn<Entry, String> colTime = new TableColumn<>("Time");
		colTime.setCellValueFactory(cdf -> new ReadOnlyStringWrapper(cdf.getValue().time().format(TIME)));
		colTime.setPrefWidth(110);
		colTime.setSortable(false);

		TableColumn<Entry, String> colType = new TableColumn<>("Type");
		colType.setCellValueFactory(cdf -> new ReadOnlyStringWrapper(PipeEventFormatter.type(cdf.getValue().event())));
		colType.setPrefWidth(190);
		colType.setSortable(false);

		TableColumn<Entry, Entry> colContent = new TableColumn<>("Content");
		colContent.setCellValueFactory(cdf -> new ReadOnlyObjectWrapper<>(cdf.getValue()));
		colContent.setCellFactory(_ -> new ContentCell());
		colContent.setPrefWidth(900);
		colContent.setSortable(false);

		table.getColumns().addAll(List.of(colTime, colType, colContent));
		table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
		table.setPlaceholder(new Label("No events received yet"));
		table.setStyle(MONOSPACE);
	}

	//-------------------------------------------------------------------
	private void initLayout() {
		Label hint = new Label("Click \u25B8 or press Space to expand an event");
		HBox toolbar = new HBox(20, cbText, hint);
		toolbar.setPadding(new Insets(6, 8, 6, 8));

		setTop(toolbar);
		setCenter(table);
	}

	//-------------------------------------------------------------------
	private void initInteractivity() {
		// Space or Enter expands/collapses the selected event
		table.setOnKeyPressed(ev -> {
			if (ev.getCode() == KeyCode.SPACE || ev.getCode() == KeyCode.ENTER) {
				Entry selected = table.getSelectionModel().getSelectedItem();
				if (selected != null) {
					toggleExpanded(selected);
					ev.consume();
				}
			}
		});
		cbText.selectedProperty().addListener( (_, _, show) -> {
			if (recorder != null) {
				recorder.setFilter(show ? PipeEventRecorder.ALL : PipeEventRecorder.WITHOUT_TEXT);
			}
		});
	}

	//-------------------------------------------------------------------
	/**
	 * @param recorder Recorder of the session to show
	 */
	public void setRecorder(PipeEventRecorder recorder) {
		if (this.recorder != null) {
			this.recorder.setListener(null);
		}
		this.recorder = recorder;
		items.clear();
		expanded.clear();
		lastNumber = 0;
		if (recorder != null) {
			recorder.setFilter(cbText.isSelected() ? PipeEventRecorder.ALL : PipeEventRecorder.WITHOUT_TEXT);
			recorder.setListener(this::scheduleRefresh);
			scheduleRefresh();
		}
	}

	//-------------------------------------------------------------------
	/**
	 * Tell the view whether it is visible (e.g. its tab is selected).
	 * Hidden views don't update, but remember their scroll position.
	 */
	public void setShowing(boolean show) {
		if (show == showing)
			return;
		if (!show) {
			hiddenState = captureScrollState();
			showing = false;
		} else {
			showing = true;
			refresh(hiddenState != null ? hiddenState : captureScrollState());
			hiddenState = null;
		}
	}

	//-------------------------------------------------------------------
	/**
	 * May be called from any thread. Collapses many events into one update.
	 */
	private void scheduleRefresh() {
		if (refreshPending.compareAndSet(false, true)) {
			Platform.runLater(() -> {
				refreshPending.set(false);
				if (showing) {
					refresh(captureScrollState());
				}
			});
		}
	}

	//-------------------------------------------------------------------
	/**
	 * Bring the table in sync with the recorder: remove entries the recorder
	 * dropped, append new ones - then restore the scroll position.
	 */
	private void refresh(ScrollState state) {
		if (recorder == null)
			return;
		List<Entry> current = recorder.getEntries();
		Set<Long> kept = new HashSet<>();
		for (Entry entry : current) {
			kept.add(entry.number());
		}
		items.removeIf(entry -> !kept.contains(entry.number()));
		expanded.retainAll(kept);
		for (Entry entry : current) {
			if (entry.number() > lastNumber) {
				items.add(entry);
				lastNumber = entry.number();
			}
		}
		restoreScrollState(state);
	}

	//-------------------------------------------------------------------
	private VirtualFlow<?> getFlow() {
		return (table.lookup(".virtual-flow") instanceof VirtualFlow<?> flow) ? flow : null;
	}

	//-------------------------------------------------------------------
	private ScrollState captureScrollState() {
		VirtualFlow<?> flow = getFlow();
		if (flow == null || items.isEmpty()) {
			return new ScrollState(true, null);
		}
		IndexedCell<?> first = flow.getFirstVisibleCell();
		IndexedCell<?> last = flow.getLastVisibleCell();
		boolean atBottom = (last == null) || last.getIndex() >= items.size() - 1;
		Entry firstEntry = null;
		if (first != null && first.getIndex() >= 0 && first.getIndex() < items.size()) {
			firstEntry = items.get(first.getIndex());
		}
		return new ScrollState(atBottom, firstEntry);
	}

	//-------------------------------------------------------------------
	private void restoreScrollState(ScrollState state) {
		if (items.isEmpty())
			return;
		if (state == null || state.atBottom()) {
			table.scrollTo(items.size() - 1);
			return;
		}
		int index = (state.firstVisible() != null) ? items.indexOf(state.firstVisible()) : -1;
		// The first visible entry may have been dropped - then show the oldest one
		table.scrollTo(Math.max(index, 0));
	}

	//-------------------------------------------------------------------
	private void toggleExpanded(Entry entry) {
		if (!expanded.remove(entry.number())) {
			expanded.add(entry.number());
		}
		// Re-create the cells, so the row heights are recalculated
		table.refresh();
	}

	//-------------------------------------------------------------------
	//-------------------------------------------------------------------
	/**
	 * Content of an event: a one line summary, that can be expanded to
	 * the complete details in a read-only text area for copying.
	 */
	private class ContentCell extends TableCell<Entry, Entry> {

		/** Longest expanded text area, in lines - longer details scroll */
		private static final int MAX_ROWS = 30;

		private final Label toggle = new Label();
		private final Label summary = new Label();
		private final HBox header = new HBox(6, toggle, summary);
		private final TextArea details = new TextArea();
		private final VBox content = new VBox(4, header);

		//-------------------------------------------------------------------
		ContentCell() {
			toggle.setMinWidth(Region.USE_PREF_SIZE);
			toggle.setCursor(Cursor.HAND);
			summary.setMaxWidth(Double.MAX_VALUE);
			summary.setTextOverrun(OverrunStyle.ELLIPSIS);
			HBox.setHgrow(summary, Priority.ALWAYS);
			details.setEditable(false);
			details.setWrapText(true);
			details.setStyle(MONOSPACE);

			toggle.setOnMouseClicked(ev -> {
				if (getItem() != null) toggleExpanded(getItem());
				ev.consume();
			});
			// Double click on the summary also toggles
			header.setOnMouseClicked(ev -> {
				if (ev.getButton() == MouseButton.PRIMARY && ev.getClickCount() == 2 && getItem() != null) {
					toggleExpanded(getItem());
				}
			});
			setText(null);
		}

		//-------------------------------------------------------------------
		@Override
		protected void updateItem(Entry entry, boolean empty) {
			super.updateItem(entry, empty);
			if (empty || entry == null) {
				setGraphic(null);
				return;
			}
			boolean open = expanded.contains(entry.number());
			toggle.setText(open ? "\u25BE" : "\u25B8");
			summary.setText(PipeEventFormatter.summary(entry.event()));
			if (open) {
				String text = PipeEventFormatter.details(entry.event());
				details.setText(text);
				details.setPrefRowCount(Math.min(MAX_ROWS, (int) text.lines().count() + 1));
				content.getChildren().setAll(header, details);
			} else {
				content.getChildren().setAll(header);
			}
			setGraphic(content);
		}
	}

}
