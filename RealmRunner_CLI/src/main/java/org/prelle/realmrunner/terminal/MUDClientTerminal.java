package org.prelle.realmrunner.terminal;

import java.io.IOException;
import java.io.PrintWriter;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.net.URI;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.regex.Pattern;

import org.prelle.realmrunner.network.Config;
import org.prelle.realmrunner.network.ConfigStorage;
import org.prelle.realmrunner.network.DataFileManager;
import org.prelle.realmrunner.network.JavaSoundManager;
import org.prelle.realmrunner.network.MUDSession;
import org.prelle.realmrunner.network.MainConfig;
import org.prelle.realmrunner.network.SoundManager;
import org.prelle.terminal.TerminalEmulator;
import org.prelle.terminal.TerminalMode;
import org.prelle.terminal.console.NativeConsoleFactory;
import org.prelle.terminal.console.UnixConsoleFFM;
import org.prelle.terminal.console.WindowsConsoleFFM;

import com.graphicmud.GMLoggerFinder;

/**
 * Multi-session ANSI terminal frontend for RealmRunner.
 * <p>
 * Supports client-managed layout with reserved regions (session/status bar,
 * room/entities/map sidebar, scroll area, input line) as well as optional
 * server-controlled full-screen GUI mode via {@code serverLayoutControl}.
 */
public class MUDClientTerminal {

	private static final Pattern ANSI_PATTERN = Pattern.compile("\u001B\\[[;?0-9]*[A-Za-z]|\u001B\\][^\u0007\u001B]*(?:\u0007|\u001B\\\\)");
	private static final int SIDEBAR_WIDTH = 28;
	private static final int MIN_WIDTH_FOR_SIDEBAR = 100;

	private static Logger logger;

	private final MainConfig mainConfig;
	private final Path configDir;
	private final TerminalEmulator console;
	@SuppressWarnings("unused")
	private final SoundManager sound;
	private final Charset[] encodings;

	private final List<SessionEntry> sessions = new CopyOnWriteArrayList<>();
	private volatile int activeIndex = -1;
	private volatile boolean running = true;
	private volatile int termWidth = 80;
	private volatile int termHeight = 24;
	private final StringBuilder inputBuffer = new StringBuilder();
	private final List<String> systemMessages = new CopyOnWriteArrayList<>();
	private final CountDownLatch shutdownLatch = new CountDownLatch(1);
	private final Object renderLock = new Object();

	private record SessionEntry(String name, URI target, Config config, MUDSession session,
			VirtualSessionTerminal terminal, MUDSessionUserInterfaceCLI ui) {
		boolean isServerLayoutControl() {
			return Boolean.TRUE.equals(config != null ? config.getServerLayoutControl() : null);
		}
	}

	//-------------------------------------------------------------------
	public static void main(String[] args) throws Exception {
		System.setProperty("app.name", "RealmRunner");
		Path configDir = ConfigStorage.getDefaultConfigDir();
		setupLogging(configDir);
		logger = System.getLogger("mud.client.cli");

		MUDClientTerminal client = new MUDClientTerminal(configDir, args);
		client.awaitShutdown();
	}

	//-------------------------------------------------------------------
	private static void setupLogging(Path configDir) {
		try {
			Files.createDirectories(configDir);
			Path logFile = configDir.resolve("cli.log");
			GMLoggerFinder.LOGWRITER = new PrintWriter(Files.newBufferedWriter(logFile, StandardCharsets.UTF_8), true);
		} catch (IOException e) {
			// Fallback silently so terminal output stays clean
		}
	}

	//-------------------------------------------------------------------
	public MUDClientTerminal(Path configDir, String[] args) {
		this.configDir = configDir;
		this.mainConfig = ConfigStorage.loadMainConfig(configDir);
		try {
			DataFileManager.configure(mainConfig);
		} catch (IOException e) {
			logger.log(Level.WARNING, "Failed configuring DataFileManager: {0}", e.getMessage());
		}

		// JLayer + javax.sound SoundManager required for CLI audio
		this.sound = new JavaSoundManager();

		this.console = NativeConsoleFactory.create();
		this.encodings = console.getEncodings();
		try {
			int[] size = console.getConsoleSize();
			if (size[0] > 0 && size[1] > 0) {
				termWidth = size[0];
				termHeight = size[1];
			}
		} catch (IOException e) {
			logger.log(Level.DEBUG, "Initial console size check failed: {0}", e.getMessage());
		}

		console.setMode(TerminalMode.RAW);
		console.setLocalEchoActive(false);
		console.addConsoleSizeListener(this::onTerminalResized);
		attachRawInputListener();
		console.start();

		addSystemMessage("RealmRunner CLI ready. Type #help for commands, #worlds to list configured worlds.");
		handleStartupArgs(args);
		redrawAll();
	}

	//-------------------------------------------------------------------
	private void attachRawInputListener() {
		if (console instanceof UnixConsoleFFM unix) {
			unix.setRawInputListener(this::handleRawInput);
		} else if (console instanceof WindowsConsoleFFM win) {
			win.setRawInputListener(this::handleRawInput);
		}
	}

	//-------------------------------------------------------------------
	private void writeRaw(byte[] data) {
		if (console instanceof UnixConsoleFFM unix) {
			unix.writeRaw(data);
		} else if (console instanceof WindowsConsoleFFM win) {
			win.writeRaw(data);
		}
	}

	//-------------------------------------------------------------------
	private void writeAnsi(String text) {
		writeRaw(text.getBytes(encodings[1]));
	}

	//-------------------------------------------------------------------
	private void handleStartupArgs(String[] args) {
		if (args == null || args.length == 0) {
			return;
		}
		boolean forceServerLayout = false;
		List<String> positional = new ArrayList<>();
		for (String arg : args) {
			if ("--server-layout".equals(arg)) {
				forceServerLayout = true;
			} else {
				positional.add(arg);
			}
		}
		if (positional.size() == 2) {
			openConnection(positional.get(0) + ":" + positional.get(1), positional.get(0), positional.get(1), forceServerLayout);
		} else if (positional.size() == 1) {
			openConnection(positional.get(0), positional.get(0), null, forceServerLayout);
		}
	}

	//-------------------------------------------------------------------
	private void onTerminalResized(int[] size) {
		if (size == null || size.length < 2 || size[0] <= 0 || size[1] <= 0) {
			return;
		}
		termWidth = size[0];
		termHeight = size[1];
		updateAllVirtualSizes();
		redrawAll();
	}

	//-------------------------------------------------------------------
	private void updateAllVirtualSizes() {
		for (SessionEntry entry : sessions) {
			int[] vs = computeVirtualSize(entry.isServerLayoutControl());
			entry.terminal().updateVirtualSize(vs[0], vs[1]);
		}
	}

	//-------------------------------------------------------------------
	private int[] computeVirtualSize(boolean serverLayout) {
		if (serverLayout) {
			return new int[] {termWidth, termHeight};
		}
		boolean sidebar = termWidth >= MIN_WIDTH_FOR_SIDEBAR;
		int scrollWidth = Math.max(20, sidebar ? (termWidth - SIDEBAR_WIDTH - 1) : termWidth);
		int scrollHeight = Math.max(5, termHeight - 2);
		return new int[] {scrollWidth, scrollHeight};
	}

	//-------------------------------------------------------------------
	private SessionEntry getActiveSession() {
		int idx = activeIndex;
		if (idx >= 0 && idx < sessions.size()) {
			return sessions.get(idx);
		}
		return null;
	}

	//-------------------------------------------------------------------
	private void handleRawInput(byte[] bytes) {
		String decoded = new String(bytes, encodings[0]);
		for (int i = 0; i < decoded.length(); i++) {
			char ch = decoded.charAt(i);
			if (ch == 3) { // Ctrl-C
				shutdown();
				return;
			}
			if (ch == 4 && inputBuffer.isEmpty()) { // Ctrl-D on empty line
				shutdown();
				return;
			}
			if (ch == '\r' || ch == '\n') {
				String line;
				synchronized (inputBuffer) {
					line = inputBuffer.toString();
					inputBuffer.setLength(0);
				}
				// Skip trailing LF after CR
				if (ch == '\r' && i + 1 < decoded.length() && decoded.charAt(i + 1) == '\n') {
					i++;
				}
				processLine(line);
			} else if (ch == 127 || ch == '\b') {
				synchronized (inputBuffer) {
					if (!inputBuffer.isEmpty()) {
						inputBuffer.deleteCharAt(inputBuffer.length() - 1);
					}
				}
				redrawInputLine();
			} else if (ch == 27) {
				// Ignore bare escape sequences for now (arrow history comes in M2)
				if (i + 2 < decoded.length() && decoded.charAt(i + 1) == '[') {
					i += 2;
				}
			} else if (ch >= 32) {
				synchronized (inputBuffer) {
					inputBuffer.append(ch);
				}
				redrawInputLine();
			}
		}
	}

	//-------------------------------------------------------------------
	private void processLine(String line) {
		if (line.startsWith("#")) {
			handleCommand(line.substring(1).trim());
			return;
		}
		SessionEntry active = getActiveSession();
		if (active == null) {
			addSystemMessage("No active session. Use #connect <world|uri|host port> or #help.");
			redrawAll();
			return;
		}
		if (active.terminal().isLocalEchoActive()) {
			active.terminal().appendSystemMessage("> " + line);
		}
		active.session().sendUserInput(line);
		redrawInputLine();
	}

	//-------------------------------------------------------------------
	private void handleCommand(String raw) {
		if (raw.isEmpty()) {
			redrawInputLine();
			return;
		}
		String[] parts = raw.split("\\s+");
		String cmd = parts[0].toLowerCase(Locale.ROOT);
		switch (cmd) {
		case "help", "?" -> showHelp();
		case "worlds" -> showWorlds();
		case "connect", "open" -> {
			if (parts.length == 2) {
				openConnection(parts[1], parts[1], null, false);
			} else if (parts.length >= 3) {
				openConnection(parts[1] + ":" + parts[2], parts[1], parts[2], false);
			} else {
				addSystemMessage("Usage: #connect <world | uri | host port>");
			}
		}
		case "sessions", "list" -> showSessions();
		case "session", "switch", "s" -> {
			if (parts.length < 2) {
				showSessions();
			} else {
				switchSession(parts[1]);
			}
		}
		case "next", "n" -> cycleSession(1);
		case "prev", "p" -> cycleSession(-1);
		case "close", "disconnect" -> closeSession(parts.length >= 2 ? parts[1] : null);
		case "layout" -> toggleLayout(parts.length >= 2 ? parts[1] : null);
		case "quit", "exit", "q" -> {
			shutdown();
			return;
		}
		default -> addSystemMessage("Unknown command #" + cmd + ". Type #help for available commands.");
		}
		redrawAll();
	}

	//-------------------------------------------------------------------
	private void showHelp() {
		addSystemMessage("Commands:");
		addSystemMessage("  #worlds                         List worlds from config.yml");
		addSystemMessage("  #connect <world|uri|host port>  Open a new session and switch to it");
		addSystemMessage("  #sessions                       List open sessions");
		addSystemMessage("  #session <index|name>           Switch active session (alias: #switch, #s)");
		addSystemMessage("  #next / #prev                   Cycle to next / previous session");
		addSystemMessage("  #close [index|name]             Close a session (default: active)");
		addSystemMessage("  #layout [client|server]         Toggle reserved client layout vs. server GUI control");
		addSystemMessage("  #quit                           Close all sessions and exit");
	}

	//-------------------------------------------------------------------
	private void showWorlds() {
		List<Map.Entry<String, Config>> worlds = mainConfig.getWorlds();
		if (worlds.isEmpty()) {
			addSystemMessage("No worlds configured in " + configDir.resolve(ConfigStorage.CONFIG_FILE_NAME));
			return;
		}
		addSystemMessage("Configured worlds:");
		for (Map.Entry<String, Config> entry : worlds) {
			addSystemMessage("  " + entry.getKey() + " -> " + ConfigStorage.resolveTargetURI(entry.getValue()));
		}
	}

	//-------------------------------------------------------------------
	private void showSessions() {
		if (sessions.isEmpty()) {
			addSystemMessage("No open sessions.");
			return;
		}
		addSystemMessage("Open sessions:");
		for (int i = 0; i < sessions.size(); i++) {
			SessionEntry entry = sessions.get(i);
			String marker = (i == activeIndex) ? ">" : " ";
			String unread = entry.terminal().hasUnread() ? " [NEW]" : "";
			String state = entry.ui().isConnected() ? "connected" : "closed";
			String layout = entry.isServerLayoutControl() ? "server-gui" : "client-ui";
			addSystemMessage(String.format("%s [%d] %s (%s, %s, %s)%s",
					marker, i + 1, entry.name(), entry.target(), state, layout, unread));
		}
	}

	//-------------------------------------------------------------------
	private void openConnection(String label, String spec, String portArg, boolean forceServerLayout) {
		try {
			Config cfg;
			URI target;
			if (portArg != null) {
				cfg = new Config(mainConfig);
				cfg.setServer(spec);
				cfg.setPort(Integer.parseInt(portArg));
				target = ConfigStorage.resolveTargetURI(cfg);
			} else if (mainConfig.getWorld().containsKey(spec)) {
				cfg = new Config(mainConfig.getWorld().get(spec));
				cfg.setServer(mainConfig.getWorld().get(spec).getServer());
				cfg.setPort(mainConfig.getWorld().get(spec).getPort());
				cfg.setUrl(mainConfig.getWorld().get(spec).getUrl());
				cfg.setProtocol(mainConfig.getWorld().get(spec).getProtocol());
				cfg.setWebsocketSubprotocol(mainConfig.getWorld().get(spec).getWebsocketSubprotocol());
				cfg.setServerEncoding(mainConfig.getWorld().get(spec).getServerEncoding());
				target = ConfigStorage.resolveTargetURI(cfg);
			} else if (spec.contains("://")) {
				cfg = new Config(mainConfig);
				target = URI.create(spec);
				cfg.setUrl(target);
			} else {
				addSystemMessage("Unknown world '" + spec + "'. Use #worlds or #connect <host> <port>.");
				return;
			}
			if (forceServerLayout) {
				cfg.setServerLayoutControl(true);
			}

			Charset charset = (cfg.getServerEncoding() != null && !cfg.getServerEncoding().isBlank())
					? Charset.forName(cfg.getServerEncoding())
					: encodings[0];
			VirtualSessionTerminal vterm = new VirtualSessionTerminal(new Charset[] {charset, charset});
			int[] vs = computeVirtualSize(Boolean.TRUE.equals(cfg.getServerLayoutControl()));
			vterm.updateVirtualSize(vs[0], vs[1]);

			MUDSessionUserInterfaceCLI ui = new MUDSessionUserInterfaceCLI(vterm, () -> {
				SessionEntry active = getActiveSession();
				if (active != null && active.terminal() == vterm && !active.isServerLayoutControl()) {
					redrawAll();
				}
			});
			MUDSession mudSession = MUDSession.builder()
					.withWorld(label)
					.withTarget(target)
					.withEncoding(charset)
					.withUserInterface(ui)
					.withWebsocketSubprotocol(cfg.getWebsocketSubprotocol())
					.withMxpEnabled(cfg.isMXPEnabled())
					.withConfig(cfg)
					.build();

			SessionEntry entry = new SessionEntry(label, target, cfg, mudSession, vterm, ui);
			vterm.setRenderCallbacks(
					raw -> onActiveRawOutput(entry, raw),
					() -> onActiveLineOutput(entry)
			);

			sessions.add(entry);
			switchToIndex(sessions.size() - 1);
			mudSession.start();
			vterm.appendSystemMessage("[Connected to " + target + "]");
		} catch (Exception e) {
			logger.log(Level.WARNING, "Failed connecting to {0}: {1}", label, e.getMessage());
			addSystemMessage("Connection failed (" + label + "): " + e.getMessage());
		}
	}

	//-------------------------------------------------------------------
	private void onActiveRawOutput(SessionEntry entry, byte[] raw) {
		if (getActiveSession() != entry) {
			return;
		}
		if (entry.isServerLayoutControl()) {
			writeRaw(raw);
		} else {
			redrawAll();
		}
	}

	//-------------------------------------------------------------------
	private void onActiveLineOutput(SessionEntry entry) {
		if (getActiveSession() == entry && !entry.isServerLayoutControl()) {
			redrawAll();
		}
	}

	//-------------------------------------------------------------------
	private void switchSession(String selector) {
		int targetIdx = findSessionIndex(selector);
		if (targetIdx < 0) {
			addSystemMessage("Session not found: " + selector);
			return;
		}
		switchToIndex(targetIdx);
	}

	//-------------------------------------------------------------------
	private void cycleSession(int delta) {
		if (sessions.isEmpty()) {
			return;
		}
		int next = Math.floorMod(activeIndex + delta, sessions.size());
		switchToIndex(next);
	}

	//-------------------------------------------------------------------
	private void switchToIndex(int index) {
		SessionEntry prev = getActiveSession();
		if (prev != null) {
			prev.terminal().setActive(false);
		}
		activeIndex = index;
		SessionEntry next = getActiveSession();
		if (next != null) {
			next.terminal().setActive(true);
			int[] vs = computeVirtualSize(next.isServerLayoutControl());
			next.terminal().updateVirtualSize(vs[0], vs[1]);
			if (next.isServerLayoutControl()) {
				byte[] buffered = next.terminal().consumeRawPassthroughBuffer();
				if (buffered.length > 0) {
					writeRaw(buffered);
				}
			}
		}
	}

	//-------------------------------------------------------------------
	private void closeSession(String selector) {
		if (sessions.isEmpty()) {
			addSystemMessage("No open sessions.");
			return;
		}
		int idx = (selector == null) ? activeIndex : findSessionIndex(selector);
		if (idx < 0 || idx >= sessions.size()) {
			addSystemMessage("Session not found: " + selector);
			return;
		}
		SessionEntry removed = sessions.remove(idx);
		removed.terminal().setActive(false);
		removed.session().close();
		if (sessions.isEmpty()) {
			activeIndex = -1;
		} else if (activeIndex >= sessions.size()) {
			switchToIndex(sessions.size() - 1);
		} else if (idx == activeIndex) {
			switchToIndex(activeIndex);
		}
		addSystemMessage("Closed session: " + removed.name());
	}

	//-------------------------------------------------------------------
	private void toggleLayout(String modeArg) {
		SessionEntry active = getActiveSession();
		if (active == null) {
			addSystemMessage("No active session.");
			return;
		}
		boolean serverMode;
		if ("server".equalsIgnoreCase(modeArg)) {
			serverMode = true;
		} else if ("client".equalsIgnoreCase(modeArg)) {
			serverMode = false;
		} else {
			serverMode = !active.isServerLayoutControl();
		}
		active.config().setServerLayoutControl(serverMode);
		int[] vs = computeVirtualSize(serverMode);
		active.terminal().updateVirtualSize(vs[0], vs[1]);
		addSystemMessage("Layout mode for " + active.name() + ": " + (serverMode ? "server-gui" : "client-ui"));
	}

	//-------------------------------------------------------------------
	private int findSessionIndex(String selector) {
		try {
			int idx = Integer.parseInt(selector) - 1;
			if (idx >= 0 && idx < sessions.size()) {
				return idx;
			}
		} catch (NumberFormatException ignored) {
			// Match by session name
		}
		for (int i = 0; i < sessions.size(); i++) {
			if (sessions.get(i).name().equalsIgnoreCase(selector)) {
				return i;
			}
		}
		return -1;
	}

	//-------------------------------------------------------------------
	private void addSystemMessage(String message) {
		SessionEntry active = getActiveSession();
		if (active != null && !active.isServerLayoutControl()) {
			active.terminal().appendSystemMessage(message);
		}
		systemMessages.add(message);
		while (systemMessages.size() > 200) {
			systemMessages.removeFirst();
		}
	}

	//-------------------------------------------------------------------
	private void redrawAll() {
		if (!running) {
			return;
		}
		SessionEntry active = getActiveSession();
		if (active != null && active.isServerLayoutControl()) {
			return;
		}
		synchronized (renderLock) {
			StringBuilder out = new StringBuilder(2048);
			out.append("\u001B[?25l"); // Hide cursor during redraw
			out.append("\u001B[r");    // Reset scrolling margins

			boolean showSidebar = termWidth >= MIN_WIDTH_FOR_SIDEBAR;
			int mainWidth = showSidebar ? (termWidth - SIDEBAR_WIDTH - 1) : termWidth;
			int scrollHeight = Math.max(1, termHeight - 2);

			// Row 1: Top session switcher & status/vitals bar
			out.append("\u001B[1;1H\u001B[7m");
			out.append(padRight(buildTopBar(active), termWidth));
			out.append("\u001B[0m");

			// Center scrollback lines
			List<String> lines = (active != null) ? active.terminal().getScrollbackSnapshot() : new ArrayList<>(systemMessages);
			int start = Math.max(0, lines.size() - scrollHeight);
			List<String> sidebarLines = showSidebar ? buildSidebarLines(active, scrollHeight) : List.of();

			for (int row = 0; row < scrollHeight; row++) {
				int termRow = row + 2;
				out.append("\u001B[").append(termRow).append(";1H");
				int lineIdx = start + row;
				String content = (lineIdx < lines.size()) ? lines.get(lineIdx) : "";
				out.append(truncateVisible(content, mainWidth));
				out.append("\u001B[0m");
				int visibleLen = visibleLength(content);
				if (visibleLen < mainWidth) {
					out.append(" ".repeat(mainWidth - visibleLen));
				}
				if (showSidebar) {
					out.append("\u001B[").append(termRow).append(";").append(mainWidth + 1).append("H\u2502");
					String side = (row < sidebarLines.size()) ? sidebarLines.get(row) : "";
					out.append(padRight(truncateVisible(side, SIDEBAR_WIDTH), SIDEBAR_WIDTH));
				}
			}

			renderInputLine(out);
			out.append("\u001B[?25h"); // Show cursor
			writeAnsi(out.toString());
		}
	}

	//-------------------------------------------------------------------
	private void redrawInputLine() {
		if (!running) {
			return;
		}
		SessionEntry active = getActiveSession();
		if (active != null && active.isServerLayoutControl()) {
			return;
		}
		synchronized (renderLock) {
			StringBuilder out = new StringBuilder(128);
			renderInputLine(out);
			writeAnsi(out.toString());
		}
	}

	//-------------------------------------------------------------------
	private void renderInputLine(StringBuilder out) {
		SessionEntry active = getActiveSession();
		boolean hideChars = active != null && !active.terminal().isLocalEchoActive();
		String prompt;
		synchronized (inputBuffer) {
			String typed = hideChars ? "*".repeat(inputBuffer.length()) : inputBuffer.toString();
			prompt = "> " + typed;
		}
		out.append("\u001B[").append(termHeight).append(";1H\u001B[2K");
		String shown = prompt.length() > termWidth ? prompt.substring(prompt.length() - termWidth) : prompt;
		out.append(shown);
	}

	//-------------------------------------------------------------------
	private String buildTopBar(SessionEntry active) {
		StringBuilder bar = new StringBuilder(" RealmRunner ");
		if (sessions.isEmpty()) {
			bar.append("| no sessions ");
		} else {
			for (int i = 0; i < sessions.size(); i++) {
				SessionEntry entry = sessions.get(i);
				boolean isAct = (i == activeIndex);
				bar.append(isAct ? "[" : " ");
				bar.append(i + 1).append(":").append(entry.name());
				if (entry.terminal().hasUnread()) {
					bar.append("*");
				}
				bar.append(isAct ? "]" : " ");
			}
		}
		if (active != null) {
			String vitals = active.ui().formatVitalsLine();
			if (!vitals.isEmpty()) {
				bar.append(" | ").append(vitals);
			}
		}
		return bar.toString();
	}

	//-------------------------------------------------------------------
	private List<String> buildSidebarLines(SessionEntry active, int height) {
		List<String> lines = new ArrayList<>();
		if (active == null) {
			lines.add(" Room / Entities / Map");
			lines.add(" ---------------------");
			lines.add(" Connect with #connect");
			return lines;
		}
		String title = active.ui().getRoomTitle();
		lines.add(" Room");
		lines.add(" ----");
		lines.add(" " + (title != null ? title : "(no GMCP room yet)"));
		List<String> exits = active.ui().getExits();
		if (!exits.isEmpty()) {
			lines.add(" Exits: " + String.join(", ", exits));
		}
		lines.add("");
		lines.add(" Entities");
		lines.add(" --------");
		List<String> entities = active.ui().getRoomEntities();
		if (entities.isEmpty()) {
			lines.add(" (none)");
		} else {
			for (String e : entities) {
				if (lines.size() >= Math.max(8, height - 4)) {
					break;
				}
				lines.add(" - " + e);
			}
		}
		lines.add("");
		lines.add(" Map (M4)");
		lines.add(" --------");
		lines.add(" [reserved]");
		return lines;
	}

	//-------------------------------------------------------------------
	private static int visibleLength(String s) {
		return ANSI_PATTERN.matcher(s).replaceAll("").length();
	}

	//-------------------------------------------------------------------
	private static String truncateVisible(String s, int maxWidth) {
		if (maxWidth <= 0 || s == null) {
			return "";
		}
		StringBuilder out = new StringBuilder();
		int visible = 0;
		int i = 0;
		while (i < s.length() && visible < maxWidth) {
			char ch = s.charAt(i);
			if (ch == '\u001B') {
				var m = ANSI_PATTERN.matcher(s).region(i, s.length());
				if (m.lookingAt()) {
					out.append(m.group());
					i = m.end();
					continue;
				}
			}
			out.append(ch);
			visible++;
			i++;
		}
		return out.toString();
	}

	//-------------------------------------------------------------------
	private static String padRight(String s, int width) {
		int len = visibleLength(s);
		if (len >= width) {
			return truncateVisible(s, width);
		}
		return s + " ".repeat(width - len);
	}

	//-------------------------------------------------------------------
	public void shutdown() {
		if (!running) {
			return;
		}
		running = false;
		for (SessionEntry entry : sessions) {
			try {
				entry.session().close();
			} catch (Exception e) {
				logger.log(Level.DEBUG, "Error closing session {0}: {1}", entry.name(), e.getMessage());
			}
		}
		sessions.clear();
		writeAnsi("\u001B[0m\u001B[r\u001B[?25h\r\n");
		console.close();
		shutdownLatch.countDown();
	}

	//-------------------------------------------------------------------
	private void awaitShutdown() throws InterruptedException {
		shutdownLatch.await();
	}
}
