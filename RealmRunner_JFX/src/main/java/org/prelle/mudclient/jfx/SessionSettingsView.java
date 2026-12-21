package org.prelle.mudclient.jfx;

import java.util.function.Consumer;

import org.prelle.realmrunner.network.AbstractConfig;
import org.prelle.realmrunner.network.Config;
import org.prelle.realmrunner.network.MUDSession;

import atlantafx.base.controls.ToggleSwitch;
import atlantafx.base.theme.Styles;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/**
 * In-session editor for runtime world options (trigger engine toggle and
 * {@code echoTrigger}). Changes apply and persist immediately when toggled.
 * Connection, terminal, and protocol settings are edited before connecting in
 * the world settings dialog; audio toggles are global in the header bar.
 */
public class SessionSettingsView extends VBox {

	private MUDSession session;
	private Config config;
	private AbstractConfig defaults;
	private Consumer<Config> onSave;

	private final Label lbTitle = new Label("Session Settings");
	private final Label lbSubtitle = new Label("Changes take effect immediately.");

	private final ToggleSwitch tsTriggersEnabled = new ToggleSwitch();
	private final ToggleSwitch tsEchoTrigger = new ToggleSwitch();
	private final Label lbStatus = new Label();

	private boolean loading;

	//-------------------------------------------------------------------
	public SessionSettingsView() {
		getStyleClass().add("trigger-editor-view");
		setSpacing(10);
		setPadding(new Insets(12, 14, 12, 14));

		initComponents();
		initLayout();
		initInteractivity();
		setControlsDisabled(true);
	}

	//-------------------------------------------------------------------
	private void initComponents() {
		lbTitle.getStyleClass().add(Styles.TITLE_4);
		lbSubtitle.getStyleClass().add("trigger-muted");
		lbStatus.getStyleClass().add("trigger-muted");

		tsTriggersEnabled.setTooltip(new Tooltip("Enable or disable automatic regex trigger evaluation for this world."));
		tsEchoTrigger.setTooltip(new Tooltip("Prints \"Trigger <name> matched [Disable]\" to the terminal whenever a trigger fires."));
	}

	//-------------------------------------------------------------------
	private void initLayout() {
		VBox header = new VBox(2, lbTitle, lbSubtitle);

		VBox enabledRow = toggleRow(
				tsTriggersEnabled,
				"Enable trigger engine",
				"When disabled, incoming lines are not matched against triggers and no commands are sent.");

		VBox echoRow = toggleRow(
				tsEchoTrigger,
				"Echo matched triggers (echoTrigger)",
				"Prints \"Trigger <name> matched [Disable]\" in the terminal whenever a trigger fires.");

		VBox triggersBox = section("Triggers", enabledRow, echoRow, lbStatus);

		Label lbNote = new Label("Connection, terminal, and protocol options are configured in World Settings before connecting. Music and sound are controlled globally in the header bar.");
		lbNote.getStyleClass().add("trigger-muted");
		lbNote.setWrapText(true);

		VBox content = new VBox(14, triggersBox, lbNote);
		content.setPadding(new Insets(14));
		content.getStyleClass().add("trigger-preview-card");

		ScrollPane scroll = new ScrollPane(content);
		scroll.setFitToWidth(true);
		scroll.getStyleClass().add("trigger-editor-scroll");
		VBox.setVgrow(scroll, Priority.ALWAYS);

		getChildren().addAll(header, scroll);
	}

	//-------------------------------------------------------------------
	private static VBox toggleRow(ToggleSwitch toggle, String title, String description) {
		Label lbTitle = new Label(title);
		Label lbDesc = new Label(description);
		lbDesc.getStyleClass().add("trigger-muted");
		lbDesc.setWrapText(true);

		Region spacer = new Region();
		HBox.setHgrow(spacer, Priority.ALWAYS);
		HBox top = new HBox(10, lbTitle, spacer, toggle);
		top.setAlignment(Pos.CENTER_LEFT);
		return new VBox(2, top, lbDesc);
	}

	//-------------------------------------------------------------------
	private static VBox section(String title, javafx.scene.Node... nodes) {
		Label lb = new Label(title);
		lb.getStyleClass().add(Styles.TITLE_4);
		VBox box = new VBox(12);
		box.getChildren().add(lb);
		box.getChildren().addAll(nodes);
		return box;
	}

	//-------------------------------------------------------------------
	private void initInteractivity() {
		tsTriggersEnabled.selectedProperty().addListener((_, _, _) -> applyAndSave());
		tsEchoTrigger.selectedProperty().addListener((_, _, _) -> applyAndSave());
	}

	//-------------------------------------------------------------------
	private void setControlsDisabled(boolean disabled) {
		tsTriggersEnabled.setDisable(disabled);
		tsEchoTrigger.setDisable(disabled);
	}

	//-------------------------------------------------------------------
	public void bindSession(MUDSession session, Config config, AbstractConfig defaults, Consumer<Config> onSave) {
		this.session = session;
		this.config = (config != null) ? config : (session != null ? session.getConfig() : null);
		this.defaults = defaults;
		this.onSave = onSave;

		String world = (session != null && session.getWorld() != null) ? session.getWorld() : "World";
		lbTitle.setText("Settings: " + world);
		setControlsDisabled(session == null && this.config == null);
		loadFromConfig();
	}

	//-------------------------------------------------------------------
	public void setOnSave(Consumer<Config> onSave) {
		this.onSave = onSave;
	}

	//-------------------------------------------------------------------
	public void loadFromConfig() {
		loading = true;
		try {
			Config cfg = this.config;
			tsTriggersEnabled.setSelected(effectiveBool(cfg != null ? cfg.getTriggersEnabled() : null,
					defaults != null ? defaults.getTriggersEnabled() : null, true));
			tsEchoTrigger.setSelected(effectiveBool(cfg != null ? cfg.getEchoTrigger() : null,
					defaults != null ? defaults.getEchoTrigger() : null, false));
			lbStatus.setText("");
		} finally {
			loading = false;
		}
	}

	//-------------------------------------------------------------------
	private static boolean effectiveBool(Boolean worldVal, Boolean defaultVal, boolean fallback) {
		if (worldVal != null) return worldVal;
		if (defaultVal != null) return defaultVal;
		return fallback;
	}

	//-------------------------------------------------------------------
	private void applyAndSave() {
		if (loading) return;
		if (config == null) {
			config = new Config();
		}
		config.setTriggersEnabled(tsTriggersEnabled.isSelected());
		config.setEchoTrigger(tsEchoTrigger.isSelected());

		if (session != null) {
			session.applyConfig(config);
		}
		if (onSave != null) {
			onSave.accept(config);
		}
		lbStatus.setText("Saved.");
	}
}
