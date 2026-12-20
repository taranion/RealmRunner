package org.prelle.mudclient.jfx;

import java.net.URI;
import java.util.List;
import java.util.function.BiConsumer;

import org.prelle.mudclient.jfx.welcome.AllWorldsWindow;
import org.prelle.mudclient.jfx.welcome.KnownWorld;
import org.prelle.mudclient.jfx.welcome.MudFinderPane;
import org.prelle.mudclient.jfx.welcome.WorldIcons;
import org.prelle.mudclient.jfx.welcome.WorldMetadataUI;
import org.prelle.realmrunner.directory.MudListing;
import org.prelle.realmrunner.network.Config;
import org.prelle.realmrunner.network.MainConfig;
import org.prelle.realmrunner.network.PlayHistory;
import org.prelle.realmrunner.network.SessionProtocol;

import com.graphicmud.Localization;

import atlantafx.base.layout.InputGroup;
import atlantafx.base.theme.Styles;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Rectangle;

/**
 * Start screen:
 * <ol>
 * <li>"Continue": the last played world as hero banner, the four worlds
 *     played before it as tiles beside it, and a way to see all</li>
 * <li>"Connect": direct input of an address</li>
 * <li>"Find a new MUD": everything the directory sources know</li>
 * </ol>
 */
@SuppressWarnings("deprecation")
public class WelcomePane extends ScrollPane {

	private final static int TILES = 4;
	private final static double TILE_ICON = 44;
	private final static double HERO_PICTURE = 168;

	private final BiConsumer<String,Config> onWorldSelected;
	private Runnable onRescan;
	private final StackPane heroSlot = new StackPane();
	private final GridPane tileGrid = new GridPane(14, 14);
	private final Button btnRescan = new Button();
	private final Label lbScanStatus = new Label();
	private final Button btnAllWorlds = new Button();
	private List<KnownWorld> worlds = List.of();
	private AllWorldsWindow openAllWorlds;
	private boolean scanning;
	private String lastScanStatus;

	private ComboBox<SessionProtocol> cbProto;
	private TextField tfHost;
	private TextField tfPort;

	//-------------------------------------------------------------------
	public WelcomePane(BiConsumer<String,Config> onWorldSelected) {
		this.onWorldSelected = onWorldSelected;
		getStyleClass().add("welcome-pane");
		setFitToWidth(true);
		setHbarPolicy(ScrollBarPolicy.NEVER);

		VBox content = new VBox(28, createContinueSection(), createConnectSection(), createFinderSection());
		content.getStyleClass().add("welcome-content");
		content.setMaxWidth(1200);
		// Center the column in wide windows
		HBox center = new HBox(content);
		center.setAlignment(Pos.TOP_CENTER);
		HBox.setHgrow(content, Priority.ALWAYS);
		setContent(center);
	}

	//-------------------------------------------------------------------
	/**
	 * Register the action invoked when the user clicks "Rescan" to probe
	 * servers without MSSP data in the background.
	 */
	public void setOnRescan(Runnable onRescan) {
		this.onRescan = onRescan;
		btnRescan.setVisible(onRescan != null && !worlds.isEmpty());
		btnRescan.setManaged(onRescan != null && !worlds.isEmpty());
	}

	//-------------------------------------------------------------------
	public void setScanState(boolean running, String statusText) {
		this.scanning = running;
		this.lastScanStatus = statusText;
		btnRescan.setDisable(running);
		boolean show = statusText != null && !statusText.isBlank();
		lbScanStatus.setText(show ? statusText : "");
		lbScanStatus.setVisible(show);
		lbScanStatus.setManaged(show);
		if (openAllWorlds != null) {
			openAllWorlds.setScanState(running, statusText);
		}
	}

	//-------------------------------------------------------------------
	private static Label sectionTitle(String key) {
		Label lb = new Label(Localization.getString(key));
		lb.getStyleClass().add(Styles.TITLE_3);
		return lb;
	}

	//-------------------------------------------------------------------
	private Node createContinueSection() {
		btnRescan.setText(Localization.getString("button.rescan"));
		btnRescan.getStyleClass().addAll(Styles.FLAT, Styles.SMALL);
		btnRescan.setTooltip(new Tooltip(Localization.getString("rescan.tooltip")));
		btnRescan.setVisible(false);
		btnRescan.setManaged(false);
		btnRescan.setOnAction(_ -> {
			if (onRescan != null) onRescan.run();
		});
		lbScanStatus.getStyleClass().add("rescan-status");
		lbScanStatus.setVisible(false);
		lbScanStatus.setManaged(false);

		btnAllWorlds.getStyleClass().addAll(Styles.FLAT, Styles.SMALL);
		btnAllWorlds.setOnAction(_ -> openAllWorlds());
		Region spacer = new Region();
		HBox.setHgrow(spacer, Priority.ALWAYS);
		HBox header = new HBox(10, sectionTitle("heading.recent"), lbScanStatus, spacer, btnRescan, btnAllWorlds);
		header.setAlignment(Pos.BOTTOM_LEFT);

		HBox.setHgrow(heroSlot, Priority.ALWAYS);
		heroSlot.setMinWidth(380);
		HBox row = new HBox(18, heroSlot, tileGrid);
		row.setAlignment(Pos.TOP_LEFT);
		return new VBox(12, header, row);
	}

	//-------------------------------------------------------------------
	private Node createConnectSection() {
		cbProto = new ComboBox<>();
		cbProto.getItems().addAll(SessionProtocol.values());
		cbProto.getSelectionModel().selectFirst();

		tfHost = new TextField();
		tfHost.setPromptText("server");
		tfHost.setAccessibleText("Server Name or Address");
		HBox.setHgrow(tfHost, Priority.ALWAYS);

		tfPort = new TextField();
		tfPort.setPromptText("4000");
		tfPort.setPrefColumnCount(4);
		tfPort.setAccessibleText("Port number");

		tfPort.disableProperty().bind(cbProto.valueProperty().isEqualTo(SessionProtocol.WEBSOCKET));
		cbProto.valueProperty().addListener((_, _, proto) ->
			tfHost.setPromptText(proto==SessionProtocol.WEBSOCKET ? "wss://server/path" : "server"));

		var btnConnect = new Button(Localization.getString("button.connect"));
		btnConnect.getStyleClass().add(Styles.ACCENT);
		btnConnect.setDefaultButton(false);
		btnConnect.disableProperty().bind(tfHost.textProperty().isEmpty());
		Runnable doConnect = () -> {
			Config cfg = createConfig(cbProto.getValue(), tfHost.getText(), tfPort.getText());
			if (cfg!=null) {
				onWorldSelected.accept(cfg.getServer(), cfg);
			}
		};
		btnConnect.setOnAction(_ -> doConnect.run());
		tfHost.setOnAction(_ -> { if (!btnConnect.isDisabled()) doConnect.run(); });
		tfPort.setOnAction(_ -> { if (!btnConnect.isDisabled()) doConnect.run(); });

		var group = new InputGroup(cbProto, tfHost, tfPort, btnConnect);
		group.setMaxWidth(640);
		return new VBox(12, sectionTitle("heading.new"), group);
	}

	//-------------------------------------------------------------------
	private Node createFinderSection() {
		return new MudFinderPane(this::fillConnectFields, this::connectTo);
	}

	//-------------------------------------------------------------------
	private void fillConnectFields(MudListing m) {
		if (m.isWebsocket()) {
			cbProto.setValue(SessionProtocol.WEBSOCKET);
			tfHost.setText(m.url().toString());
			tfPort.clear();
		} else {
			cbProto.setValue(SessionProtocol.TELNET);
			tfHost.setText(m.url().getHost());
			tfPort.setText(String.valueOf(m.port()));
		}
	}

	//-------------------------------------------------------------------
	private void connectTo(MudListing m) {
		Config cfg = new Config();
		cfg.setServer(m.url().getHost());
		cfg.setPort(m.port());
		cfg.setUrl(m.url());
		cfg.setProtocol(m.isWebsocket() ? SessionProtocol.WEBSOCKET : SessionProtocol.TELNET);
		onWorldSelected.accept(m.displayName(), cfg);
	}

	//-------------------------------------------------------------------
	/**
	 * Build a connection configuration from the values entered by the user.
	 * An empty port means 4000, the most common MUD port (Diku/CircleMUD).
	 * @return Configuration or NULL, if the input is invalid
	 */
	static Config createConfig(SessionProtocol proto, String hostText, String portText) {
		String host = hostText.trim();
		if (host.isEmpty()) return null;
		Config cfg = new Config();
		cfg.setProtocol(proto);
		if (proto==SessionProtocol.WEBSOCKET) {
			if (!host.contains("://")) {
				host = "wss://"+host;
			}
			try {
				URI url = URI.create(host);
				if (url.getHost()==null) return null;
				cfg.setUrl(url);
				cfg.setServer(url.getHost());
				cfg.setPort(url.getPort());
			} catch (IllegalArgumentException e) {
				return null;
			}
		} else {
			cfg.setServer(host);
			int port = 4000;
			if (!portText.isBlank()) {
				try {
					port = Integer.parseInt(portText.trim());
				} catch (NumberFormatException e) {
					return null;
				}
			}
			cfg.setPort(port);
		}
		return cfg;
	}

	//-------------------------------------------------------------------
	public void setData(MainConfig config, PlayHistory history) {
		worlds = KnownWorld.collect(config, history);
		heroSlot.getChildren().setAll(worlds.isEmpty() ? createEmptyHero() : createHero(worlds.get(0)));

		tileGrid.getChildren().clear();
		for (int i=0; i<TILES && i+1<worlds.size(); i++) {
			tileGrid.add(createTile(worlds.get(i+1)), i%2, i/2);
		}
		tileGrid.setVisible(worlds.size()>1);
		tileGrid.setManaged(worlds.size()>1);

		btnRescan.setVisible(onRescan != null && !worlds.isEmpty());
		btnRescan.setManaged(onRescan != null && !worlds.isEmpty());
		btnAllWorlds.setText(String.format(Localization.getString("button.allworlds"), worlds.size()));
		btnAllWorlds.setVisible(!worlds.isEmpty());
		if (openAllWorlds != null) {
			openAllWorlds.updateWorlds(worlds);
		}
	}

	//-------------------------------------------------------------------
	private void openAllWorlds() {
		AllWorldsWindow win = new AllWorldsWindow(getScene()!=null ? getScene().getWindow() : null, worlds, this::play, onRescan);
		win.setScanState(scanning, lastScanStatus);
		win.setOnHidden(_ -> {
			if (openAllWorlds == win) openAllWorlds = null;
		});
		openAllWorlds = win;
		win.show();
	}

	//-------------------------------------------------------------------
	private void play(KnownWorld w) {
		onWorldSelected.accept(w.name(), w.config());
	}

	//-------------------------------------------------------------------
	private void makeClickable(Region card, KnownWorld w) {
		card.setOnMouseClicked(ev -> {
			if (ev.getButton()==MouseButton.PRIMARY) play(w);
		});
		card.setFocusTraversable(true);
		card.setOnKeyPressed(ev -> {
			switch (ev.getCode()) {
			case ENTER, SPACE -> play(w);
			default -> {}
			}
		});
		card.setAccessibleText(w.name()+", "+w.lastPlayedText());
	}

	//-------------------------------------------------------------------
	private Node createHero(KnownWorld w) {
		// Picture: banner if present, otherwise the icon, otherwise a genre emblem or monogram
		Node picture;
		Image banner = WorldIcons.loadBanner(w.name());
		Image icon = banner!=null ? banner : WorldIcons.loadIcon(w.name());
		if (icon!=null) {
			ImageView iv = new ImageView(icon);
			iv.setPreserveRatio(true);
			iv.setFitHeight(HERO_PICTURE);
			iv.setFitWidth(banner!=null ? HERO_PICTURE*1.8 : HERO_PICTURE);
			iv.setSmooth(true);
			Rectangle clip = new Rectangle();
			clip.setArcWidth(18);
			clip.setArcHeight(18);
			clip.widthProperty().bind(iv.fitWidthProperty());
			clip.heightProperty().bind(iv.fitHeightProperty());
			iv.setClip(clip);
			picture = iv;
		} else {
			picture = WorldIcons.fallback(w.name(), w.genre(), HERO_PICTURE*0.62);
		}
		StackPane pictureBox = new StackPane(picture);
		pictureBox.getStyleClass().add("hero-picture");
		pictureBox.setMinSize(HERO_PICTURE, HERO_PICTURE);
		pictureBox.setPrefHeight(HERO_PICTURE);

		Label lbKicker = new Label(Localization.getString("hero.kicker"));
		lbKicker.getStyleClass().add("hero-kicker");
		Label lbName = new Label(w.name());
		lbName.getStyleClass().add("hero-title");
		Label lbAddr = new Label(w.address());
		lbAddr.getStyleClass().add("tile-meta");
		Label lbPlayed = new Label(w.lastPlayedText()
				+ (w.timesPlayed()>1 ? " · "+String.format(Localization.getString("hero.times"), w.timesPlayed()) : ""));
		lbPlayed.getStyleClass().add("tile-meta");

		Button btnPlay = new Button(Localization.getString("button.continue"));
		btnPlay.getStyleClass().addAll(Styles.ACCENT, Styles.LARGE);
		btnPlay.setOnAction(_ -> play(w));

		Region grow = new Region();
		VBox.setVgrow(grow, Priority.ALWAYS);
		VBox text = new VBox(4, lbKicker, lbName, lbAddr, lbPlayed);
		Node meta = WorldMetadataUI.createBadgesAndLinks(w);
		if (meta != null) text.getChildren().add(meta);
		text.getChildren().addAll(grow, btnPlay);
		HBox.setHgrow(text, Priority.ALWAYS);

		HBox hero = new HBox(22, pictureBox, text);
		hero.getStyleClass().addAll("rr-card", "rr-hero");
		hero.setMaxWidth(Double.MAX_VALUE);
		makeClickable(hero, w);
		return hero;
	}

	//-------------------------------------------------------------------
	private Node createEmptyHero() {
		Label lbTitle = new Label(Localization.getString("hero.empty.title"));
		lbTitle.getStyleClass().add("hero-title");
		Label lbText = new Label(Localization.getString("hero.empty.text"));
		lbText.getStyleClass().add("tile-meta");
		lbText.setWrapText(true);
		VBox box = new VBox(8, lbTitle, lbText);
		box.getStyleClass().addAll("rr-card", "rr-hero");
		return box;
	}

	//-------------------------------------------------------------------
	private Node createTile(KnownWorld w) {
		Label lbName = new Label(w.name());
		lbName.getStyleClass().add("tile-name");
		Label lbAddr = new Label(w.config().getServer());
		lbAddr.getStyleClass().add("tile-meta");
		Label lbPlayed = new Label(w.lastPlayedText());
		lbPlayed.getStyleClass().addAll("tile-meta", "tile-played");
		VBox text = new VBox(1, lbName, lbAddr, lbPlayed);
		Node badges = WorldMetadataUI.createBadges(w);
		if (badges != null) text.getChildren().add(badges);
		text.setMinWidth(0);
		HBox tile = new HBox(12, WorldIcons.slot(w.name(), w.mssp(), TILE_ICON), text);
		tile.setAlignment(Pos.CENTER_LEFT);
		tile.getStyleClass().addAll("rr-card", "rr-tile");
		tile.setPrefWidth(270);
		tile.setMinWidth(230);
		makeClickable(tile, w);
		return tile;
	}

}
