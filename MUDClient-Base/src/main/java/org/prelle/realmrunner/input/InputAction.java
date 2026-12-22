package org.prelle.realmrunner.input;

/**
 * Abstract input actions shared between keyboard, Steam Input, and gamepad shells.
 */
public enum InputAction {
	// Movement
	MOVE_N("n"),
	MOVE_S("s"),
	MOVE_W("w"),
	MOVE_E("e"),
	MOVE_NW("nw"),
	MOVE_NE("ne"),
	MOVE_SW("sw"),
	MOVE_SE("se"),
	MOVE_UP("up"),
	MOVE_DOWN("down"),
	MOVE_IN("in"),
	MOVE_OUT("out"),
	LOOK("look"),

	// Raw VT100/ANSI cursor keys (left analog stick)
	CURSOR_UP(null),
	CURSOR_DOWN(null),
	CURSOR_LEFT(null),
	CURSOR_RIGHT(null),

	// Quick-action bar selection (right analog stick)
	QUICK_PREV(null),
	QUICK_NEXT(null),

	// UI / Navigation
	FOCUS_PREV_PANEL(null),
	FOCUS_NEXT_PANEL(null),
	TAB_PREV(null),
	TAB_NEXT(null),
	SCROLL_UP(null),
	SCROLL_DOWN(null),
	ZOOM_IN(null),
	ZOOM_OUT(null),
	TOGGLE_MAP(null),
	OPEN_QUICK_MENU(null),
	OPEN_SETTINGS(null),
	OPEN_KEYBOARD(null),
	CONFIRM(null),
	CANCEL(null);

	private final String defaultCommand;

	InputAction(String defaultCommand) {
		this.defaultCommand = defaultCommand;
	}

	/**
	 * @return {@code true} if this action dispatches a MUD command by default
	 */
	public boolean isMovementOrCommand() {
		return defaultCommand != null;
	}

	/**
	 * @return default command string (e.g. {@code "n"}, {@code "look"}), or {@code null} for pure UI actions
	 */
	public String getDefaultCommand() {
		return defaultCommand;
	}
}
