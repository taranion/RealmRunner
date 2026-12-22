package org.prelle.realmrunner.platform;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Deterministically determines whether RealmRunner should launch with the
 * {@link UIMode#DESKTOP} or {@link UIMode#GAMEPAD} shell.
 *
 * <p>Priority order:
 * <ol>
 *   <li>Explicit CLI flag ({@code --ui-mode=desktop|gamepad|auto}, {@code --deck}, {@code --bigpicture})</li>
 *   <li>Configured user preference ({@code MainConfig.uiMode})</li>
 *   <li>Optional {@link PlatformIntegration} ({@code isSteamDeck()} / {@code isBigPictureMode()})</li>
 *   <li>Environment variable heuristic ({@code SteamDeck=1}, {@code SteamTenfoot=1},
 *       {@code SteamGamepadUI=1}, {@code gamescope} desktop/session)</li>
 *   <li>Fallback: {@link UIMode#DESKTOP}</li>
 * </ol>
 */
public final class RuntimeEnvironmentDetector {

	private RuntimeEnvironmentDetector() {
	}

	/**
	 * Resolves the effective UI mode using the process environment.
	 */
	public static UIMode detect(List<String> cliArgs, UIMode configuredMode, PlatformIntegration platform) {
		return detect(cliArgs, configuredMode, platform, System.getenv());
	}

	/**
	 * Resolves the effective UI mode using an explicit environment map (useful for unit tests).
	 * Always returns either {@link UIMode#DESKTOP} or {@link UIMode#GAMEPAD}.
	 */
	public static UIMode detect(
			List<String> cliArgs,
			UIMode configuredMode,
			PlatformIntegration platform,
			Map<String, String> env) {

		// 1. CLI flags
		UIMode cliMode = parseCliArgs(cliArgs);
		if (cliMode == UIMode.DESKTOP || cliMode == UIMode.GAMEPAD) {
			return cliMode;
		}

		// 2. Explicit user config (unless CLI forced AUTO)
		if (cliMode != UIMode.AUTO && (configuredMode == UIMode.DESKTOP || configuredMode == UIMode.GAMEPAD)) {
			return configuredMode;
		}

		// 3. Optional platform SDK (e.g. Steamworks)
		if (platform != null && platform.isAvailable()
				&& (platform.isSteamDeck() || platform.isBigPictureMode())) {
			return UIMode.GAMEPAD;
		}

		// 4. Environment variable heuristics
		if (isGamepadEnvironment(env)) {
			return UIMode.GAMEPAD;
		}

		// 5. Fallback
		return UIMode.DESKTOP;
	}

	static UIMode parseCliArgs(List<String> cliArgs) {
		if (cliArgs == null || cliArgs.isEmpty()) {
			return null;
		}
		UIMode result = null;
		for (int i = 0; i < cliArgs.size(); i++) {
			String arg = cliArgs.get(i);
			if (arg == null) {
				continue;
			}
			String normalized = arg.trim().toLowerCase(Locale.ROOT);
			if (normalized.equals("--deck") || normalized.equals("--bigpicture") || normalized.equals("--gamepad")) {
				result = UIMode.GAMEPAD;
			} else if (normalized.equals("--desktop")) {
				result = UIMode.DESKTOP;
			} else if (normalized.startsWith("--ui-mode=")) {
				UIMode parsed = UIMode.parse(arg.substring("--ui-mode=".length()));
				if (parsed != null) {
					result = parsed;
				}
			} else if (normalized.equals("--ui-mode") && i + 1 < cliArgs.size()) {
				UIMode parsed = UIMode.parse(cliArgs.get(i + 1));
				if (parsed != null) {
					result = parsed;
					i++;
				}
			}
		}
		return result;
	}

	static boolean isGamepadEnvironment(Map<String, String> env) {
		if (env == null || env.isEmpty()) {
			return false;
		}
		if (isFlagTrue(env.get("SteamDeck"))
				|| isFlagTrue(env.get("SteamTenfoot"))
				|| isFlagTrue(env.get("SteamGamepadUI"))) {
			return true;
		}
		return containsGamescope(env.get("XDG_CURRENT_DESKTOP"))
				|| containsGamescope(env.get("XDG_SESSION_DESKTOP"))
				|| containsGamescope(env.get("DESKTOP_SESSION"));
	}

	private static boolean isFlagTrue(String value) {
		if (value == null) {
			return false;
		}
		String trimmed = value.trim();
		return "1".equals(trimmed) || "true".equalsIgnoreCase(trimmed);
	}

	private static boolean containsGamescope(String value) {
		return value != null && value.toLowerCase(Locale.ROOT).contains("gamescope");
	}
}
