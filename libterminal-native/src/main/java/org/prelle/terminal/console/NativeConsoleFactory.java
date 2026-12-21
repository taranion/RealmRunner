package org.prelle.terminal.console;

import java.util.Locale;

import org.prelle.terminal.TerminalEmulator;

/**
 * Creates the native {@link TerminalEmulator} matching the current operating system.
 */
public final class NativeConsoleFactory {

	private NativeConsoleFactory() {
	}

	public static TerminalEmulator create() {
		String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
		if (os.contains("win")) {
			return new WindowsConsoleFFM();
		}
		return new UnixConsoleFFM();
	}
}
