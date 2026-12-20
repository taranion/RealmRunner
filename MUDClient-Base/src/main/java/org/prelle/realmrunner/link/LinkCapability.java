package org.prelle.realmrunner.link;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Extensions of the Mudlet OSC 8 hyperlink standard a client may support.
 * Each one is reported to the server as a telnet NEW-ENVIRON user variable
 * with the value "1" (supported) or "0" (not supported or turned off).
 * A server must not send a scheme or configuration member unless the
 * client reports its variable as "1".
 *
 * @see <a href="https://wiki.mudlet.org/w/Standards:OSC_8_Hyperlinks">OSC 8 Hyperlinks</a>
 */
public enum LinkCapability {

	/** Links to web and mail addresses and to other games */
	HYPERLINKS("OSC_HYPERLINKS"),
	/** The send: scheme */
	SEND("OSC_HYPERLINKS_SEND"),
	/** The prompt: scheme */
	PROMPT("OSC_HYPERLINKS_PROMPT"),
	/** The gmcp: scheme */
	GMCP("OSC_HYPERLINKS_GMCP"),
	/** The local: scheme */
	LOCAL("OSC_HYPERLINKS_LOCAL"),
	/** Style properties */
	STYLE_BASIC("OSC_HYPERLINKS_STYLE_BASIC"),
	/** States, such as hover and visited */
	STYLE_STATES("OSC_HYPERLINKS_STYLE_STATES"),
	/** Tooltips */
	TOOLTIP("OSC_HYPERLINKS_TOOLTIP"),
	/** Menus and menu titles */
	MENU("OSC_HYPERLINKS_MENU"),
	/** Visibility */
	VISIBILITY("OSC_HYPERLINKS_VISIBILITY"),
	/** Spoilers */
	SPOILER("OSC_HYPERLINKS_SPOILER"),
	/** Disabled links */
	DISABLED("OSC_HYPERLINKS_DISABLED"),
	/** Selection */
	SELECTION("OSC_HYPERLINKS_SELECTION"),
	/** Short names */
	COMPACT("OSC_HYPERLINKS_COMPACT"),
	/** Presets */
	PRESETS("OSC_HYPERLINKS_PRESETS");

	/** What the JavaFX link controller implements */
	public static final Set<LinkCapability> IMPLEMENTED = Set.of(HYPERLINKS, SEND, PROMPT, LOCAL, TOOLTIP, MENU);

	/** Common prefix of all variables */
	public static final String PREFIX = "OSC_HYPERLINKS";

	private final String variable;

	//-------------------------------------------------------------------
	private LinkCapability(String variable) {
		this.variable = variable;
	}

	//-------------------------------------------------------------------
	/**
	 * @return Name of the NEW-ENVIRON user variable
	 */
	public String variable() {
		return variable;
	}

	//-------------------------------------------------------------------
	/**
	 * @return TRUE if the NEW-ENVIRON variable belongs to the standard
	 */
	public static boolean isLinkVariable(String name) {
		return name != null && name.startsWith(PREFIX);
	}

	//-------------------------------------------------------------------
	/**
	 * Build the NEW-ENVIRON user variables for a set of supported features:
	 * every variable of the standard, "1" if supported, "0" if not.
	 */
	public static Map<String, String> toVariables(Set<LinkCapability> supported) {
		Map<String, String> ret = new LinkedHashMap<>();
		for (LinkCapability cap : values()) {
			ret.put(cap.variable, supported.contains(cap) ? "1" : "0");
		}
		return ret;
	}

}
