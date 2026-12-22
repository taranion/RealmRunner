package org.prelle.mudclient.jfx.welcome;

import java.util.List;
import java.util.function.Consumer;

import org.prelle.mudclient.jfx.shell.OverlayHost;
import org.prelle.realmrunner.network.WorldAccount;

import com.graphicmud.Localization;

import atlantafx.base.theme.Styles;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Separator;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;

/**
 * Compact modal popup shown when clicking a world tile that has saved accounts.
 * Allows picking one of the accounts (sorted most-recently-used first) or
 * connecting without automatic login.
 */
@SuppressWarnings("deprecation")
public class AccountPickerDialog extends Stage {

	//-------------------------------------------------------------------
	/**
	 * Opens the picker as an in-scene overlay when {@code overlayHost} is provided
	 * (Gamepad mode), or as a classic OS {@link Stage} on desktop.
	 */
	public static void showDialog(Window owner, OverlayHost overlayHost, KnownWorld world, Consumer<WorldAccount> onSelect) {
		if (overlayHost != null) {
			Button[] focusTarget = new Button[1];
			VBox content = buildContent(world, onSelect, overlayHost::closeTopOverlay, focusTarget);
			content.setPrefWidth(380);
			content.getStyleClass().add("gamepad-drawer");
			content.setOnKeyPressed(ev -> {
				if (ev.getCode() == KeyCode.ESCAPE) {
					overlayHost.closeTopOverlay();
					ev.consume();
				}
			});
			overlayHost.showOverlay(content, null);
			if (focusTarget[0] != null) {
				focusTarget[0].requestFocus();
			}
			return;
		}
		new AccountPickerDialog(owner, world, onSelect).show();
	}

	//-------------------------------------------------------------------
	/**
	 * @param owner    Parent window to inherit styling from
	 * @param world    World to connect to
	 * @param onSelect Called with the chosen account, or NULL for manual login
	 */
	public AccountPickerDialog(Window owner, KnownWorld world, Consumer<WorldAccount> onSelect) {
		initOwner(owner);
		initModality(Modality.WINDOW_MODAL);
		setTitle(String.format(Localization.getString("picker.title"), world.name()));

		Button[] focusTarget = new Button[1];
		VBox root = buildContent(world, onSelect, this::close, focusTarget);
		root.getStyleClass().add("app-layout");

		Scene scene = new Scene(root, 360, Region.USE_COMPUTED_SIZE);
		WorldSettingsDialog.applyTheme(scene, root, owner);
		scene.setOnKeyPressed(ev -> {
			if (ev.getCode() == KeyCode.ESCAPE) {
				close();
			}
		});
		setScene(scene);
		setResizable(false);
		sizeToScene();

		if (focusTarget[0] != null) {
			Button toFocus = focusTarget[0];
			setOnShown(_ -> toFocus.requestFocus());
		}
	}

	//-------------------------------------------------------------------
	private static VBox buildContent(KnownWorld world, Consumer<WorldAccount> onSelect, Runnable closeAction, Button[] focusOut) {
		Label lbTitle = new Label(world.name());
		lbTitle.getStyleClass().add(Styles.TITLE_4);
		Label lbAddr = new Label(world.address());
		lbAddr.getStyleClass().add("tile-meta");
		HBox header = new HBox(12, WorldIcons.slot(world.name(), world.mssp(), 36), new VBox(1, lbTitle, lbAddr));
		header.setAlignment(Pos.CENTER_LEFT);

		Label lbHeading = new Label(Localization.getString("picker.heading"));
		lbHeading.getStyleClass().add("tile-meta");

		VBox accountList = new VBox(8);
		List<WorldAccount> accounts = world.accounts();
		Button firstBtn = null;
		for (int i = 0; i < accounts.size(); i++) {
			WorldAccount acc = accounts.get(i);
			Button btn = createAccountButton(acc, i == 0, () -> {
				closeAction.run();
				onSelect.accept(acc);
			});
			if (firstBtn == null) firstBtn = btn;
			accountList.getChildren().add(btn);
		}
		if (focusOut != null && focusOut.length > 0) {
			focusOut[0] = firstBtn;
		}

		ScrollPane scroll = new ScrollPane(accountList);
		scroll.setFitToWidth(true);
		scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
		scroll.getStyleClass().add("settings-accounts-scroll");
		scroll.setMaxHeight(260);

		Button btnManual = new Button(Localization.getString("picker.manual"));
		btnManual.getStyleClass().add(Styles.BUTTON_OUTLINED);
		btnManual.setMaxWidth(Double.MAX_VALUE);
		btnManual.setOnAction(_ -> {
			closeAction.run();
			onSelect.accept(null);
		});

		VBox root = new VBox(12, header, new Separator(), lbHeading, scroll, new Separator(), btnManual);
		root.setPadding(new Insets(18));
		return root;
	}

	//-------------------------------------------------------------------
	private static Button createAccountButton(WorldAccount acc, boolean primary, Runnable action) {
		Label lbLogin = new Label(String.format(Localization.getString("button.quickConnect"), acc.login()));
		lbLogin.getStyleClass().add("picker-login");
		if (primary) {
			lbLogin.getStyleClass().add("picker-login-primary");
		}
		Label lbLast = new Label(WorldSettingsDialog.formatLastUsed(acc.lastUsed()));
		lbLast.getStyleClass().add("picker-meta");
		if (primary) {
			lbLast.getStyleClass().add("picker-meta-primary");
		}
		Region spacer = new Region();
		HBox.setHgrow(spacer, Priority.ALWAYS);
		HBox content = new HBox(10, lbLogin, spacer, lbLast);
		content.setAlignment(Pos.CENTER_LEFT);

		Button btn = new Button();
		btn.setGraphic(content);
		btn.setMaxWidth(Double.MAX_VALUE);
		btn.getStyleClass().add("picker-account-btn");
		if (primary) {
			btn.getStyleClass().add(Styles.ACCENT);
			btn.setDefaultButton(true);
		} else {
			btn.getStyleClass().add(Styles.BUTTON_OUTLINED);
		}
		btn.setOnAction(_ -> action.run());
		return btn;
	}

}
