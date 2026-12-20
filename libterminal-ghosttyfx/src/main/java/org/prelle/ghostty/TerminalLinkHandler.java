package org.prelle.ghostty;

/**
 * Receives what the user does with OSC 8 hyperlinks in a
 * {@link GhosttyTerminalView}. All methods are called on the FX thread.
 * Coordinates are screen coordinates of the mouse pointer, e.g. to show
 * a popup there.
 */
public interface TerminalLinkHandler {

	//-------------------------------------------------------------------
	/**
	 * The user clicked a hyperlink
	 *
	 * @param uri The URI of the OSC 8 sequence
	 */
	public void linkActivated(String uri, double screenX, double screenY);

	//-------------------------------------------------------------------
	/**
	 * The user right-clicked a hyperlink
	 *
	 * @param uri The URI of the OSC 8 sequence
	 */
	public void linkMenuRequested(String uri, double screenX, double screenY);

	//-------------------------------------------------------------------
	/**
	 * The mouse pointer moved onto a hyperlink, or left it
	 *
	 * @param uri The URI of the OSC 8 sequence - NULL if the pointer left the link
	 */
	public void linkHovered(String uri, double screenX, double screenY);

}
