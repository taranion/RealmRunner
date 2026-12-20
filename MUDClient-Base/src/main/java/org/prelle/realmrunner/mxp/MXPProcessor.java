package org.prelle.realmrunner.mxp;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.prelle.ansi.AParsedElement;
import org.prelle.ansi.C0Code;
import org.prelle.ansi.C0Fragment;
import org.prelle.ansi.ControlSequenceFragment;
import org.prelle.ansi.PrintableFragment;
import org.prelle.ansi.commands.SelectGraphicRendition;
import org.prelle.ansi.commands.SelectGraphicRendition.Meaning;
import org.prelle.ansi.commands.xterm.XtermTextParameter;
import org.prelle.mudevents.BinaryDataEvent;
import org.prelle.mudevents.MUDEventPipeline;
import org.prelle.mudevents.MUDEventProcessor;
import org.prelle.mudevents.PipeEvent;
import org.prelle.mudevents.Resource;
import org.prelle.mudevents.ResourceDefinition;
import org.prelle.mudevents.ResourceDefinitionEvent;
import org.prelle.mudevents.ResourceUpdateEvent;
import org.prelle.mudevents.ansi.ANSIEvent;
import org.prelle.mudevents.frame.CloseFrame;
import org.prelle.mudevents.frame.FrameContent;
import org.prelle.mudevents.frame.FrameType;
import org.prelle.mudevents.frame.OpenFrame;
import org.prelle.mudevents.frame.Position;
import org.prelle.mudevents.frame.SizeUnit;
import org.prelle.mudevents.telnet.METelnetCommand;
import org.prelle.mxp.MXPAttributeParser;
import org.prelle.mxp.MXPAttributeParser.ParseResult;
import org.prelle.mxp.MXPColorConverter;
import org.prelle.mxp.MXPContext;
import org.prelle.mxp.MXPContext.MXPMode;
import org.prelle.mxp.MXPElementDefinition;
import org.prelle.mxp.telnet.MXPOption;
import org.prelle.realmrunner.link.MUDLink;
import org.prelle.realmrunner.media.MediaType;
import org.prelle.realmrunner.media.PlayMediaEvent;
import org.prelle.realmrunner.media.StopMediaEvent;
import org.prelle.telnet.protocol.OptionStateEvent;

/**
 * Interprets the MUD eXtension Protocol (MXP) in the text received from the
 * MUD and converts it into protocol independent events of the client.
 * <p>
 * Works on the {@link ANSIEvent}s emitted by the ANSI layer, so it must be
 * placed after it in the pipeline. It only becomes active once the MXP telnet
 * option has been negotiated (signaled by an {@link OptionStateEvent}).
 * <ul>
 * <li>Line mode tags (<code>ESC[#z</code>) control which tags are allowed (open/secure/locked).
 * <code>ESC[20z</code> to <code>ESC[99z</code> wrap the rest of the line in the element declared with <code>TAG=#</code></li>
 * <li>Formatting tags (B, I, U, S, COLOR, ...) become ANSI SGR sequences</li>
 * <li><code>&lt;!ELEMENT&gt;</code> and <code>&lt;!ENTITY&gt;</code> definitions are stored in the
 *     {@link MXPContext}; custom elements are expanded and entities replaced</li>
 * <li>SOUND and MUSIC become {@link PlayMediaEvent} / {@link StopMediaEvent}</li>
 * <li>GAUGE and STAT become {@link ResourceDefinitionEvent} / {@link ResourceUpdateEvent},
 *     fed by entities and VAR tags</li>
 * <li>SEND and A wrap the (underlined) link text in OSC 8 hyperlinks with a {@link MUDLink} URI
 *     - multiple commands become a menu. An additional {@link MXPLinkEvent} describes the link.</li>
 * <li>FRAME becomes {@link OpenFrame} / {@link CloseFrame}. Text sent to a frame
 *     with DEST currently remains in the main window.</li>
 * <li>VERSION and SUPPORT requests of the server are answered</li>
 * </ul>
 * Tags may be split over several received packets; incomplete tags are kept
 * until the rest arrives or the line ends.
 *
 * @see <a href="https://www.zuggsoft.com/zmud/mxp.htm">MXP specification</a>
 */
public class MXPProcessor implements MUDEventProcessor {

	private final static Logger logger = System.getLogger("mud.client.mxp");

	/** Treat a "&lt;" as normal text if no "&gt;" follows within this many characters */
	private static final int MAX_TAG_LENGTH = 4096;
	/** Protection against custom elements that expand into themselves */
	private static final int MAX_EXPANSION_DEPTH = 10;

	/** Tags (lower case, without attributes) this client understands - reported to SUPPORT requests */
	static final Set<String> SUPPORTED = Set.of(
			"b", "bold", "strong", "i", "italic", "em", "u", "underline", "s", "strikeout",
			"h", "high", "h1", "h2", "h3", "h4", "h5", "h6", "br",
			"c", "color", "font", "send", "a", "var", "v",
			"sound", "music", "gauge", "stat", "frame",
			"element", "entity", "attlist", "version", "support", "reset");

	private static final Pattern START_TAG_IN_DEFINITION = Pattern.compile("<\\s*([A-Za-z][A-Za-z0-9_.-]*)");

	private static final Map<String,String> COLOR_TO_RGB = Map.ofEntries(
			Map.entry("black", "#000000"), Map.entry("red", "#c00000"), Map.entry("green", "#00a000"),
			Map.entry("yellow", "#c0c000"), Map.entry("blue", "#0000c0"), Map.entry("magenta", "#c000c0"),
			Map.entry("purple", "#800080"), Map.entry("cyan", "#00c0c0"), Map.entry("white", "#c0c0c0"),
			Map.entry("gray", "#808080"), Map.entry("grey", "#808080"), Map.entry("orange", "#ff8000"));

	//-------------------------------------------------------------------
	/** A link (SEND or A) that has been opened, but not closed yet */
	private static class OpenLink {
		MXPLinkEvent.Type type;
		String href;
		String hint;
		boolean prompt;
		final StringBuilder text = new StringBuilder();
		/**
		 * The URI depends on the link text, but the OSC 8 sequence must be sent
		 * before it. So the events of the link are held back until it is closed:
		 * events from previous calls, and the index in the current result list
		 * where the link content starts.
		 */
		final List<PipeEvent> held = new ArrayList<>();
		int heldFrom;
	}

	/** Close links that are open for too many events, e.g. a missing &lt;/SEND&gt; */
	private static final int MAX_HELD_EVENTS = 500;

	/** A gauge requested by the server */
	private record Gauge(String entity, String max, String caption, String color) {}

	private final MXPContext context = new MXPContext();
	private final String clientName;
	private final String clientVersion;
	private MUDEventPipeline pipeline;

	/** Received text that may be the beginning of a tag, waiting for more data */
	private final StringBuilder pending = new StringBuilder();
	/** TRUE if visible text has been printed in the current line */
	private boolean lineHasText;
	/** TRUE if the current line contained tags that don't produce visible output */
	private boolean lineHasHiddenTag;
	private int expansionDepth;

	private OpenLink link;
	/** Name of the entity a VAR tag is setting */
	private String varName;
	private final StringBuilder varText = new StringBuilder();
	private final Map<String, Gauge> gauges = new LinkedHashMap<>();
	/** Elements that may be applied to a whole line with ESC[#z (TAG=20..99) */
	private final Map<Integer, String> lineTagElements = new HashMap<>();
	/** Element opened by a line tag, closed at the end of the line */
	private String lineTagElement;
	/**
	 * Currently valid element declarations, in the order they were first
	 * received. Key is type and lower case name, e.g. "element:ex"
	 */
	private final Map<String, String> definitions = new LinkedHashMap<>();

	//-------------------------------------------------------------------
	public MXPProcessor() {
		this("RealmRunner", "0.1");
	}

	//-------------------------------------------------------------------
	/**
	 * @param clientName    Client name to report in VERSION responses
	 * @param clientVersion Client version to report in VERSION responses
	 */
	public MXPProcessor(String clientName, String clientVersion) {
		this.clientName = clientName;
		this.clientVersion = clientVersion;
	}

	//-------------------------------------------------------------------
	@Override
	public String getName() {
		return "MXP";
	}

	//-------------------------------------------------------------------
	@Override
	public void setPipeline(MUDEventPipeline pipeline) {
		this.pipeline = pipeline;
	}

	//-------------------------------------------------------------------
	public MXPContext getContext() {
		return context;
	}

	//-------------------------------------------------------------------
	/**
	 * @return All currently valid custom element declarations, one per line
	 */
	public String getDefinitions() {
		return String.join("\n", definitions.values());
	}

	//-------------------------------------------------------------------
	/**
	 * Enable or disable MXP processing - usually triggered by the
	 * telnet negotiation of the MXP option.
	 */
	public void setActive(boolean active) {
		logger.log(Level.INFO, "MXP is now {0}", active ? "active" : "inactive");
		context.setMxpActive(active);
		if (!active) {
			pending.setLength(0);
			link = null;
			varName = null;
			lineTagElement = null;
		}
	}

	//-------------------------------------------------------------------
	@Override
	public List<PipeEvent> onReceiveFromRemote(PipeEvent event) {
		if (event instanceof OptionStateEvent state && state.getOption() instanceof MXPOption) {
			// Don't lose the text of an unfinished link
			List<PipeEvent> held = (!state.isActive() && link != null) ? new ArrayList<>(link.held) : List.of();
			setActive(state.isActive());
			return held;
		}
		if (!context.isMxpActive()) {
			return List.of(event);
		}

		List<PipeEvent> result = new ArrayList<>();
		try {
			switch (event) {
			case ANSIEvent ansi when ansi.getFragment() instanceof PrintableFragment print -> {
				processReceivedText(print.getText(), result);
			}
			case ANSIEvent ansi when ansi.getFragment() instanceof ControlSequenceFragment csi && csi.getFinalChar() == 'z' -> {
				// Line mode tag ESC[#z
				flushPending(result);
				int tag = csi.getArguments().isEmpty() ? 0 : csi.getArguments().get(0);
				if (tag >= 20 && tag <= 99) {
					startLineTag(tag, result);
				} else {
					context.processLineTag(tag);
				}
			}
			case ANSIEvent ansi when ansi.getFragment() instanceof C0Fragment c0
					&& (c0.getCode() == C0Code.CR || c0.getCode() == C0Code.LF) -> {
				flushPending(result);
				closeLineTag(result);
				context.handleLineBreak();
				// Don't leave empty lines from lines that consisted only of definitions
				boolean swallow = lineHasHiddenTag && !lineHasText;
				if (c0.getCode() == C0Code.LF) {
					lineHasText = false;
					lineHasHiddenTag = false;
				}
				if (c0.getCode() == C0Code.LF) {
					// Links don't span lines
					endLink(result);
				}
				if (!swallow) {
					result.add(event);
				}
			}
			case ANSIEvent ansi -> {
				// Any other escape sequence ends a potential tag
				flushPending(result);
				result.add(ansi);
			}
			case METelnetCommand cmd -> {
				// Prompt end (GA/EOR)
				flushPending(result);
				result.add(cmd);
			}
			default -> result.add(event);
			}
		} catch (RuntimeException e) {
			logger.log(Level.ERROR, "Failed processing MXP in " + event, e);
			result.add(event);
		}
		holdLinkContent(result);
		return result;
	}

	//-------------------------------------------------------------------
	/**
	 * Keep back the events of a link that is still open
	 */
	private void holdLinkContent(List<PipeEvent> result) {
		if (link == null)
			return;
		List<PipeEvent> content = result.subList(Math.min(link.heldFrom, result.size()), result.size());
		link.held.addAll(content);
		content.clear();
		if (link.held.size() > MAX_HELD_EVENTS) {
			logger.log(Level.WARNING, "MXP link not closed after {0} events - closing it", MAX_HELD_EVENTS);
			// Everything in the result list belongs to the time before the link
			link.heldFrom = result.size();
			endLink(result);
		} else {
			// The next call starts with link content
			link.heldFrom = 0;
		}
	}

	//-------------------------------------------------------------------
	/**
	 * ESC[#z with # from 20 to 99: the rest of the line is wrapped in the
	 * element that has been declared with TAG=#
	 */
	private void startLineTag(int tag, List<PipeEvent> result) {
		closeLineTag(result);
		String element = lineTagElements.get(tag);
		if (element == null) {
			logger.log(Level.WARNING, "No MXP element defined for line tag {0}", tag);
			return;
		}
		lineTagElement = element;
		handleTag(element, true, result);
	}

	//-------------------------------------------------------------------
	private void closeLineTag(List<PipeEvent> result) {
		if (lineTagElement == null)
			return;
		String element = lineTagElement;
		lineTagElement = null;
		handleTag("/" + element, true, result);
	}

	//-------------------------------------------------------------------
	/**
	 * Process text received from the server. Incomplete tags at the
	 * end are kept until more data arrives.
	 */
	void processReceivedText(String received, List<PipeEvent> result) {
		String data = pending.toString() + received;
		pending.setLength(0);
		int incomplete = scan(data, false, result);
		if (incomplete >= 0) {
			if (data.length() - incomplete > MAX_TAG_LENGTH) {
				logger.log(Level.WARNING, "Unterminated MXP tag - treat as text");
				emitText(data.substring(incomplete), result);
			} else {
				pending.append(data, incomplete, data.length());
			}
		}
	}

	//-------------------------------------------------------------------
	/**
	 * Emit text that has been waiting for the rest of a tag as normal text.
	 */
	private void flushPending(List<PipeEvent> result) {
		if (pending.isEmpty())
			return;
		String text = pending.toString();
		pending.setLength(0);
		emitText(text, result);
	}

	//-------------------------------------------------------------------
	/**
	 * Split text into plain text and tags and process them.
	 *
	 * @param trusted TRUE if the text is the expansion of an allowed custom
	 *    element - then all tags in it are allowed
	 * @return Position of an incomplete tag at the end, or -1
	 */
	private int scan(String data, boolean trusted, List<PipeEvent> result) {
		StringBuilder plain = new StringBuilder();
		int pos = 0;
		while (pos < data.length()) {
			char c = data.charAt(pos);
			if (c == '<' && context.getCurrentMode() != MXPMode.LOCKED) {
				int end = findTagEnd(data, pos + 1);
				if (end < 0) {
					emitText(plain, result);
					return pos;
				}
				emitText(plain, result);
				handleTag(data.substring(pos + 1, end), trusted, result);
				pos = end + 1;
			} else {
				plain.append(c);
				pos++;
			}
		}
		emitText(plain, result);
		return -1;
	}

	//-------------------------------------------------------------------
	/**
	 * @return Position of the "&gt;" closing the tag - ignoring those in quotes
	 */
	private static int findTagEnd(String data, int from) {
		char quote = 0;
		for (int i = from; i < data.length(); i++) {
			char c = data.charAt(i);
			if (quote != 0) {
				if (c == quote) quote = 0;
			} else if (c == '"' || c == '\'') {
				quote = c;
			} else if (c == '>') {
				return i;
			}
		}
		return -1;
	}

	//-------------------------------------------------------------------
	private void emitText(StringBuilder buf, List<PipeEvent> result) {
		if (buf.isEmpty())
			return;
		emitText(buf.toString(), result);
		buf.setLength(0);
	}

	//-------------------------------------------------------------------
	private void emitText(String text, List<PipeEvent> result) {
		if (text.isEmpty())
			return;
		if (context.getCurrentMode() != MXPMode.LOCKED) {
			text = context.expandEntities(text);
		}
		if (!text.isBlank()) {
			lineHasText = true;
		}
		if (link != null) link.text.append(text);
		if (varName != null) varText.append(text);
		result.add(new ANSIEvent(new PrintableFragment(text)));
	}

	//-------------------------------------------------------------------
	private void handleTag(String content, boolean trusted, List<PipeEvent> result) {
		String trimmed = content.trim();
		if (trimmed.isEmpty())
			return;
		try {
			// Definitions like <!ELEMENT ...> and <!ENTITY ...>
			if (trimmed.startsWith("!")) {
				lineHasHiddenTag = true;
				if (trusted || context.getCurrentMode() == MXPMode.SECURE) {
					handleDefinition(trimmed, result);
				} else {
					logger.log(Level.WARNING, "Ignore MXP definition outside secure mode: <{0}>", trimmed);
				}
				return;
			}

			ParseResult parsed = MXPAttributeParser.parse(trimmed);
			String name = parsed.getTagName().toUpperCase(Locale.ROOT);
			boolean closing = name.startsWith("/");
			if (closing) name = name.substring(1);
			if (name.endsWith("/")) name = name.substring(0, name.length() - 1);
			if (name.isEmpty())
				return;

			if (!trusted && !context.isTagAllowed(name)) {
				logger.log(Level.DEBUG, "MXP tag <{0}> not allowed in mode {1}", trimmed, context.getCurrentMode());
				return;
			}

			MXPElementDefinition custom = context.getElement(name);
			if (custom != null) {
				expandElement(custom, parsed, closing, result);
			} else {
				handleStandardTag(name, closing, parsed, result);
			}
		} finally {
			context.handleTagProcessed();
		}
	}

	//-------------------------------------------------------------------
	private void expandElement(MXPElementDefinition def, ParseResult parsed, boolean closing, List<PipeEvent> result) {
		String definition = def.getDefinition();
		if (definition == null || definition.isBlank())
			return;
		if (expansionDepth >= MAX_EXPANSION_DEPTH) {
			logger.log(Level.WARNING, "MXP element <{0}> nested too deep - ignored", def.getName());
			return;
		}
		String markup = closing ? closingTagsOf(definition) : context.expandElementMacro(def, parsed, null);
		logger.log(Level.DEBUG, "Expand MXP element <{0}{1}> to {2}", closing ? "/" : "", def.getName(), markup);
		expansionDepth++;
		try {
			int incomplete = scan(markup, true, result);
			if (incomplete >= 0) {
				emitText(markup.substring(incomplete), result);
			}
		} finally {
			expansionDepth--;
		}
	}

	//-------------------------------------------------------------------
	/**
	 * Build the end tags for an element definition, e.g.
	 * <code>&lt;send&gt;&lt;b&gt;</code> becomes <code>&lt;/b&gt;&lt;/send&gt;</code>
	 */
	static String closingTagsOf(String definition) {
		List<String> names = new ArrayList<>();
		Matcher matcher = START_TAG_IN_DEFINITION.matcher(definition);
		while (matcher.find()) {
			names.add(matcher.group(1));
		}
		Collections.reverse(names);
		StringBuilder buf = new StringBuilder();
		for (String name : names) {
			buf.append("</").append(name).append('>');
		}
		return buf.toString();
	}

	//-------------------------------------------------------------------
	private void handleStandardTag(String name, boolean closing, ParseResult parsed, List<PipeEvent> result) {
		switch (name) {
		case "B", "BOLD", "STRONG", "H", "HIGH", "H1", "H2", "H3", "H4", "H5", "H6" ->
			result.add(sgr(closing ? Meaning.INTENSITY_OFF : Meaning.BOLD_ON));
		case "I", "ITALIC", "EM" ->
			result.add(sgr(closing ? Meaning.STYLE_OFF : Meaning.ITALIC_ON));
		case "U", "UNDERLINE" ->
			result.add(sgr(closing ? Meaning.UNDERLINE_OFF : Meaning.UNDERLINE_ON));
		case "S", "STRIKEOUT" ->
			result.add(sgr(closing ? Meaning.CROSSEDOUT_OFF : Meaning.CROSSEDOUT_ON));
		case "BR" -> {
			if (!closing) {
				result.add(new ANSIEvent(new C0Fragment(C0Code.CR)));
				result.add(new ANSIEvent(new C0Fragment(C0Code.LF)));
			}
		}
		case "C", "COLOR", "FONT" -> {
			if (closing) {
				result.add(sgr(Meaning.FOREGROUND_DEFAULT));
				result.add(sgr(Meaning.BACKGROUND_DEFAULT));
			} else {
				color(parsed, result);
			}
		}
		case "SEND" -> {
			if (closing) endLink(result); else startLink(MXPLinkEvent.Type.SEND, parsed, result);
		}
		case "A" -> {
			if (closing) endLink(result); else startLink(MXPLinkEvent.Type.LINK, parsed, result);
		}
		case "V", "VAR" -> {
			if (closing) endVar(result); else startVar(parsed);
		}
		case "SOUND" -> {
			if (!closing) media(MediaType.SOUND, parsed, result);
		}
		case "MUSIC" -> {
			if (!closing) media(MediaType.MUSIC, parsed, result);
		}
		case "GAUGE", "STAT" -> {
			if (!closing) gauge(parsed, result);
		}
		case "FRAME" -> {
			if (!closing) frame(parsed, result);
		}
		case "DEST" ->
			logger.log(Level.DEBUG, "MXP DEST not supported yet - text stays in main window");
		case "VERSION" -> {
			lineHasHiddenTag = true;
			if (!closing) sendVersion();
		}
		case "SUPPORT" -> {
			lineHasHiddenTag = true;
			if (!closing) sendSupports(parsed);
		}
		case "RESET" -> {
			endLink(result);
			varName = null;
			result.add(sgr(Meaning.RESET));
		}
		case "EXPIRE", "NOBR", "P", "SBR", "TT", "SMALL", "HR", "IMAGE", "RELOCATE", "USER", "PASSWORD" ->
			logger.log(Level.DEBUG, "Ignore unsupported MXP tag <{0}>", name);
		default ->
			logger.log(Level.DEBUG, "Unknown MXP tag <{0}>", name);
		}
	}

	//-------------------------------------------------------------------
	private static ANSIEvent sgr(Meaning meaning) {
		SelectGraphicRendition sgr = new SelectGraphicRendition(meaning);
		sgr.setRaw(("\u001b[" + meaning.getCode() + "m").getBytes(StandardCharsets.US_ASCII));
		return new ANSIEvent(sgr);
	}

	//-------------------------------------------------------------------
	private void color(ParseResult parsed, List<PipeEvent> result) {
		String fore = parsed.getAttributeOrPositional("fore", 0);
		if (fore == null) {
			fore = parsed.getAttribute("color");
		}
		String back = parsed.getAttributeOrPositional("back", 1);
		AParsedElement fg = MXPColorConverter.convertColor(fore, true);
		if (fg != null) result.add(new ANSIEvent(fg));
		AParsedElement bg = MXPColorConverter.convertColor(back, false);
		if (bg != null) result.add(new ANSIEvent(bg));
	}

	//-------------------------------------------------------------------
	private void startLink(MXPLinkEvent.Type type, ParseResult parsed, List<PipeEvent> result) {
		if (link != null) {
			// Links cannot be nested - close the previous one
			endLink(result);
		}
		OpenLink open = new OpenLink();
		open.type = type;
		open.href = parsed.getAttributeOrPositional("href", 0);
		open.hint = parsed.getAttributeOrPositional("hint", 1);
		open.prompt = parsed.hasAttribute("prompt");
		// <SEND PROMPT> - the flag is no href
		if (open.prompt && "prompt".equalsIgnoreCase(open.href)) {
			open.href = null;
		}
		open.heldFrom = result.size();
		link = open;
	}

	//-------------------------------------------------------------------
	private void endLink(List<PipeEvent> result) {
		if (link == null)
			return;
		OpenLink closed = link;
		link = null;
		// Collect the events of the link text
		List<PipeEvent> current = result.subList(Math.min(closed.heldFrom, result.size()), result.size());
		List<PipeEvent> content = new ArrayList<>(closed.held);
		content.addAll(current);
		current.clear();

		String text = closed.text.toString();
		String href = (closed.href == null || closed.href.isBlank())
				? text
				: closed.href.replace("&text;", text);
		String hint = (closed.hint != null) ? closed.hint.replace("&text;", text) : null;
		MXPLinkEvent event = new MXPLinkEvent(closed.type, href, hint, closed.prompt, text);
		MUDLink mudLink = toMUDLink(event);

		if (mudLink != null) result.add(osc8(mudLink.toOsc8URI()));
		result.add(sgr(Meaning.UNDERLINE_ON));
		result.addAll(content);
		result.add(sgr(Meaning.UNDERLINE_OFF));
		if (mudLink != null) result.add(osc8(""));
		result.add(event);
	}

	//-------------------------------------------------------------------
	/**
	 * OSC 8 ; ; URI ST - an empty URI ends the hyperlink
	 */
	private static ANSIEvent osc8(String uri) {
		return new ANSIEvent(new XtermTextParameter(8, ";" + uri));
	}

	//-------------------------------------------------------------------
	/**
	 * Convert an MXP link to a hyperlink. Multiple commands
	 * (<code>href="a|b"</code>) become a <code>local:</code> link with a
	 * menu, which opens on click. If there is one more hint
	 * than commands, the first hint is the tooltip and the others label
	 * the menu entries.
	 *
	 * @return The hyperlink, or NULL if there is nothing to click
	 */
	static MUDLink toMUDLink(MXPLinkEvent event) {
		String hint = (event.hint() != null && !event.hint().isBlank()) ? event.hint() : null;
		if (event.type() == MXPLinkEvent.Type.LINK) {
			if (event.href() == null || event.href().isBlank())
				return null;
			return new MUDLink(event.href().strip(), null, hint, null);
		}
		List<String> commands = event.commands();
		if (commands.isEmpty())
			return null;
		if (commands.size() == 1) {
			return new MUDLink(commandURI(commands.get(0), event.prompt()), null, hint, null);
		}
		// Popup menu
		List<String> hints = (hint != null) ? List.of(hint.split("\\|", -1)) : List.of();
		String tooltip = null;
		List<String> labels = commands;
		if (hints.size() == commands.size() + 1) {
			tooltip = hints.get(0);
			labels = hints.subList(1, hints.size());
		} else if (hints.size() == commands.size()) {
			labels = hints;
		} else {
			tooltip = hint;
		}
		List<MUDLink.MenuEntry> menu = new ArrayList<>();
		for (int i = 0; i < commands.size(); i++) {
			String label = labels.get(i).isBlank() ? commands.get(i) : labels.get(i);
			menu.add(new MUDLink.MenuEntry(label, commandURI(commands.get(i), event.prompt())));
		}
		// MXP opens the menu on click - "local:" links do the same
		return new MUDLink("local:", null, tooltip, menu);
	}

	//-------------------------------------------------------------------
	private static String commandURI(String command, boolean prompt) {
		return prompt ? MUDLink.promptURI(command) : MUDLink.sendURI(command);
	}

	//-------------------------------------------------------------------
	private void startVar(ParseResult parsed) {
		varName = parsed.getAttributeOrPositional("name", 0);
		varText.setLength(0);
	}

	//-------------------------------------------------------------------
	private void endVar(List<PipeEvent> result) {
		if (varName == null)
			return;
		String name = varName;
		varName = null;
		setEntity(name, varText.toString().trim(), result);
	}

	//-------------------------------------------------------------------
	private void media(MediaType type, ParseResult parsed, List<PipeEvent> result) {
		lineHasHiddenTag = true;
		String fname  = parsed.getAttributeOrPositional("fname", 0);
		int volume    = parseInteger(parsed.getAttribute("v"), 100);
		int loops     = parseInteger(parsed.getAttribute("l"), 1);
		int priority  = parseInteger(parsed.getAttribute("p"), PlayMediaEvent.DEFAULT_PRIORITY);
		String tag    = parsed.getAttribute("t");
		String url    = parsed.getAttribute("u");
		// Per MSP/MXP music continues by default
		boolean cont  = (type == MediaType.MUSIC);
		String c = parsed.getAttribute("c");
		if (c != null && !"true".equals(c)) {
			cont = "1".equals(c) || "yes".equalsIgnoreCase(c);
		}

		if (fname == null || fname.isBlank()) {
			logger.log(Level.WARNING, "MXP {0} without file name", type);
			return;
		}
		if ("off".equalsIgnoreCase(fname)) {
			if (url != null) {
				// Only set the default URL
				result.add(new PlayMediaEvent(null, url, type, volume, loops, priority, cont, null, tag));
			}
			result.add(StopMediaEvent.all(type));
			return;
		}
		result.add(new PlayMediaEvent(fname, url, type, volume, loops, priority, cont, null, tag));
	}

	//-------------------------------------------------------------------
	private static int parseInteger(String value, int defaultValue) {
		if (value == null || value.isBlank())
			return defaultValue;
		try {
			return Integer.parseInt(value.trim());
		} catch (NumberFormatException e) {
			return defaultValue;
		}
	}

	//-------------------------------------------------------------------
	private void gauge(ParseResult parsed, List<PipeEvent> result) {
		lineHasHiddenTag = true;
		String entity = parsed.getAttributeOrPositional("entity", 0);
		if (entity == null || entity.isBlank()) {
			logger.log(Level.WARNING, "MXP GAUGE without entity");
			return;
		}
		Gauge gauge = new Gauge(entity.toLowerCase(Locale.ROOT),
				parsed.getAttribute("max"),
				parsed.getAttribute("caption"),
				parsed.getAttribute("color"));
		gauges.put(gauge.entity(), gauge);

		List<ResourceDefinition> defs = new ArrayList<>();
		for (Gauge g : gauges.values()) {
			String caption = (g.caption() != null) ? g.caption() : g.entity();
			defs.add(new ResourceDefinition(g.entity(), caption, caption, toRGB(g.color())));
		}
		result.add(new ResourceDefinitionEvent(defs, null));

		Resource current = toResource(gauge);
		if (current != null) {
			result.add(new ResourceUpdateEvent(Map.of(gauge.entity(), current)));
		}
	}

	//-------------------------------------------------------------------
	private static String toRGB(String color) {
		if (color == null || color.isBlank())
			return null;
		if (color.startsWith("#"))
			return color;
		return COLOR_TO_RGB.get(color.toLowerCase(Locale.ROOT));
	}

	//-------------------------------------------------------------------
	/**
	 * @return The current value of a gauge, or NULL if the value is unknown
	 */
	private Resource toResource(Gauge gauge) {
		Integer current = toNumber(context.resolveEntity(gauge.entity()));
		if (current == null)
			return null;
		Integer max = null;
		if (gauge.max() != null) {
			max = toNumber(gauge.max());
			if (max == null) {
				max = toNumber(context.resolveEntity(gauge.max()));
			}
		}
		if (max == null || max <= 0) {
			max = Math.max(current, 1);
		}
		return new Resource(gauge.entity(), max, current, 0, 0);
	}

	//-------------------------------------------------------------------
	private static Integer toNumber(String value) {
		if (value == null)
			return null;
		try {
			return Integer.valueOf(value.trim());
		} catch (NumberFormatException e) {
			return null;
		}
	}

	//-------------------------------------------------------------------
	private void setEntity(String name, String value, List<PipeEvent> result) {
		context.registerEntity(name, value);
		String key = name.toLowerCase(Locale.ROOT);
		Map<String, Resource> changed = new HashMap<>();
		for (Gauge gauge : gauges.values()) {
			if (gauge.entity().equals(key) || key.equalsIgnoreCase(gauge.max())) {
				Resource res = toResource(gauge);
				if (res != null) changed.put(gauge.entity(), res);
			}
		}
		if (!changed.isEmpty()) {
			result.add(new ResourceUpdateEvent(changed));
		}
	}

	//-------------------------------------------------------------------
	private void frame(ParseResult parsed, List<PipeEvent> result) {
		lineHasHiddenTag = true;
		String name = parsed.getAttributeOrPositional("name", 0);
		if (name == null || name.isBlank()) {
			logger.log(Level.WARNING, "MXP FRAME without name");
			return;
		}
		String action = parsed.getAttribute("action");
		if ("close".equalsIgnoreCase(action)) {
			CloseFrame close = new CloseFrame();
			close.setId(name);
			result.add(close);
			return;
		}

		OpenFrame open = new OpenFrame();
		open.setId(name);
		String title = parsed.getAttribute("title");
		open.setLabel((title != null) ? title : name);
		open.setContent(FrameContent.TERMINAL);
		boolean external = parsed.hasAttribute("external") || parsed.hasAttribute("floating");
		open.setType(external ? FrameType.FLOATING : FrameType.DOCKED);

		String align = parsed.getAttribute("align");
		Position position = Position.RIGHT;
		if (align != null) {
			switch (align.toLowerCase(Locale.ROOT)) {
			case "left"   -> position = Position.LEFT;
			case "top"    -> position = Position.TOP;
			case "bottom" -> position = Position.BOTTOM;
			default       -> position = Position.RIGHT;
			}
		}
		open.setPosition(position);
		boolean horizontal = (position == Position.TOP || position == Position.BOTTOM);
		setSize(open, parsed.getAttribute(horizontal ? "height" : "width"));
		result.add(open);
	}

	//-------------------------------------------------------------------
	/**
	 * Interpret MXP sizes like "30%", "20c" (characters) or "200" (pixels)
	 */
	private static void setSize(OpenFrame frame, String size) {
		if (size == null || size.isBlank())
			return;
		String value = size.trim().toLowerCase(Locale.ROOT);
		SizeUnit unit = SizeUnit.PIXEL;
		if (value.endsWith("%")) {
			unit = SizeUnit.PERCENT;
			value = value.substring(0, value.length() - 1);
		} else if (value.endsWith("c")) {
			unit = SizeUnit.CHARS;
			value = value.substring(0, value.length() - 1);
		}
		Integer number = toNumber(value);
		if (number != null) {
			frame.setSize(number);
			frame.setUnit(unit);
		}
	}

	//-------------------------------------------------------------------
	private void handleDefinition(String trimmed, List<PipeEvent> result) {
		ParseResult parsed = MXPAttributeParser.parse(trimmed);
		String keyword = parsed.getTagName().toUpperCase(Locale.ROOT);
		List<String> args = parsed.getPositionalArgs();
		switch (keyword) {
		case "!ELEMENT", "!EL" -> {
			if (args.isEmpty()) return;
			String name = args.get(0);
			String definition = "";
			if (args.size() > 1 && !isElementFlag(args.get(1))) {
				definition = args.get(1);
			}
			boolean open = args.stream().skip(1).anyMatch(a -> a.equalsIgnoreCase("OPEN"));
			String declaration = "<" + trimmed + ">";
			String key = "element:" + name.toLowerCase(Locale.ROOT);
			if (parsed.hasAttribute("delete")) {
				// MXPContext cannot remove elements - an empty definition disables it
				definition = "";
				definitions.remove(key);
				definitions.remove("attlist:" + name.toLowerCase(Locale.ROOT));
			} else {
				// A new declaration replaces the previous one at its position
				definitions.put(key, declaration);
			}
			context.registerElement(new MXPElementDefinition(name, definition, parsed.getAttribute("att"), open));
			// Element that can be applied to a whole line with ESC[#z
			lineTagElements.values().remove(name);
			Integer lineTag = toNumber(parsed.getAttribute("tag"));
			if (lineTag != null && lineTag >= 20 && lineTag <= 99 && !parsed.hasAttribute("delete")) {
				lineTagElements.put(lineTag, name);
			}
			result.add(new MXPDefinitionsEvent(declaration, definitions));
		}
		case "!ATTLIST", "!AT" -> {
			if (args.isEmpty()) return;
			String declaration = "<" + trimmed + ">";
			definitions.put("attlist:" + args.get(0).toLowerCase(Locale.ROOT), declaration);
			result.add(new MXPDefinitionsEvent(declaration, definitions));
		}
		case "!ENTITY", "!EN" -> {
			if (args.isEmpty()) return;
			String name = args.get(0);
			String value = (args.size() > 1) ? args.get(1) : "";
			if (parsed.hasAttribute("delete")) {
				value = "";
			} else if (parsed.hasAttribute("add")) {
				String old = context.resolveEntity(name);
				if (old != null && !old.isEmpty()) value = old + "|" + value;
			} else if (parsed.hasAttribute("remove")) {
				String old = context.resolveEntity(name);
				List<String> items = new ArrayList<>((old != null) ? List.of(old.split("\\|")) : List.of());
				items.remove(value);
				value = String.join("|", items);
			}
			setEntity(name, value, result);
		}
		default ->
			logger.log(Level.DEBUG, "Ignore MXP definition <{0}>", trimmed);
		}
	}

	//-------------------------------------------------------------------
	private static boolean isElementFlag(String arg) {
		return switch (arg.toUpperCase(Locale.ROOT)) {
		case "OPEN", "EMPTY", "DELETE" -> true;
		default -> false;
		};
	}

	//-------------------------------------------------------------------
	private void sendVersion() {
		sendToServer("\u001b[1z<VERSION MXP=1.0 CLIENT=" + clientName + " VERSION=" + clientVersion + ">\r\n");
	}

	//-------------------------------------------------------------------
	/**
	 * Answer &lt;SUPPORT&gt; or &lt;SUPPORT tag tag.attribute ...&gt;
	 */
	private void sendSupports(ParseResult parsed) {
		StringBuilder buf = new StringBuilder("\u001b[1z<SUPPORTS");
		List<String> requested = parsed.getPositionalArgs();
		if (requested.isEmpty()) {
			SUPPORTED.stream().sorted().forEach(tag -> buf.append(" +").append(tag));
		} else {
			for (String req : requested) {
				String tag = req.toLowerCase(Locale.ROOT);
				int dot = tag.indexOf('.');
				String element = (dot > 0) ? tag.substring(0, dot) : tag;
				buf.append(SUPPORTED.contains(element) ? " +" : " -").append(tag);
			}
		}
		buf.append(">\r\n");
		sendToServer(buf.toString());
	}

	//-------------------------------------------------------------------
	private void sendToServer(String text) {
		if (pipeline == null) {
			logger.log(Level.WARNING, "No pipeline - cannot send MXP response {0}", text.trim());
			return;
		}
		logger.log(Level.INFO, "Send MXP response {0}", text.trim());
		pipeline.sendToRemote(this, new BinaryDataEvent(text.getBytes(StandardCharsets.UTF_8)));
	}

}
