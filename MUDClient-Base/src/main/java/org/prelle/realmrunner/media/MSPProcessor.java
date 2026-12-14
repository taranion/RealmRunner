package org.prelle.realmrunner.media;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.prelle.ansi.C0Code;
import org.prelle.ansi.C0Fragment;
import org.prelle.ansi.PrintableFragment;
import org.prelle.mudevents.MUDEventProcessor;
import org.prelle.mudevents.PipeEvent;
import org.prelle.mudevents.ansi.ANSIEvent;

/**
 * Converts in-band MUD Sound Protocol (MSP) triggers like
 * <code>!!SOUND(thunder.wav V=80 L=1)</code> or <code>!!MUSIC(Off)</code>
 * into {@link PlayMediaEvent} and {@link StopMediaEvent}.
 * <p>
 * Works on the {@link ANSIEvent}s emitted by the ANSI layer: triggers are
 * removed from the printable text, also when they are split over several
 * received packets. A trigger that is the only content of a line also
 * removes the line ending, so no empty lines remain.
 *
 * @see <a href="https://www.zuggsoft.com/zmud/msp.htm">MSP specification</a>
 */
public class MSPProcessor implements MUDEventProcessor {

	private final static Logger logger = System.getLogger("mud.client.msp");

	private static final String SOUND_START = "!!SOUND(";
	private static final String MUSIC_START = "!!MUSIC(";
	/** Give up waiting for the closing bracket after this many characters */
	private static final int MAX_TRIGGER_LENGTH = 1024;

	private static final Pattern PARAMETER = Pattern.compile("(?i)\\b([VLPCTU])\\s*=\\s*('[^']*'|\"[^\"]*\"|\\S+)");

	/** Text that may be the start of a trigger, waiting for more data */
	private final StringBuilder pending = new StringBuilder();
	/** TRUE if anything else than a trigger has been printed in the current line */
	private boolean lineHasText;
	/** TRUE if the current line consisted only of triggers so far */
	private boolean lineHasTrigger;
	/** Default URL, set with "!!SOUND(Off U=...)" */
	private String defaultURL;

	//-------------------------------------------------------------------
	@Override
	public String getName() {
		return "MSP";
	}

	//-------------------------------------------------------------------
	public String getDefaultURL() {
		return defaultURL;
	}

	//-------------------------------------------------------------------
	@Override
	public List<PipeEvent> onReceiveFromRemote(PipeEvent event) {
		if (!(event instanceof ANSIEvent ansi)) {
			return List.of(event);
		}
		if (ansi.getFragment() instanceof PrintableFragment printable) {
			return processText(printable.getText());
		}

		List<PipeEvent> result = new ArrayList<>(2);
		// Anything not printable ends a potential trigger
		flushPending(result);
		if (ansi.getFragment() instanceof C0Fragment c0) {
			C0Code code = c0.getCode();
			if (code == C0Code.CR || code == C0Code.LF) {
				boolean swallow = lineHasTrigger && !lineHasText;
				if (code == C0Code.LF) {
					lineHasText = false;
					lineHasTrigger = false;
				}
				if (swallow) {
					return result;
				}
			}
		}
		result.add(event);
		return result;
	}

	//-------------------------------------------------------------------
	private void flushPending(List<PipeEvent> result) {
		if (pending.isEmpty())
			return;
		emitText(pending.toString(), result);
		pending.setLength(0);
	}

	//-------------------------------------------------------------------
	private void emitText(String text, List<PipeEvent> result) {
		if (text.isEmpty())
			return;
		lineHasText = true;
		result.add(new ANSIEvent(new PrintableFragment(text)));
	}

	//-------------------------------------------------------------------
	List<PipeEvent> processText(String received) {
		String text = pending.toString() + received;
		pending.setLength(0);
		List<PipeEvent> result = new ArrayList<>();

		int pos = 0;
		while (pos < text.length()) {
			int start = indexOfTrigger(text, pos);
			if (start < 0) {
				// No trigger - but the end might be the beginning of one
				int keep = partialTriggerAtEnd(text, pos);
				emitText(text.substring(pos, text.length() - keep), result);
				pending.append(text, text.length() - keep, text.length());
				break;
			}
			emitText(text.substring(pos, start), result);
			int end = text.indexOf(')', start + SOUND_START.length());
			if (end < 0) {
				// Trigger not complete yet
				if (text.length() - start > MAX_TRIGGER_LENGTH) {
					logger.log(Level.WARNING, "Unterminated MSP trigger - treat as text");
					emitText(text.substring(start), result);
				} else {
					pending.append(text, start, text.length());
				}
				break;
			}
			String trigger = text.substring(start, end + 1);
			lineHasTrigger = true;
			PipeEvent media = convert(trigger);
			if (media != null) {
				result.add(media);
			}
			pos = end + 1;
		}
		return result;
	}

	//-------------------------------------------------------------------
	private static int indexOfTrigger(String text, int from) {
		int sound = text.indexOf(SOUND_START, from);
		int music = text.indexOf(MUSIC_START, from);
		if (sound < 0) return music;
		if (music < 0) return sound;
		return Math.min(sound, music);
	}

	//-------------------------------------------------------------------
	/**
	 * @return Number of characters at the end of the text that are the
	 *    beginning of a trigger
	 */
	private static int partialTriggerAtEnd(String text, int from) {
		int max = Math.min(SOUND_START.length() - 1, text.length() - from);
		for (int len = max; len > 0; len--) {
			String tail = text.substring(text.length() - len);
			if (SOUND_START.startsWith(tail) || MUSIC_START.startsWith(tail)) {
				return len;
			}
		}
		return 0;
	}

	//-------------------------------------------------------------------
	/**
	 * Convert a complete trigger like <code>!!SOUND(thunder.wav V=80)</code>
	 * into a media event.
	 */
	PipeEvent convert(String trigger) {
		logger.log(Level.DEBUG, "MSP trigger: {0}", trigger);
		MediaType type = trigger.startsWith(MUSIC_START) ? MediaType.MUSIC : MediaType.SOUND;
		String data = trigger.substring(SOUND_START.length(), trigger.length() - 1);
		PlayMediaEvent play = parse(type, data, defaultURL);
		if (play.name() == null || play.name().isEmpty()) {
			logger.log(Level.WARNING, "MSP trigger without file name: {0}", trigger);
			return null;
		}
		if ("off".equalsIgnoreCase(play.name())) {
			if (play.url() != null) {
				defaultURL = play.url();
				logger.log(Level.INFO, "MSP default URL is now {0}", defaultURL);
			}
			return StopMediaEvent.all(type);
		}
		return play;
	}

	//-------------------------------------------------------------------
	/**
	 * Parse the content of an MSP trigger like
	 * <code>audio/01_Ultima_Theme.mp3 V=75 L=-1 C=1 U=http://example.org:4080</code>
	 *
	 * @param type       SOUND or MUSIC, depending on the trigger
	 * @param data       Content between the brackets
	 * @param defaultURL URL to use when the trigger has no U parameter
	 */
	public static PlayMediaEvent parse(MediaType type, String data, String defaultURL) {
		String name = null;
		int volume = 100;
		int loops = 1;
		int priority = PlayMediaEvent.DEFAULT_PRIORITY;
		// Per MSP, music continues by default, sounds have no C parameter
		boolean cont = (type == MediaType.MUSIC);
		String tag = null;
		String url = null;

		String line = (data != null) ? data.trim() : "";
		String paramString = "";
		if (!line.isEmpty()) {
			if (line.startsWith("'") || line.startsWith("\"")) {
				char quote = line.charAt(0);
				int endQuote = line.indexOf(quote, 1);
				if (endQuote != -1) {
					name = line.substring(1, endQuote);
					paramString = line.substring(endQuote + 1).trim();
				} else {
					name = line.substring(1).trim();
				}
			} else {
				int firstSpace = -1;
				for (int i = 0; i < line.length(); i++) {
					if (Character.isWhitespace(line.charAt(i))) {
						firstSpace = i;
						break;
					}
				}
				if (firstSpace != -1) {
					name = line.substring(0, firstSpace);
					paramString = line.substring(firstSpace + 1).trim();
				} else {
					name = line;
				}
			}
		}

		Matcher matcher = PARAMETER.matcher(paramString);
		while (matcher.find()) {
			String val = unquote(matcher.group(2));
			try {
				switch (Character.toUpperCase(matcher.group(1).charAt(0))) {
				case 'V' -> volume = Integer.parseInt(val);
				case 'L' -> loops = Integer.parseInt(val);
				case 'P' -> priority = Integer.parseInt(val);
				case 'C' -> cont = "1".equals(val) || "true".equalsIgnoreCase(val) || "yes".equalsIgnoreCase(val);
				case 'T' -> tag = val;
				case 'U' -> url = val;
				}
			} catch (NumberFormatException e) {
				logger.log(Level.WARNING, "Invalid number in MSP parameter {0}: {1}", matcher.group(1), val);
			}
		}

		return new PlayMediaEvent(name, (url != null) ? url : defaultURL, type, volume, loops, priority, cont, null, tag);
	}

	//-------------------------------------------------------------------
	private static String unquote(String val) {
		if (val.length() >= 2
				&& ((val.startsWith("'") && val.endsWith("'")) || (val.startsWith("\"") && val.endsWith("\"")))) {
			return val.substring(1, val.length() - 1);
		}
		return val;
	}

}
