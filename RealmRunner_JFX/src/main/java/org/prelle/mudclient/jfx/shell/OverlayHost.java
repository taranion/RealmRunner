package org.prelle.mudclient.jfx.shell;

import java.util.ArrayDeque;
import java.util.Deque;

import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;

/**
 * In-scene modal overlay container used primarily in {@code GAMEPAD} mode to avoid
 * spawning separate OS {@code Stage}s under Gamescope / Big Picture.
 */
public class OverlayHost extends StackPane {

	private record OverlayEntry(StackPane wrapper, Node content, Runnable onClose) {
	}

	private final Node mainContent;
	private final Deque<OverlayEntry> stack = new ArrayDeque<>();

	public OverlayHost(Node mainContent) {
		this.mainContent = mainContent;
		getStyleClass().add("overlay-host");
		if (mainContent != null) {
			getChildren().add(mainContent);
		}
	}

	public Node getMainContent() {
		return mainContent;
	}

	public boolean hasOverlay() {
		return !stack.isEmpty();
	}

	public int getOverlayCount() {
		return stack.size();
	}

	/**
	 * Displays {@code content} as a centered overlay over the running application.
	 */
	public void showOverlay(Node content, Runnable onClose) {
		if (content == null) {
			return;
		}
		StackPane backdrop = new StackPane();
		backdrop.getStyleClass().add("rr-overlay-backdrop");
		backdrop.setAlignment(Pos.CENTER);

		if (content instanceof Region region) {
			region.setMaxWidth(Region.USE_PREF_SIZE);
			region.setMaxHeight(Region.USE_PREF_SIZE);
		}
		backdrop.getChildren().add(content);
		backdrop.setOnMouseClicked(event -> {
			if (event.getTarget() == backdrop) {
				closeTopOverlay();
			}
		});

		OverlayEntry entry = new OverlayEntry(backdrop, content, onClose);
		stack.push(entry);
		getChildren().add(backdrop);
		content.requestFocus();
	}

	/**
	 * Closes the topmost overlay if present.
	 *
	 * @return {@code true} if an overlay was closed
	 */
	public boolean closeTopOverlay() {
		OverlayEntry entry = stack.poll();
		if (entry == null) {
			return false;
		}
		getChildren().remove(entry.wrapper());
		if (entry.onClose() != null) {
			entry.onClose().run();
		}
		if (!stack.isEmpty()) {
			stack.peek().content().requestFocus();
		} else if (mainContent != null) {
			mainContent.requestFocus();
		}
		return true;
	}

	/**
	 * Closes all open overlays from top to bottom.
	 */
	public void closeAll() {
		while (closeTopOverlay()) {
			// continue closing
		}
	}
}
