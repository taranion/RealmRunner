package org.prelle.realmrunner.feature.trigger;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Shared regex compilation, group substitution, and sample testing logic used
 * by both {@link TriggerEngine} and the trigger editor UI.
 */
public final class TriggerMatcher {

	/** Matches {@code $$}, {@code ${groupName}}, or {@code $0}..{@code $99}. */
	private static final Pattern PLACEHOLDER_PATTERN =
			Pattern.compile("\\$\\$|\\$\\{([a-zA-Z][a-zA-Z0-9]*)}|\\$(\\d{1,2})");

	/** Heuristic to hint when a regex pattern likely spans multiple lines. */
	private static final Pattern MULTILINE_HINT_PATTERN =
			Pattern.compile("(\\\\[nrR]|\\(\\?[a-zA-Z]*[sm][a-zA-Z]*[\\):])");

	private TriggerMatcher() {}

	//-------------------------------------------------------------------
	/**
	 * Pre-compiled rule representation ready for fast repeated matching.
	 */
	public record CompiledRule(
			TriggerRule rule,
			TriggerScope scope,
			Pattern pattern,
			Map<Integer, String> groupIndexToName,
			int lineWindow) {

		public static CompiledRule compile(TriggerRule rule, TriggerScope scope) throws PatternSyntaxException {
			int flags = compileFlags(rule);
			Pattern compiled = Pattern.compile(rule.getPattern(), flags);
			Map<Integer, String> indexToName = new TreeMap<>();
			for (Map.Entry<String, Integer> entry : compiled.namedGroups().entrySet()) {
				indexToName.put(entry.getValue(), entry.getKey());
			}
			return new CompiledRule(
					rule.copy(),
					scope,
					compiled,
					Collections.unmodifiableMap(indexToName),
					rule.effectiveLineWindow());
		}

		public boolean isMultiline() {
			return rule.isMultiline();
		}
	}

	//-------------------------------------------------------------------
	/**
	 * A single match captured while validating a rule against sample text.
	 */
	public record MatchPreview(
			String fullMatch,
			int start,
			int end,
			List<GroupValue> groups,
			String renderedCommand) {}

	//-------------------------------------------------------------------
	/**
	 * One capturing group value (index 0 is the full match).
	 */
	public record GroupValue(int index, String name, String value, boolean matched) {
		public String placeholder() {
			return (name != null && !name.isBlank()) ? "${" + name + "} / $" + index : "$" + index;
		}
	}

	//-------------------------------------------------------------------
	/**
	 * Result of testing a rule against sample text in the editor.
	 */
	public record TestResult(
			boolean validRegex,
			String errorMessage,
			boolean matched,
			List<MatchPreview> matches,
			boolean multilineSuggested) {

		public static TestResult invalid(String errorMessage, boolean multilineSuggested) {
			return new TestResult(false, errorMessage, false, List.of(), multilineSuggested);
		}
	}

	//-------------------------------------------------------------------
	public static int compileFlags(TriggerRule rule) {
		int flags = Pattern.UNICODE_CASE;
		if (rule.isCaseInsensitive()) {
			flags |= Pattern.CASE_INSENSITIVE;
		}
		if (rule.isMultiline()) {
			flags |= Pattern.MULTILINE | Pattern.DOTALL;
		}
		return flags;
	}

	//-------------------------------------------------------------------
	/**
	 * Normalizes CRLF and standalone CR to LF for consistent regex matching.
	 */
	public static String normalizeLineEndings(String text) {
		if (text == null || text.isEmpty()) {
			return "";
		}
		return text.replace("\r\n", "\n").replace('\r', '\n');
	}

	//-------------------------------------------------------------------
	/**
	 * Returns {@code true} if the pattern appears to match across multiple lines.
	 */
	public static boolean looksMultiline(String pattern) {
		if (pattern == null || pattern.isEmpty()) {
			return false;
		}
		return pattern.indexOf('\n') >= 0 || MULTILINE_HINT_PATTERN.matcher(pattern).find();
	}

	//-------------------------------------------------------------------
	/**
	 * Substitutes {@code $0}, {@code $1}..{@code $99}, {@code ${name}}, and
	 * {@code $$} (escaped literal {@code $}) in a command template.
	 * Unmatched optional groups or out-of-range numeric references resolve to
	 * an empty string.
	 */
	public static String substituteCommand(String template, MatchResult match, Map<String, Integer> namedGroups) {
		if (template == null || template.isEmpty()) {
			return "";
		}
		Matcher placeholderMatcher = PLACEHOLDER_PATTERN.matcher(template);
		StringBuilder out = new StringBuilder(template.length() + 16);
		while (placeholderMatcher.find()) {
			String token = placeholderMatcher.group();
			String replacement;
			if ("$$".equals(token)) {
				replacement = "$";
			} else {
				String groupName = placeholderMatcher.group(1);
				if (groupName != null) {
					Integer idx = namedGroups != null ? namedGroups.get(groupName) : null;
					String val = (idx != null && idx <= match.groupCount()) ? match.group(idx) : null;
					replacement = val != null ? val : "";
				} else {
					int idx = Integer.parseInt(placeholderMatcher.group(2));
					String val = (idx <= match.groupCount()) ? match.group(idx) : null;
					replacement = val != null ? val : "";
				}
			}
			placeholderMatcher.appendReplacement(out, Matcher.quoteReplacement(replacement));
		}
		placeholderMatcher.appendTail(out);
		return out.toString();
	}

	//-------------------------------------------------------------------
	/**
	 * Validates a rule's regex and evaluates it against sample game output.
	 */
	public static TestResult testAgainstSample(TriggerRule rule, String sampleText) {
		String rawPattern = rule != null ? rule.getPattern() : "";
		boolean multilineSuggested = (rule != null && !rule.isMultiline()) && looksMultiline(rawPattern);

		if (rawPattern == null || rawPattern.isEmpty()) {
			return TestResult.invalid("Pattern must not be empty.", multilineSuggested);
		}

		CompiledRule compiled;
		try {
			compiled = CompiledRule.compile(rule, TriggerScope.WORLD);
		} catch (PatternSyntaxException e) {
			return TestResult.invalid(e.getDescription(), multilineSuggested);
		}

		String normalizedSample = normalizeLineEndings(sampleText);
		if (normalizedSample.isEmpty()) {
			return new TestResult(true, null, false, List.of(), multilineSuggested);
		}

		Map<String, Integer> namedGroups = compiled.pattern().namedGroups();
		List<MatchPreview> previews = new ArrayList<>();

		if (rule.isMultiline()) {
			collectMatches(compiled, normalizedSample, namedGroups, previews);
		} else {
			// Evaluate line-by-line just like the live TriggerEngine
			String[] lines = normalizedSample.split("\n", -1);
			int offset = 0;
			for (String line : lines) {
				Matcher m = compiled.pattern().matcher(line);
				while (m.find()) {
					previews.add(buildPreview(compiled, m, namedGroups, offset));
					if (m.start() == m.end()) {
						// Avoid infinite loop on zero-width matches
						break;
					}
				}
				offset += line.length() + 1;
			}
		}

		return new TestResult(true, null, !previews.isEmpty(), previews, multilineSuggested);
	}

	//-------------------------------------------------------------------
	private static void collectMatches(
			CompiledRule compiled,
			String text,
			Map<String, Integer> namedGroups,
			List<MatchPreview> previews) {
		Matcher m = compiled.pattern().matcher(text);
		while (m.find()) {
			previews.add(buildPreview(compiled, m, namedGroups, 0));
			if (m.start() == m.end()) {
				break;
			}
		}
	}

	//-------------------------------------------------------------------
	private static MatchPreview buildPreview(
			CompiledRule compiled,
			Matcher m,
			Map<String, Integer> namedGroups,
			int baseOffset) {
		List<GroupValue> groups = new ArrayList<>(m.groupCount() + 1);
		groups.add(new GroupValue(0, null, m.group(0), true));
		for (int i = 1; i <= m.groupCount(); i++) {
			String name = compiled.groupIndexToName().get(i);
			String val = m.group(i);
			groups.add(new GroupValue(i, name, val != null ? val : "", val != null));
		}
		String rendered = substituteCommand(compiled.rule().getCommand(), m, namedGroups);
		return new MatchPreview(m.group(0), baseOffset + m.start(), baseOffset + m.end(), groups, rendered);
	}

	//-------------------------------------------------------------------
	/**
	 * Extracts a map of group index / name values from a {@link MatchResult}.
	 */
	public static Map<String, String> extractNamedValues(MatchResult match, Map<String, Integer> namedGroups) {
		if (namedGroups == null || namedGroups.isEmpty()) {
			return Map.of();
		}
		Map<String, String> out = new LinkedHashMap<>();
		for (Map.Entry<String, Integer> entry : namedGroups.entrySet()) {
			int idx = entry.getValue();
			if (idx <= match.groupCount()) {
				String val = match.group(idx);
				if (val != null) {
					out.put(entry.getKey(), val);
				}
			}
		}
		return out;
	}
}
