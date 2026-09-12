package org.prelle.mudclient.jfx;

import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

import org.prelle.ghostty.GhosttyTerminalView;

import javafx.scene.control.Tab;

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

	//-------------------------------------------------------------------
	public ChannelTab(String channelId) {
		this(channelId, channelId);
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
