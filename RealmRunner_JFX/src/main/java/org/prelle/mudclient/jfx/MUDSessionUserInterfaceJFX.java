package org.prelle.mudclient.jfx;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import org.prelle.ghostty.GhosttyTerminalView;
import org.prelle.mud4j.gmcp.GMCPCommand;
import org.prelle.mud4j.gmcp.GMCPCommandEvent;
import org.prelle.mud4j.gmcp.Char.MaxStats;
import org.prelle.mud4j.gmcp.Char.Vitals;
import org.prelle.realmrunner.link.LinkCapability;
import org.prelle.realmrunner.gmcp.FoeInfo;
import org.prelle.mud4j.gmcp.CharItems.CharItemsAdd;
import org.prelle.mud4j.gmcp.CharItems.CharItemsList;
import org.prelle.mud4j.gmcp.CharItems.CharItemsPackage.LocationType;
import org.prelle.mud4j.gmcp.CharItems.CharItemsRemove;
import org.prelle.mud4j.gmcp.CharItems.CharItemsUpdate;
import org.prelle.mud4j.gmcp.Comm.AardwolfChannel;
import org.prelle.mud4j.gmcp.mudstandards.frame.FrameClose;
import org.prelle.mud4j.gmcp.mudstandards.frame.FrameOpen;
import org.prelle.mud4j.gmcp.mudstandards.room.GMCPRoomEntities;
import org.prelle.mud4j.gmcp.tilemap.TilemapInfo;
import org.prelle.mud4j.gmcp.tilemap.TilemapUpdate;
import org.prelle.mud4j.gmcp.tilemap.Tilesets;
import org.prelle.mud4j.gmcp.webview.WebviewClose;
import org.prelle.mud4j.gmcp.webview.WebviewOpen;
import org.prelle.mudclient.jfx.MUDClientMain.HistoryEntry;
import org.prelle.mudclient.jfx.frame.FrameManager;
import org.prelle.mudclient.jfx.frame.MUDDockPane;
import org.prelle.mudclient.jfx.trigger.TriggerEditorView;
import org.prelle.mudevents.PipeEvent;
import org.prelle.mudevents.Resource;
import org.prelle.mudevents.ResourceDefinition;
import org.prelle.mudevents.ResourceDefinitionEvent;
import org.prelle.mudevents.ResourceUpdateEvent;
import org.prelle.mudevents.ansi.ANSIEvent;
import org.prelle.mudevents.game.ChannelDefinition;
import org.prelle.mudevents.game.ChannelDefinitionsEvent;
import org.prelle.mudevents.game.ChannelMessageEvent;
import org.prelle.mudevents.game.EntityListAddEvent;
import org.prelle.mudevents.game.EntityListEvent;
import org.prelle.mudevents.game.QuestListEvent;
import org.prelle.realmrunner.gmcp.CharTraitsEvent;
import org.prelle.mudevents.game.EntityListRemoveEvent;
import org.prelle.mudevents.game.EntityListScope;
import org.prelle.mudevents.telnet.TelnetCommandEvent;
import org.prelle.realmrunner.mapper.MapUpdateEvent;
import org.prelle.realmrunner.mapper.graph.MapGraph;
import org.prelle.realmrunner.network.AbstractConfig;
import org.prelle.realmrunner.network.Config;
import org.prelle.realmrunner.network.ConnectionLostEvent;
import org.prelle.realmrunner.network.DataFileManager;
import org.prelle.realmrunner.network.MUDSession;
import org.prelle.realmrunner.network.MUDSessionUserInterface;
import org.prelle.realmrunner.mssp.MSSPInfo;
import org.prelle.realmrunner.mxp.MXPDefinitionsEvent;
import org.prelle.realmrunner.mxp.MXPLinkEvent;
import org.prelle.telnet.protocol.OptionStateEvent;
import org.prelle.telnet.mud.MUDServerStatusProtocol.MSSPDataEvent;
import org.prelle.terminal.TerminalEmulator;

import com.graphicmud.symbol.SymbolManager;

import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.geometry.Insets;
import javafx.geometry.Side;
import javafx.scene.control.Label;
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
	private SessionSettingsView sessionSettingsView;
	private Tab tabTriggers;
	private TriggerEditorView triggerEditorView;
	private Tab tabMXP;
	private Tab tabMSSP;
	private MSSPView msspView;
	private Tab tabDebug;
	private DebugEventView debugView;
	
	
	private TabPane channelTabs;
	private TabPane mapTabs;
	private Tab tabGraph;
	private Tab tabTilemap;
	private ScrollPane scroll;
	private HBox bxGauges;
	private FoeBar foeBar;
	private VBox historyPane;
	private TextField tfInput;
	private VBox textLayout;
	private GhosttyTerminalView console;
//	private JediTerminalView console;
	private MUDDockPane dockPane;
	private FrameManager frameManager;
	private MapView mapView;
	private TileMapView tileMapView;
	private RoomEntitiesView roomEntitiesView;
	private ActiveEffectsView activeEffectsView;
	private EntitiesView inventoryView;
	private TabPane rightTabs;
	private Tab tabInventory;
	private EntitiesView equipmentView;
	private Tab tabEquipment;
	private QuestView questView;
	private Tab tabQuests;
	private CharTraitsView statsView;
	private Tab tabStats;
	private CharTraitsView skillsView;
	private Tab tabSkills;
	private VBox mapLayout;
	private HBox layout;
	
	private final Map<String, Double> maxVitals = new ConcurrentHashMap<>();
	private volatile Vitals lastVitals;
	
	/** If TRUE, ANSI colors are removed from channel messages. Default: show colors */
	private BooleanProperty channelsStripANSI = new SimpleBooleanProperty(false);

	//-------------------------------------------------------------------
	public ReadOnlyBooleanProperty channelsStripANSIProperty() {
		return channelsStripANSI;
	}

	//-------------------------------------------------------------------
	public boolean isStripANSIFromChannels() {
		return channelsStripANSI.get();
	}

	private List<HistoryEntry> history;

	private transient MUDSession session;
	private Consumer<MSSPInfo> msspListener;
	private AbstractConfig defaultConfig;
	private Consumer<Config> configSaveHandler;

	//-------------------------------------------------------------------
	public void setMSSPListener(Consumer<MSSPInfo> listener) {
		this.msspListener = listener;
	}

	//-------------------------------------------------------------------
	public void setConfigHandlers(AbstractConfig defaults, Consumer<Config> onSave) {
		this.defaultConfig = defaults;
		this.configSaveHandler = onSave;
		if (sessionSettingsView != null) {
			sessionSettingsView.setOnSave(onSave);
		}
	}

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
		historyPane.setMinSize(0, 200);

		scroll = new ScrollPane(historyPane);
		scroll.setMaxHeight(400);
		scroll.setMinWidth(0);
		scroll.setFitToWidth(true);

		console = new GhosttyTerminalView();
		dockPane = new MUDDockPane(console.getPane());
		frameManager = new FrameManager(dockPane);
        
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
        foeBar = new FoeBar();
        
        mapTabs = new TabPane();
        
        mapView = new MapView();
        mapView.setMinWidth(220);
        mapView.setPrefWidth(280);
        mapView.setMinHeight(200);
        mapView.setPrefHeight(280);

        tileMapView = new TileMapView();
        tileMapView.setMinWidth(220);
        tileMapView.setPrefWidth(280);
        tileMapView.setMinHeight(200);
        tileMapView.setPrefHeight(280);

        roomEntitiesView = new RoomEntitiesView();

        mapTabs.getStyleClass().addAll("map-tabs", "dense");
        mapTabs.setTabClosingPolicy(TabClosingPolicy.UNAVAILABLE);
        tabGraph = new Tab("Graph", mapView);
        tabTilemap = new Tab("Tilemap", tileMapView);
        mapTabs.getTabs().add(tabGraph);

        tabTilemap.selectedProperty().addListener((obs, oldV, selected) -> {
            if (selected) {
                tileMapView.requestTilemap();
            }
        });

        activeEffectsView = new ActiveEffectsView();

        inventoryView = new EntitiesView();
        inventoryView.setEmptyPlaceholderText("Inventory is empty.");

        rightTabs = new TabPane();
        rightTabs.getStyleClass().addAll("right-tabs", "dense");
        rightTabs.setTabClosingPolicy(TabClosingPolicy.UNAVAILABLE);
        tabInventory = new Tab("Inventory", inventoryView);
        rightTabs.getTabs().add(tabInventory);

        // Added dynamically next to the inventory, as soon as equipment data arrives
        equipmentView = new EntitiesView();
        equipmentView.setEmptyPlaceholderText("Nothing equipped.");
        tabEquipment = new Tab("Equipment", equipmentView);

        // Added dynamically, as soon as quest data arrives
        questView = new QuestView();
        tabQuests = new Tab("Quests", questView);

        // Added dynamically, as soon as mudstd.char.stats / skills data arrives
        statsView = new CharTraitsView("No stats.");
        tabStats = new Tab("Stats", statsView);
        skillsView = new CharTraitsView("No skills.");
        tabSkills = new Tab("Skills", skillsView);
	}
	
	//-------------------------------------------------------------------
	public FrameManager getFrameManager() {
		return frameManager;
	}

	//-------------------------------------------------------------------
	/**
	 * Adapts sidebar visibility for handheld / TV resolutions ({@code 1280x800}, {@code 1920x1080}).
	 * In gamepad mode the two 352px sidebars start collapsed so the terminal fills the screen.
	 */
	public void setGamepadMode(boolean enabled) {
		this.gamepadMode = enabled;
		if (bxLeft != null) {
			// On 1280x800: 280px left + 280px right leaves ~664px (~80 columns) for the terminal.
			bxLeft.setVisible(true);
			bxLeft.setManaged(true);
			double leftWidth = enabled ? 280 : 352;
			bxLeft.setMinWidth(leftWidth);
			bxLeft.setPrefWidth(leftWidth);
			if (mapCard != null) {
				// TileMapView scales by min(width, height); keep the card tall enough to fill its width.
				mapCard.setMinHeight(enabled ? 320 : 352);
				mapCard.setPrefHeight(enabled ? 320 : Region.USE_COMPUTED_SIZE);
			}
		}
		if (bxRight != null) {
			bxRight.setVisible(true);
			bxRight.setManaged(true);
			double rightWidth = enabled ? 270 : 352;
			bxRight.setMinWidth(rightWidth);
			bxRight.setPrefWidth(rightWidth);
			if (activeEffectsView != null) {
				activeEffectsView.setMinHeight(enabled ? 180 : 352);
				activeEffectsView.setPrefHeight(enabled ? 180 : Region.USE_COMPUTED_SIZE);
			}
		}
		if (tabDebug != null) {
			if (enabled) {
				sessionTabs.getTabs().remove(tabDebug);
			} else if (!sessionTabs.getTabs().contains(tabDebug)) {
				sessionTabs.getTabs().add(tabDebug);
			}
		}
	}

	//-------------------------------------------------------------------
	public boolean isGamepadMode() {
		return gamepadMode;
	}

	//-------------------------------------------------------------------
	public void toggleLeftPanel() {
		if (bxLeft == null) return;
		boolean next = !bxLeft.isVisible();
		bxLeft.setVisible(next);
		bxLeft.setManaged(next);
	}

	//-------------------------------------------------------------------
	public void toggleRightPanel() {
		if (bxRight == null) return;
		boolean next = !bxRight.isVisible();
		bxRight.setVisible(next);
		bxRight.setManaged(next);
	}

	//-------------------------------------------------------------------
	public void focusInput() {
		if (tfInput != null) {
			tfInput.requestFocus();
		}
	}

	//-------------------------------------------------------------------
	public void sendCommand(String command) {
		if (command != null) {
			sendInput(command);
		}
	}

	//-------------------------------------------------------------------
	private Runnable inputModeListener;

	public void setInputModeListener(Runnable listener) {
		this.inputModeListener = listener;
	}

	//-------------------------------------------------------------------
	/**
	 * Forwards a raw ANSI cursor escape sequence (e.g. {@code ESC [ A}) directly
	 * to the remote server for character-at-a-time games.
	 *
	 * @return {@code true} if a cursor sequence was sent
	 */
	//-------------------------------------------------------------------
	/**
	 * Formats the currently targeted room entity and its resolved actions for display
	 * in the Gamepad action bar.
	 */
	public String formatSelectedTarget() {
		if (roomEntitiesView == null) {
			return "";
		}
		var target = roomEntitiesView.getSelectedEntity();
		if (target == null || target.name() == null || target.name().isBlank()) {
			return "";
		}
		List<org.prelle.mudevents.game.EntityAction> actions = roomEntitiesView.getSelectedActions();
		if (actions.isEmpty()) {
			return target.name();
		}
		String actionSummary = actions.stream()
				.map(org.prelle.mudevents.game.EntityAction::name)
				.filter(n -> n != null && !n.isBlank())
				.collect(Collectors.joining(" / "));
		return actionSummary.isEmpty() ? target.name() : target.name() + " · " + actionSummary;
	}

	//-------------------------------------------------------------------
	public boolean sendCursorKey(org.prelle.realmrunner.input.InputAction action) {
		if (session == null) {
			return false;
		}
		byte[] seq = org.prelle.mudclient.jfx.input.InputActionDispatcher.toCursorEscapeSequence(action);
		if (seq == null) {
			return false;
		}
		session.sendRawBytes(seq);
		return true;
	}

	//-------------------------------------------------------------------
	public void selectNextSessionTab() {
		int count = sessionTabs.getTabs().size();
		if (count <= 1) return;
		int next = (sessionTabs.getSelectionModel().getSelectedIndex() + 1) % count;
		sessionTabs.getSelectionModel().select(next);
	}

	//-------------------------------------------------------------------
	public void selectPreviousSessionTab() {
		int count = sessionTabs.getTabs().size();
		if (count <= 1) return;
		int prev = (sessionTabs.getSelectionModel().getSelectedIndex() - 1 + count) % count;
		sessionTabs.getSelectionModel().select(prev);
	}

	//-------------------------------------------------------------------
	private StackPane mapCard;
	private VBox bxLeft;
	private VBox bxRight;
	private boolean gamepadMode;

	//-------------------------------------------------------------------
	private void initLayout() {
		// Left column
		// Top should be the map, below should be a list of entities in the room.
		// Side panels are cards on the themed ground, like the start screen
		// TabPaneSkin clips the TabPane to its own bounds, which would cut
		// off a card's drop shadow. So TabPanes sit inside a card container.
		mapCard = new StackPane(mapTabs);
		StackPane rightCard = new StackPane(rightTabs);
		mapCard.getStyleClass().addAll("rr-card", "panel-card");
		roomEntitiesView.getStyleClass().addAll("rr-card", "panel-card");
		activeEffectsView.getStyleClass().addAll("rr-card", "panel-card");
		rightCard.getStyleClass().addAll("rr-card", "panel-card");
		bxLeft = new VBox(14, mapCard, roomEntitiesView);
		mapCard.setMinHeight(352);
		bxLeft.setMinWidth(352);
		bxLeft.setPrefWidth(352);
		VBox.setVgrow(mapCard, Priority.NEVER);
		VBox.setVgrow(roomEntitiesView, Priority.ALWAYS);
		
		// Right column
		// Top should be the active effects on the player
		// Below should be another tab with inventory and quests.
		bxRight = new VBox(14, activeEffectsView, rightCard);
		activeEffectsView.setMinHeight(352);
		bxRight.setMinWidth(352);
		bxRight.setPrefWidth(352);
		VBox.setVgrow(activeEffectsView, Priority.NEVER);
		VBox.setVgrow(rightCard, Priority.ALWAYS);

		// Center area (Channel tabs, internal MUDDockPane with frames around console, gauges, tfInput)
		bxGauges.setPadding(new Insets(4, 8, 4, 8));
		// Channels and console form one dark "screen" with a bezel
		VBox terminalCard = new VBox(channelTabs, dockPane);
		terminalCard.getStyleClass().add("terminal-card");
		VBox.setVgrow(dockPane, Priority.ALWAYS);
		VBox bxCenter = new VBox(10, terminalCard, foeBar, bxGauges, tfInput);
		VBox.setVgrow(terminalCard, Priority.ALWAYS);
		HBox.setHgrow(bxCenter, Priority.ALWAYS);

		// Play tab content: bxLeft + bxCenter + bxRight
		HBox bxPlay = new HBox(14, bxLeft, bxCenter, bxRight);
		bxPlay.setPadding(new Insets(12, 14, 12, 14));
		HBox.setHgrow(bxPlay, Priority.ALWAYS);
		VBox.setVgrow(bxPlay, Priority.ALWAYS);

		tabPlay = new Tab("Play", bxPlay);
		tabPlay.getStyleClass().addAll("session-tab", "dense");
		
		// Settings tab
		sessionSettingsView = new SessionSettingsView();
		tabSettings = new Tab("Settings", sessionSettingsView);

		// Triggers tab
		triggerEditorView = new TriggerEditorView();
		tabTriggers = new Tab("Triggers", triggerEditorView);
		
		// MXP tab
		TextArea mxpArea = new TextArea();
		mxpArea.setPromptText("No MXP custom tags defined for this session.");
		tabMXP = new Tab("MXP", mxpArea);

		// MSSP tab: shown dynamically once MSSP data is received
		msspView = new MSSPView();
		tabMSSP = new Tab("MSSP", msspView);

		// Debug tab: last received pipeline events
		debugView = new DebugEventView();
		tabDebug = new Tab("Debug", debugView);
		tabDebug.setOnSelectionChanged(_ -> debugView.setShowing(tabDebug.isSelected()));
		
		sessionTabs.getTabs().addAll(tabPlay, tabTriggers, tabSettings, tabDebug);
		sessionTabs.setMaxHeight(Double.MAX_VALUE);
		VBox.setVgrow(sessionTabs, Priority.ALWAYS);
		
		getChildren().addAll(sessionTabs);
	}
	
	//-------------------------------------------------------------------
	private void initInteractivity() {
		scroll.vvalueProperty().bind(historyPane.heightProperty());
		// Clickable OSC 8 hyperlinks (also created from MXP links)
		MUDLinkController linkController = new MUDLinkController(console.getLinkOwner(), this::sendInput, this::setInputLine);
		linkController.setTriggerDisableHandler(this::disableTriggerFromLink);
		console.setLinkHandler(linkController);
		console.setWriteTriggerHandler(this::openTriggerEditorWithSample);
		tfInput.setOnAction(_ -> {
        	logger.log(Level.INFO, "Typed {0}", tfInput.getText());
        	sendInput(tfInput.getText());
        	tfInput.clear();
        });
	}

	//-------------------------------------------------------------------
	private void disableTriggerFromLink(org.prelle.realmrunner.feature.trigger.TriggerScope scope, String ruleId) {
		if (session == null || session.getTriggerEngine() == null) {
			return;
		}
		var updatedOpt = session.getTriggerEngine().setRuleEnabled(scope, ruleId, false);
		if (updatedOpt.isEmpty()) {
			return;
		}
		var updated = updatedOpt.get();
		try {
			if (scope == org.prelle.realmrunner.feature.trigger.TriggerScope.WORLD) {
				org.prelle.realmrunner.feature.trigger.TriggerStore.saveWorldTriggers(
						session.getWorld(),
						session.getTriggerEngine().getRules(scope));
			} else if (session.getAccountLogin() != null) {
				org.prelle.realmrunner.feature.trigger.TriggerStore.saveAccountTriggers(
						session.getWorld(),
						session.getAccountLogin(),
						session.getTriggerEngine().getRules(scope));
			}
		} catch (java.io.IOException e) {
			logger.log(Level.WARNING, "Failed persisting disabled trigger {0}: {1}", updated.displayName(), e.getMessage());
		}
		if (console != null) {
			console.writeToTerminal("\u001b[95mTrigger " + updated.displayName() + " disabled\u001b[0m\r\n");
		}
		Runnable refreshUi = () -> triggerEditorView.updateRuleEnabledState(scope, ruleId, false);
		if (Platform.isFxApplicationThread()) {
			refreshUi.run();
		} else {
			Platform.runLater(refreshUi);
		}
	}

	//-------------------------------------------------------------------
	private void openTriggerEditorWithSample(String sampleText) {
		Runnable open = () -> {
			sessionTabs.getSelectionModel().select(tabTriggers);
			triggerEditorView.openNewTriggerWithSample(sampleText);
		};
		if (Platform.isFxApplicationThread()) {
			open.run();
		} else {
			Platform.runLater(open);
		}
	}

	//-------------------------------------------------------------------
	private boolean isMuddownSession() {
		return session != null && session.getConnection() != null && session.getConnection().isSupportsMUDDown();
	}

	//-------------------------------------------------------------------
	private void echoMuddownCommand(String text) {
		if (console != null && text != null && !text.isBlank()) {
			console.writeToTerminal("\u001b[32m> " + text + "\u001b[39m\r\n");
		}
	}

	//-------------------------------------------------------------------
	private void sendInput(String text) {
		if (isMuddownSession()) {
			echoMuddownCommand(text);
			session.sendUserInput(text);
		} else {
			console.sendUserInput(text);
		}
	}

	//-------------------------------------------------------------------
	/**
	 * Replace the input line, e.g. from a <code>prompt:</code> link
	 */
	private void setInputLine(String text) {
		tfInput.setText(text);
		tfInput.requestFocus();
		tfInput.positionCaret(text.length());
	}

	//-------------------------------------------------------------------
	/**
	 * GhosttyFX hands OSC 8 links to the {@link MUDLinkController}.
	 * @see org.prelle.realmrunner.network.MUDSessionUserInterface#getLinkCapabilities()
	 */
	@Override
	public Set<LinkCapability> getLinkCapabilities() {
		return LinkCapability.IMPLEMENTED;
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
		
		showMXPDefinitions(value.getMXPDefinitions());
		debugView.setRecorder(value.getRecorder());
		Runnable bindViews = () -> {
			triggerEditorView.bindSession(value);
			sessionSettingsView.bindSession(value, value.getConfig(), defaultConfig, configSaveHandler);
		};
		if (Platform.isFxApplicationThread()) {
			bindViews.run();
		} else {
			Platform.runLater(bindViews);
		}

		if (frameManager != null) {
			frameManager.setSessionHandlers(
					(pkg, json) -> {
						if (session != null && session.getGMCP() != null) {
							session.getGMCP().send(pkg, json);
						}
					},
					text -> {
						if (session != null) {
							session.sendUserInput(text);
						}
					},
					() -> session != null && !session.isClosed()
			);
			frameManager.notifyConnected();
		}

		if (tileMapView != null) {
			tileMapView.setGMCPSender((pkg, json) -> {
				if (session != null && session.getGMCP() != null) {
					session.getGMCP().send(pkg, json);
				}
			});
		}

		if (roomEntitiesView != null) {
			roomEntitiesView.setCommandSender(this::sendFromPanel);
		}

		if (inventoryView != null) {
			inventoryView.setCommandSender(this::sendFromPanel);
		}
		if (equipmentView != null) {
			equipmentView.setCommandSender(this::sendFromPanel);
		}

		if (questView != null) {
			questView.setCommandSender(this::sendFromPanel);
		}
	}

	//-------------------------------------------------------------------
	private void sendFromPanel(String text) {
		if (session != null) {
			if (isMuddownSession()) {
				echoMuddownCommand(text);
			}
			session.sendUserInput(text);
		}
	}

	//-------------------------------------------------------------------
	private void sessionDetailsChanged(MUDSession sess) {
		logger.log(Level.TRACE, "ENTER: sessionDetailsChanged");
		showMXPDefinitions(sess.getMXPDefinitions());
		logger.log(Level.TRACE, "LEAVE: sessionDetailsChanged");
	}

	//-------------------------------------------------------------------
	/**
	 * Show the custom MXP elements defined by the server in the MXP tab,
	 * or hide the tab if there are none.
	 */
	private void showMXPDefinitions(Optional<String> definitions) {
		Runnable update = () -> {
			if (definitions.isPresent() && !definitions.get().isBlank()) {
				if (!sessionTabs.getTabs().contains(tabMXP)) {
					// Keep the debug tab last
					int pos = sessionTabs.getTabs().indexOf(tabDebug);
					sessionTabs.getTabs().add(pos >= 0 ? pos : sessionTabs.getTabs().size(), tabMXP);
				}
				((TextArea) tabMXP.getContent()).setText(definitions.get());
			} else {
				sessionTabs.getTabs().remove(tabMXP);
			}
		};
		if (Platform.isFxApplicationThread()) {
			update.run();
		} else {
			Platform.runLater(update);
		}
	}

	//-------------------------------------------------------------------
	/**
	 * Show the MSSP properties sent by the server in the MSSP tab, keeping
	 * the debug tab last.
	 */
	private void showMSSPInfo(MSSPInfo info) {
		Runnable update = () -> {
			if (info != null && !info.isEmpty()) {
				if (!sessionTabs.getTabs().contains(tabMSSP)) {
					int pos = sessionTabs.getTabs().indexOf(tabDebug);
					sessionTabs.getTabs().add(pos >= 0 ? pos : sessionTabs.getTabs().size(), tabMSSP);
				}
				msspView.setMSSPInfo(info);
			} else {
				sessionTabs.getTabs().remove(tabMSSP);
			}
		};
		if (Platform.isFxApplicationThread()) {
			update.run();
		} else {
			Platform.runLater(update);
		}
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
				logger.log(Level.INFO, "MSSP Data: {0}", mssp.getMultiData());
				processMSSPInfo(MSSPInfo.fromEvent(mssp));
				return List.of();
			}
		} else if (event instanceof ConnectionLostEvent lost) {
			logger.log(Level.WARNING, "Connection lost!");
			if (frameManager != null) {
				frameManager.closeAll();
			}
			session.close();
			return List.of();
		} else if (event instanceof MapUpdateEvent mapEvent) {
			logger.log(Level.INFO, "UI received MapUpdateEvent: activeGraph={0} (rooms={1}), currentRoom={2}, zoneChanged={3}",
					mapEvent.getActiveGraph() != null ? mapEvent.getActiveGraph().getZoneId() : "null",
					mapEvent.getActiveGraph() != null ? mapEvent.getActiveGraph().size() : 0,
					mapEvent.getCurrentRoom() != null ? mapEvent.getCurrentRoom().getId() : "null",
					mapEvent.isZoneChanged());
			onMapUpdate(mapEvent);
			return List.of();
		} else if (event instanceof ChannelDefinitionsEvent chanDefs) {
			onChannelDefinitions(chanDefs);
			return List.of();
		} else if (event instanceof ChannelMessageEvent chanMsg) {
			onChannelMessage(chanMsg);
			return List.of();
		} else if (event instanceof ResourceDefinitionEvent resDefEvent) {
			onResourceDefinitions(resDefEvent);
			return List.of();
		} else if (event instanceof ResourceUpdateEvent resUpdEvent) {
			onResourceUpdates(resUpdEvent);
			return List.of();
		} else if (event instanceof WebviewOpen webOpen) {
			onWebViewOpen(webOpen);
			return List.of();
		} else if (event instanceof WebviewClose webClose) {
			onWebViewClose(webClose);
			return List.of();
		} else if (event instanceof FrameOpen frameOpen) {
//			onFrameOpen(frameOpen);
			return List.of();
		} else if (event instanceof FrameClose frameClose) {
//			onFrameClose(frameClose);
			return List.of();
		} else if (event instanceof EntityListEvent entityListEv) {
			onEntityList(entityListEv);
			return List.of();
		} else if (event instanceof EntityListAddEvent entityAddEv) {
			onEntityListAdd(entityAddEv);
			return List.of();
		} else if (event instanceof EntityListRemoveEvent entityRemEv) {
			onEntityListRemove(entityRemEv);
			return List.of();
		} else if (event instanceof QuestListEvent questListEv) {
			onQuestList(questListEv);
			return List.of();
		} else if (event instanceof CharTraitsEvent traitsEv) {
			onCharTraits(traitsEv);
			return List.of();
		} else if (event instanceof GMCPCommandEvent gmcp) {
			processGMCP(gmcp.getCommand());
			return List.of();
		} else if (event instanceof MXPDefinitionsEvent mxpDefs) {
			showMXPDefinitions(Optional.of(mxpDefs.allAsText()));
			return List.of();
		} else if (event instanceof MXPLinkEvent link) {
			// TODO: make the linked text clickable in the terminal
			logger.log(Level.DEBUG, "MXP link: {0}", link);
			return List.of();
		} else if (event instanceof OptionStateEvent state) {
			if (session != null && state.getOption() != null) {
				int code = state.getOption().getOptionCode();
				if (code == 1 || code == 3 || code == 34) {
					session.updateTelnetInputOption(code, state.isActive());
					if (inputModeListener != null) {
						Platform.runLater(inputModeListener);
					}
				}
			}
			return List.of();
		} else if (event instanceof org.prelle.realmrunner.network.MUDDownMessageEvent muddown) {
			// Structured MUDdown envelope (rendered ANSI already passed separately)
			// TODO: feed room, entities, and meta.inventoryState into side panels
			logger.log(Level.DEBUG, "MUDdown envelope: {0}", muddown);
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
		logger.log(Level.INFO, "process GMCP command: {0}", gmcpCommand.getCommandName());
		switch (gmcpCommand) {
		case Vitals vitals -> onGmcpVitals(vitals);
		case MaxStats maxStats -> onGmcpMaxStats(maxStats);
		case org.prelle.mud4j.gmcp.Char.Status status -> onGmcpStatus(status);
		case org.prelle.mud4j.gmcp.mudforge.MudForgeMapEnv env -> onMudForgeEnv(env);
		case AardwolfChannel comm -> onCommChannel(comm);
		case WebviewOpen webOpen -> onWebViewOpen(webOpen);
		case WebviewClose webClose -> onWebViewClose(webClose);
		case Tilesets tilesets -> {
			ensureTilemapTabVisible();
			if (tileMapView != null) tileMapView.handleTilesets(tilesets);
		}
		case TilemapInfo info -> {
			ensureTilemapTabVisible();
			if (tileMapView != null) tileMapView.handleTilemapInfo(info);
		}
		case TilemapUpdate update -> {
			ensureTilemapTabVisible();
			if (tileMapView != null) tileMapView.handleTilemapUpdate(update);
		}
		case GMCPRoomEntities entities -> {
			if (roomEntitiesView != null) roomEntitiesView.handleEntities(entities);
		}
		case CharItemsList itemsList -> {
			if (itemsList.getLocation() == null || itemsList.getLocation() == LocationType.INVENTORY) {
				if (inventoryView != null) inventoryView.handleCharItemsList(itemsList);
			}
		}
		case CharItemsAdd itemsAdd -> {
			if (itemsAdd.getLocation() == null || itemsAdd.getLocation() == LocationType.INVENTORY) {
				if (inventoryView != null) inventoryView.handleCharItemsAdd(itemsAdd);
			}
		}
		case CharItemsRemove itemsRemove -> {
			if (itemsRemove.getLocation() == null || itemsRemove.getLocation() == LocationType.INVENTORY) {
				if (inventoryView != null) inventoryView.handleCharItemsRemove(itemsRemove);
			}
		}
		case CharItemsUpdate itemsUpdate -> {
			if (itemsUpdate.getLocation() == null || itemsUpdate.getLocation() == LocationType.INVENTORY) {
				if (inventoryView != null) inventoryView.handleCharItemsUpdate(itemsUpdate);
			}
		}
		default -> {
			if (roomEntitiesView != null && gmcpCommand.getCommandName() != null && gmcpCommand.getCommandName().equalsIgnoreCase("mudstd.room.entities")) {
				roomEntitiesView.handleEntitiesJson(gmcpCommand.getPayload());
			} else if (inventoryView != null && gmcpCommand.getCommandName() != null && gmcpCommand.getCommandName().startsWith("char.items.")) {
				inventoryView.handleGMCP(gmcpCommand.getCommandName(), gmcpCommand.getPayload());
			} else if (tileMapView != null && gmcpCommand.getCommandName() != null && gmcpCommand.getCommandName().startsWith("mudstd.tilemap.")) {
				ensureTilemapTabVisible();
				String subName = gmcpCommand.getCommandName().substring("mudstd.tilemap.".length());
				if ("tilesets".equalsIgnoreCase(subName)) {
					tileMapView.handleTilesetsJson(gmcpCommand.getPayload());
				} else if ("info".equalsIgnoreCase(subName)) {
					tileMapView.handleTilemapInfoJson(gmcpCommand.getPayload());
				} else if ("update".equalsIgnoreCase(subName)) {
					tileMapView.handleTilemapUpdateJson(gmcpCommand.getPayload());
				}
			}
		}
		}

		if (frameManager != null) {
			String pkg = gmcpCommand.getCommandName();
			String json = gmcpCommand.getPayload();
			if (json == null) {
				try {
					json = new com.google.gson.Gson().toJson(gmcpCommand);
				} catch (Exception e) {
					logger.log(Level.DEBUG, "Could not serialize GMCP command to JSON: {0}", e.getMessage());
				}
			}
			frameManager.dispatchGMCP(pkg, json);
		}
	}

	//-------------------------------------------------------------------
	private void ensureTilemapTabVisible() {
		Platform.runLater(() -> {
			if (tabTilemap != null && !mapTabs.getTabs().contains(tabTilemap)) {
				mapTabs.getTabs().add(0, tabTilemap);
				mapTabs.getSelectionModel().select(tabTilemap);
			}
		});
	}

	//-------------------------------------------------------------------
	private void onWebViewOpen(WebviewOpen webOpen) {
		if (webOpen == null || frameManager == null) return;
		logger.log(Level.INFO, "onWebViewOpen: id={0}, url={1}, dock={2}", webOpen.getId(), webOpen.getUrl(), webOpen.getDock());
		frameManager.openWebview(
				webOpen.getId(),
				webOpen.getUrl(),
				webOpen.getDock(),
				webOpen.getWidth(),
				webOpen.getHeight(),
				webOpen.getHttpRequestHeaders()
		);
	}

	//-------------------------------------------------------------------
	private void onWebViewClose(WebviewClose webClose) {
		if (webClose == null || frameManager == null) return;
		logger.log(Level.INFO, "onWebViewClose: id={0}", webClose.getId());
		frameManager.closeFrame(webClose.getId());
	}

	//-------------------------------------------------------------------
	private void onMapUpdate(MapUpdateEvent mapEvent) {
		MapGraph activeGraph = mapEvent.getActiveGraph();
		logger.log(Level.INFO, "onMapUpdate: activeGraph={0}, rooms={1}, currentRoom={2}, mapView.graph={3}",
				activeGraph != null ? activeGraph.getZoneId() : "null",
				activeGraph != null ? activeGraph.size() : 0,
				mapEvent.getCurrentRoom() != null ? mapEvent.getCurrentRoom().getId() : "null",
				mapView.getMapGraph() != null ? mapView.getMapGraph().getZoneId() : "null");
		if (mapEvent.getWorldMap() != null) {
			var palette = mapEvent.getWorldMap().getTerrainPalette();
			Platform.runLater(() -> mapView.setTerrainPalette(palette));
		}
		if (activeGraph != null) {
			Platform.runLater(() -> {
				if (mapView.getMapGraph() != activeGraph) {
					logger.log(Level.INFO, "mapView.setMapGraph({0})", activeGraph.getZoneId());
					mapView.setMapGraph(activeGraph);
				} else {
					logger.log(Level.INFO, "mapView redraw on existing graph ({0} rooms)", activeGraph.size());
					if (mapView.isAutoCenter() && activeGraph.getCurrentRoom() != null) {
						mapView.centerOnRoom(activeGraph.getCurrentRoom());
					}
					mapView.redraw();
					mapView.updateHud();
				}
			});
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
	record ParsedVital(String key, String displayName, double current, double max, String color) {}

	private void onResourceDefinitions(ResourceDefinitionEvent event) {
		if (event == null || event.data() == null) return;
		Platform.runLater(() -> {
			Map<String, ResourceBar> existing = new LinkedHashMap<>();
			for (var node : bxGauges.getChildren()) {
				if (node instanceof ResourceBar rb) {
					existing.put(rb.getKey(), rb);
				}
			}

			List<ResourceDefinition> defs = event.data();
			List<String> keysToShow = event.keysToShow() != null && event.keysToShow().length > 0
					? List.of(event.keysToShow())
					: defs.stream().map(ResourceDefinition::getId).toList();

			bxGauges.getChildren().clear();
			for (ResourceDefinition def : defs) {
				if (keysToShow.contains(def.getId())) {
					ResourceBar bar = existing.get(def.getId());
					if (bar == null) {
						String color = def.getRgb() != null && !def.getRgb().isBlank() ? def.getRgb() : getColorForVital(def.getId());
						String name = def.getName() != null ? def.getName() : getDisplayName(def.getId());
						String abbrev = def.getShortName() != null ? def.getShortName() : name;
						bar = new ResourceBar(def.getId(), name, abbrev, color);
					} else {
						bar.setDefinition(def);
					}
					HBox.setHgrow(bar, Priority.ALWAYS);
					bxGauges.getChildren().add(bar);
				}
			}
		});
	}

	private void onResourceUpdates(ResourceUpdateEvent event) {
		if (event == null || event.resources() == null) return;
		Platform.runLater(() -> {
			Map<String, ResourceBar> existing = new LinkedHashMap<>();
			for (var node : bxGauges.getChildren()) {
				if (node instanceof ResourceBar rb) {
					existing.put(rb.getKey(), rb);
				}
			}

			for (Map.Entry<String, Resource> entry : event.resources().entrySet()) {
				String key = entry.getKey();
				Resource rsrc = entry.getValue();
				ResourceBar bar = existing.get(key);
				if (bar == null) {
					String color = (rsrc.getDefinition() != null && rsrc.getDefinition().getRgb() != null)
							? rsrc.getDefinition().getRgb() : getColorForVital(key);
					String name = rsrc.getName() != null ? rsrc.getName() : getDisplayName(key);
					String abbrev = rsrc.getShortName() != null ? rsrc.getShortName() : name;
					bar = new ResourceBar(key, name, abbrev, color);
					HBox.setHgrow(bar, Priority.ALWAYS);
					bxGauges.getChildren().add(bar);
					existing.put(key, bar);
				}
				bar.update(rsrc);
			}
		});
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

	/**
	 * Find the resources to show in a Char.Vitals package. Every number is a
	 * candidate, but only one bar per kind (HP, MANA, MOVE) is shown, and values
	 * the server sends a maximum for are preferred - those are most likely resources,
	 * unlike counters like "xp", "level" or "practices".
	 *
	 * @param knownMax Maximum values known from Char.MaxStats
	 */
	static List<ParsedVital> parseVitals(Map<String, Object> map, Map<String, Double> knownMax) {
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
		Set<String> noMax = new HashSet<>();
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
			} else if (knownMax != null && knownMax.containsKey(key)) {
				max = knownMax.get(key);
			} else {
				noMax.add(key);
			}

			String displayName = getDisplayName(key);
			String color = getColorForVital(key);
			result.add(new ParsedVital(key, displayName, current, max, color));
		}

		// 4. Sort by priority (HP -> MANA -> MOVE -> others), within the same
		//    priority values with a maximum first (stable: keeps server order otherwise)
		result.sort(Comparator.<ParsedVital>comparingInt(v -> getVitalPriority(v.key()))
				.thenComparing(v -> noMax.contains(v.key())));

		// 5. Only one bar per known kind - e.g. "sp" next to "mana" would be a second MANA
		List<ParsedVital> unique = new ArrayList<>();
		Set<Integer> kindsSeen = new HashSet<>();
		for (ParsedVital pv : result) {
			int prio = getVitalPriority(pv.key());
			if (prio < 10 && !kindsSeen.add(prio)) continue;
			unique.add(pv);
		}

		// 6. Limit to the first 3 vitals
		return unique.stream().limit(3).toList();
	}

	private final static String[] MUDFORGE_SKY  = {"clear", "cloudy", "rain", "storm", "snow", "fog"};
	private final static String[] MUDFORGE_WIND = {"calm", "breeze", "gusty", "windy", "gale", "storm"};

	/**
	 * MudForge.Map.Env: time and weather, shown in the map corner,
	 * e.g. "18:00 · dusk · clear · breeze"
	 */
	private void onMudForgeEnv(org.prelle.mud4j.gmcp.mudforge.MudForgeMapEnv env) {
		if (env == null || env.getHour() < 0 || env.getHour() > 23) return;
		int h = env.getHour();
		String light = (h >= 7 && h <= 17) ? "day" : (h == 6) ? "dawn" : (h == 18) ? "dusk" : "night";
		int sky = env.getSky();
		int wind = env.getWind();
		String text = String.format("%02d:00 \u00b7 %s \u00b7 %s \u00b7 %s", h, light,
				(sky >= 0 && sky < MUDFORGE_SKY.length) ? MUDFORGE_SKY[sky] : MUDFORGE_SKY[1],
				(wind >= 0 && wind < MUDFORGE_WIND.length) ? MUDFORGE_WIND[wind] : "");
		Platform.runLater(() -> {
			if (mapView != null) mapView.setEnvironment(text);
		});
	}

	/**
	 * Aardwolf-style MUDs report the opponent flat in Char.Status ("enemy", "enemypct")
	 */
	private void onGmcpStatus(org.prelle.mud4j.gmcp.Char.Status status) {
		if (status == null || !FoeInfo.hasEnemyData(status)) return;
		FoeInfo foe = FoeInfo.fromStatus(status);
		Platform.runLater(() -> foeBar.update(foe));
	}

	private void onGmcpVitals(Vitals vitals) {
		if (vitals == null) return;
		this.lastVitals = vitals;
		// Opponent as reported by some MUDs inside Char.Vitals - only if the
		// package carries such data, to not hide an opponent known from Char.Status
		if (FoeInfo.hasFoeData(vitals)) {
			FoeInfo foe = FoeInfo.fromVitals(vitals);
			Platform.runLater(() -> foeBar.update(foe));
		}
		List<ParsedVital> parsedList = parseVitals(vitals, maxVitals);
		if (parsedList.isEmpty()) return;

		Platform.runLater(() -> {
			Map<String, ResourceBar> existing = new LinkedHashMap<>();
			for (var node : bxGauges.getChildren()) {
				if (node instanceof ResourceBar rb) {
					existing.put(rb.getKey(), rb);
				}
			}

			Set<String> newKeys = parsedList.stream().map(ParsedVital::key).collect(Collectors.toSet());
			boolean structureChanged = existing.size() != parsedList.size() || !existing.keySet().equals(newKeys);

			if (structureChanged) {
				bxGauges.getChildren().clear();
				for (ParsedVital pv : parsedList) {
					ResourceBar bar = new ResourceBar(pv.key(), pv.displayName(), pv.displayName(), pv.color());
					HBox.setHgrow(bar, Priority.ALWAYS);
					bar.update(pv.current(), pv.max());
					bxGauges.getChildren().add(bar);
				}
			} else {
				for (ParsedVital pv : parsedList) {
					ResourceBar bar = existing.get(pv.key());
					if (bar != null) {
						bar.update(pv.current(), pv.max());
					}
				}
			}
		});
	}

	//-------------------------------------------------------------------
	private void onChannelDefinitions(ChannelDefinitionsEvent event) {
		if (event == null || event.channels() == null) {
			return;
		}
		Platform.runLater(() -> {
			for (ChannelDefinition def : event.channels()) {
				ChannelTab targetTab = null;
				for (Tab tab : channelTabs.getTabs()) {
					if (tab instanceof ChannelTab cTab && def.id().equalsIgnoreCase(cTab.getChannelId())) {
						targetTab = cTab;
						break;
					}
				}

				if (targetTab == null) {
					targetTab = new ChannelTab(def);
					channelTabs.getTabs().add(targetTab);
				} else {
					targetTab.updateDefinition(def);
				}
			}
		});
	}

	//-------------------------------------------------------------------
	private void onChannelMessage(ChannelMessageEvent event) {
		if (event == null || event.channelId() == null) {
			return;
		}
		String channelId = event.channelId();
		String msg = event.message();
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
	private void onCommChannel(AardwolfChannel comm) {
		if (comm == null || comm.getChan() == null) {
			return;
		}
		onChannelMessage(new ChannelMessageEvent(comm.getChan(), comm.getPlayer(), org.prelle.realmrunner.gmcp.InlineColorCodes.toAnsi(comm.getDisplayText())));
	}

	//-------------------------------------------------------------------
	private void onEntityList(EntityListEvent event) {
		logger.log(Level.DEBUG, "onEntityList: scope={0}, count={1}", event.scope(), event.entities().size());
		if (event.scope() == EntityListScope.ROOM) {
			if (roomEntitiesView != null) {
				roomEntitiesView.handleEntityList(event);
			}
		} else if (event.scope() == EntityListScope.INVENTORY) {
			if (inventoryView != null) {
				inventoryView.handleEntityList(event);
			}
		} else if (event.scope() == EntityListScope.EQUIPMENT) {
			ensureEquipmentTab();
			equipmentView.handleEntityList(event);
		}
	}

	//-------------------------------------------------------------------
	private void onEntityListAdd(EntityListAddEvent event) {
		logger.log(Level.DEBUG, "onEntityListAdd: scope={0}, item={1}", event.scope(), event.item());
		if (event.scope() == EntityListScope.ROOM) {
			if (roomEntitiesView != null) {
				roomEntitiesView.handleEntityAdd(event);
			}
		} else if (event.scope() == EntityListScope.INVENTORY) {
			if (inventoryView != null) {
				inventoryView.handleEntityAdd(event);
			}
		} else if (event.scope() == EntityListScope.EQUIPMENT) {
			ensureEquipmentTab();
			equipmentView.handleEntityAdd(event);
		}
	}

	//-------------------------------------------------------------------
	private void onEntityListRemove(EntityListRemoveEvent event) {
		logger.log(Level.DEBUG, "onEntityListRemove: scope={0}, id={1}, name={2}", event.scope(), event.id(), event.name());
		if (event.scope() == EntityListScope.ROOM) {
			if (roomEntitiesView != null) {
				roomEntitiesView.handleEntityRemove(event);
			}
		} else if (event.scope() == EntityListScope.INVENTORY) {
			if (inventoryView != null) {
				inventoryView.handleEntityRemove(event);
			}
		} else if (event.scope() == EntityListScope.EQUIPMENT) {
			equipmentView.handleEntityRemove(event);
		}
	}

	//-------------------------------------------------------------------
	/**
	 * Show the equipment tab directly after the inventory tab, without
	 * stealing the focus
	 */
	private void ensureEquipmentTab() {
		Platform.runLater(() -> {
			if (!rightTabs.getTabs().contains(tabEquipment)) {
				int idx = rightTabs.getTabs().indexOf(tabInventory);
				rightTabs.getTabs().add(idx < 0 ? rightTabs.getTabs().size() : idx + 1, tabEquipment);
			}
		});
	}

	//-------------------------------------------------------------------
	public EntitiesView getEquipmentView() {
		return equipmentView;
	}

	//-------------------------------------------------------------------
	private void onQuestList(QuestListEvent event) {
		logger.log(Level.DEBUG, "onQuestList: count={0}", event.quests().size());
		Platform.runLater(() -> {
			if (!rightTabs.getTabs().contains(tabQuests)) {
				// First quest data: add the tab at the front and focus it (like Tilemap)
				rightTabs.getTabs().add(0, tabQuests);
				rightTabs.getSelectionModel().select(tabQuests);
			}
			questView.handleQuestList(event);
		});
	}

	//-------------------------------------------------------------------
	private void onCharTraits(CharTraitsEvent event) {
		logger.log(Level.DEBUG, "onCharTraits: kind={0}, count={1}", event.kind(), event.traits().size());
		boolean isStats = event.kind() == CharTraitsEvent.Kind.STATS;
		Tab tab = isStats ? tabStats : tabSkills;
		Platform.runLater(() -> {
			if (event.definition() != null && !rightTabs.getTabs().contains(tab)) {
				// First definition: add the tab at the front and focus it (like Tilemap)
				rightTabs.getTabs().add(0, tab);
				rightTabs.getSelectionModel().select(tab);
			}
			if (isStats) {
				statsView.handleTraits(event);
				// Skills show the stats they are based on
				skillsView.setStats(event);
			} else {
				skillsView.handleTraits(event);
			}
		});
	}

	//-------------------------------------------------------------------
	public QuestView getQuestView() {
		return questView;
	}

	//-------------------------------------------------------------------
	public ActiveEffectsView getActiveEffectsView() {
		return activeEffectsView;
	}

	//-------------------------------------------------------------------
	public EntitiesView getInventoryView() {
		return inventoryView;
	}

	//-------------------------------------------------------------------
	public RoomEntitiesView getRoomEntitiesView() {
		return roomEntitiesView;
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

	private void processMSSPInfo(MSSPInfo info) {
		if (info == null || info.isEmpty()) return;
		showMSSPInfo(info);
		if (msspListener != null) {
			msspListener.accept(info);
		}
	}

}
