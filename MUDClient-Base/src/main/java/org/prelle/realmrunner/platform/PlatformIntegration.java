package org.prelle.realmrunner.platform;

import java.util.ServiceLoader;
import java.util.function.Consumer;

/**
 * Optional platform integration boundary (e.g. Steamworks via {@code steamworks4j}).
 * Non-Steam builds use {@link NoOpPlatformIntegration} so no native libraries are required.
 */
public interface PlatformIntegration {

	/**
	 * Loads the first available {@link PlatformIntegration} provider via {@link ServiceLoader},
	 * falling back to {@link NoOpPlatformIntegration#INSTANCE} when none is bundled.
	 */
	static PlatformIntegration loadDefault() {
		try {
			for (PlatformIntegration candidate : ServiceLoader.load(PlatformIntegration.class)) {
				if (candidate != null) {
					return candidate;
				}
			}
		} catch (Throwable ignored) {
			// Fall back safely to no-op integration
		}
		return NoOpPlatformIntegration.INSTANCE;
	}

	/**
	 * Initializes the underlying platform SDK if present.
	 *
	 * @return {@code true} if initialized successfully and ready to use
	 */
	default boolean initialize() {
		return isAvailable();
	}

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
	 * @return stable platform user identifier (e.g. {@code SteamID64}), or {@code null}
	 */
	default String getPlatformUserId() {
		return null;
	}

	/**
	 * @return display name reported by the platform (e.g. Steam Persona name), or {@code null}
	 */
	default String getPlatformUserName() {
		return null;
	}

	/**
	 * Requests a short-lived auth session ticket that a MUD server can validate
	 * against the platform web API (passwordless login).
	 *
	 * @return raw ticket bytes, or {@code null} if unavailable
	 */
	default byte[] getAuthSessionTicket() {
		return null;
	}

	/**
	 * Cancels a previously requested auth session ticket, if active.
	 */
	default void cancelAuthSessionTicket() {
		// No-op
	}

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
