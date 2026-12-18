package org.prelle.mudclient.jfx.welcome;

import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import org.prelle.realmrunner.directory.MudDirectory;
import org.prelle.realmrunner.directory.MudDirectory.SourceStatus;
import org.prelle.realmrunner.directory.MudListing;
import org.prelle.realmrunner.directory.MudRating;

import com.graphicmud.Localization;

import atlantafx.base.theme.Styles;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/**
 * "Find a new MUD": the merged and rated result of all
 * {@link org.prelle.realmrunner.directory.MudDirectorySource}s.
 */
@SuppressWarnings("deprecation")
public class MudFinderPane extends VBox {

	/** Telnet options worth showing as a badge - the others go to the tooltip */
	private final static List<String> KEY_OPTIONS = List.of("GMCP", "MSDP", "MXP", "MSSP", "MCCP2", "MCCP3", "CHARSET", "NAWS", "MSP", "LINEMODE");

	private final ObservableList<MudListing> all = FXCollections.observableArrayList();
	private final FilteredList<MudListing> filtered = new FilteredList<>(all, _ -> true);
	private final Label lbStatus = new Label();
	private final TextField tfFilter = new TextField();
	private final CheckBox cbGmcp = new CheckBox(Localization.getString("finder.gmcpOnly"));
	private final ListView<MudListing> lvMuds = new ListView<>(filtered);
	private final Consumer<MudListing> onSelect;
	private final Consumer<MudListing> onConnect;
	/** All scores, ascending - for ranking a server among the others */
	private int[] sortedScores = new int[0];

	//-------------------------------------------------------------------
	/**
	 * @param onSelect  Called when an entry is selected (e.g. fill the connect fields)
	 * @param onConnect Called when the user wants to connect to an entry
	 */
	public MudFinderPane(Consumer<MudListing> onSelect, Consumer<MudListing> onConnect) {
		super(10);
		this.onSelect = onSelect;
		this.onConnect = onConnect;
		getStyleClass().add("mud-finder");
		initComponents();
		initLayout();
		initInteractivity();
		load();
	}

	//-------------------------------------------------------------------
	private void initComponents() {
		tfFilter.setPromptText(Localization.getString("prompt.filter"));
		tfFilter.setPrefColumnCount(16);
		lbStatus.getStyleClass().addAll(Styles.TEXT_MUTED);
		lbStatus.setText(Localization.getString("finder.loading"));
		lvMuds.setCellFactory(_ -> new MudListingCell());
		lvMuds.getStyleClass().add("directory-list");
		lvMuds.setPrefHeight(440);
		lvMuds.setMinHeight(220);
		lvMuds.setPlaceholder(new Label(Localization.getString("finder.empty")));
	}

	//-------------------------------------------------------------------
	private void initLayout() {
		Label lbTitle = new Label(Localization.getString("heading.find"));
		lbTitle.getStyleClass().add(Styles.TITLE_3);
		VBox titleBox = new VBox(2, lbTitle, lbStatus);
		Region spacer = new Region();
		HBox.setHgrow(spacer, Priority.ALWAYS);
		HBox header = new HBox(12, titleBox, spacer, cbGmcp, tfFilter);
		header.setAlignment(Pos.BOTTOM_LEFT);
		VBox.setVgrow(lvMuds, Priority.ALWAYS);
		getChildren().addAll(header, lvMuds);
	}

	//-------------------------------------------------------------------
	private void initInteractivity() {
		tfFilter.textProperty().addListener((_, _, _) -> updateFilter());
		cbGmcp.selectedProperty().addListener((_, _, _) -> updateFilter());
		lvMuds.getSelectionModel().selectedItemProperty().addListener((_, _, m) -> {
			if (m!=null && onSelect!=null) onSelect.accept(m);
		});
		lvMuds.setOnMouseClicked(ev -> {
			if (ev.getButton()==MouseButton.PRIMARY && ev.getClickCount()==2) {
				connect(lvMuds.getSelectionModel().getSelectedItem());
			}
		});
		lvMuds.setOnKeyPressed(ev -> {
			if (ev.getCode()==KeyCode.ENTER) connect(lvMuds.getSelectionModel().getSelectedItem());
		});
	}

	//-------------------------------------------------------------------
	private void updateFilter() {
		String needle = tfFilter.getText()==null ? "" : tfFilter.getText().trim().toLowerCase(Locale.ROOT);
		boolean gmcpOnly = cbGmcp.isSelected();
		filtered.setPredicate(m -> {
			if (gmcpOnly && m.supportedGmcp().isEmpty() && !m.telnetOptions().contains("GMCP")) return false;
			return needle.isEmpty()
				|| m.displayName().toLowerCase(Locale.ROOT).contains(needle)
				|| m.url().toString().toLowerCase(Locale.ROOT).contains(needle);
		});
	}

	//-------------------------------------------------------------------
	private void connect(MudListing m) {
		if (m!=null && onConnect!=null) onConnect.accept(m);
	}

	//-------------------------------------------------------------------
	/**
	 * Consult all directory sources in the background
	 */
	public void load() {
		Thread.ofVirtual().name("mud-directory").start(() -> {
			MudDirectory.Result result = MudDirectory.load();
			Platform.runLater(() -> {
				all.setAll(result.listings());
				sortedScores = result.listings().stream().mapToInt(MudListing::score).sorted().toArray();
				lbStatus.setText(statusText(result));
				lbStatus.setTooltip(new Tooltip(statusDetails(result)));
			});
		});
	}

	//-------------------------------------------------------------------
	private static String statusText(MudDirectory.Result result) {
		String sources = result.status().stream()
				.filter(s -> !s.failed())
				.map(s -> s.source().getName())
				.collect(Collectors.joining(", "));
		long failed = result.status().stream().filter(SourceStatus::failed).count();
		String text = String.format(Localization.getString("finder.status"), result.listings().size(), sources.isEmpty() ? "-" : sources);
		if (failed>0) text += " · "+String.format(Localization.getString("finder.failed"), failed);
		return text;
	}

	//-------------------------------------------------------------------
	private static String statusDetails(MudDirectory.Result result) {
		StringBuilder sb = new StringBuilder();
		for (SourceStatus s : result.status()) {
			sb.append(s.source().getName()).append(": ");
			sb.append(s.failed() ? s.error() : s.count()+" servers").append('\n');
		}
		sb.append(String.format(Localization.getString("finder.rating"), MudRating.TELNET_WEIGHT, MudRating.GMCP_WEIGHT));
		return sb.toString();
	}

	//-------------------------------------------------------------------
	/**
	 * 1 to 5 stars by rank: a server gets 5 stars if it is better than
	 * at least 80% of all known servers, 4 for 60%, and so on.
	 */
	private int stars(int score) {
		if (sortedScores.length==0) return 1;
		int below = 0;
		while (below<sortedScores.length && sortedScores[below]<score) below++;
		double percentile = (double)below / sortedScores.length;
		return Math.min(5, 1 + (int)(percentile*5));
	}

	//-------------------------------------------------------------------
	/**
	 * Name, address, rating, key features and GMCP modules of a MUD.
	 * The complete option list is in the tooltip.
	 */
	private class MudListingCell extends ListCell<MudListing> {
		private final Label lbName   = new Label();
		private final Label lbTls    = new Label(Localization.getString("finder.tls"));
		private final Label lbUrl    = new Label();
		private final Label lbRating = new Label();
		private final Button btnConnect = new Button(Localization.getString("button.connect"));
		private final FlowPane fpFeatures = new FlowPane(5, 4);
		private final FlowPane fpGmcp = new FlowPane(8, 2);
		private final VBox layout;

		MudListingCell() {
			lbName.getStyleClass().add("finder-name");
			lbTls.getStyleClass().addAll("feature-badge", "tls-badge");
			lbUrl.getStyleClass().addAll(Styles.TEXT_MUTED, Styles.TEXT_SMALL);
			lbRating.getStyleClass().add("finder-rating");
			btnConnect.getStyleClass().addAll(Styles.SMALL, Styles.ACCENT);
			btnConnect.setFocusTraversable(false);
			btnConnect.setOnAction(_ -> connect(getItem()));
			// Only offered where the user looks
			btnConnect.visibleProperty().bind(hoverProperty().or(selectedProperty()));
			Region spacer = new Region();
			HBox.setHgrow(spacer, Priority.ALWAYS);
			HBox line1 = new HBox(8, lbName, lbTls, lbUrl, spacer, lbRating, btnConnect);
			line1.setAlignment(Pos.CENTER_LEFT);
			layout = new VBox(5, line1, fpFeatures, fpGmcp);
			setPrefWidth(0);
		}

		@Override
		protected void updateItem(MudListing item, boolean empty) {
			super.updateItem(item, empty);
			setText(null);
			if (empty || item==null) {
				setGraphic(null);
				setTooltip(null);
				return;
			}
			lbName.setText(item.displayName());
			lbTls.setVisible(item.isEncrypted());
			lbTls.setManaged(item.isEncrypted());
			lbUrl.setText(item.url().toString());
			int stars = stars(item.score());
			lbRating.setText("★".repeat(stars)+"☆".repeat(5-stars));

			fpFeatures.getChildren().clear();
			for (String opt : KEY_OPTIONS) {
				if (item.telnetOptions().contains(opt)) {
					Label badge = new Label(opt.startsWith("MCCP") ? "MCCP" : opt);
					badge.getStyleClass().add("feature-badge");
					if (fpFeatures.getChildren().stream().noneMatch(n -> ((Label)n).getText().equals(badge.getText())))
						fpFeatures.getChildren().add(badge);
				}
			}
			fpFeatures.setVisible(!fpFeatures.getChildren().isEmpty());
			fpFeatures.setManaged(!fpFeatures.getChildren().isEmpty());

			fpGmcp.getChildren().clear();
			if (!item.gmcpModules().isEmpty()) {
				Label lb = new Label("GMCP");
				lb.getStyleClass().addAll(Styles.TEXT_SMALL, Styles.TEXT_MUTED);
				fpGmcp.getChildren().add(lb);
				for (String mod : item.gmcpModules()) {
					boolean ok = item.supportedGmcp().contains(mod);
					Label lbMod = new Label((ok ? "✓ " : "· ")+mod);
					lbMod.getStyleClass().addAll(Styles.TEXT_SMALL, ok ? "gmcp-supported" : "gmcp-unsupported");
					fpGmcp.getChildren().add(lbMod);
				}
			}
			fpGmcp.setVisible(!item.gmcpModules().isEmpty());
			fpGmcp.setManaged(!item.gmcpModules().isEmpty());

			StringBuilder tip = new StringBuilder();
			if (item.description()!=null) tip.append(item.description()).append("\n\n");
			tip.append("Telnet: ").append(String.join(", ", item.telnetOptions()));
			if (!item.supportedGmcp().isEmpty())
				tip.append("\nGMCP (RealmRunner): ").append(String.join(", ", item.supportedGmcp()));
			tip.append("\n").append(String.format(Localization.getString("finder.score"), item.score()));
			tip.append("\n").append(Localization.getString("finder.sources")).append(' ').append(String.join(", ", item.sources()));
			setTooltip(new Tooltip(tip.toString()));
			setGraphic(layout);
		}
	}

}
