package org.prelle.realmrunner.mxp;

import java.util.List;

import org.prelle.mudevents.PipeEvent;

/**
 * A complete MXP link (<code>&lt;SEND&gt;</code> or <code>&lt;A&gt;</code>)
 * that the server sent. The linked text itself remains part of the normal
 * text output; this event tells the user interface what the text links to.
 * <p>
 * The event is emitted once the closing tag has been received.
 *
 * @param type   Command to send to the MUD or URL to open
 * @param href   Command(s) or URL. For {@link Type#SEND} several commands
 *               may be separated by <code>|</code> (popup menu).
 *               If the server did not send an href, this is the linked text.
 * @param hint   Tooltip. For a menu the first entry is the tooltip,
 *               the following ones are the menu labels. May be <code>null</code>.
 * @param prompt TRUE if the command should be put into the input line
 *               instead of being sent directly
 * @param text   The text the link is attached to
 */
public record MXPLinkEvent(
		Type type,
		String href,
		String hint,
		boolean prompt,
		String text
		) implements PipeEvent {

	public enum Type {
		/** &lt;SEND&gt;: send a command to the MUD */
		SEND,
		/** &lt;A&gt;: open an URL */
		LINK
	}

	//-------------------------------------------------------------------
	/**
	 * @return The commands of a SEND link - more than one for a popup menu
	 */
	public List<String> commands() {
		if (href == null || href.isEmpty())
			return List.of();
		return List.of(href.split("\\|"));
	}

}
