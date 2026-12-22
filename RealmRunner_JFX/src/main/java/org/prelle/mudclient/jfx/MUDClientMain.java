package org.prelle.mudclient.jfx;

import java.io.ByteArrayOutputStream;
import java.io.FileNotFoundException;
import java.io.FileReader;
import java.io.IOException;
import java.io.PipedWriter;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.net.URI;
import java.net.UnknownHostException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import org.prelle.ansi.AParsedElement;
import org.prelle.ansi.commands.DeviceAttributes;
import org.prelle.ansi.commands.DeviceAttributes.Variant;
import org.prelle.realmrunner.network.Config;
import org.prelle.realmrunner.network.DataFileManager;
import org.prelle.realmrunner.network.MUDSession;
import org.prelle.realmrunner.network.MainConfig;
import org.prelle.realmrunner.network.PlayHistory;
import org.prelle.realmrunner.gmcp.ServerHello;
import org.prelle.realmrunner.mssp.MSSPInfo;
import org.prelle.realmrunner.mssp.MSSPScanner;
import org.prelle.mudclient.jfx.gamepad.GamepadActionBar;
import org.prelle.mudclient.jfx.gamepad.QuickRadialMenu;
import org.prelle.mudclient.jfx.input.InputActionDispatcher;
import org.prelle.mudclient.jfx.input.LinuxJsGamepadReader;
import org.prelle.mudclient.jfx.shell.AppProfile;
import org.prelle.mudclient.jfx.shell.AppShell;
import org.prelle.mudclient.jfx.shell.DesktopShell;
import org.prelle.mudclient.jfx.shell.GamepadShell;
import org.prelle.mudclient.jfx.shell.OverlayHost;
import org.prelle.mudclient.jfx.theme.AppThemes;
import org.prelle.mudclient.jfx.theme.ThemeSwitcher;
import org.prelle.mudclient.jfx.welcome.KnownWorld;
import org.prelle.realmrunner.input.InputAction;
import org.prelle.realmrunner.network.SoundManager;
import org.prelle.realmrunner.network.WebsocketMUDConnection;
import org.prelle.realmrunner.network.WorldAccount;
import org.prelle.realmrunner.platform.NoOpPlatformIntegration;
import org.prelle.realmrunner.platform.PlatformIntegration;
import org.prelle.realmrunner.platform.RuntimeEnvironmentDetector;
import org.prelle.realmrunner.platform.UIMode;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.introspector.Property;
import org.yaml.snakeyaml.nodes.NodeTuple;
import org.yaml.snakeyaml.nodes.Tag;
import org.yaml.snakeyaml.representer.Representer;

import com.graphicmud.Localization;
import com.graphicmud.symbol.DefaultSymbolManager;
import com.graphicmud.symbol.SymbolManager;

import javafx.application.Application;
import javafx.application.Platform;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.stage.Stage;

/**
 *
 */
public class MUDClientMain extends Application {

	private final static Logger logger = System.getLogger("MUDClientMain");

	static record HistoryEntry(String text, Node node) {
	}

	private MainConfig mainConfig;
	private PlayHistory playHistory;

	private SymbolManager symbols;

	private WelcomePane welcome;
	private TabPane tabs;
	
	private List<HistoryEntry> history;
	private Session session;
	private Map<MUDSession, Tab> sessionTabs;
	
	private static final BooleanProperty darkMode = new SimpleBooleanProperty(false);

	public static BooleanProperty darkModeProperty() {
		return darkMode;
	}

	public static boolean isDarkMode() {
		return darkMode.get();
	}

	private BooleanProperty musicEnabled = new SimpleBooleanProperty(true);
	private BooleanProperty soundEnabled = new SimpleBooleanProperty(true);
	private SwitchIconButton btnMusic, btnSound;
	private ThemeSwitcher themeSwitcher;
	
	private SoundManager soundManager;
	private final AtomicBoolean rescanRunning = new AtomicBoolean(false);

	private AppProfile appProfile = AppProfile.defaultRealmRunner();
	private PlatformIntegration platformIntegration = NoOpPlatformIntegration.INSTANCE;
	private javafx.animation.Timeline platformCallbackLoop;
	private UIMode activeUiMode = UIMode.DESKTOP;
	private AppShell appShell;
	private GamepadActionBar gamepadActionBar;
	private InputActionDispatcher inputDispatcher;
	private LinuxJsGamepadReader gamepadReader;
	private final Map<MUDSession, Config> sessionConfigs = new LinkedHashMap<>();

	//-------------------------------------------------------------------
	/**
	 * @param args
	 */
	public static void main(String[] args) {
		Application.launch(args);

	}

	//-------------------------------------------------------------------
	/**
	 * @see javafx.application.Application#init()
	 */
	@Override
	public void init() {
		history = new ArrayList<MUDClientMain.HistoryEntry>();
		sessionTabs = new LinkedHashMap<>();
		appProfile = AppProfile.load();
		platformIntegration = PlatformIntegration.loadDefault();
		if (platformIntegration.initialize()) {
			logger.log(Level.INFO, "Platform integration active: {0} (deck={1}, bigPicture={2})",
					platformIntegration.getClass().getSimpleName(),
					platformIntegration.isSteamDeck(),
					platformIntegration.isBigPictureMode());
		}
		inputDispatcher = new InputActionDispatcher();
		String symbolOverride = System.getProperty("realmrunner.symbolsDir");
		Path symbolsPath = (symbolOverride != null && !symbolOverride.isBlank())
				? Paths.get(symbolOverride)
				: Paths.get("/home/prelle/git/MUD2024/Example MUD", "src/main/resources/static/symbols");
		if (Files.isDirectory(symbolsPath)) {
			symbols = new DefaultSymbolManager(
					symbolsPath,
					new com.graphicmud.symbol.jfx.JavaFXTileGraphicLoader());
		} else {
			logger.log(Level.DEBUG, "Optional local symbols directory not found: {0}", symbolsPath);
		}
		try {
			readConfig();
			DataFileManager.configure(mainConfig);
			playHistory = PlayHistory.loadDefault();
			soundManager = new JavaFXSoundManager();
			
			Localization.addPropertiesFrom("Localization");
		} catch (IOException e) {
			// TODO Auto-generated catch block
			e.printStackTrace();
		}
		UIMode configuredMode = (mainConfig != null) ? mainConfig.getUiMode() : UIMode.AUTO;
		activeUiMode = RuntimeEnvironmentDetector.detect(
				getParameters() != null ? getParameters().getRaw() : List.of(),
				configuredMode,
				platformIntegration);
		logger.log(Level.INFO, "Selected UI mode: {0} (profile={1})", activeUiMode, appProfile.appTitle());
	}

	//-------------------------------------------------------------------
	@Override
	public void stop() {
		if (platformCallbackLoop != null) {
			platformCallbackLoop.stop();
		}
		if (gamepadReader != null) {
			gamepadReader.close();
		}
		if (platformIntegration != null) {
			platformIntegration.shutdown();
		}
	}

	//-------------------------------------------------------------------
	private void initComponents() {
		if (mainConfig != null) {
			musicEnabled.set(mainConfig.getMusic() == null || mainConfig.getMusic());
			soundEnabled.set(mainConfig.getSound() == null || mainConfig.getSound());
		}
		btnMusic = new SwitchIconButton(musicEnabled, "musical-note.png", "no-music.png", "Toggle game music");
		btnSound = new SwitchIconButton(soundEnabled, "sound-waves.png", "no-sound.png", "Toggle game sounds");
		themeSwitcher = new ThemeSwitcher();
		themeSwitcher.setOnThemeChanged(AppThemes::saveChoice);
	}

	//-------------------------------------------------------------------
	private void initInteractivity() {
		// Views drawing on a canvas (e.g. MapView) follow light/dark
		AppThemes.addListener(theme -> darkMode.set(theme.dark()));
		btnMusic.setOnAction( (_) -> {
			boolean next = !musicEnabled.get();
			musicEnabled.set(next);
			if (mainConfig != null) {
				mainConfig.setMusic(next);
				saveConfig();
			}
		});
		btnSound.setOnAction( (_) -> {
			boolean next = !soundEnabled.get();
			soundEnabled.set(next);
			if (mainConfig != null) {
				mainConfig.setSound(next);
				saveConfig();
			}
		});
	}

	//-------------------------------------------------------------------
	/**
	 * @see javafx.application.Application#start(javafx.stage.Stage)
	 */
	@Override
	public void start(Stage stage) throws Exception {
		tabs = new TabPane();
		// Add welcome pane unless a specialized game profile skips it
		welcome = new WelcomePane((name, cfg, account) -> connectWith(name, cfg, account, stage));
		welcome.setOnWorldSettingsSaved((name, cfg, accounts) -> {
			if (mainConfig != null && name != null && !name.isBlank() && cfg != null) {
				mainConfig.addWorld(name, cfg);
				saveConfig();
			}
			if (playHistory != null) {
				playHistory.updateWorldSettings(name, cfg, accounts);
				welcome.setData(mainConfig, playHistory);
			}
		});
		welcome.setOnRescan(this::rescanMissingMSSP);
		if (!appProfile.skipWelcomeScreen()) {
			var mainTab = new Tab("Start", welcome);
			mainTab.setClosable(false);
			tabs.getTabs().add(mainTab);
		}
		
		welcome.setData(mainConfig, playHistory);
		
		initComponents();
		initInteractivity();

		Node centerNode = tabs;
		if (activeUiMode == UIMode.GAMEPAD) {
			GamepadShell gamepadShell = new GamepadShell(btnSound, btnMusic, themeSwitcher);
			gamepadShell.setConfiguredUiMode(mainConfig != null ? mainConfig.getUiMode() : UIMode.AUTO);
			gamepadShell.setRichPresenceEnabled(mainConfig != null && mainConfig.isRichPresenceEnabled());
			gamepadShell.setOnUiModeChanged(mode -> {
				if (mainConfig != null) {
					mainConfig.setUiMode(mode);
					saveConfig();
				}
			});
			gamepadShell.setOnRichPresenceChanged(enabled -> {
				if (mainConfig != null) {
					mainConfig.setRichPresenceEnabled(enabled);
					saveConfig();
				}
				if (!enabled) {
					platformIntegration.clearRichPresence();
				}
			});
			gamepadShell.setOnQuickMenuRequested(this::openQuickMenu);
			gamepadShell.setOnQuitRequested(Platform::exit);
			appShell = gamepadShell;

			BorderPane gamepadContent = new BorderPane(tabs);
			gamepadActionBar = new GamepadActionBar();
			gamepadActionBar.setOnQuickAction(cmd -> {
				MUDSessionUserInterfaceJFX ui = getActiveSessionUI();
				if (ui != null) {
					ui.sendCommand(cmd);
				}
			});
			gamepadContent.setBottom(gamepadActionBar);
			centerNode = gamepadContent;

			tabs.getSelectionModel().selectedItemProperty().addListener((_, _, _) -> updateGamepadContext());
		} else {
			appShell = new DesktopShell(btnSound, btnMusic, themeSwitcher);
		}

		Scene scene = appShell.install(stage, centerNode, appProfile);
		welcome.setOverlayHost(appShell.getOverlayHost());
		updateGamepadContext();
		var customCss = MUDClientMain.class.getResource("/org/prelle/mudclient/jfx/realmrunner.css");
		if (customCss != null) {
			// Ensure realmrunner.css sits before gamepad.css when both are active
			scene.getStylesheets().add(0, customCss.toExternalForm());
		}
		AppThemes.apply(scene, AppThemes.savedOrDefault());
		themeSwitcher.refresh();

		scene.addEventFilter(KeyEvent.KEY_PRESSED, this::handleSceneKeyPressed);
		if (platformIntegration.isAvailable()) {
			platformCallbackLoop = new javafx.animation.Timeline(
					new javafx.animation.KeyFrame(
							javafx.util.Duration.millis(100),
							_ -> platformIntegration.runCallbacks()));
			platformCallbackLoop.setCycleCount(javafx.animation.Animation.INDEFINITE);
			platformCallbackLoop.play();
		}
		if (activeUiMode == UIMode.GAMEPAD) {
			gamepadReader = new LinuxJsGamepadReader(action -> Platform.runLater(() -> dispatchAction(action)));
			gamepadReader.start();
		}
		stage.show();

		if (appProfile.skipWelcomeScreen() && appProfile.hasDirectTarget()) {
			Config directConfig = new Config();
			directConfig.setUrl(appProfile.fixedServerUri());
			String worldName = appProfile.fixedWorldName() != null ? appProfile.fixedWorldName() : appProfile.appTitle();
			connectWith(worldName, directConfig, null, stage);
		}
		
		Platform.accessibilityActiveProperty().addListener( (_,_,n ) -> {
			logger.log(Level.INFO, "Accessibility is now {0}", n?"active":"inactive");
		});
	}

	//-------------------------------------------------------------------
	private void handleSceneKeyPressed(KeyEvent event) {
		if (inputDispatcher == null) {
			return;
		}
		OverlayHost host = (appShell != null) ? appShell.getOverlayHost() : null;
		boolean overlayOpen = host != null && host.hasOverlay();
		if (overlayOpen && event.getCode() != javafx.scene.input.KeyCode.ESCAPE
				&& event.getCode() != javafx.scene.input.KeyCode.F10) {
			return;
		}
		boolean typingInText = tabs != null
				&& tabs.getScene() != null
				&& tabs.getScene().getFocusOwner() instanceof javafx.scene.control.TextInputControl;
		boolean isArrowKey = !event.isControlDown() && !event.isAltDown()
				&& (event.getCode() == javafx.scene.input.KeyCode.UP
						|| event.getCode() == javafx.scene.input.KeyCode.DOWN
						|| event.getCode() == javafx.scene.input.KeyCode.LEFT
						|| event.getCode() == javafx.scene.input.KeyCode.RIGHT);
		// When no session is active (start screen), keep Arrow keys for normal UI focus navigation
		if (getActiveSessionUI() == null && isArrowKey) {
			return;
		}
		inputDispatcher.mapEvent(event, typingInText).ifPresent(action -> {
			if (dispatchAction(action)) {
				event.consume();
			}
		});
		// Also consume throttled arrow repeats so focused TabPanes never switch tabs
		if (isArrowKey && getActiveSessionUI() != null) {
			event.consume();
		}
	}

	//-------------------------------------------------------------------
	private boolean dispatchAction(InputAction action) {
		if (action == null) {
			return false;
		}
		OverlayHost host = (appShell != null) ? appShell.getOverlayHost() : null;
		if (action == InputAction.CANCEL) {
			return host != null && host.closeTopOverlay();
		}
		if (action == InputAction.OPEN_SETTINGS && appShell instanceof GamepadShell gs) {
			gs.toggleSettingsDrawer();
			return true;
		}
		if (action == InputAction.OPEN_QUICK_MENU && activeUiMode == UIMode.GAMEPAD && getActiveSessionUI() != null) {
			openQuickMenu();
			return true;
		}
		if (action == InputAction.TAB_NEXT || action == InputAction.TAB_PREV) {
			int count = tabs.getTabs().size();
			if (count > 1) {
				int cur = tabs.getSelectionModel().getSelectedIndex();
				int next = (action == InputAction.TAB_NEXT) ? (cur + 1) % count : (cur - 1 + count) % count;
				tabs.getSelectionModel().select(next);
				return true;
			}
			return false;
		}
		if (action == InputAction.QUICK_PREV) {
			if (gamepadActionBar != null) {
				gamepadActionBar.selectPreviousQuickAction();
				return true;
			}
			return false;
		}
		if (action == InputAction.QUICK_NEXT) {
			if (gamepadActionBar != null) {
				gamepadActionBar.selectNextQuickAction();
				return true;
			}
			return false;
		}
		if (action == InputAction.CONFIRM) {
			if (tabs != null && tabs.getScene() != null
					&& tabs.getScene().getFocusOwner() instanceof javafx.scene.control.ButtonBase btn) {
				btn.fire();
				return true;
			}
			MUDSessionUserInterfaceJFX ui = getActiveSessionUI();
			if (ui != null && gamepadActionBar != null) {
				return gamepadActionBar.triggerSelectedQuickAction();
			}
			return false;
		}
		MUDSessionUserInterfaceJFX activeUi = getActiveSessionUI();
		if (activeUi == null) {
			return false;
		}
		if (action == InputAction.CURSOR_UP
				|| action == InputAction.CURSOR_DOWN
				|| action == InputAction.CURSOR_LEFT
				|| action == InputAction.CURSOR_RIGHT) {
			return activeUi.sendCursorKey(action);
		}
		if (action == InputAction.OPEN_KEYBOARD) {
			activeUi.focusInput();
			return true;
		}
		if (action == InputAction.TOGGLE_MAP) {
			activeUi.toggleLeftPanel();
			return true;
		} else if (action == InputAction.FOCUS_NEXT_PANEL) {
			activeUi.selectNextSessionTab();
			return true;
		} else if (action == InputAction.FOCUS_PREV_PANEL) {
			activeUi.selectPreviousSessionTab();
			return true;
		} else if (action.isMovementOrCommand()) {
			MUDSession activeSession = getActiveSession();
			Config worldCfg = (activeSession != null) ? sessionConfigs.get(activeSession) : null;
			String cmd = InputActionDispatcher.resolveCommand(action, worldCfg, mainConfig);
			if (cmd != null && !cmd.isBlank()) {
				activeUi.sendCommand(cmd);
				return true;
			}
		}
		return false;
	}

	//-------------------------------------------------------------------
	private static boolean isEffectiveCharacterMode(MUDSession session, Config worldCfg) {
		if (worldCfg != null && worldCfg.getInputMode() != null) {
			return switch (worldCfg.getInputMode()) {
				case CHARACTER -> true;
				case LINE -> false;
				case AUTO -> session != null && session.isCharacterMode();
			};
		}
		return session != null && session.isCharacterMode();
	}

	//-------------------------------------------------------------------
	private void updateGamepadContext() {
		MUDSessionUserInterfaceJFX activeUi = getActiveSessionUI();
		boolean sessionActive = activeUi != null;
		if (appShell instanceof GamepadShell gs) {
			gs.setSessionActive(sessionActive);
		}
		if (gamepadActionBar != null) {
			gamepadActionBar.setSessionActive(sessionActive);
			if (sessionActive) {
				MUDSession activeSession = getActiveSession();
				Config worldCfg = (activeSession != null) ? sessionConfigs.get(activeSession) : null;
				gamepadActionBar.setCharacterMode(isEffectiveCharacterMode(activeSession, worldCfg));
				gamepadActionBar.setTargetText(activeUi.formatSelectedTarget());
			}
		}
	}

	//-------------------------------------------------------------------
	private void openQuickMenu() {
		if (appShell == null || appShell.getOverlayHost() == null || getActiveSessionUI() == null) {
			return;
		}
		OverlayHost host = appShell.getOverlayHost();
		QuickRadialMenu menu = new QuickRadialMenu(
				QuickRadialMenu.DEFAULT_ENTRIES,
				cmd -> {
					MUDSessionUserInterfaceJFX activeUi = getActiveSessionUI();
					if (activeUi != null) {
						activeUi.sendCommand(cmd);
					}
				},
				host::closeTopOverlay);
		host.showOverlay(menu, null);
	}

	//-------------------------------------------------------------------
	private MUDSessionUserInterfaceJFX getActiveSessionUI() {
		if (tabs == null) return null;
		Tab selected = tabs.getSelectionModel().getSelectedItem();
		if (selected != null && selected.getContent() instanceof MUDSessionUserInterfaceJFX ui) {
			return ui;
		}
		return null;
	}

	//-------------------------------------------------------------------
	private MUDSession getActiveSession() {
		if (tabs == null) return null;
		Tab selected = tabs.getSelectionModel().getSelectedItem();
		if (selected == null) return null;
		for (var entry : sessionTabs.entrySet()) {
			if (entry.getValue() == selected) {
				return entry.getKey();
			}
		}
		return null;
	}

	//-------------------------------------------------------------------
	static Yaml createYaml() {
		DumperOptions options = new DumperOptions();
		options.setIndent(2);
		options.setPrettyFlow(true);
		options.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);

		Representer representer = new Representer(options) {
			{
				this.representers.put(URI.class, data -> representScalar(Tag.STR, data.toString()));
			}

			@Override
			protected NodeTuple representJavaBeanProperty(Object javaBean, Property property, Object propertyValue, Tag customTag) {
				if (propertyValue == null) {
					return null;
				}
				return super.representJavaBeanProperty(javaBean, property, propertyValue, customTag);
			}
		};
		representer.addClassTag(MainConfig.class, Tag.MAP);

		org.yaml.snakeyaml.constructor.Constructor constructor =
				new org.yaml.snakeyaml.constructor.Constructor(MainConfig.class, new org.yaml.snakeyaml.LoaderOptions()) {
			@Override
			protected Object constructObjectNoCheck(org.yaml.snakeyaml.nodes.Node node) {
				if (node.getType() == URI.class) {
					if (node instanceof org.yaml.snakeyaml.nodes.ScalarNode scalar) {
						String value = scalar.getValue();
						return (value == null || value.isBlank()) ? null : URI.create(value.trim());
					}
					if (node instanceof org.yaml.snakeyaml.nodes.MappingNode mapping && mapping.getValue().isEmpty()) {
						return null;
					}
				}
				return super.constructObjectNoCheck(node);
			}
		};

		return new Yaml(constructor, representer, options);
	}

	//-------------------------------------------------------------------
	public void readConfig() throws FileNotFoundException {
		Yaml yaml = createYaml();
		String homeDir  = System.getProperty("user.home", "/tmp");
		Path configDir  = Paths.get(homeDir, ".realmrunner");
		Path configFile = configDir.resolve("config.yml");
		MainConfig.CONFIG_DIR=configDir;
		System.out.println("Try to read config from "+configFile.toAbsolutePath());
		try {
			mainConfig = (Files.exists(configFile))?yaml.loadAs(new FileReader(configFile.toFile()), MainConfig.class):(new MainConfig());
		} catch (FileNotFoundException e) {
			// TODO Auto-generated catch block
			e.printStackTrace();
		}
		System.out.println("Main config = "+mainConfig);
	}

	//-------------------------------------------------------------------
	public void saveConfig() {
		if (mainConfig == null || MainConfig.CONFIG_DIR == null) {
			return;
		}
		Path configFile = MainConfig.CONFIG_DIR.resolve("config.yml");
		try {
			Files.createDirectories(MainConfig.CONFIG_DIR);
			Path tmp = MainConfig.CONFIG_DIR.resolve("config.yml.tmp");
			try (java.io.Writer out = Files.newBufferedWriter(tmp, java.nio.charset.StandardCharsets.UTF_8)) {
				createYaml().dump(mainConfig, out);
			}
			try {
				Files.move(tmp, configFile,
						java.nio.file.StandardCopyOption.REPLACE_EXISTING,
						java.nio.file.StandardCopyOption.ATOMIC_MOVE);
			} catch (java.nio.file.AtomicMoveNotSupportedException e) {
				Files.move(tmp, configFile, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
			}
			logger.log(Level.INFO, "Saved config to {0}", configFile.toAbsolutePath());
		} catch (IOException e) {
			logger.log(Level.WARNING, "Failed saving config to {0}: {1}", configFile, e.getMessage());
		}
	}

	//-------------------------------------------------------------------
	private static URI getTargetURI(Config cfg) {
		// An explicit URL also carries the scheme (e.g. telnets:// for TLS)
		if (cfg.getUrl()!=null) {
			return cfg.getUrl();
		}
		return URI.create("telnet://"+cfg.getServer()+":"+cfg.getPort());
	}

	//-------------------------------------------------------------------
	private void connectWith(String name, Config connectWith, WorldAccount account, Stage stage) {
		logger.log(Level.INFO, "Connect with {0} (account={1})", connectWith, account != null ? account.login() : "<none>");
		
		MUDSessionUserInterfaceJFX ui = new MUDSessionUserInterfaceJFX();
		ui.setGamepadMode(activeUiMode == UIMode.GAMEPAD);
		ui.setInputModeListener(this::updateGamepadContext);
		if (ui.getRoomEntitiesView() != null) {
			ui.getRoomEntitiesView().selectedEntityProperty().addListener((_, _, _) -> updateGamepadContext());
		}
		ui.setMSSPListener(info -> onMSSPReceived(name, connectWith, info));
		ui.setConfigHandlers(mainConfig, updated -> {
			if (mainConfig != null && name != null && !name.isBlank()) {
				mainConfig.addWorld(name, updated);
				saveConfig();
				if (welcome != null) {
					welcome.setData(mainConfig, playHistory);
				}
			}
		});
		
		// Start a new MUDSession
		try {
			MUDSession session = MUDSession.builder()
					.withWorld(name)
					.withTarget(getTargetURI(connectWith))
					.withUserInterface(ui)
					.withWebsocketSubprotocol(connectWith.getWebsocketSubprotocol())
					.withMxpEnabled(connectWith.isMXPEnabled())
					.withAutoLoginAccount(account)
					.withConfig(connectWith)
//					.setClientConfig(connectWith)
//					.setTerminalTypes("Realm Runner","xterm","MTTS 271")
					.build();
			if (session!=null) {
				if (connectWith.getEchoTrigger() == null && mainConfig != null) {
					session.setEchoTrigger(mainConfig.isEchoTriggerEnabled());
				}
				if (connectWith.getTriggersEnabled() == null && mainConfig != null) {
					session.setTriggersEnabled(mainConfig.isTriggersEnabled());
				}
				// Tab title: the name the server announces (GMCP Core.Hello sent by the server),
				// otherwise the name of the world, otherwise the host name
				String title = (name!=null && !name.isBlank()) ? name : connectWith.getServer();
				Tab tab = new Tab(title, ui);
				if (session.getGMCP()!=null) {
					session.getGMCP().registerGlobalListener(cmd ->
						ServerHello.extractName(cmd).ifPresent(announced ->
							Platform.runLater(() -> tab.setText(announced))));
				}
				tab.setOnClosed(_ -> {
					logger.log(Level.INFO, "User is closing tab for session {0}", session);
					session.close();
					sessionTabs.remove(session);
					sessionConfigs.remove(session);
				});
				tabs.getTabs().add(tab);
				tabs.getSelectionModel().select(tab);
				sessionTabs.put(session, tab);
				sessionConfigs.put(session, connectWith);
				// Remember for "Continue" on the start screen
				if (playHistory!=null) {
					playHistory.recordPlay(name, connectWith, account != null ? account.login() : null);
					if (session.getConnection() instanceof WebsocketMUDConnection ws
							&& ws.getNegotiatedSubprotocol() != null
							&& !ws.getNegotiatedSubprotocol().isBlank()) {
						playHistory.updateWebSocketSubprotocol(name, connectWith, ws.getNegotiatedSubprotocol());
					}
					welcome.setData(mainConfig, playHistory);
				}
				
				logger.log(Level.INFO, session.getPipeline().toString());
				session.setSessionListener(sess -> {
					logger.log(Level.INFO, "Session {0} changed (Fx={1})", sess.getWorld(), Platform.isFxApplicationThread());
					if (sess.isClosed()) {
						Platform.runLater( () -> {
							Tab t = sessionTabs.get(sess);
							if (t!=null) {
								tabs.getTabs().remove(t);
								t.setClosable(true);
								t.setDisable(true);
								sessionTabs.remove(sess);
								sessionConfigs.remove(sess);
							}
						});
					}
				});
				session.start();
			}
		} catch (UnknownHostException e) {
			appShell.showError(
					"Error Dialog",
					"Unknown host",
					"The specified host could not be resolved: " + connectWith.getServer());

		} catch (IOException e) {
			// TODO Auto-generated catch block
			e.printStackTrace();
		}
	}

	//-------------------------------------------------------------------
	/**
	 * Persist MSSP metadata received during a live session, download the
	 * server icon in the background if advertised, and refresh the start screen.
	 */
	private void onMSSPReceived(String worldName, Config config, MSSPInfo info) {
		if (info == null || info.isEmpty()) return;
		if (playHistory != null) {
			playHistory.updateMSSP(worldName, config, info);
		}
		Platform.runLater(() -> welcome.setData(mainConfig, playHistory));
		String iconUrl = info.icon();
		if (iconUrl != null) {
			Thread.ofVirtual().name("MSSP-Icon-" + worldName).start(() -> {
				if (MSSPScanner.downloadIcon(worldName, iconUrl).isPresent()) {
					Platform.runLater(() -> welcome.setData(mainConfig, playHistory));
				}
			});
		}
	}

	//-------------------------------------------------------------------
	/**
	 * Scan all known worlds that do not yet have MSSP metadata in a bounded
	 * background task, updating PlayHistory, icons, and the welcome UI.
	 */
	private void rescanMissingMSSP() {
		if (!rescanRunning.compareAndSet(false, true)) return;

		List<KnownWorld> targets = KnownWorld.collect(mainConfig, playHistory).stream()
				.filter(w -> !w.hasMSSP())
				.toList();
		if (targets.isEmpty()) {
			rescanRunning.set(false);
			welcome.setScanState(false, Localization.getString("rescan.none"));
			return;
		}

		int total = targets.size();
		welcome.setScanState(true, String.format(Localization.getString("rescan.scanning"), 0, total));

		Thread.ofVirtual().name("MSSP-Rescan").start(() -> {
			Semaphore limit = new Semaphore(5);
			CountDownLatch latch = new CountDownLatch(total);
			AtomicInteger done = new AtomicInteger();
			AtomicInteger updated = new AtomicInteger();
			try {
				for (KnownWorld world : targets) {
					Thread.ofVirtual().name("MSSP-Scan-" + world.name()).start(() -> {
						try {
							limit.acquire();
							Optional<MSSPInfo> result = MSSPScanner.scan(world.config());
							if (result.isPresent()) {
								MSSPInfo info = result.get();
								if (playHistory != null) {
									playHistory.updateMSSP(world.name(), world.config(), info);
								}
								if (info.icon() != null) {
									MSSPScanner.downloadIcon(world.name(), info.icon());
								}
								updated.incrementAndGet();
								Platform.runLater(() -> welcome.setData(mainConfig, playHistory));
							}
						} catch (InterruptedException e) {
							Thread.currentThread().interrupt();
						} finally {
							limit.release();
							int completed = done.incrementAndGet();
							Platform.runLater(() -> welcome.setScanState(
									completed < total,
									String.format(Localization.getString("rescan.scanning"), completed, total)));
							latch.countDown();
						}
					});
				}
				latch.await();
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			} finally {
				rescanRunning.set(false);
				int updatedCount = updated.get();
				Platform.runLater(() -> {
					welcome.setData(mainConfig, playHistory);
					welcome.setScanState(false, String.format(Localization.getString("rescan.done"), total, updatedCount));
				});
			}
		});
	}

}
