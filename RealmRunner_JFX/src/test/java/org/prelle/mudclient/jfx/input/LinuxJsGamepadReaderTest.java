package org.prelle.mudclient.jfx.input;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Test;
import org.prelle.realmrunner.input.InputAction;

class LinuxJsGamepadReaderTest {

	@Test
	void mapsStandardSteamDeckAndXboxButtons() {
		LinuxJsGamepadReader reader = new LinuxJsGamepadReader(Path.of("/dev/null"), _ -> {}, 350L, () -> 1000L);

		// Ignore init events
		assertTrue(reader.handleEvent(LinuxJsGamepadReader.JS_EVENT_BUTTON | LinuxJsGamepadReader.JS_EVENT_INIT, 0, (short) 1).isEmpty());
		// Ignore button release
		assertTrue(reader.handleEvent(LinuxJsGamepadReader.JS_EVENT_BUTTON, 0, (short) 0).isEmpty());

		assertEquals(InputAction.CONFIRM, reader.handleEvent(LinuxJsGamepadReader.JS_EVENT_BUTTON, 0, (short) 1).orElseThrow());
		assertEquals(InputAction.CANCEL, reader.handleEvent(LinuxJsGamepadReader.JS_EVENT_BUTTON, 1, (short) 1).orElseThrow());
		assertEquals(InputAction.OPEN_KEYBOARD, reader.handleEvent(LinuxJsGamepadReader.JS_EVENT_BUTTON, 2, (short) 1).orElseThrow());
		assertEquals(InputAction.OPEN_QUICK_MENU, reader.handleEvent(LinuxJsGamepadReader.JS_EVENT_BUTTON, 3, (short) 1).orElseThrow());
		assertEquals(InputAction.FOCUS_PREV_PANEL, reader.handleEvent(LinuxJsGamepadReader.JS_EVENT_BUTTON, 4, (short) 1).orElseThrow());
		assertEquals(InputAction.FOCUS_NEXT_PANEL, reader.handleEvent(LinuxJsGamepadReader.JS_EVENT_BUTTON, 5, (short) 1).orElseThrow());
		assertEquals(InputAction.TOGGLE_MAP, reader.handleEvent(LinuxJsGamepadReader.JS_EVENT_BUTTON, 6, (short) 1).orElseThrow());
		assertEquals(InputAction.OPEN_SETTINGS, reader.handleEvent(LinuxJsGamepadReader.JS_EVENT_BUTTON, 7, (short) 1).orElseThrow());
	}

	@Test
	void appliesDeadzoneAndRepeatDelayToStickAndDpad() {
		AtomicLong now = new AtomicLong(1000L);
		LinuxJsGamepadReader reader = new LinuxJsGamepadReader(Path.of("/dev/null"), _ -> {}, 350L, now::get);

		// Below deadzone -> ignored
		assertTrue(reader.handleEvent(LinuxJsGamepadReader.JS_EVENT_AXIS, 1, (short) -10000).isEmpty());

		// Push left stick up -> CURSOR_UP
		assertEquals(InputAction.CURSOR_UP, reader.handleEvent(LinuxJsGamepadReader.JS_EVENT_AXIS, 1, (short) -32000).orElseThrow());

		// Same direction within repeat window -> suppressed
		now.set(1200L);
		assertTrue(reader.handleEvent(LinuxJsGamepadReader.JS_EVENT_AXIS, 1, (short) -32000).isEmpty());

		// After repeat delay -> repeats
		now.set(1400L);
		assertEquals(InputAction.CURSOR_UP, reader.handleEvent(LinuxJsGamepadReader.JS_EVENT_AXIS, 1, (short) -32000).orElseThrow());

		// Release left stick
		assertTrue(reader.handleEvent(LinuxJsGamepadReader.JS_EVENT_AXIS, 1, (short) 0).isEmpty());

		// Right stick right -> QUICK_NEXT, left -> QUICK_PREV
		assertEquals(InputAction.QUICK_NEXT, reader.handleEvent(LinuxJsGamepadReader.JS_EVENT_AXIS, 3, (short) 32000).orElseThrow());
		assertEquals(InputAction.QUICK_PREV, reader.handleEvent(LinuxJsGamepadReader.JS_EVENT_AXIS, 3, (short) -32000).orElseThrow());

		// D-pad right -> MOVE_E (room movement)
		assertEquals(InputAction.MOVE_E, reader.handleEvent(LinuxJsGamepadReader.JS_EVENT_AXIS, 6, (short) 32767).orElseThrow());
	}
}
