package org.prelle.realmrunner.platform;

/**
 * Selects which outer UI shell RealmRunner uses at startup.
 * {@link #AUTO} delegates the choice to {@link RuntimeEnvironmentDetector}.
 */
public enum UIMode {
	AUTO,
	DESKTOP,
	GAMEPAD;

	/**
	 * Parses a CLI or config value leniently.
	 *
	 * @param value raw string (e.g. {@code "auto"}, {@code "desktop"}, {@code "gamepad"})
	 * @return matching {@link UIMode}, or {@code null} if blank/unknown
	 */
	public static UIMode parse(String value) {
		if (value == null || value.isBlank()) {
			return null;
		}
		return switch (value.trim().toLowerCase()) {
			case "auto" -> AUTO;
			case "desktop" -> DESKTOP;
			case "gamepad", "deck", "bigpicture", "steamdeck" -> GAMEPAD;
			default -> null;
		};
	}
}
