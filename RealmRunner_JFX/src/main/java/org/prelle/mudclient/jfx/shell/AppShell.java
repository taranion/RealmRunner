package org.prelle.mudclient.jfx.shell;

import org.prelle.realmrunner.platform.UIMode;

import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.stage.Stage;

/**
 * Outer application window shell encapsulating chrome, global tools, and overlays.
 */
public interface AppShell {

	UIMode getMode();

	/**
	 * Installs the given central content into the stage and configures window style/size.
	 */
	Scene install(Stage stage, Node content, AppProfile profile);

	/**
	 * Shows a modal error message (OS Alert on desktop, inline overlay on gamepad).
	 */
	void showError(String title, String header, String message);

	/**
	 * @return the {@link OverlayHost} backing in-scene overlays, or {@code null} on desktop
	 */
	OverlayHost getOverlayHost();
}
