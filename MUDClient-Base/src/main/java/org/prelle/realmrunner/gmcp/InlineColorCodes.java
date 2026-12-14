package org.prelle.realmrunner.gmcp;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Translates MUD-internal color codes, as some servers (ROM/SMAUG derivatives,
 * e.g. Dark Wizardry) leave them in GMCP text, into ANSI escape sequences:
 * <pre>
 * $x238[$x196D$x202I...$x238] $cDemon: Welcome$w
 * </pre>
 * <ul>
 * <li><code>$x</code> followed by up to 3 digits: xterm 256 color</li>
 * <li><code>$r $g $y $b $m $c</code> (also <code>$p</code> = magenta, <code>$o</code> = yellow/brown):
 *     normal colors, upper case = bright</li>
 * <li><code>$w</code>, <code>$n</code>, <code>$N</code>: back to default color, <code>$W</code>: bright white,
 *     <code>$d</code>/<code>$D</code>: black / dark grey</li>
 * <li><code>$$</code>: a literal dollar sign</li>
 * </ul>
 * Text without such codes is returned unchanged.
 */
public class InlineColorCodes {

	private final static String ESC = "\u001b[";
	private final static Pattern CODE = Pattern.compile("\\$(?:x(\\d{1,3})|([rgybmcpowdnRGYBMCPOWDN$]))");
	/** Quick check: only text with at least one xterm or letter code is touched */
	private final static Pattern DETECT = Pattern.compile("\\$(?:x\\d{1,3}|[rgybmcpownRGYBMCPOWN](?![a-z]))");

	//-------------------------------------------------------------------
	/**
	 * Text counts as colored if it has a code that cannot be part of a word
	 * (e.g. "$x196" or "$c" followed by a non-lowercase letter), or at least two
	 * codes. So "Use $whatever" or "It costs $5" stay untouched.
	 */
	public static boolean containsCodes(String text) {
		if (text == null || text.indexOf('$') < 0) return false;
		if (DETECT.matcher(text).find()) return true;
		Matcher m = CODE.matcher(text);
		int count = 0;
		while (m.find()) {
			if (m.group(2) != null && m.group(2).equals("$")) continue;
			if (++count >= 2) return true;
		}
		return false;
	}

	//-------------------------------------------------------------------
	public static String toAnsi(String text) {
		if (!containsCodes(text)) {
			return text;
		}
		Matcher m = CODE.matcher(text);
		StringBuilder sb = new StringBuilder();
		while (m.find()) {
			String repl;
			if (m.group(1) != null) {
				int idx = Integer.parseInt(m.group(1));
				repl = (idx <= 255) ? ESC + "38;5;" + idx + "m" : m.group();
			} else {
				repl = letter(m.group(2).charAt(0));
			}
			m.appendReplacement(sb, Matcher.quoteReplacement(repl));
		}
		m.appendTail(sb);
		// Do not let the color bleed into following output
		if (!sb.toString().endsWith(ESC + "0m")) {
			sb.append(ESC).append("0m");
		}
		return sb.toString();
	}

	//-------------------------------------------------------------------
	/**
	 * Remove the color codes, for places that cannot show colors
	 * (e.g. item names in lists)
	 */
	public static String strip(String text) {
		if (!containsCodes(text)) {
			return text;
		}
		Matcher m = CODE.matcher(text);
		StringBuilder sb = new StringBuilder();
		while (m.find()) {
			m.appendReplacement(sb, "$".equals(m.group(2)) ? "\\$" : "");
		}
		m.appendTail(sb);
		return sb.toString();
	}

	//-------------------------------------------------------------------
	private static String letter(char c) {
		return switch (c) {
		case '$' -> "$";
		case 'w', 'n', 'N' -> ESC + "0m";
		case 'W' -> ESC + "97m";
		case 'd' -> ESC + "30m";
		case 'D' -> ESC + "90m";
		default -> {
			int base = switch (Character.toLowerCase(c)) {
				case 'r' -> 1;
				case 'g' -> 2;
				case 'y', 'o' -> 3;
				case 'b' -> 4;
				case 'm', 'p' -> 5;
				case 'c' -> 6;
				default -> 7;
			};
			yield ESC + (Character.isUpperCase(c) ? 90 + base : 30 + base) + "m";
		}
		};
	}
}
