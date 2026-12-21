package org.prelle.mudclient.jfx;

import java.awt.Desktop;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.net.URI;
import java.util.function.Consumer;

import org.prelle.ghostty.TerminalLinkHandler;
import org.prelle.realmrunner.link.MUDLink;
import org.prelle.realmrunner.link.MUDLink.Action;
import org.prelle.realmrunner.link.MUDLink.MenuEntry;

import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.CustomMenuItem;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

/**
 * Makes OSC 8 hyperlinks in the MUD output work (see {@link MUDLink}):
 * a click sends a command, fills the input line or opens a web page,
 * a right click opens the menu of the link, hovering shows a card with
 * the tooltip.
 */
public class MUDLinkController implements TerminalLinkHandler {

	private final static Logger logger = System.getLogger(MUDLinkController.class.getPackageName());

	/** Distance of the hover card from the mouse pointer */
	private static final double CARD_OFFSET_X = 12;
	private static final double CARD_OFFSET_Y = 18;
	private static final double CARD_MAX_WIDTH = 420;

	private final Node owner;
	private final Consumer<String> sendCommand;
	private final Consumer<String> setPrompt;

	private final Tooltip hoverCard = new Tooltip();
	private ContextMenu menu;
	private java.util.function.BiConsumer<org.prelle.realmrunner.feature.trigger.TriggerScope, String> triggerDisableHandler;

	//-------------------------------------------------------------------
	/**
	 * @param owner       Node the popups belong to - the terminal
	 * @param sendCommand Sends a command to the MUD
	 * @param setPrompt   Replaces the content of the input line
	 */
	public MUDLinkController(Node owner, Consumer<String> sendCommand, Consumer<String> setPrompt) {
		this.owner = owner;
		this.sendCommand = sendCommand;
		this.setPrompt = setPrompt;
		hoverCard.setShowDelay(Duration.ZERO);
		hoverCard.setHideDelay(Duration.ZERO);
		hoverCard.setAutoHide(true);
	}

	//-------------------------------------------------------------------
	public void setTriggerDisableHandler(
			java.util.function.BiConsumer<org.prelle.realmrunner.feature.trigger.TriggerScope, String> handler) {
		this.triggerDisableHandler = handler;
	}

	//-------------------------------------------------------------------
	/**
	 * @see org.prelle.ghostty.TerminalLinkHandler#linkActivated(java.lang.String, double, double)
	 */
	@Override
	public void linkActivated(String uri, double screenX, double screenY) {
		var disableTarget = org.prelle.realmrunner.feature.trigger.TriggerEngine.parseDisableLink(uri);
		if (disableTarget.isPresent()) {
			if (triggerDisableHandler != null) {
				var target = disableTarget.get();
				triggerDisableHandler.accept(target.scope(), target.ruleId());
			}
			return;
		}
		MUDLink link = MUDLink.parse(uri);
		if (!link.isSupported()) {
			// Never hand unknown schemes to the operating system
			logger.log(Level.INFO, "Ignore click on link with unsupported scheme: {0}", link.uri());
			return;
		}
		if (link.opensMenuOnClick()) {
			showMenu(link, screenX, screenY);
			return;
		}
		String target = link.clickURI();
		if (target != null) {
			run(target, link.hasMenu());
		}
	}

	//-------------------------------------------------------------------
	/**
	 * @see org.prelle.ghostty.TerminalLinkHandler#linkMenuRequested(java.lang.String, double, double)
	 */
	@Override
	public void linkMenuRequested(String uri, double screenX, double screenY) {
		MUDLink link = MUDLink.parse(uri);
		if (link.isSupported() && link.hasMenu()) {
			showMenu(link, screenX, screenY);
		}
	}

	//-------------------------------------------------------------------
	/**
	 * @see org.prelle.ghostty.TerminalLinkHandler#linkHovered(java.lang.String, double, double)
	 */
	@Override
	public void linkHovered(String uri, double screenX, double screenY) {
		if (uri == null || (menu != null && menu.isShowing())) {
			hoverCard.hide();
			return;
		}
		MUDLink link = MUDLink.parse(uri);
		if (!link.isSupported() || !link.hasMenu()) {
			hoverCard.hide();
			return;
		}
		hoverCard.setGraphic(createCardContent(link));
		hoverCard.setText(null);
		hoverCard.show(owner, screenX + CARD_OFFSET_X, screenY + CARD_OFFSET_Y);
	}

	//-------------------------------------------------------------------
	/**
	 * The content of the hover card. All texts from the server are plain text.
	 * This is the place for richer cards later (styles, icons, ...).
	 */
	private Node createCardContent(MUDLink link) {
		VBox box = new VBox(4);
		box.setPadding(new Insets(2));
		if (link.title() != null && !link.title().isBlank()) {
			Label title = new Label(link.title());
			title.setStyle("-fx-font-weight: bold;");
			box.getChildren().add(title);
		}
		Label text = new Label(link.displayTooltip());
		text.setWrapText(true);
		text.setMaxWidth(CARD_MAX_WIDTH);
		box.getChildren().add(text);
		return box;
	}

	//-------------------------------------------------------------------
	private void showMenu(MUDLink link, double screenX, double screenY) {
		hoverCard.hide();
		if (menu != null) {
			menu.hide();
		}
		menu = new ContextMenu();
		if (link.title() != null && !link.title().isBlank()) {
			Label title = new Label(link.title());
			title.setStyle("-fx-font-weight: bold;");
			CustomMenuItem item = new CustomMenuItem(title, false);
			item.setDisable(true);
			menu.getItems().addAll(item, new SeparatorMenuItem());
		}
		for (MenuEntry entry : link.menu()) {
			if (entry.isSeparator()) {
				menu.getItems().add(new SeparatorMenuItem());
				continue;
			}
			MenuItem item = new MenuItem(entry.label());
			// Labels are plain text - no mnemonics
			item.setMnemonicParsing(false);
			if (entry.action() == Action.UNSUPPORTED || entry.action() == Action.LOCAL) {
				// Nothing to run
				item.setDisable(true);
			} else {
				item.setOnAction(_ -> run(entry.uri(), true));
			}
			menu.getItems().add(item);
		}
		menu.show(owner, screenX, screenY);
	}

	//-------------------------------------------------------------------
	/**
	 * @param menuItem TRUE if the URI comes from a menu, where a URI
	 *                 without scheme is a command
	 */
	private void run(String uri, boolean menuItem) {
		Action action = MUDLink.actionOf(uri, menuItem);
		logger.log(Level.DEBUG, "Run link {0} ({1})", uri, action);
		switch (action) {
		case SEND, COMMAND -> sendCommand.accept(MUDLink.commandOf(uri, menuItem));
		case PROMPT -> setPrompt.accept(MUDLink.commandOf(uri, menuItem));
		case EXTERNAL -> openExternal(uri);
		case LOCAL, UNSUPPORTED -> logger.log(Level.DEBUG, "Nothing to run for {0}", uri);
		}
	}

	//-------------------------------------------------------------------
	/**
	 * Open web or mail addresses with the programs of the system. Runs in
	 * its own thread, so AWT does not block the FX thread.
	 */
	private static void openExternal(String uri) {
		Thread.ofVirtual().name("OpenLink").start(() -> {
			try {
				if (!Desktop.isDesktopSupported()) {
					logger.log(Level.WARNING, "Cannot open {0} - no desktop support", uri);
					return;
				}
				URI target = URI.create(uri);
				if ("mailto".equalsIgnoreCase(target.getScheme())) {
					Desktop.getDesktop().mail(target);
				} else {
					Desktop.getDesktop().browse(target);
				}
			} catch (Exception e) {
				logger.log(Level.WARNING, "Failed opening " + uri, e);
			}
		});
	}

}
