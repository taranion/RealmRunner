package org.prelle.realmrunner.input;

/**
 * Controls how directional input (e.g. from a Steam Deck joystick or D-pad) is sent to the server.
 */
public enum SessionInputMode {
	/** Automatically switch based on negotiated Telnet options ({@code ECHO}, {@code SGA}, {@code LINEMODE}). */
	AUTO,
	/** Always send line-oriented movement commands (e.g. {@code n}, {@code s}, {@code up}). */
	LINE,
	/** Always send raw ANSI cursor escape sequences (e.g. {@code ESC [ A}) for character-at-a-time games. */
	CHARACTER
}
