package org.prelle.realmrunner.feature.trigger;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.PatternSyntaxException;

import org.prelle.ansi.C0Code;
import org.prelle.ansi.C0Fragment;
import org.prelle.ansi.PrintableFragment;
import org.prelle.mudevents.BinaryDataEvent;
import org.prelle.mudevents.MUDEventProcessor;
import org.prelle.mudevents.PipeEvent;
import org.prelle.mudevents.ansi.ANSIEvent;
import org.prelle.mudevents.telnet.METelnetCommand;
import org.prelle.mudevents.telnet.TelnetCommandEvent;
import org.prelle.realmrunner.feature.trigger.TriggerMatcher.CompiledRule;
import org.prelle.telnet.event.TelnetCommand;
import org.prelle.telnet.parser.TelnetConstants.ControlCode;

/**
 * {@link MUDEventProcessor} that normalizes incoming server output into plain
 * logical lines (ignoring ANSI text-styling events), evaluates account-level
 * and world-level regex triggers, and dispatches matched command templates.
 * <p>
 * Line endings recognized:
 * <ul>
 *   <li>{@code \n} embedded inside a {@link PrintableFragment} (CRLF normalized)</li>
 *   <li>{@link C0Code#LF} control events ({@link C0Code#CR} is ignored)</li>
 *   <li>Telnet {@link ControlCode#GA} and {@link ControlCode#EOR} prompt delimiters
 *       (when the current partial line is non-empty)</li>
 * </ul>
 * Multi-line triggers match against a rolling window of the most recent
 * {@code N} committed lines (default 3, configurable per rule). To prevent
 * duplicate firing when subsequent unrelated lines arrive, a multi-line match
 * only fires if its match end extends into the newly committed line.
 */
public class TriggerEngine implements MUDEventProcessor {

	private static final Logger logger = System.getLogger("mud.client.trigger");

	/** URI prefix for clickable OSC 8 links in trigger echo lines that disable the matched rule. */
	public static final String DISABLE_LINK_PREFIX = "rr-trigger-disable:";

	/** Default minimum history size kept for multi-line rules. */
	private static final int MIN_HISTORY_CAPACITY = TriggerRule.DEFAULT_LINE_WINDOW;

	/**
	 * Target identified by a clickable trigger-disable OSC 8 hyperlink.
	 */
	public record DisableTarget(TriggerScope scope, String ruleId) {}

	/**
	 * Information about a trigger firing, useful for debugging or logging.
	 */
	public record TriggerMatchEvent(
			TriggerScope scope,
			TriggerRule rule,
			String matchedText,
			String commandSent) {}

	private record RuleSnapshot(
			List<TriggerRule> worldRules,
			List<TriggerRule> accountRules,
			List<CompiledRule> activeCompiled,
			int maxHistoryLines) {

		static final RuleSnapshot EMPTY =
				new RuleSnapshot(List.of(), List.of(), List.of(), MIN_HISTORY_CAPACITY);
	}

	private final Consumer<String> commandSender;
	private volatile Consumer<TriggerMatchEvent> matchListener;
	private volatile boolean enabled = true;
	private volatile boolean echoTrigger;
	private volatile RuleSnapshot snapshot = RuleSnapshot.EMPTY;

	private final Object bufferLock = new Object();
	private final StringBuilder currentLine = new StringBuilder();
	private final ArrayDeque<String> lineHistory = new ArrayDeque<>();

	//-------------------------------------------------------------------
	public TriggerEngine(Consumer<String> commandSender) {
		this.commandSender = Objects.requireNonNull(commandSender, "commandSender must not be null");
	}

	//-------------------------------------------------------------------
	@Override
	public String getName() {
		return "TRIGGER";
	}

	//-------------------------------------------------------------------
	public void setMatchListener(Consumer<TriggerMatchEvent> listener) {
		this.matchListener = listener;
	}

	//-------------------------------------------------------------------
	public boolean isEnabled() {
		return enabled;
	}

	//-------------------------------------------------------------------
	public void setEnabled(boolean enabled) {
		boolean wasEnabled = this.enabled;
		this.enabled = enabled;
		if (!enabled && wasEnabled) {
			clearBuffers();
		}
	}

	//-------------------------------------------------------------------
	public boolean isEchoTrigger() {
		return echoTrigger;
	}

	//-------------------------------------------------------------------
	public void setEchoTrigger(boolean echoTrigger) {
		this.echoTrigger = echoTrigger;
	}

	//-------------------------------------------------------------------
	public static String disableLinkUri(TriggerScope scope, String ruleId) {
		return DISABLE_LINK_PREFIX + scope.name() + ":" + ruleId;
	}

	//-------------------------------------------------------------------
	public static java.util.Optional<DisableTarget> parseDisableLink(String uri) {
		if (uri == null || !uri.startsWith(DISABLE_LINK_PREFIX)) {
			return java.util.Optional.empty();
		}
		String rest = uri.substring(DISABLE_LINK_PREFIX.length());
		int colon = rest.indexOf(':');
		if (colon <= 0 || colon >= rest.length() - 1) {
			return java.util.Optional.empty();
		}
		String scopeStr = rest.substring(0, colon);
		String ruleId = rest.substring(colon + 1);
		try {
			return java.util.Optional.of(new DisableTarget(TriggerScope.valueOf(scopeStr), ruleId));
		} catch (IllegalArgumentException e) {
			return java.util.Optional.empty();
		}
	}

	//-------------------------------------------------------------------
	/**
	 * Enables or disables a single rule by scope and id, immediately rebuilding
	 * the active rule snapshot.
	 *
	 * @return A copy of the updated rule, or empty if no matching rule exists.
	 */
	public synchronized java.util.Optional<TriggerRule> setRuleEnabled(TriggerScope scope, String ruleId, boolean ruleEnabled) {
		if (scope == null || ruleId == null || ruleId.isBlank()) {
			return java.util.Optional.empty();
		}
		RuleSnapshot current = this.snapshot;
		List<TriggerRule> source = (scope == TriggerScope.ACCOUNT) ? current.accountRules() : current.worldRules();
		List<TriggerRule> updated = new ArrayList<>(source.size());
		TriggerRule matched = null;
		for (TriggerRule r : source) {
			TriggerRule copy = r.copy();
			if (ruleId.equals(copy.getId())) {
				copy.setEnabled(ruleEnabled);
				matched = copy.copy();
			}
			updated.add(copy);
		}
		if (matched == null) {
			return java.util.Optional.empty();
		}
		List<TriggerRule> immutable = Collections.unmodifiableList(updated);
		List<TriggerRule> world = (scope == TriggerScope.WORLD) ? immutable : current.worldRules();
		List<TriggerRule> account = (scope == TriggerScope.ACCOUNT) ? immutable : current.accountRules();
		this.snapshot = compileSnapshot(world, account);
		return java.util.Optional.of(matched);
	}

	//-------------------------------------------------------------------
	public List<TriggerRule> getRules(TriggerScope scope) {
		RuleSnapshot s = this.snapshot;
		List<TriggerRule> src = (scope == TriggerScope.ACCOUNT) ? s.accountRules() : s.worldRules();
		List<TriggerRule> copy = new ArrayList<>(src.size());
		for (TriggerRule r : src) {
			copy.add(r.copy());
		}
		return copy;
	}

	//-------------------------------------------------------------------
	public synchronized void setRules(TriggerScope scope, List<TriggerRule> rules) {
		RuleSnapshot current = this.snapshot;
		List<TriggerRule> world = (scope == TriggerScope.WORLD) ? copyRules(rules) : current.worldRules();
		List<TriggerRule> account = (scope == TriggerScope.ACCOUNT) ? copyRules(rules) : current.accountRules();
		this.snapshot = compileSnapshot(world, account);
	}

	//-------------------------------------------------------------------
	public synchronized void setAllRules(List<TriggerRule> worldRules, List<TriggerRule> accountRules) {
		this.snapshot = compileSnapshot(copyRules(worldRules), copyRules(accountRules));
	}

	//-------------------------------------------------------------------
	public void clearBuffers() {
		synchronized (bufferLock) {
			currentLine.setLength(0);
			lineHistory.clear();
		}
	}

	//-------------------------------------------------------------------
	private static List<TriggerRule> copyRules(List<TriggerRule> rules) {
		if (rules == null || rules.isEmpty()) {
			return List.of();
		}
		List<TriggerRule> copy = new ArrayList<>(rules.size());
		for (TriggerRule rule : rules) {
			if (rule != null) {
				copy.add(rule.copy().normalize());
			}
		}
		return Collections.unmodifiableList(copy);
	}

	//-------------------------------------------------------------------
	private static RuleSnapshot compileSnapshot(List<TriggerRule> worldRules, List<TriggerRule> accountRules) {
		List<CompiledRule> active = new ArrayList<>();
		int maxHistory = MIN_HISTORY_CAPACITY;

		// Account rules are evaluated before world rules so role-specific
		// triggers can override world defaults (e.g. using stopProcessing).
		maxHistory = compileInto(accountRules, TriggerScope.ACCOUNT, active, maxHistory);
		maxHistory = compileInto(worldRules, TriggerScope.WORLD, active, maxHistory);

		return new RuleSnapshot(worldRules, accountRules, Collections.unmodifiableList(active), maxHistory);
	}

	//-------------------------------------------------------------------
	private static int compileInto(
			List<TriggerRule> rules,
			TriggerScope scope,
			List<CompiledRule> target,
			int maxHistory) {
		for (TriggerRule rule : rules) {
			if (!rule.isEnabled() || rule.getPattern().isEmpty()) {
				continue;
			}
			try {
				CompiledRule compiled = CompiledRule.compile(rule, scope);
				target.add(compiled);
				if (compiled.lineWindow() > maxHistory) {
					maxHistory = compiled.lineWindow();
				}
			} catch (PatternSyntaxException e) {
				logger.log(Level.WARNING, "Ignoring trigger ''{0}'' ({1}) with invalid regex ''{2}'': {3}",
						rule.displayName(), scope, rule.getPattern(), e.getDescription());
			}
		}
		return maxHistory;
	}

	//-------------------------------------------------------------------
	@Override
	public List<PipeEvent> onReceiveFromRemote(PipeEvent event) {
		if (!enabled) {
			return List.of(event);
		}
		List<PendingFire> toFire = null;

		if (event instanceof ANSIEvent ansi) {
			if (ansi.getFragment() instanceof PrintableFragment printable) {
				toFire = consumeText(printable.getText());
			} else if (ansi.getFragment() instanceof C0Fragment c0 && c0.getCode() == C0Code.LF) {
				toFire = commitCurrentLine(false);
			}
			// All other ANSI events (SGR styles, OSC 8 hyperlinks, CR, CSI, ...)
			// are intentionally ignored for plain-text matching.
		} else if (isPromptDelimiter(event)) {
			toFire = commitCurrentLine(true);
		}

		// Dispatch commands outside any internal lock to avoid deadlocks/re-entrancy issues.
		if (toFire != null && !toFire.isEmpty()) {
			dispatch(toFire);
			if (echoTrigger) {
				List<PipeEvent> out = new ArrayList<>(toFire.size() + 1);
				out.add(event);
				boolean endsWithNewline = endsWithNewline(event);
				for (int i = 0; i < toFire.size(); i++) {
					PendingFire fire = toFire.get(i);
					String prefix = (i == 0 && !endsWithNewline) ? "\r\n" : "";
					String disableUri = disableLinkUri(fire.scope(), fire.rule().getId());
					String echo = prefix + "\u001b[95mTrigger " + fire.rule().displayName() + " matched "
							+ "\u001b]8;;" + disableUri + "\u001b\\[Disable]\u001b]8;;\u001b\\"
							+ "\u001b[0m\r\n";
					out.add(new BinaryDataEvent(echo.getBytes(StandardCharsets.UTF_8)));
				}
				return out;
			}
		}

		return List.of(event);
	}

	//-------------------------------------------------------------------
	private static boolean endsWithNewline(PipeEvent event) {
		if (event instanceof ANSIEvent ansi) {
			if (ansi.getFragment() instanceof C0Fragment c0) {
				return c0.getCode() == C0Code.LF;
			}
			if (ansi.getFragment() instanceof PrintableFragment pf) {
				String text = pf.getText();
				return text != null && text.endsWith("\n");
			}
		}
		return false;
	}

	//-------------------------------------------------------------------
	private static boolean isPromptDelimiter(PipeEvent event) {
		if (event instanceof METelnetCommand cmd) {
			ControlCode code = cmd.getCode();
			return code == ControlCode.GA || code == ControlCode.EOR;
		}
		if (event instanceof TelnetCommandEvent tce && tce.getWrapped() instanceof TelnetCommand cmd) {
			ControlCode code = cmd.getCode();
			return code == ControlCode.GA || code == ControlCode.EOR;
		}
		return false;
	}

	//-------------------------------------------------------------------
	private List<PendingFire> consumeText(String text) {
		if (text == null || text.isEmpty()) {
			return null;
		}
		List<PendingFire> toFire = null;
		RuleSnapshot currentSnapshot = this.snapshot;

		synchronized (bufferLock) {
			int len = text.length();
			for (int i = 0; i < len; i++) {
				char ch = text.charAt(i);
				if (ch == '\r') {
					continue;
				}
				if (ch == '\n') {
					String line = currentLine.toString();
					currentLine.setLength(0);
					toFire = appendPending(toFire, processCommittedLineLocked(line, currentSnapshot));
				} else {
					currentLine.append(ch);
				}
			}
		}
		return toFire;
	}

	//-------------------------------------------------------------------
	private List<PendingFire> commitCurrentLine(boolean skipIfEmpty) {
		RuleSnapshot currentSnapshot = this.snapshot;
		synchronized (bufferLock) {
			if (skipIfEmpty && currentLine.isEmpty()) {
				return null;
			}
			String line = currentLine.toString();
			currentLine.setLength(0);
			return processCommittedLineLocked(line, currentSnapshot);
		}
	}

	//-------------------------------------------------------------------
	private List<PendingFire> processCommittedLineLocked(String line, RuleSnapshot currentSnapshot) {
		lineHistory.addLast(line);
		while (lineHistory.size() > currentSnapshot.maxHistoryLines()) {
			lineHistory.removeFirst();
		}

		List<CompiledRule> active = currentSnapshot.activeCompiled();
		if (active.isEmpty()) {
			return null;
		}

		// Snapshot recent history array lazily only if a multi-line rule exists
		String[] historyLines = null;
		List<PendingFire> fires = null;

		for (CompiledRule compiled : active) {
			String candidate;
			int newLineStart;

			if (!compiled.isMultiline()) {
				candidate = line;
				newLineStart = 0;
			} else {
				if (historyLines == null) {
					historyLines = lineHistory.toArray(new String[0]);
				}
				int count = Math.min(compiled.lineWindow(), historyLines.length);
				int startIdx = historyLines.length - count;
				StringBuilder joined = new StringBuilder();
				for (int i = startIdx; i < historyLines.length; i++) {
					if (i > startIdx) {
						joined.append('\n');
					}
					joined.append(historyLines[i]);
				}
				candidate = joined.toString();
				newLineStart = candidate.length() - line.length();
			}

			Matcher matcher = compiled.pattern().matcher(candidate);
			boolean ruleMatched = false;
			while (matcher.find()) {
				// For multi-line rules, only fire if the match actually touches/ends on the new line.
				// This avoids re-firing matches that were already completely matched on previous lines.
				if (compiled.isMultiline() && matcher.end() <= newLineStart) {
					if (matcher.start() == matcher.end()) {
						break;
					}
					continue;
				}
				Map<String, Integer> namedGroups = compiled.pattern().namedGroups();
				String cmd = TriggerMatcher.substituteCommand(compiled.rule().getCommand(), matcher, namedGroups);
				fires = appendPending(fires, new PendingFire(compiled.scope(), compiled.rule(), matcher.group(0), cmd));
				ruleMatched = true;
				// Fire once per rule per committed line to avoid duplicate bursts from overlapping matches
				break;
			}

			if (ruleMatched && compiled.rule().isStopProcessing()) {
				break;
			}
		}

		return fires;
	}

	//-------------------------------------------------------------------
	private void dispatch(List<PendingFire> toFire) {
		Consumer<TriggerMatchEvent> listener = this.matchListener;
		for (PendingFire fire : toFire) {
			if (fire.command() != null && !fire.command().isEmpty()) {
				try {
					commandSender.accept(fire.command());
				} catch (RuntimeException e) {
					logger.log(Level.WARNING, "Failed dispatching command for trigger ''{0}'': {1}",
							fire.rule().displayName(), e.getMessage());
				}
			}
			if (listener != null) {
				try {
					listener.accept(new TriggerMatchEvent(fire.scope(), fire.rule(), fire.matchedText(), fire.command()));
				} catch (RuntimeException e) {
					logger.log(Level.WARNING, "Trigger match listener error: {0}", e.getMessage());
				}
			}
		}
	}

	//-------------------------------------------------------------------
	private static List<PendingFire> appendPending(List<PendingFire> list, PendingFire item) {
		if (item == null) {
			return list;
		}
		if (list == null) {
			list = new ArrayList<>(2);
		}
		list.add(item);
		return list;
	}

	//-------------------------------------------------------------------
	private static List<PendingFire> appendPending(List<PendingFire> list, List<PendingFire> items) {
		if (items == null || items.isEmpty()) {
			return list;
		}
		if (list == null) {
			return items;
		}
		list.addAll(items);
		return list;
	}

	//-------------------------------------------------------------------
	private record PendingFire(TriggerScope scope, TriggerRule rule, String matchedText, String command) {}
}
