package org.prelle.mudclient.jfx;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.prelle.ghostty.GhosttyTerminalView;
import org.prelle.mud4j.gmcp.GMCPCommand;
import org.prelle.mud4j.gmcp.GMCPCommandEvent;
import org.prelle.mud4j.gmcp.Char.MaxStats;
import org.prelle.mud4j.gmcp.Char.Vitals;
import org.prelle.mud4j.gmcp.Comm.AardwolfChannel;
import org.prelle.mud4j.gmcp.Room.RoomInfo;
import org.prelle.mud4j.gmcp.nukefire.NukeFireMapLocal;
import org.prelle.realmrunner.mapper.graph.MapGraph;
import org.prelle.realmrunner.mapper.graph.NukeFireMapAdapter;
import org.prelle.realmrunner.mapper.graph.RoomInfoAdapter;
import org.prelle.realmrunner.mapper.graph.WorldMap;
import org.prelle.mudclient.jfx.MUDClientMain.HistoryEntry;
import org.prelle.mudevents.PipeEvent;
import org.prelle.mudevents.ansi.ANSIEvent;
import org.prelle.mudevents.telnet.TelnetCommandEvent;
import org.prelle.realmrunner.network.ConnectionLostEvent;
import org.prelle.realmrunner.network.DataFileManager;
import org.prelle.realmrunner.network.MUDSession;
import org.prelle.realmrunner.network.MUDSessionUserInterface;
import org.prelle.telnet.mud.MUDServerStatusProtocol.MSSPDataEvent;
import org.prelle.terminal.TerminalEmulator;

import com.graphicmud.symbol.SymbolManager;

import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TabPane.TabClosingPolicy;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

/**
 * 
 */
public class MUDSessionUserInterfaceJFX extends VBox implements MUDSessionUserInterface {

	private final static Logger logger = System.getLogger("realmrunner");
	
	private SymbolManager symbols;

	private TabPane sessionTabs;
	private Tab tabPlay;
	private Tab tabSettings;
	private Tab tabMXP;
	
	
	private TabPane channelTabs;
	private ScrollPane scroll;
	private HBox bxGauges;
	private VBox historyPane;
	private TextField tfInput;
	private VBox textLayout;
	private GhosttyTerminalView console;
//	private JediTerminalView console;
	private WorldMap worldMap;
	private MapView mapView;
	private VBox mapLayout;
	private HBox layout;
	private final Map<String, Double> maxVitals = new ConcurrentHashMap<>();
	private volatile Vitals lastVitals;
	
	private BooleanProperty channelsANSIColor = new SimpleBooleanProperty(true);

	//-------------------------------------------------------------------
	public ReadOnlyBooleanProperty channelsStripANSIProperty() {
		return channelsANSIColor;
	}

	//-------------------------------------------------------------------
	public boolean isStripANSIFromChannels() {
		return channelsANSIColor.get();
	}

	private List<HistoryEntry> history;

	private transient MUDSession session;

	//-------------------------------------------------------------------
	/**
	 */
	public MUDSessionUserInterfaceJFX() {
		getStyleClass().add("mud-session-ui");
		history = new ArrayList<MUDClientMain.HistoryEntry>();
		
		initComponents();
		initLayout();
		initInteractivity();
	}
	
	//-------------------------------------------------------------------
	private void initComponents() {
		historyPane = new VBox();
		historyPane.setSpacing(0);
		historyPane.setMinSize(960,400);

		scroll = new ScrollPane(historyPane);
		scroll.setMaxHeight(400);
		scroll.setMinWidth(960);
		scroll.setFitToWidth(true);

		console = new GhosttyTerminalView();
//		console = new JediTerminalView();
		// console is already on MAX_VALUE
		
//		ScrollPane scroll3 = new ScrollPane(console.getPane());
//		scroll3.setMaxHeight(Double.MAX_VALUE);
//		scroll3.setMaxWidth(Double.MAX_VALUE);
//		scroll3.setFitToHeight(true);
//		scroll3.setFitToWidth(true);
//		//scroll2.setMaxHeight(400);
//
        tfInput  = new TextField();
        tfInput.setPromptText("Your input here...");
        tfInput.setAccessibleText("Enter command here");
        
        
        sessionTabs = new TabPane();
        sessionTabs.setTabClosingPolicy(TabClosingPolicy.UNAVAILABLE);
        sessionTabs.setSide(Side.BOTTOM);
        sessionTabs.setTabMaxHeight(25);
        sessionTabs.getStyleClass().addAll("session","dense");
        
        channelTabs = new TabPane();
        channelTabs.setTabClosingPolicy(TabClosingPolicy.UNAVAILABLE);
        channelTabs.setSide(Side.BOTTOM);
        channelTabs.setTabMaxHeight(25);
        channelTabs.setPrefHeight(180);
        channelTabs.setMaxHeight(250);
        channelTabs.getStyleClass().addAll("channel-tabs", "dense");
        channelTabs.visibleProperty().bind(Bindings.isNotEmpty(channelTabs.getTabs()));
        channelTabs.managedProperty().bind(channelTabs.visibleProperty());
        
        bxGauges = new HBox(10);
        
        worldMap = new WorldMap();
        mapView = new MapView();
        mapView.setMinWidth(220);
        mapView.setPrefWidth(280);
        mapView.setMinHeight(200);
        mapView.setPrefHeight(280);
	}
	
	//-------------------------------------------------------------------
	private void initLayout() {
		// Left column
		// Top should be the map, below should (later) be a list of entities in the room.
		VBox bxLeft = new VBox(5, mapView);
		bxLeft.setMinWidth(220);
		bxLeft.setPrefWidth(280);
		VBox.setVgrow(mapView, Priority.NEVER);
		
		// Play tab
		bxGauges.setPadding(new Insets(4, 8, 4, 8));
		VBox bxPlay = new VBox(channelTabs, console.getPane(),  bxGauges, tfInput);
//		VBox.setMargin(channelTabs, new Insets(0, 0, 2, 0));
		VBox.setVgrow(console.getPane(), Priority.ALWAYS);
		tabPlay = new Tab("Play", bxPlay);
		tabPlay.getStyleClass().addAll("session-tab","dense");
		
		// Settings tab
		tabSettings = new Tab("Settings", new Label("TO Do"));
		
		// Settings tab
		TextArea mxpArea = new TextArea();
		mxpArea.setPromptText("No MXP custom tags defined for this session.");
		tabMXP = new Tab("MXP", mxpArea);
		
		sessionTabs.getTabs().addAll(tabPlay, tabSettings);
		sessionTabs.setMaxHeight(Double.MAX_VALUE);
		VBox.setVgrow(sessionTabs, Priority.ALWAYS);
		
		// Right column
		// Top should be the active effects on the player
		// Below should be another tab with inventory and quests.
		VBox bxRight = new VBox();
		
		// Column Layout
		HBox bxColumns = new HBox(5, bxLeft, sessionTabs, bxRight);
		HBox.setHgrow(sessionTabs, Priority.ALWAYS);
		VBox.setVgrow(bxColumns, Priority.ALWAYS);
		getChildren().addAll(bxColumns);
//		AnchorPane.setTopAnchor(layout, 0.0);
		
	}
	
	//-------------------------------------------------------------------
	private void initInteractivity() {
		scroll.vvalueProperty().bind(historyPane.heightProperty());
		tfInput.setOnAction(_ -> {
        	logger.log(Level.INFO, "Typed {0}", tfInput.getText());
        	sendInput(tfInput.getText());
        	tfInput.clear();
        });
	}

	//-------------------------------------------------------------------
	private void sendInput(String text) {
		console.sendUserInput(text);
	}

	//-------------------------------------------------------------------
	/**
	 * @see org.prelle.realmrunner.network.MUDSessionUserInterface#indicateFeatureState(java.lang.String, boolean)
	 */
	@Override
	public void indicateFeatureState(String feature, boolean state) {
		// TODO Auto-generated method stub

	}

	//-------------------------------------------------------------------
	/**
	 * @see org.prelle.realmrunner.network.MUDSessionUserInterface#getTerminal()
	 */
	@Override
	public TerminalEmulator getTerminal() {
		return console;
	}

	//-------------------------------------------------------------------
	/**
	 * @see org.prelle.realmrunner.network.MUDSessionUserInterface#connectWithSession(org.prelle.realmrunner.network.MUDSession)
	 */
	@Override
	public void connectWithSession(MUDSession value) {
		this.session = value;
		this.session.setSessionListener( sess -> sessionDetailsChanged(sess) );
		console.connectWith( this.session.getPipeline() );
		
		Optional<String> mxp = value.getMXPDefinitions();
		if (mxp.isPresent()) {
			sessionTabs.getTabs().add(tabMXP);
			TextArea area = (TextArea) tabMXP.getContent();
			area.setText(mxp.get());
		} else {
			sessionTabs.getTabs().remove(tabMXP);
		}
		
	}

	//-------------------------------------------------------------------
	private void sessionDetailsChanged(MUDSession sess) {
		logger.log(Level.TRACE, "ENTER: sessionDetailsChanged");
		Optional<String> mxp = sess.getMXPDefinitions();
		if (mxp.isPresent()) {
			sessionTabs.getTabs().add(tabMXP);
			TextArea area = (TextArea) tabMXP.getContent();
			area.setText(mxp.get());
		} else {
			sessionTabs.getTabs().remove(tabMXP);
		}
		logger.log(Level.TRACE, "LEAVE: sessionDetailsChanged");
	}
	
	//-------------------------------------------------------------------
	/**
	 * @see org.prelle.mudevents.MUDEventProcessor#getName()
	 */
	@Override
	public String getName() {
		return "UI";
	}

	//-------------------------------------------------------------------
	/**
	 * @see org.prelle.mudevents.MUDEventProcessor#apply(org.prelle.mudevents.PipeEvent)
	 */
	@Override
	public List<PipeEvent> onReceiveFromRemote(PipeEvent event) {
		if (event instanceof TelnetCommandEvent telnet) {
			if (telnet.getWrapped() instanceof MSSPDataEvent mssp) {
				logger.log(Level.INFO, "MSSP Data: "+mssp.getData());
				processMSSPData(mssp.getData());
				return List.of();
			}
		} else if (event instanceof ConnectionLostEvent lost) {
			logger.log(Level.WARNING, "Connection lost!");
			session.close();
			return List.of();
		} else if (event instanceof GMCPCommandEvent gmcp) {
			processGMCP(gmcp.getCommand());
			return List.of();
		}
		
		if (event instanceof ANSIEvent)
			return List.of(event);
		logger.log(Level.WARNING, "Unprocessed: "+event.getClass()+" = "+event);
		return List.of(event);
	}

	//-------------------------------------------------------------------
	/**
	 * @param gmcpCommand
	 */
	private void processGMCP(GMCPCommand gmcpCommand) {
		logger.log(Level.INFO, "process GMCP command: {0}", gmcpCommand.getName());
		switch (gmcpCommand) {
		case Vitals vitals -> onGmcpVitals(vitals);
		case MaxStats maxStats -> onGmcpMaxStats(maxStats);
		case AardwolfChannel comm -> onCommChannel(comm);
		case NukeFireMapLocal nukefire -> onNukeFireMapLocal(nukefire);
		case RoomInfo roomInfo -> onRoomInfo(roomInfo);
		default -> {}
		}
	}

	//-------------------------------------------------------------------
	private void onNukeFireMapLocal(NukeFireMapLocal localMap) {
		logger.log(Level.INFO, "Received NukeFire.Map.Local (center={0}, zone={1}, rooms={2})",
				localMap.getCenter(), localMap.getZone(), localMap.getRooms() != null ? localMap.getRooms().size() : 0);
		MapGraph activeGraph = NukeFireMapAdapter.merge(worldMap, localMap);
		if (activeGraph != null && mapView.getMapGraph() != activeGraph) {
			Platform.runLater(() -> mapView.setMapGraph(activeGraph));
		}
	}

	//-------------------------------------------------------------------
	private void onRoomInfo(RoomInfo roomInfo) {
		logger.log(Level.INFO, "Received Room.Info (num={0}, name={1}, zone={2}, coord={3})",
				roomInfo.getNum(), roomInfo.getName(), roomInfo.getZone(), roomInfo.getCoord());
		MapGraph activeGraph = RoomInfoAdapter.merge(worldMap, roomInfo);
		if (activeGraph != null && mapView.getMapGraph() != activeGraph) {
			Platform.runLater(() -> mapView.setMapGraph(activeGraph));
		}
	}

	//-------------------------------------------------------------------
	private void onGmcpMaxStats(MaxStats maxStats) {
		logger.log(Level.INFO, "Received Char.MaxStats: {0}", maxStats);
		for (Map.Entry<String, Integer> entry : maxStats.entrySet()) {
			String key = entry.getKey().toLowerCase();
			if (key.startsWith("max_")) {
				key = key.substring(4);
			} else if (key.startsWith("max")) {
				key = key.substring(3);
			} else if (key.endsWith("_max")) {
				key = key.substring(0, key.length() - 4);
			} else if (key.endsWith("max")) {
				key = key.substring(0, key.length() - 3);
			}
			maxVitals.put(key, entry.getValue().doubleValue());
		}
		if (lastVitals != null) {
			onGmcpVitals(lastVitals);
		}
	}

	//-------------------------------------------------------------------
	private record ParsedVital(String key, String displayName, double current, double max, String color) {}

	private static class VitalBar extends HBox {
		private final String key;
		private final Label lblName;
		private final Label lblValue;
		private final DoubleProperty progress = new SimpleDoubleProperty(0.0);

		public VitalBar(String key, String displayName, String colorHex) {
			this.key = key;
			setAlignment(Pos.CENTER_LEFT);
			setSpacing(6);
			setPrefWidth(220);
			setMinWidth(130);

			lblName = new Label(displayName);
			lblName.setStyle("-fx-font-weight: bold; -fx-font-size: 11px; -fx-pref-width: 5em");
			lblName.setMinWidth(Region.USE_PREF_SIZE);

			StackPane track = new StackPane();
			track.setStyle("-fx-background-color: -fx-box-border, -fx-control-inner-background; -fx-background-insets: 0, 1; -fx-background-radius: 3, 2;");
			track.setPrefHeight(18);
			track.setMaxWidth(Double.MAX_VALUE);
			HBox.setHgrow(track, Priority.ALWAYS);

			Region fill = new Region();
			fill.setStyle("-fx-background-color: " + colorHex + "; -fx-background-radius: 2;");
			fill.setMaxHeight(Double.MAX_VALUE);
			fill.prefWidthProperty().bind(track.widthProperty().multiply(progress));
			StackPane.setAlignment(fill, Pos.CENTER_LEFT);

			lblValue = new Label("- / -");
			lblValue.setStyle("-fx-font-weight: bold; -fx-font-size: 11px; -fx-text-fill: #ffffff; -fx-effect: dropshadow(gaussian, rgba(0,0,0,0.95), 4, 0.8, 0, 0);");
			lblValue.setAlignment(Pos.CENTER);

			track.getChildren().addAll(fill, lblValue);

			getChildren().addAll(lblName, track);
		}

		public void update(double current, double max) {
			if (max > 0) {
				lblValue.setText(String.format("%d / %d", (long) current, (long) max));
				progress.set(Math.max(0.0, Math.min(1.0, current / max)));
			} else {
				lblValue.setText(String.format("%d", (long) current));
				progress.set(1.0);
			}
		}
	}

	private static int getVitalPriority(String key) {
		return switch (key.toLowerCase()) {
			case "hp", "health", "hitpoints", "life" -> 1;
			case "mana", "mp", "sp", "energy", "power", "magic" -> 2;
			case "move", "movement", "mv", "stamina", "stm", "endurance", "ap" -> 3;
			case "devotion", "mdevotion" -> 4;
			default -> 10;
		};
	}

	private static String getDisplayName(String key) {
		return switch (key.toLowerCase()) {
			case "hp", "health", "hitpoints", "life" -> "HP";
			case "mana", "mp", "sp", "energy", "power", "magic" -> "MANA";
			case "move", "movement", "mv", "stamina", "stm", "endurance", "ap" -> "MOVE";
			default -> key.toUpperCase();
		};
	}

	private static String getColorForVital(String key) {
		return switch (key.toLowerCase()) {
			case "hp", "health", "hitpoints", "life" -> "#e53935"; // Red
			case "mana", "mp", "sp", "energy", "power", "magic" -> "#1e88e5"; // Blue
			case "move", "movement", "mv", "stamina", "stm", "endurance", "ap" -> "#43a047"; // Green
			default -> "#fb8c00"; // Orange
		};
	}

	private List<ParsedVital> parseVitals(Map<String, Object> map) {
		if (map == null || map.isEmpty()) {
			return List.of();
		}

		// 1. Extract numeric values
		Map<String, Double> numericValues = new LinkedHashMap<>();
		for (Map.Entry<String, Object> entry : map.entrySet()) {
			if (entry.getValue() instanceof Number num) {
				numericValues.put(entry.getKey().toLowerCase(), num.doubleValue());
			} else if (entry.getValue() instanceof String str) {
				try {
					numericValues.put(entry.getKey().toLowerCase(), Double.parseDouble(str));
				} catch (NumberFormatException ignored) {}
			}
		}

		// 2. Detect which keys represent max values
		Set<String> maxKeys = new HashSet<>();
		for (String key : numericValues.keySet()) {
			if (key.startsWith("m") && key.length() > 1 && numericValues.containsKey(key.substring(1))) {
				maxKeys.add(key);
			} else if (key.startsWith("max_") && key.length() > 4 && numericValues.containsKey(key.substring(4))) {
				maxKeys.add(key);
			} else if (key.startsWith("max") && key.length() > 3 && numericValues.containsKey(key.substring(3))) {
				maxKeys.add(key);
			} else if (key.endsWith("_max") && key.length() > 4 && numericValues.containsKey(key.substring(0, key.length() - 4))) {
				maxKeys.add(key);
			} else if (key.endsWith("max") && key.length() > 3 && numericValues.containsKey(key.substring(0, key.length() - 3))) {
				maxKeys.add(key);
			}
		}

		// 3. For all primary keys, find matching max value
		List<ParsedVital> result = new ArrayList<>();
		for (String key : numericValues.keySet()) {
			if (maxKeys.contains(key)) {
				continue;
			}
			double current = numericValues.get(key);
			double max = current;

			if (numericValues.containsKey("m" + key)) {
				max = numericValues.get("m" + key);
			} else if (numericValues.containsKey("max" + key)) {
				max = numericValues.get("max" + key);
			} else if (numericValues.containsKey("max_" + key)) {
				max = numericValues.get("max_" + key);
			} else if (numericValues.containsKey(key + "_max")) {
				max = numericValues.get(key + "_max");
			} else if (numericValues.containsKey(key + "max")) {
				max = numericValues.get(key + "max");
			} else if (maxVitals.containsKey(key)) {
				max = maxVitals.get(key);
			}

			String displayName = getDisplayName(key);
			String color = getColorForVital(key);
			result.add(new ParsedVital(key, displayName, current, max, color));
		}

		// 4. Sort by priority (HP -> MANA -> MOVE -> others)
		result.sort(Comparator.comparingInt(v -> getVitalPriority(v.key())));

		// 5. Limit to the first 3 vitals
		return result.stream().limit(3).toList();
	}

	private void onGmcpVitals(Vitals vitals) {
		if (vitals == null) return;
		this.lastVitals = vitals;
		List<ParsedVital> parsedList = parseVitals(vitals);
		if (parsedList.isEmpty()) return;

		Platform.runLater(() -> {
			Map<String, VitalBar> existing = new LinkedHashMap<>();
			for (var node : bxGauges.getChildren()) {
				if (node instanceof VitalBar vb) {
					existing.put(vb.key, vb);
				}
			}

			Set<String> newKeys = parsedList.stream().map(ParsedVital::key).collect(Collectors.toSet());
			boolean structureChanged = existing.size() != parsedList.size() || !existing.keySet().equals(newKeys);

			if (structureChanged) {
				bxGauges.getChildren().clear();
				for (ParsedVital pv : parsedList) {
					VitalBar bar = new VitalBar(pv.key(), pv.displayName(), pv.color());
					HBox.setHgrow(bar, Priority.ALWAYS);
					bar.update(pv.current(), pv.max());
					bxGauges.getChildren().add(bar);
				}
			} else {
				for (ParsedVital pv : parsedList) {
					VitalBar bar = existing.get(pv.key());
					if (bar != null) {
						bar.update(pv.current(), pv.max());
					}
				}
			}
		});
	}

	//-------------------------------------------------------------------
	private void onCommChannel(AardwolfChannel comm) {
		if (comm == null || comm.getChan() == null) {
			return;
		}
		String channelId = comm.getChan();
		String msg = comm.getMsg();
		if (msg == null) {
			return;
		}

		final boolean strip = isStripANSIFromChannels();

		Platform.runLater(() -> {
			ChannelTab targetTab = null;
			for (Tab tab : channelTabs.getTabs()) {
				if (tab instanceof ChannelTab cTab && channelId.equalsIgnoreCase(cTab.getChannelId())) {
					targetTab = cTab;
					break;
				}
			}

			if (targetTab == null) {
				String label = channelId.substring(0, 1).toUpperCase() + (channelId.length() > 1 ? channelId.substring(1) : "");
				targetTab = new ChannelTab(channelId, label);
				channelTabs.getTabs().add(targetTab);
			}

			targetTab.appendMessage(msg, strip);
		});
	}

	//-------------------------------------------------------------------
	/**
	 * @see org.prelle.mudevents.MUDEventProcessor#onSendToRemote(org.prelle.mudevents.PipeEvent)
	 */
	@Override
	public List<PipeEvent> onSendToRemote(PipeEvent event) {
		// TODO Auto-generated method stub
		return List.of(event);
	}

	private void processMSSPData(Map<String, String> data) {
		// TODO Auto-generated method stub
		String icon = data.get("ICON");
		if (icon!=null) {
			logger.log(Level.ERROR, "Downloading ICON from "+icon);
			HttpClient client = HttpClient.newHttpClient();
			HttpRequest request = HttpRequest.newBuilder()
					.uri(java.net.URI.create(icon))
					.build();
			try {
				HttpResponse<byte[]> resp = client.send(request, BodyHandlers.ofByteArray());
				DataFileManager.getCurrentDataDir(session).resolve("icon.png").toFile().delete();
				// Store file
				logger.log(Level.ERROR, "Write to "+DataFileManager.getCurrentDataDir(session).resolve("icon.png"));
				Files.write(DataFileManager.getCurrentDataDir(session).resolve("icon.png"), resp.body());
				
			} catch (Exception e) {
				// TODO Auto-generated catch block
				e.printStackTrace();
			}
		}
	}

}
