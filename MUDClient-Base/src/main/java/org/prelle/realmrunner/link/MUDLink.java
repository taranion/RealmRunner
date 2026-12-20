package org.prelle.realmrunner.link;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

/**
 * A clickable link in the MUD output, transported as OSC 8 hyperlink.
 * <p>
 * Follows the Mudlet "OSC 8 Hyperlinks" standard
 * (https://wiki.mudlet.org/w/Standards:OSC_8_Hyperlinks):
 * <ul>
 * <li><code>send:look</code> - send a command to the MUD</li>
 * <li><code>prompt:cast%20fireball</code> - put a text into the input line</li>
 * <li><code>local:</code> - does nothing by itself; with a menu a click opens the menu</li>
 * <li><code>http:</code>, <code>https:</code>, <code>ftp:</code>, <code>mailto:</code> - open externally</li>
 * </ul>
 * Other schemes are not supported: such links are shown as plain text and
 * never handed to the operating system.
 * <p>
 * A configuration may follow as <code>?config=</code> with percent-encoded
 * JSON. Supported are <code>tooltip</code>, <code>menu</code> and
 * <code>title</code>; all other members (style, visibility, ...) are kept in
 * {@link #config()} for later use.
 *
 * @param uri     The link without our parameters (<code>send:...</code>, <code>https://...</code>)
 * @param title   Heading of the menu - may be null
 * @param tooltip Text shown when hovering the link - may be null
 * @param menu    Entries of the popup menu - empty for links without menu
 * @param config  The complete configuration, including members not interpreted here
 */
public record MUDLink(String uri, String title, String tooltip, List<MenuEntry> menu, JsonObject config) {

	/** Menu item that is a separator line */
	public static final String SEPARATOR = "-";

	private static final String CONFIG_PARAM = "config=";
	private static final Pattern SCHEME = Pattern.compile("^[A-Za-z][A-Za-z0-9+.-]*:");
	private static final Gson GSON = new Gson();

	//-------------------------------------------------------------------
	/**
	 * One line of a popup menu
	 *
	 * @param label Text of the menu entry
	 * @param uri   What happens when the entry is chosen - null for a separator
	 */
	public record MenuEntry(String label, String uri) {
		public static MenuEntry separator() { return new MenuEntry(SEPARATOR, null); }
		public boolean isSeparator() { return uri == null; }
		public Action action() { return actionOf(uri, true); }
		public String command() { return commandOf(uri, true); }
	}

	/** What a link (or menu entry) does */
	public enum Action {
		/** <code>send:</code> - send a command to the MUD */
		SEND,
		/** <code>prompt:</code> - put a text into the input line */
		PROMPT,
		/** A menu entry without scheme - send it as written */
		COMMAND,
		/** <code>local:</code> - nothing outside the client */
		LOCAL,
		/** Web and mail addresses - open with the system browser or mail program */
		EXTERNAL,
		/** Not supported - not a link */
		UNSUPPORTED
	}

	//-------------------------------------------------------------------
	public MUDLink {
		Objects.requireNonNull(uri, "uri");
		menu = (menu == null) ? List.of() : List.copyOf(menu);
		config = (config == null) ? new JsonObject() : config.deepCopy();
	}

	//-------------------------------------------------------------------
	public MUDLink(String uri, String title, String tooltip, List<MenuEntry> menu) {
		this(uri, title, tooltip, menu, null);
	}

	//-------------------------------------------------------------------
	public static String sendURI(String command) {
		return "send:" + encode(command);
	}

	//-------------------------------------------------------------------
	public static String promptURI(String text) {
		return "prompt:" + encode(text);
	}

	//-------------------------------------------------------------------
	public boolean hasMenu() {
		return !menu.isEmpty();
	}

	//-------------------------------------------------------------------
	/**
	 * @return What the URI of the link does
	 */
	public Action action() {
		return actionOf(uri, false);
	}

	//-------------------------------------------------------------------
	/**
	 * @return FALSE if the link should be shown as plain text
	 */
	public boolean isSupported() {
		return action() != Action.UNSUPPORTED;
	}

	//-------------------------------------------------------------------
	/**
	 * A <code>local:</code> link with a menu opens the menu when activated
	 */
	public boolean opensMenuOnClick() {
		return hasMenu() && action() == Action.LOCAL;
	}

	//-------------------------------------------------------------------
	/**
	 * @return The URI to run when the link is activated: the first menu item
	 *         for links with a menu, otherwise the link itself. NULL if a click
	 *         should open the menu or does nothing.
	 */
	public String clickURI() {
		if (opensMenuOnClick())
			return null;
		if (hasMenu()) {
			return menu.stream().filter(e -> !e.isSeparator()).map(MenuEntry::uri).findFirst().orElse(null);
		}
		return (action() == Action.LOCAL) ? null : uri;
	}

	//-------------------------------------------------------------------
	/**
	 * @return The tooltip of the server, or a description of what the link does
	 */
	public String displayTooltip() {
		if (tooltip != null && !tooltip.isBlank())
			return tooltip;
		if (opensMenuOnClick())
			return "Click for menu";
		if (hasMenu())
			return describe(clickURI(), false) + "\nRight-click for menu";
		return describe(uri, false);
	}

	//-------------------------------------------------------------------
	/**
	 * @return A text like "Send: look" or "Open browser to: https://..."
	 */
	public static String describe(String uri, boolean menuItem) {
		if (uri == null)
			return "";
		return switch (actionOf(uri, menuItem)) {
		case SEND, COMMAND -> "Send: " + commandOf(uri, menuItem);
		case PROMPT -> "Prompt: " + commandOf(uri, menuItem);
		case EXTERNAL -> uri.toLowerCase(Locale.ROOT).startsWith("mailto:") ? "Write mail to: " + uri.substring(7) : "Open browser to: " + uri;
		case LOCAL, UNSUPPORTED -> "";
		};
	}

	//-------------------------------------------------------------------
	/**
	 * @param menuItem TRUE if the URI is a menu item, where a URI without
	 *                 scheme is a command
	 */
	public static Action actionOf(String uri, boolean menuItem) {
		if (uri == null)
			return Action.UNSUPPORTED;
		if (!SCHEME.matcher(uri).find())
			return menuItem ? Action.COMMAND : Action.UNSUPPORTED;
		String lower = uri.toLowerCase(Locale.ROOT);
		if (lower.startsWith("send:")) return Action.SEND;
		if (lower.startsWith("prompt:")) return Action.PROMPT;
		if (lower.startsWith("local:")) return menuItem ? Action.UNSUPPORTED : Action.LOCAL;
		if (lower.startsWith("http:") || lower.startsWith("https:") || lower.startsWith("ftp:") || lower.startsWith("mailto:"))
			return Action.EXTERNAL;
		return Action.UNSUPPORTED;
	}

	//-------------------------------------------------------------------
	/**
	 * @return The decoded command or text of a <code>send:</code> or
	 *         <code>prompt:</code> URI, the menu command as written, or the
	 *         unchanged URI otherwise
	 */
	public static String commandOf(String uri, boolean menuItem) {
		return switch (actionOf(uri, menuItem)) {
		case SEND -> decode(withoutQuery(uri.substring("send:".length())));
		case PROMPT -> decode(withoutQuery(uri.substring("prompt:".length())));
		default -> uri;
		};
	}

	//-------------------------------------------------------------------
	/** The command ends at the first unencoded '?' */
	private static String withoutQuery(String text) {
		int pos = text.indexOf('?');
		return (pos < 0) ? text : text.substring(0, pos);
	}

	//-------------------------------------------------------------------
	/**
	 * @return The URI to use in an OSC 8 sequence, including the configuration
	 */
	public String toOsc8URI() {
		JsonObject json = config.deepCopy();
		if (title != null) json.addProperty("title", title);
		if (tooltip != null) json.addProperty("tooltip", tooltip);
		if (!menu.isEmpty()) {
			JsonArray array = new JsonArray();
			for (MenuEntry entry : menu) {
				if (entry.isSeparator()) {
					array.add(SEPARATOR);
				} else {
					JsonObject item = new JsonObject();
					item.addProperty(entry.label(), entry.uri());
					array.add(item);
				}
			}
			json.add("menu", array);
		}
		if (json.isEmpty())
			return uri;
		return uri + (uri.indexOf('?') < 0 ? "?" : "&") + CONFIG_PARAM + encode(GSON.toJson(json));
	}

	//-------------------------------------------------------------------
	/**
	 * Parse the URI of an OSC 8 hyperlink. A broken configuration is
	 * ignored - the link itself still works.
	 */
	public static MUDLink parse(String osc8URI) {
		Objects.requireNonNull(osc8URI, "osc8URI");
		String base = osc8URI;
		JsonObject config = new JsonObject();
		// The query starts at the first unencoded '?'. The parameter name is compared before decoding.
		int query = osc8URI.indexOf('?');
		if (query >= 0) {
			base = osc8URI.substring(0, query);
			List<String> keep = new ArrayList<>();
			for (String param : osc8URI.substring(query + 1).split("&")) {
				if (param.startsWith(CONFIG_PARAM) && decode(param.substring(CONFIG_PARAM.length())).startsWith("{")) {
					config = parseConfig(decode(param.substring(CONFIG_PARAM.length())));
				} else if (!param.isEmpty()) {
					keep.add(param);
				}
			}
			// Other parameters belong to web addresses
			if (!keep.isEmpty()) {
				base += "?" + String.join("&", keep);
			}
		}

		List<MenuEntry> menu = parseMenu(config.get("menu"));
		String title = menu.isEmpty() ? null : text(config.get("title"));
		String tooltip = text(config.get("tooltip"));
		return new MUDLink(base, title, tooltip, menu, config);
	}

	//-------------------------------------------------------------------
	private static JsonObject parseConfig(String json) {
		try {
			JsonElement element = JsonParser.parseString(json);
			if (element.isJsonObject())
				return element.getAsJsonObject();
		} catch (JsonParseException | IllegalStateException e) {
			System.getLogger(MUDLink.class.getPackageName()).log(System.Logger.Level.DEBUG, "Invalid link configuration: {0}", json);
		}
		return new JsonObject();
	}

	//-------------------------------------------------------------------
	/**
	 * Texts are either strings or objects with a "text" member (and a style)
	 */
	private static String text(JsonElement element) {
		if (element == null || element.isJsonNull())
			return null;
		if (element instanceof JsonPrimitive prim)
			return prim.getAsString();
		if (element.isJsonObject() && element.getAsJsonObject().has("text"))
			return text(element.getAsJsonObject().get("text"));
		return null;
	}

	//-------------------------------------------------------------------
	/**
	 * A menu is an array of objects with one member ({"Label":"send:cmd"})
	 * and "-" separators. Other items are ignored, as are entries using
	 * <code>local:</code>.
	 */
	private static List<MenuEntry> parseMenu(JsonElement element) {
		List<MenuEntry> entries = new ArrayList<>();
		if (element == null || !element.isJsonArray())
			return entries;
		for (JsonElement item : element.getAsJsonArray()) {
			if (item instanceof JsonPrimitive prim && SEPARATOR.equals(prim.getAsString())) {
				entries.add(MenuEntry.separator());
			} else if (item.isJsonObject()) {
				for (Map.Entry<String, JsonElement> entry : item.getAsJsonObject().entrySet()) {
					if (entry.getValue() instanceof JsonPrimitive prim
							&& !prim.getAsString().toLowerCase(Locale.ROOT).startsWith("local:")) {
						entries.add(new MenuEntry(entry.getKey(), prim.getAsString()));
					}
				}
			}
		}
		return entries;
	}

	//-------------------------------------------------------------------
	/**
	 * Percent-encode like JavaScript's encodeURIComponent(): spaces become
	 * %20, not '+'.
	 */
	public static String encode(String text) {
		StringBuilder buf = new StringBuilder();
		for (byte b : text.getBytes(StandardCharsets.UTF_8)) {
			int c = b & 0xFF;
			if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
					|| "-_.!~*'()".indexOf(c) >= 0) {
				buf.append((char) c);
			} else {
				buf.append('%').append(Character.toUpperCase(Character.forDigit(c >> 4, 16)))
					.append(Character.toUpperCase(Character.forDigit(c & 0xF, 16)));
			}
		}
		return buf.toString();
	}

	//-------------------------------------------------------------------
	/**
	 * Decode percent-encoding once. A '+' stays a '+'. Invalid sequences
	 * are kept unchanged.
	 */
	public static String decode(String text) {
		if (text.indexOf('%') < 0)
			return text;
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		byte[] raw = text.getBytes(StandardCharsets.UTF_8);
		for (int i = 0; i < raw.length; i++) {
			if (raw[i] == '%' && i + 2 < raw.length) {
				int hi = Character.digit(raw[i + 1], 16);
				int lo = Character.digit(raw[i + 2], 16);
				if (hi >= 0 && lo >= 0) {
					out.write((hi << 4) | lo);
					i += 2;
					continue;
				}
			}
			out.write(raw[i]);
		}
		return out.toString(StandardCharsets.UTF_8);
	}

}
