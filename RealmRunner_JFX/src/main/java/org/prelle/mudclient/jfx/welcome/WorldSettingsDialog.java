package org.prelle.mudclient.jfx.welcome;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.BiConsumer;

import org.prelle.mudclient.jfx.shell.OverlayHost;
import org.prelle.realmrunner.network.Config;
import org.prelle.realmrunner.network.SessionProtocol;
import org.prelle.realmrunner.network.WorldAccount;

import com.graphicmud.Localization;

import atlantafx.base.theme.Styles;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Separator;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TabPane.TabClosingPolicy;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;

/**
 * Modal dialog for editing a world's connection settings and managing saved
 * login/password accounts.
 */
@SuppressWarnings("deprecation")
public class WorldSettingsDialog extends Stage {

	private static final String EYE_SVG =
			"M12 5C7 5 2.73 8.11 1 12.5 2.73 16.89 7 20 12 20s9.27-3.11 11-7.5C21.27 8.11 17 5 12 5zm0 12.5a5 5 0 1 1 0-10 5 5 0 0 1 0 10zm0-8a3 3 0 1 0 0 6 3 3 0 0 0 0-6z";

	private final KnownWorld world;
	private final BiConsumer<Config, List<WorldAccount>> onSave;
	private Runnable closeAction;

	private ComboBox<SessionProtocol> cbProto;
	private TextField tfHost;
	private TextField tfPort;
	private TextField tfSubproto;
	private CheckBox cbLocalEcho;
	private CheckBox cbDisableMXP;
	private CheckBox cbMissingGA;
	private CheckBox cbSendCRBeforeLF;
	private CheckBox cbServerLayout;
	private CheckBox cbIgnoreControl;
	private TextField tfDataDir;
	private final VBox accountRowsBox = new VBox(8);
	private final List<AccountRow> accountRows = new ArrayList<>();
	private final Label lbError = new Label();

	//-------------------------------------------------------------------
	/**
	 * Opens the settings dialog as an in-scene overlay when {@code overlayHost}
	 * is provided (Gamepad mode), or as a classic OS {@link Stage} on desktop.
	 */
	public static void showDialog(
			Window owner,
			OverlayHost overlayHost,
			KnownWorld world,
			BiConsumer<Config, List<WorldAccount>> onSave) {
		if (overlayHost != null) {
			WorldSettingsDialog holder = new WorldSettingsDialog(world, onSave, overlayHost::closeTopOverlay);
			VBox root = holder.buildContent();
			root.setPrefWidth(620);
			root.setPrefHeight(540);
			root.getStyleClass().add("gamepad-drawer");
			root.setOnKeyPressed(ev -> {
				if (ev.getCode() == KeyCode.ESCAPE) {
					overlayHost.closeTopOverlay();
					ev.consume();
				}
			});
			overlayHost.showOverlay(root, null);
			return;
		}
		new WorldSettingsDialog(owner, world, onSave).show();
	}

	//-------------------------------------------------------------------
	private WorldSettingsDialog(KnownWorld world, BiConsumer<Config, List<WorldAccount>> onSave, Runnable closeAction) {
		this.world = world;
		this.onSave = onSave;
		this.closeAction = closeAction;
	}

	//-------------------------------------------------------------------
	public WorldSettingsDialog(Window owner, KnownWorld world, BiConsumer<Config, List<WorldAccount>> onSave) {
		this.world = world;
		this.onSave = onSave;
		this.closeAction = this::close;
		initOwner(owner);
		initModality(Modality.WINDOW_MODAL);
		setTitle(String.format(Localization.getString("settings.title"), world.name()));

		VBox root = buildContent();
		root.getStyleClass().add("app-layout");

		Scene scene = new Scene(root, 620, 560);
		applyTheme(scene, root, owner);
		scene.setOnKeyPressed(ev -> {
			if (ev.getCode() == KeyCode.ESCAPE) {
				close();
			}
		});
		setScene(scene);
		setMinWidth(540);
		setMinHeight(480);
	}

	//-------------------------------------------------------------------
	private VBox buildContent() {
		Label lbTitle = new Label(world.name());
		lbTitle.getStyleClass().add(Styles.TITLE_3);
		Label lbAddr = new Label(world.address());
		lbAddr.getStyleClass().add("tile-meta");
		HBox header = new HBox(12, WorldIcons.slot(world.name(), world.mssp(), 42), new VBox(2, lbTitle, lbAddr));
		header.setAlignment(Pos.CENTER_LEFT);

		Node connectionSection = createConnectionSection();
		Node terminalSection = createTerminalSection();
		Node accountsSection = createAccountsSection();

		Tab tabAccounts = new Tab(Localization.getString("settings.section.accounts"), accountsSection);
		Tab tabTerminal = new Tab(Localization.getString("settings.section.terminal"), terminalSection);
		TabPane settingsTabs = new TabPane(tabAccounts, tabTerminal);
		settingsTabs.setTabClosingPolicy(TabClosingPolicy.UNAVAILABLE);
		settingsTabs.getStyleClass().add("dense");
		VBox.setVgrow(settingsTabs, Priority.ALWAYS);

		lbError.getStyleClass().add("settings-error");
		lbError.setWrapText(true);
		lbError.setVisible(false);
		lbError.setManaged(false);

		Button btnCancel = new Button(Localization.getString("settings.cancel"));
		btnCancel.setCancelButton(true);
		btnCancel.setOnAction(_ -> closeAction.run());

		Button btnSave = new Button(Localization.getString("settings.save"));
		btnSave.getStyleClass().add(Styles.ACCENT);
		btnSave.setDefaultButton(true);
		btnSave.setOnAction(_ -> save());

		Region spacer = new Region();
		HBox.setHgrow(spacer, Priority.ALWAYS);
		HBox footer = new HBox(10, spacer, btnCancel, btnSave);
		footer.setAlignment(Pos.CENTER_RIGHT);

		VBox root = new VBox(14, header, new Separator(), connectionSection, settingsTabs, lbError, footer);
		root.setPadding(new Insets(20));
		return root;
	}

	//-------------------------------------------------------------------
	private Node createConnectionSection() {
		Label lbSection = new Label(Localization.getString("settings.section.connection"));
		lbSection.getStyleClass().add(Styles.TITLE_4);

		Config cfg = world.config();
		cbProto = new ComboBox<>();
		cbProto.getItems().addAll(SessionProtocol.values());
		cbProto.setValue(cfg.getProtocol() != null ? cfg.getProtocol() : SessionProtocol.TELNET);

		tfHost = new TextField();
		if (cfg.getProtocol() == SessionProtocol.WEBSOCKET && cfg.getUrl() != null) {
			tfHost.setText(cfg.getUrl().toString());
		} else if (cfg.getServer() != null) {
			tfHost.setText(cfg.getServer());
		}

		tfPort = new TextField();
		tfPort.setPrefColumnCount(6);
		if (cfg.getProtocol() != SessionProtocol.WEBSOCKET && cfg.getPort() > 0) {
			tfPort.setText(String.valueOf(cfg.getPort()));
		}

		tfSubproto = new TextField(world.websocketSubprotocol() != null ? world.websocketSubprotocol() : "");
		tfSubproto.setPromptText(Localization.getString("settings.subprotocol.prompt"));

		Runnable syncProto = () -> {
			boolean ws = cbProto.getValue() == SessionProtocol.WEBSOCKET;
			tfPort.setDisable(ws);
			tfSubproto.setDisable(!ws);
			tfHost.setPromptText(ws ? "wss://server/path" : "server");
		};
		cbProto.valueProperty().addListener((_, _, _) -> syncProto.run());
		syncProto.run();

		GridPane grid = new GridPane();
		grid.setHgap(10);
		grid.setVgap(10);

		grid.add(new Label(Localization.getString("settings.protocol")), 0, 0);
		grid.add(cbProto, 1, 0);
		grid.add(new Label(Localization.getString("settings.port")), 2, 0);
		grid.add(tfPort, 3, 0);

		grid.add(new Label(Localization.getString("settings.host")), 0, 1);
		grid.add(tfHost, 1, 1, 3, 1);
		GridPane.setHgrow(tfHost, Priority.ALWAYS);

		grid.add(new Label(Localization.getString("settings.subprotocol")), 0, 2);
		grid.add(tfSubproto, 1, 2, 3, 1);
		GridPane.setHgrow(tfSubproto, Priority.ALWAYS);

		return new VBox(10, lbSection, grid);
	}

	//-------------------------------------------------------------------
	private Node createTerminalSection() {
		Config cfg = world.config();
		cbLocalEcho = new CheckBox(Localization.getString("settings.terminal.localEcho"));
		cbLocalEcho.setSelected(cfg.getLocalEcho() == null || cfg.getLocalEcho());

		cbDisableMXP = new CheckBox(Localization.getString("settings.terminal.disableMXP"));
		cbDisableMXP.setSelected(Boolean.TRUE.equals(cfg.getDisableMXP()));

		cbMissingGA = new CheckBox(Localization.getString("settings.terminal.missingGA"));
		cbMissingGA.setSelected(Boolean.TRUE.equals(cfg.getMissingGAWorkaround()));

		cbSendCRBeforeLF = new CheckBox(Localization.getString("settings.terminal.sendCRBeforeLF"));
		cbSendCRBeforeLF.setSelected(Boolean.TRUE.equals(cfg.getSendCRbeforeLF()));

		cbServerLayout = new CheckBox(Localization.getString("settings.terminal.serverLayout"));
		cbServerLayout.setSelected(Boolean.TRUE.equals(cfg.getServerLayoutControl()));

		cbIgnoreControl = new CheckBox(Localization.getString("settings.terminal.ignoreControl"));
		cbIgnoreControl.setSelected(Boolean.TRUE.equals(cfg.getIgnoreControlCodesFromTerminal()));

		tfDataDir = new TextField(cfg.getDataDir() != null ? cfg.getDataDir() : "");
		tfDataDir.setPromptText(Localization.getString("settings.terminal.dataDir.prompt"));

		GridPane grid = new GridPane();
		grid.setHgap(16);
		grid.setVgap(8);

		grid.add(cbLocalEcho, 0, 0);
		grid.add(cbDisableMXP, 1, 0);
		grid.add(cbMissingGA, 0, 1);
		grid.add(cbSendCRBeforeLF, 1, 1);
		grid.add(cbServerLayout, 0, 2);
		grid.add(cbIgnoreControl, 1, 2);

		GridPane dirRow = new GridPane();
		dirRow.setHgap(10);
		dirRow.add(new Label(Localization.getString("settings.terminal.dataDir")), 0, 0);
		dirRow.add(tfDataDir, 1, 0);
		GridPane.setHgrow(tfDataDir, Priority.ALWAYS);

		VBox section = new VBox(10, grid, dirRow);
		section.setPadding(new Insets(12, 4, 4, 4));
		return section;
	}

	//-------------------------------------------------------------------
	private Node createAccountsSection() {
		Button btnAdd = new Button("+ " + Localization.getString("settings.account.add"));
		btnAdd.getStyleClass().addAll(Styles.BUTTON_OUTLINED, Styles.SMALL);
		btnAdd.setOnAction(_ -> {
			AccountRow row = addAccountRow(null, true);
			row.tfLogin.requestFocus();
		});

		Label lbHint = new Label(Localization.getString("settings.accounts.hint"));
		lbHint.getStyleClass().addAll("tile-meta");
		lbHint.setWrapText(true);
		HBox.setHgrow(lbHint, Priority.ALWAYS);

		HBox topBar = new HBox(10, lbHint, btnAdd);
		topBar.setAlignment(Pos.CENTER_LEFT);

		for (WorldAccount acc : world.accounts()) {
			addAccountRow(acc, false);
		}

		accountRowsBox.setFillWidth(true);
		ScrollPane scroll = new ScrollPane(accountRowsBox);
		scroll.setFitToWidth(true);
		scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
		scroll.getStyleClass().add("settings-accounts-scroll");
		VBox.setVgrow(scroll, Priority.ALWAYS);

		VBox section = new VBox(8, topBar, scroll);
		section.setPadding(new Insets(12, 4, 4, 4));
		VBox.setVgrow(section, Priority.ALWAYS);
		return section;
	}

	//-------------------------------------------------------------------
	private AccountRow addAccountRow(WorldAccount account, boolean focusLogin) {
		AccountRow row = new AccountRow(account);
		accountRows.add(row);
		accountRowsBox.getChildren().add(row.root);
		row.btnRemove.setOnAction(_ -> {
			accountRows.remove(row);
			accountRowsBox.getChildren().remove(row.root);
		});
		if (focusLogin) {
			row.tfLogin.requestFocus();
		}
		return row;
	}

	//-------------------------------------------------------------------
	private void showError(String message) {
		lbError.setText(message);
		lbError.setVisible(true);
		lbError.setManaged(true);
	}

	//-------------------------------------------------------------------
	private void save() {
		lbError.setVisible(false);
		lbError.setManaged(false);

		SessionProtocol proto = cbProto.getValue() != null ? cbProto.getValue() : SessionProtocol.TELNET;
		Config cfg = buildConfig(proto, tfHost.getText(), tfPort.getText(), tfSubproto.getText());
		if (cfg == null) {
			showError(Localization.getString("settings.error.connection"));
			return;
		}

		List<WorldAccount> accounts = new ArrayList<>();
		Set<String> seenLogins = new HashSet<>();
		for (AccountRow row : accountRows) {
			String login = row.tfLogin.getText() != null ? row.tfLogin.getText().trim() : "";
			if (login.isEmpty()) {
				continue;
			}
			String key = login.toLowerCase(Locale.ROOT);
			if (!seenLogins.add(key)) {
				showError(String.format(Localization.getString("settings.account.duplicate"), login));
				row.tfLogin.requestFocus();
				return;
			}
			String password = row.pfPassword.getText() != null ? row.pfPassword.getText() : "";
			Instant lastUsed = (row.original != null && row.original.login().equals(login))
					? row.original.lastUsed()
					: null;
			accounts.add(new WorldAccount(login, password, lastUsed));
		}
		accounts.sort(WorldAccount.MOST_RECENT_FIRST);

		onSave.accept(cfg, accounts);
		closeAction.run();
	}

	//-------------------------------------------------------------------
	private Config buildConfig(SessionProtocol proto, String hostText, String portText, String subprotoText) {
		String host = hostText != null ? hostText.trim() : "";
		if (host.isEmpty()) return null;

		Config cfg = new Config(world.config());
		cfg.setProtocol(proto);
		cfg.setServerEncoding(world.config().getServerEncoding());
		cfg.setDoesNotSendCR(world.config().getDoesNotSendCR());
		cfg.setLocalEcho(cbLocalEcho.isSelected());
		cfg.setDisableMXP(cbDisableMXP.isSelected());
		cfg.setMissingGAWorkaround(cbMissingGA.isSelected());
		cfg.setSendCRbeforeLF(cbSendCRBeforeLF.isSelected());
		cfg.setServerLayoutControl(cbServerLayout.isSelected());
		cfg.setIgnoreControlCodesFromTerminal(cbIgnoreControl.isSelected());
		String dataDir = tfDataDir.getText() != null ? tfDataDir.getText().trim() : "";
		cfg.setDataDir(dataDir.isEmpty() ? null : dataDir);
		cfg.setEchoTrigger(world.config().getEchoTrigger());

		if (proto == SessionProtocol.WEBSOCKET) {
			if (!host.contains("://")) {
				host = "wss://" + host;
			}
			try {
				URI uri = URI.create(host);
				if (uri.getHost() == null) return null;
				cfg.setUrl(uri);
				cfg.setServer(uri.getHost());
				cfg.setPort(uri.getPort());
			} catch (IllegalArgumentException e) {
				return null;
			}
			String sub = subprotoText != null ? subprotoText.trim() : "";
			cfg.setWebsocketSubprotocol(sub.isEmpty() ? null : sub);
		} else {
			cfg.setUrl(null);
			cfg.setServer(host);
			int port = 4000;
			if (portText != null && !portText.isBlank()) {
				try {
					port = Integer.parseInt(portText.trim());
					if (port < 1 || port > 65535) return null;
				} catch (NumberFormatException e) {
					return null;
				}
			}
			cfg.setPort(port);
			cfg.setWebsocketSubprotocol(null);
		}
		return cfg;
	}

	//-------------------------------------------------------------------
	public static String formatLastUsed(Instant lastUsed) {
		if (lastUsed == null) {
			return Localization.getString("picker.neverUsed");
		}
		LocalDate day = lastUsed.atZone(ZoneId.systemDefault()).toLocalDate();
		LocalDate today = LocalDate.now();
		long days = Duration.between(day.atStartOfDay(), today.atStartOfDay()).toDays();
		String rel;
		if (days <= 0) {
			rel = "today";
		} else if (days == 1) {
			rel = "yesterday";
		} else if (days < 14) {
			rel = days + " days ago";
		} else {
			rel = day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM));
		}
		return String.format(Localization.getString("picker.lastUsed"), rel);
	}

	//-------------------------------------------------------------------
	static void applyTheme(Scene scene, Region root, Window owner) {
		if (owner != null && owner.getScene() != null) {
			Scene main = owner.getScene();
			scene.getStylesheets().setAll(main.getStylesheets());
			if (main.getRoot() != null) {
				main.getRoot().getStyleClass().stream()
						.filter(s -> s.startsWith("theme-"))
						.forEach(root.getStyleClass()::add);
			}
			scene.getPreferences().setColorScheme(main.getPreferences().getColorScheme());
		}
	}

	//-------------------------------------------------------------------
	private static class AccountRow {
		final WorldAccount original;
		final TextField tfLogin = new TextField();
		final PasswordField pfPassword = new PasswordField();
		final TextField tfPasswordPlain = new TextField();
		final Button btnRemove = new Button("×");
		final VBox root;

		AccountRow(WorldAccount account) {
			this.original = account;
			tfLogin.setPromptText(Localization.getString("settings.account.login"));
			pfPassword.setPromptText(Localization.getString("settings.account.password"));
			tfPasswordPlain.setPromptText(Localization.getString("settings.account.password"));
			tfPasswordPlain.textProperty().bindBidirectional(pfPassword.textProperty());
			if (account != null) {
				tfLogin.setText(account.login());
				pfPassword.setText(account.password());
			}

			tfPasswordPlain.setVisible(false);
			tfPasswordPlain.setManaged(false);
			StackPane pwStack = new StackPane(pfPassword, tfPasswordPlain);
			HBox.setHgrow(pwStack, Priority.ALWAYS);
			HBox.setHgrow(tfLogin, Priority.ALWAYS);

			javafx.scene.shape.SVGPath eye = new javafx.scene.shape.SVGPath();
			eye.setContent(EYE_SVG);
			eye.setScaleX(0.7);
			eye.setScaleY(0.7);
			eye.getStyleClass().add("rr-icon-svg");
			ToggleButton tbReveal = new ToggleButton();
			tbReveal.setGraphic(eye);
			tbReveal.setTooltip(new Tooltip(Localization.getString("settings.account.showPassword.tooltip")));
			tbReveal.getStyleClass().addAll(Styles.FLAT, "rr-icon-button");
			tbReveal.setFocusTraversable(false);
			tbReveal.selectedProperty().addListener((_, _, show) -> {
				tfPasswordPlain.setVisible(show);
				tfPasswordPlain.setManaged(show);
				pfPassword.setVisible(!show);
				pfPassword.setManaged(!show);
			});

			btnRemove.getStyleClass().addAll(Styles.FLAT, "rr-icon-button");
			btnRemove.setTooltip(new Tooltip(Localization.getString("settings.account.remove.tooltip")));
			btnRemove.setFocusTraversable(false);

			HBox fields = new HBox(8, tfLogin, pwStack, tbReveal, btnRemove);
			fields.setAlignment(Pos.CENTER_LEFT);

			root = new VBox(2, fields);
			root.getStyleClass().add("settings-account-row");
			if (account != null && account.lastUsed() != null) {
				Label lbLast = new Label(formatLastUsed(account.lastUsed()));
				lbLast.getStyleClass().addAll("tile-meta", "settings-account-meta");
				root.getChildren().add(lbLast);
			}
		}
	}

}
