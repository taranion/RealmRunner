package org.prelle.mudclient.jfx.shell;

import java.util.function.Consumer;

import org.prelle.mudclient.jfx.SwitchIconButton;
import org.prelle.mudclient.jfx.theme.ThemeSwitcher;
import org.prelle.realmrunner.platform.UIMode;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.StageStyle;

/**
 * Fullscreen shell tailored for Steam Deck ({@code 1280x800}), Steam Machine /
 * Big Picture ({@code 1920x1080}), and Gamescope.
 *
 * <p>Global controls ({@code btnSound}, {@code btnMusic}, {@code themeSwitcher},
 * UI mode selector, rich presence toggle, quit) live inside an in-scene settings drawer.
 */
public class GamepadShell implements AppShell {

	private final SwitchIconButton btnSound;
	private final SwitchIconButton btnMusic;
	private final ThemeSwitcher themeSwitcher;

	private UIMode configuredUiMode = UIMode.AUTO;
	private boolean richPresenceEnabled = false;
	private Consumer<UIMode> onUiModeChanged;
	private Consumer<Boolean> onRichPresenceChanged;
	private Runnable onQuitRequested;
	private Runnable onQuickMenuRequested;

	private OverlayHost overlayHost;
	private VBox settingsDrawer;
	private Button btnQuickMenu;
	private boolean sessionActive;
	private boolean settingsOpen;

	public GamepadShell(SwitchIconButton btnSound, SwitchIconButton btnMusic, ThemeSwitcher themeSwitcher) {
		this.btnSound = btnSound;
		this.btnMusic = btnMusic;
		this.themeSwitcher = themeSwitcher;
	}

	/**
	 * Shows session-only HUD controls (Quick menu) only while a MUD session tab is active.
	 */
	public void setSessionActive(boolean active) {
		this.sessionActive = active;
		if (btnQuickMenu != null) {
			btnQuickMenu.setVisible(active);
			btnQuickMenu.setManaged(active);
		}
	}

	public void setConfiguredUiMode(UIMode mode) {
		this.configuredUiMode = (mode != null) ? mode : UIMode.AUTO;
	}

	public void setRichPresenceEnabled(boolean enabled) {
		this.richPresenceEnabled = enabled;
	}

	public void setOnUiModeChanged(Consumer<UIMode> onUiModeChanged) {
		this.onUiModeChanged = onUiModeChanged;
	}

	public void setOnRichPresenceChanged(Consumer<Boolean> onRichPresenceChanged) {
		this.onRichPresenceChanged = onRichPresenceChanged;
	}

	public void setOnQuitRequested(Runnable onQuitRequested) {
		this.onQuitRequested = onQuitRequested;
	}

	public void setOnQuickMenuRequested(Runnable onQuickMenuRequested) {
		this.onQuickMenuRequested = onQuickMenuRequested;
	}

	@Override
	public UIMode getMode() {
		return UIMode.GAMEPAD;
	}

	@Override
	public Scene install(Stage stage, Node content, AppProfile profile) {
		var appTitle = new Label(profile != null ? profile.appTitle() : "RealmRunner");
		appTitle.getStyleClass().add("gamepad-topbar-title");

		Region spacer = new Region();
		HBox.setHgrow(spacer, Priority.ALWAYS);

		btnQuickMenu = new Button("Y  Quick");
		btnQuickMenu.getStyleClass().add("gamepad-hud-button");
		btnQuickMenu.setFocusTraversable(true);
		btnQuickMenu.setVisible(sessionActive);
		btnQuickMenu.setManaged(sessionActive);
		btnQuickMenu.setOnAction(_ -> {
			if (onQuickMenuRequested != null) {
				onQuickMenuRequested.run();
			}
		});

		Button btnMenu = new Button("≡  Menu");
		btnMenu.getStyleClass().add("gamepad-hud-button");
		btnMenu.setFocusTraversable(true);
		btnMenu.setOnAction(_ -> toggleSettingsDrawer());

		HBox topBar = new HBox(10, appTitle, spacer, btnQuickMenu, btnMenu);
		topBar.setAlignment(Pos.CENTER_LEFT);
		topBar.setPadding(new Insets(6, 12, 6, 12));
		topBar.getStyleClass().add("gamepad-topbar");

		BorderPane frame = new BorderPane();
		frame.getStyleClass().addAll("app-layout", "gamepad-layout");
		frame.setTop(topBar);
		frame.setCenter(content);

		overlayHost = new OverlayHost(frame);

		Rectangle2D bounds = Screen.getPrimary().getVisualBounds();
		Scene scene = new Scene(overlayHost, bounds.getWidth(), bounds.getHeight());
		var gamepadCss = GamepadShell.class.getResource("/org/prelle/mudclient/jfx/gamepad.css");
		if (gamepadCss != null) {
			scene.getStylesheets().add(gamepadCss.toExternalForm());
		}

		stage.setTitle(profile != null ? profile.appTitle() : "RealmRunner");
		stage.setScene(scene);
		stage.initStyle(StageStyle.UNDECORATED);
		stage.setFullScreenExitHint("");
		stage.setFullScreen(true);
		return scene;
	}

	/**
	 * Opens or closes the in-scene settings drawer.
	 */
	public void toggleSettingsDrawer() {
		if (overlayHost == null) {
			return;
		}
		if (settingsOpen) {
			overlayHost.closeTopOverlay();
			return;
		}
		if (settingsDrawer == null) {
			settingsDrawer = buildSettingsDrawer();
		}
		settingsOpen = true;
		overlayHost.showOverlay(settingsDrawer, () -> settingsOpen = false);
	}

	private VBox buildSettingsDrawer() {
		Label title = new Label("Menu & Einstellungen");
		title.getStyleClass().add("gamepad-drawer-title");

		HBox audioRow = new HBox(12, new Label("Audio:"), btnSound, btnMusic);
		audioRow.setAlignment(Pos.CENTER_LEFT);

		HBox themeRow = new HBox(12, new Label("Theme:"), themeSwitcher);
		themeRow.setAlignment(Pos.CENTER_LEFT);

		ComboBox<UIMode> cbMode = new ComboBox<>();
		cbMode.getItems().addAll(UIMode.AUTO, UIMode.GAMEPAD, UIMode.DESKTOP);
		cbMode.setValue(configuredUiMode);
		cbMode.getStyleClass().add("gamepad-control");
		cbMode.setOnAction(_ -> {
			configuredUiMode = cbMode.getValue();
			if (onUiModeChanged != null && configuredUiMode != null) {
				onUiModeChanged.accept(configuredUiMode);
			}
		});

		Label restartHint = new Label("Änderungen am Fensterrahmen werden beim nächsten Start aktiv.");
		restartHint.getStyleClass().add("gamepad-hint-label");
		restartHint.setWrapText(true);

		HBox modeRow = new HBox(12, new Label("UI-Modus:"), cbMode);
		modeRow.setAlignment(Pos.CENTER_LEFT);

		CheckBox cbRichPresence = new CheckBox("Steam Rich Presence (opt-in)");
		cbRichPresence.setSelected(richPresenceEnabled);
		cbRichPresence.getStyleClass().add("gamepad-control");
		cbRichPresence.setOnAction(_ -> {
			richPresenceEnabled = cbRichPresence.isSelected();
			if (onRichPresenceChanged != null) {
				onRichPresenceChanged.accept(richPresenceEnabled);
			}
		});

		Button btnClose = new Button("Schließen (B)");
		btnClose.getStyleClass().add("gamepad-hud-button");
		btnClose.setOnAction(_ -> {
			if (overlayHost != null) {
				overlayHost.closeTopOverlay();
			}
		});

		Button btnQuit = new Button("Beenden");
		btnQuit.getStyleClass().addAll("gamepad-hud-button", "danger");
		btnQuit.setOnAction(_ -> {
			if (onQuitRequested != null) {
				onQuitRequested.run();
			}
		});

		HBox footer = new HBox(12, btnClose, btnQuit);
		footer.setAlignment(Pos.CENTER_RIGHT);

		VBox drawer = new VBox(14, title, audioRow, themeRow, modeRow, restartHint, cbRichPresence, footer);
		drawer.setPrefWidth(460);
		drawer.setPadding(new Insets(20));
		drawer.getStyleClass().add("gamepad-drawer");
		return drawer;
	}

	@Override
	public void showError(String title, String header, String message) {
		if (overlayHost == null) {
			return;
		}
		Label lbTitle = new Label(title != null ? title : "Error");
		lbTitle.getStyleClass().add("gamepad-drawer-title");
		Label lbHeader = new Label(header != null ? header : "");
		lbHeader.setWrapText(true);
		Label lbMsg = new Label(message != null ? message : "");
		lbMsg.setWrapText(true);

		Button btnOk = new Button("OK (A/B)");
		btnOk.getStyleClass().add("gamepad-hud-button");
		btnOk.setOnAction(_ -> overlayHost.closeTopOverlay());

		VBox box = new VBox(12, lbTitle, lbHeader, lbMsg, btnOk);
		box.setPrefWidth(440);
		box.setPadding(new Insets(20));
		box.setAlignment(Pos.CENTER_LEFT);
		box.getStyleClass().add("gamepad-drawer");
		overlayHost.showOverlay(box, null);
	}

	@Override
	public OverlayHost getOverlayHost() {
		return overlayHost;
	}
}
