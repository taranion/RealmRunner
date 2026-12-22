package org.prelle.mudclient.jfx.input;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Test;
import org.prelle.realmrunner.input.InputAction;
import org.prelle.realmrunner.network.Config;
import org.prelle.realmrunner.network.MainConfig;

import javafx.scene.input.KeyCode;

class InputActionDispatcherTest {

	@Test
	void mapsNumpadMovementAndAppliesRepeatDelay() {
		AtomicLong now = new AtomicLong(1000L);
		InputActionDispatcher dispatcher = new InputActionDispatcher(350L, now::get);

		assertEquals(InputAction.MOVE_N, dispatcher.mapKey(KeyCode.NUMPAD8, false, false, false).orElseThrow());
		// Within 350ms repeat window -> suppressed
		now.set(1200L);
		assertTrue(dispatcher.mapKey(KeyCode.NUMPAD8, false, false, false).isEmpty());
		// Different direction is allowed immediately
		assertEquals(InputAction.MOVE_E, dispatcher.mapKey(KeyCode.NUMPAD6, false, false, false).orElseThrow());
		// After 350ms -> allowed again
		now.set(1400L);
		assertEquals(InputAction.MOVE_N, dispatcher.mapKey(KeyCode.NUMPAD8, false, false, false).orElseThrow());
	}

	@Test
	void mapsUiNavigationShortcuts() {
		InputActionDispatcher dispatcher = new InputActionDispatcher();
		assertEquals(InputAction.TAB_NEXT, dispatcher.mapKey(KeyCode.TAB, true, false, false).orElseThrow());
		assertEquals(InputAction.TAB_PREV, dispatcher.mapKey(KeyCode.TAB, true, false, true).orElseThrow());
		assertEquals(InputAction.FOCUS_PREV_PANEL, dispatcher.mapKey(KeyCode.LEFT, true, false, false).orElseThrow());
		assertEquals(InputAction.FOCUS_NEXT_PANEL, dispatcher.mapKey(KeyCode.RIGHT, true, false, false).orElseThrow());
		assertEquals(InputAction.OPEN_SETTINGS, dispatcher.mapKey(KeyCode.F10, false, false, false).orElseThrow());
		assertEquals(InputAction.OPEN_QUICK_MENU, dispatcher.mapKey(KeyCode.F9, false, false, false).orElseThrow());
		assertEquals(InputAction.CANCEL, dispatcher.mapKey(KeyCode.ESCAPE, false, false, false).orElseThrow());
	}

	@Test
	void resolvesCommandWithWorldThenGlobalThenDefaultPrecedence() {
		MainConfig main = new MainConfig();
		main.setDirectionCommands(Map.of("MOVE_N", "north", "LOOK", "l"));

		Config world = new Config();
		world.setDirectionCommands(Map.of("MOVE_N", "nord"));

		assertEquals("nord", InputActionDispatcher.resolveCommand(InputAction.MOVE_N, world, main));
		assertEquals("l", InputActionDispatcher.resolveCommand(InputAction.LOOK, world, main));
		assertEquals("e", InputActionDispatcher.resolveCommand(InputAction.MOVE_E, world, main));
	}

	@Test
	void mapsCardinalDirectionsToCursorEscapeSequences() {
		org.junit.jupiter.api.Assertions.assertArrayEquals(
				new byte[] { 0x1B, '[', 'A' },
				InputActionDispatcher.toCursorEscapeSequence(InputAction.MOVE_N));
		org.junit.jupiter.api.Assertions.assertArrayEquals(
				new byte[] { 0x1B, '[', 'B' },
				InputActionDispatcher.toCursorEscapeSequence(InputAction.MOVE_S));
		org.junit.jupiter.api.Assertions.assertArrayEquals(
				new byte[] { 0x1B, '[', 'C' },
				InputActionDispatcher.toCursorEscapeSequence(InputAction.MOVE_E));
		org.junit.jupiter.api.Assertions.assertArrayEquals(
				new byte[] { 0x1B, '[', 'D' },
				InputActionDispatcher.toCursorEscapeSequence(InputAction.MOVE_W));
		org.junit.jupiter.api.Assertions.assertNull(
				InputActionDispatcher.toCursorEscapeSequence(InputAction.MOVE_NW));
	}

	@Test
	void mapsArrowKeysAndWasdRespectingTextInputFocus() {
		InputActionDispatcher dispatcher = new InputActionDispatcher(0L, () -> 1000L);
		// Arrow keys always map to movement in a session
		assertEquals(InputAction.MOVE_N, dispatcher.mapKey(KeyCode.UP, false, false, false, true).orElseThrow());
		assertEquals(InputAction.MOVE_S, dispatcher.mapKey(KeyCode.DOWN, false, false, false, true).orElseThrow());
		assertEquals(InputAction.MOVE_W, dispatcher.mapKey(KeyCode.LEFT, false, false, false, true).orElseThrow());
		assertEquals(InputAction.MOVE_E, dispatcher.mapKey(KeyCode.RIGHT, false, false, false, true).orElseThrow());

		// WASD maps to movement only when NOT typing in a text field
		assertEquals(InputAction.MOVE_N, dispatcher.mapKey(KeyCode.W, false, false, false, false).orElseThrow());
		assertEquals(InputAction.MOVE_S, dispatcher.mapKey(KeyCode.S, false, false, false, false).orElseThrow());
		assertTrue(dispatcher.mapKey(KeyCode.S, false, false, false, true).isEmpty());
		assertTrue(dispatcher.mapKey(KeyCode.W, false, false, false, true).isEmpty());
	}
}
