package org.prelle.mudclient.jfx.shell;

import org.prelle.mudclient.jfx.SwitchIconButton;
import org.prelle.mudclient.jfx.theme.ThemeSwitcher;
import org.prelle.realmrunner.platform.UIMode;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Alert.AlertType;
import javafx.scene.control.Label;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.HeaderBar;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.StageStyle;

/**
 * Desktop shell using JavaFX {@link StageStyle#EXTENDED} and {@link HeaderBar}.
 */
public class DesktopShell implements AppShell {

	private final SwitchIconButton btnSound;
	private final SwitchIconButton btnMusic;
	private final ThemeSwitcher themeSwitcher;
	private Stage stage;

	public DesktopShell(SwitchIconButton btnSound, SwitchIconButton btnMusic, ThemeSwitcher themeSwitcher) {
		this.btnSound = btnSound;
		this.btnMusic = btnMusic;
		this.themeSwitcher = themeSwitcher;
	}

	@Override
	public UIMode getMode() {
		return UIMode.DESKTOP;
	}

	@Override
	public Scene install(Stage stage, Node content, AppProfile profile) {
		this.stage = stage;

		var headerBar = new HeaderBar();
		var lbAppName = new Label(profile != null ? profile.appTitle() : "RealmRunner");
		lbAppName.getStyleClass().add("app-header-title");
		HeaderBar.setAlignment(lbAppName, Pos.CENTER_LEFT);
		HeaderBar.setMargin(lbAppName, new Insets(0, 0, 0, 12));
		headerBar.setLeft(lbAppName);

		var headerTools = new HBox(2, btnSound, btnMusic, themeSwitcher);
		headerTools.setAlignment(Pos.CENTER_RIGHT);
		// Safety distance: the switcher looks like window buttons on purpose,
		// but must not be hit instead of minimize
		HBox.setMargin(themeSwitcher, new Insets(0, 28, 0, 14));
		headerBar.setRight(headerTools);

		var root = new BorderPane();
		root.getStyleClass().add("app-layout");
		root.setTop(headerBar);
		root.setCenter(content);

		Rectangle2D bounds = Screen.getPrimary().getVisualBounds();
		double width = Math.min(1500, bounds.getWidth());
		double height = Math.min(960, bounds.getHeight());

		Scene scene = new Scene(root, width, height);
		stage.setTitle(profile != null ? profile.appTitle() : "RealmRunner");
		stage.setScene(scene);
		stage.setWidth(width);
		stage.setHeight(height);
		stage.initStyle(StageStyle.EXTENDED);
		return scene;
	}

	@Override
	public void showError(String title, String header, String message) {
		var alert = new Alert(AlertType.ERROR);
		alert.setTitle(title);
		alert.setHeaderText(header);
		alert.setContentText(message);
		if (stage != null) {
			alert.initOwner(stage);
		}
		alert.show();
	}

	@Override
	public OverlayHost getOverlayHost() {
		return null;
	}
}
