package org.prelle.realmrunner.debug;

import java.nio.charset.StandardCharsets;

import org.prelle.mud4j.gmcp.GMCPCommand;
import org.prelle.mud4j.gmcp.GMCPCommandEvent;
import org.prelle.muddown.MessageEnvelope;
import org.prelle.mudevents.PipeEvent;
import org.prelle.mudevents.ansi.ANSIEvent;
import org.prelle.realmrunner.network.MUDDownMessageEvent;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParser;

/**
 * Turns {@link PipeEvent}s into text for debugging views: a one line
 * summary and a detailed, copyable description.
 */
public class PipeEventFormatter {

	/** Longest summary returned */
	public static final int MAX_SUMMARY = 300;

	private static final Gson PRETTY = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

	//-------------------------------------------------------------------
	private PipeEventFormatter() {}

	//-------------------------------------------------------------------
	/**
	 * @return Name of the event type to show
	 */
	public static String type(PipeEvent event) {
		return event.getClass().getSimpleName();
	}

	//-------------------------------------------------------------------
	/**
	 * @return The content of the event in a single, shortened line
	 */
	public static String summary(PipeEvent event) {
		String text;
		GMCPCommand gmcp = gmcpCommand(event);
		if (gmcp != null) {
			text = commandName(gmcp) + " " + payload(gmcp);
		} else if (event instanceof MUDDownMessageEvent muddown && muddown.getMessage() != null) {
			MessageEnvelope env = muddown.getMessage();
			if (env.getMuddown() != null && !env.getMuddown().isBlank()) {
				text = "MUDDown(" + env.getType() + ") " + env.getMuddown();
			} else if (env.getCommand() != null && !env.getCommand().isBlank()) {
				text = "MUDDown(" + env.getType() + ") " + env.getCommand();
			} else if (env.getMeta() != null && !env.getMeta().isEmpty()) {
				text = "MUDDown(" + env.getType() + ") meta=" + PRETTY.toJson(env.getMeta()).replace('\n', ' ');
			} else {
				text = String.valueOf(event);
			}
		} else {
			text = String.valueOf(event);
		}
		return shorten(escape(text).replace("\\n", " "), MAX_SUMMARY);
	}

	//-------------------------------------------------------------------
	/**
	 * @return Complete description of the event, over several lines.
	 *    GMCP and MUDdown messages show their structured metadata as formatted JSON.
	 */
	public static String details(PipeEvent event) {
		StringBuilder buf = new StringBuilder();
		buf.append(event.getClass().getName()).append('\n').append('\n');
		GMCPCommand gmcp = gmcpCommand(event);
		if (gmcp != null) {
			buf.append(commandName(gmcp)).append('\n');
			buf.append(prettyJson(payload(gmcp)));
		} else if (event instanceof MUDDownMessageEvent muddown && muddown.getMessage() != null) {
			MessageEnvelope env = muddown.getMessage();
			buf.append("type: ").append(env.getType());
			if (env.getId() != null) buf.append("  id: ").append(env.getId());
			if (env.getTimestamp() != null) buf.append("  time: ").append(env.getTimestamp());
			buf.append('\n');
			if (env.getCommand() != null && !env.getCommand().isBlank()) {
				buf.append("command: ").append(env.getCommand()).append('\n');
				if (env.getArgs() != null && env.getArgs().length > 0) {
					buf.append("args: ").append(PRETTY.toJson(env.getArgs())).append('\n');
				}
			}
			if (env.getMeta() != null && !env.getMeta().isEmpty()) {
				buf.append("\nmeta:\n").append(PRETTY.toJson(env.getMeta())).append('\n');
			}
			if (env.getMuddown() != null && !env.getMuddown().isEmpty()) {
				buf.append("\nmuddown:\n").append(env.getMuddown());
			}
		} else if (event instanceof ANSIEvent ansi && ansi.getFragment() != null) {
			buf.append(ansi.getFragment().getClass().getSimpleName()).append('\n');
			buf.append(escape(String.valueOf(ansi.getFragment()))).append('\n');
			byte[] raw = ansi.asRawData();
			if (raw != null && raw.length > 0) {
				buf.append("Raw: ").append(escape(new String(raw, StandardCharsets.UTF_8)));
			}
		} else {
			buf.append(indent(escape(String.valueOf(event))));
		}
		return buf.toString();
	}

	//-------------------------------------------------------------------
	private static GMCPCommand gmcpCommand(PipeEvent event) {
		if (event instanceof GMCPCommandEvent wrapped) return wrapped.getCommand();
		if (event instanceof GMCPCommand cmd) return cmd;
		return null;
	}

	//-------------------------------------------------------------------
	private static String commandName(GMCPCommand cmd) {
		try {
			return cmd.getCommandName();
		} catch (RuntimeException e) {
			return cmd.getClass().getSimpleName();
		}
	}

	//-------------------------------------------------------------------
	private static String payload(GMCPCommand cmd) {
		try {
			String payload = cmd.getPayload();
			return (payload != null) ? payload : "";
		} catch (RuntimeException e) {
			return "(payload not available: " + e + ")";
		}
	}

	//-------------------------------------------------------------------
	/**
	 * Format JSON over several lines - or return it unchanged if it isn't JSON
	 */
	static String prettyJson(String json) {
		if (json == null || json.isBlank())
			return "";
		try {
			return PRETTY.toJson(JsonParser.parseString(json));
		} catch (RuntimeException e) {
			return json;
		}
	}

	//-------------------------------------------------------------------
	/**
	 * Make control characters visible
	 */
	public static String escape(String text) {
		StringBuilder buf = new StringBuilder(text.length());
		for (int i = 0; i < text.length(); i++) {
			char c = text.charAt(i);
			switch (c) {
			case '\u001b' -> buf.append("ESC");
			case '\r' -> buf.append("\\r");
			case '\n' -> buf.append("\\n");
			case '\t' -> buf.append("\\t");
			default -> {
				if (c < 0x20 || c == 0x7f) buf.append('^').append((char) (c ^ 0x40));
				else buf.append(c);
			}
			}
		}
		return buf.toString();
	}

	//-------------------------------------------------------------------
	static String shorten(String text, int max) {
		return (text.length() <= max) ? text : text.substring(0, max) + " …";
	}

	//-------------------------------------------------------------------
	/**
	 * Spread a long <code>toString()</code> like
	 * <code>Foo(a=1, b=[Bar(c=2)])</code> over several indented lines
	 */
	static String indent(String text) {
		StringBuilder buf = new StringBuilder();
		int depth = 0;
		for (int i = 0; i < text.length(); i++) {
			char c = text.charAt(i);
			switch (c) {
			case '(', '[', '{' -> {
				depth++;
				buf.append(c).append('\n').append("  ".repeat(depth));
			}
			case ')', ']', '}' -> {
				depth = Math.max(0, depth - 1);
				buf.append('\n').append("  ".repeat(depth)).append(c);
			}
			case ',' -> {
				buf.append(c).append('\n').append("  ".repeat(depth));
				// Skip the blank after the comma
				if (i + 1 < text.length() && text.charAt(i + 1) == ' ') i++;
			}
			default -> buf.append(c);
			}
		}
		return buf.toString();
	}

}
