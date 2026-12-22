package org.prelle.mudclient.jfx.input;

import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.LongSupplier;

import org.prelle.realmrunner.input.InputAction;
import org.prelle.realmrunner.network.Config;
import org.prelle.realmrunner.network.MainConfig;

import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;

/**
 * Maps {@link KeyEvent}s to {@link InputAction}s with configurable repeat-delay
 * protection for movement actions and per-world command overrides.
 */
public class InputActionDispatcher {

	public static final long DEFAULT_MOVEMENT_REPEAT_DELAY_MS = 350L;

	private final Map<KeyCode, InputAction> keyBindings = new EnumMap<>(KeyCode.class);
	private final Map<InputAction, Long> lastMovementDispatch = new EnumMap<>(InputAction.class);
	private final long movementRepeatDelayMs;
	private final LongSupplier clockMs;

	public InputActionDispatcher() {
		this(DEFAULT_MOVEMENT_REPEAT_DELAY_MS, System::currentTimeMillis);
	}

	public InputActionDispatcher(long movementRepeatDelayMs, LongSupplier clockMs) {
		this.movementRepeatDelayMs = Math.max(0L, movementRepeatDelayMs);
		this.clockMs = (clockMs != null) ? clockMs : System::currentTimeMillis;
		installDefaultBindings();
	}

	private void installDefaultBindings() {
		// Numpad 8-direction movement + look
		keyBindings.put(KeyCode.NUMPAD8, InputAction.MOVE_N);
		keyBindings.put(KeyCode.NUMPAD2, InputAction.MOVE_S);
		keyBindings.put(KeyCode.NUMPAD4, InputAction.MOVE_W);
		keyBindings.put(KeyCode.NUMPAD6, InputAction.MOVE_E);
		keyBindings.put(KeyCode.NUMPAD7, InputAction.MOVE_NW);
		keyBindings.put(KeyCode.NUMPAD9, InputAction.MOVE_NE);
		keyBindings.put(KeyCode.NUMPAD1, InputAction.MOVE_SW);
		keyBindings.put(KeyCode.NUMPAD3, InputAction.MOVE_SE);
		keyBindings.put(KeyCode.NUMPAD5, InputAction.LOOK);
		keyBindings.put(KeyCode.PAGE_UP, InputAction.MOVE_UP);
		keyBindings.put(KeyCode.PAGE_DOWN, InputAction.MOVE_DOWN);

		// Gamepad-friendly UI shortcuts
		keyBindings.put(KeyCode.F10, InputAction.OPEN_SETTINGS);
		keyBindings.put(KeyCode.ESCAPE, InputAction.CANCEL);
		keyBindings.put(KeyCode.F9, InputAction.OPEN_QUICK_MENU);
		keyBindings.put(KeyCode.F8, InputAction.TOGGLE_MAP);
	}

	public void bind(KeyCode key, InputAction action) {
		if (key == null) {
			return;
		}
		if (action == null) {
			keyBindings.remove(key);
		} else {
			keyBindings.put(key, action);
		}
	}

	/**
	 * Resolves a {@link KeyEvent} to an {@link InputAction}, applying repeat-delay
	 * throttling to movement commands.
	 */
	public Optional<InputAction> mapEvent(KeyEvent event) {
		return mapEvent(event, false);
	}

	/**
	 * Resolves a {@link KeyEvent} to an {@link InputAction}.
	 *
	 * @param typingInTextInput {@code true} when a text input control has focus, so plain
	 *                          {@code W/A/S/D} keys remain available for typing
	 */
	public Optional<InputAction> mapEvent(KeyEvent event, boolean typingInTextInput) {
		if (event == null) {
			return Optional.empty();
		}
		return mapKey(event.getCode(), event.isControlDown(), event.isAltDown(), event.isShiftDown(), typingInTextInput);
	}

	/**
	 * Resolves a raw key code + modifiers to an {@link InputAction}.
	 */
	public Optional<InputAction> mapKey(KeyCode code, boolean ctrl, boolean alt, boolean shift) {
		return mapKey(code, ctrl, alt, shift, false);
	}

	/**
	 * Resolves a raw key code + modifiers to an {@link InputAction}.
	 */
	public Optional<InputAction> mapKey(KeyCode code, boolean ctrl, boolean alt, boolean shift, boolean typingInTextInput) {
		if (code == null || alt) {
			return Optional.empty();
		}
		if (ctrl && code == KeyCode.TAB) {
			return Optional.of(shift ? InputAction.TAB_PREV : InputAction.TAB_NEXT);
		}
		if (ctrl && code == KeyCode.LEFT) {
			return Optional.of(InputAction.FOCUS_PREV_PANEL);
		}
		if (ctrl && code == KeyCode.RIGHT) {
			return Optional.of(InputAction.FOCUS_NEXT_PANEL);
		}

		InputAction action = keyBindings.get(code);
		if (action == null && !ctrl) {
			action = switch (code) {
				case UP -> InputAction.MOVE_N;
				case DOWN -> InputAction.MOVE_S;
				case LEFT -> InputAction.MOVE_W;
				case RIGHT -> InputAction.MOVE_E;
				case W -> typingInTextInput ? null : InputAction.MOVE_N;
				case S -> typingInTextInput ? null : InputAction.MOVE_S;
				case A -> typingInTextInput ? null : InputAction.MOVE_W;
				case D -> typingInTextInput ? null : InputAction.MOVE_E;
				default -> null;
			};
		}
		if (action == null) {
			return Optional.empty();
		}
		if (action.isMovementOrCommand() && !allowMovementNow(action)) {
			return Optional.empty();
		}
		return Optional.of(action);
	}

	private boolean allowMovementNow(InputAction action) {
		long now = clockMs.getAsLong();
		Long previous = lastMovementDispatch.get(action);
		if (previous != null && (now - previous) < movementRepeatDelayMs) {
			return false;
		}
		lastMovementDispatch.put(action, now);
		return true;
	}

	/**
	 * Resolves the MUD command string for a movement/command action using
	 * world override → global override → default command.
	 */
	public static String resolveCommand(InputAction action, Config worldConfig, MainConfig mainConfig) {
		if (action == null) {
			return null;
		}
		String key = action.name();
		if (worldConfig != null && worldConfig.getDirectionCommands() != null) {
			String override = worldConfig.getDirectionCommands().get(key);
			if (override != null && !override.isBlank()) {
				return override.trim();
			}
		}
		if (mainConfig != null && mainConfig.getDirectionCommands() != null) {
			String override = mainConfig.getDirectionCommands().get(key);
			if (override != null && !override.isBlank()) {
				return override.trim();
			}
		}
		return action.getDefaultCommand();
	}

	/**
	 * Maps cardinal movement actions to standard VT100/ANSI cursor escape sequences
	 * for character-at-a-time games. Returns {@code null} for non-cardinal actions.
	 */
	public static byte[] toCursorEscapeSequence(InputAction action) {
		if (action == null) {
			return null;
		}
		return switch (action) {
			case CURSOR_UP, MOVE_N -> new byte[] { 0x1B, '[', 'A' };    // Up
			case CURSOR_DOWN, MOVE_S -> new byte[] { 0x1B, '[', 'B' };  // Down
			case CURSOR_RIGHT, MOVE_E -> new byte[] { 0x1B, '[', 'C' }; // Right
			case CURSOR_LEFT, MOVE_W -> new byte[] { 0x1B, '[', 'D' };  // Left
			default -> null;
		};
	}
}
