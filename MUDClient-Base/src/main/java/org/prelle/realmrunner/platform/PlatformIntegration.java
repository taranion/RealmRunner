package org.prelle.realmrunner.platform;

import java.util.function.Consumer;

/**
 * Optional platform integration boundary (e.g. Steamworks via {@code steamworks4j}).
 * Non-Steam builds use {@link NoOpPlatformIntegration} so no native libraries are required.
 */
public interface PlatformIntegration {

	/**
	 * @return {@code true} if the underlying platform SDK was initialized successfully
	 */
	boolean isAvailable();

	/**
	 * @return {@code true} when running on a Steam Deck
	 */
	boolean isSteamDeck();

	/**
	 * @return {@code true} when running in Big Picture / Tenfoot / Steam Machine mode
	 */
	boolean isBigPictureMode();

	/**
	 * Requests the platform's floating on-screen keyboard if supported.
	 *
	 * @param initialText text currently in the input control (may be {@code null})
	 * @param maxLength   maximum input length
	 * @param onResult    callback invoked with the confirmed text
	 * @return {@code true} if the keyboard overlay was shown
	 */
	boolean openOnScreenKeyboard(String initialText, int maxLength, Consumer<String> onResult);

	/**
	 * Updates a platform rich presence key/value pair.
	 */
	void setRichPresence(String key, String value);

	/**
	 * Clears all platform rich presence entries.
	 */
	void clearRichPresence();

	/**
	 * Processes pending platform callbacks (called periodically from the UI loop).
	 */
	void runCallbacks();

	/**
	 * Releases native platform resources on shutdown.
	 */
	void shutdown();
}
