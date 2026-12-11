package org.prelle.mudclient.jfx;

import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

import org.prelle.ghostty.GhosttyTerminalView;
import org.prelle.mudevents.game.ChannelDefinition;
import org.prelle.mudevents.game.ChannelType;

import javafx.scene.control.Tab;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;

/**
 * Tab dedicated to displaying messages of a specific GMCP communication channel.
 */
public class ChannelTab extends Tab {

	private static final String SGR_RESET = "\u001b[0m";

	private static final Pattern ANSI_PATTERN = Pattern.compile(
			"\\u001B(?:\\[[0-?]*[ -/]*[@-~]|\\].*?(?:\\u001B\\\\|\\u0007)|[PX^_].*?\\u001B\\\\|[@-Z\\\\-_])"
	);

	private final String channelId;
	private final GhosttyTerminalView terminal;
	private ChannelType type;

	//-------------------------------------------------------------------
	public ChannelTab(String channelId) {
		this(channelId, channelId);
	}

	//-------------------------------------------------------------------
	public ChannelTab(ChannelDefinition def) {
		this(def.id(), def.name());
		updateDefinition(def);
	}

	//-------------------------------------------------------------------
	public ChannelTab(String channelId, String label) {
		super(label != null && !label.isBlank() ? label : channelId);
		this.channelId = channelId;
		this.terminal = new GhosttyTerminalView();
		this.terminal.setLocalEchoActive(false);

		setContent(terminal.getPane());
		getStyleClass().addAll("channel-tab", "dense");
	}

	//-------------------------------------------------------------------
	public void updateDefinition(ChannelDefinition def) {
		if (def == null) {
			return;
		}
		this.type = def.type();
		if (def.name() != null && !def.name().isBlank()) {
			setText(def.name());
		}
		if (def.colorRGB() != null && !def.colorRGB().isBlank()) {
			try {
				String hex = def.colorRGB().startsWith("#") ? def.colorRGB() : "#" + def.colorRGB();
				Circle dot = new Circle(4, Color.web(hex));
				setGraphic(dot);
			} catch (Exception ignored) {
			}
		}
		if (def.type() != null) {
			getStyleClass().removeAll("channel-type-system", "channel-type-ooc", "channel-type-ic");
			getStyleClass().add("channel-type-" + def.type().name().toLowerCase());
		}
	}

	//-------------------------------------------------------------------
	public ChannelType getType() {
		return type;
	}

	//-------------------------------------------------------------------
	public String getChannelId() {
		return channelId;
	}

	//-------------------------------------------------------------------
	public GhosttyTerminalView getTerminal() {
		return terminal;
	}

	//-------------------------------------------------------------------
	public static String stripANSI(String input) {
		if (input == null) {
			return null;
		}
		return ANSI_PATTERN.matcher(input).replaceAll("");
	}

	//-------------------------------------------------------------------
	/**
	 * Appends an ANSI or plain text message to this channel's terminal view,
	 * ensuring each new line is initialized with an ANSI SGR Reset.
	 *
	 * @param message the message content
	 * @param stripANSI whether to remove ANSI control codes
	 */
	public void appendMessage(String message, boolean stripANSI) {
		if (message == null) {
			return;
		}
		if (stripANSI) {
			message = stripANSI(message);
		}
		if (!message.endsWith("\n") && !message.endsWith("\r")) {
			message = message + "\r\n";
		}
		String textToWrite = SGR_RESET + message;
		terminal.writeToTerminal(textToWrite.getBytes(StandardCharsets.UTF_8));
	}

	//-------------------------------------------------------------------
	public void appendMessage(String message) {
		appendMessage(message, false);
	}

}
