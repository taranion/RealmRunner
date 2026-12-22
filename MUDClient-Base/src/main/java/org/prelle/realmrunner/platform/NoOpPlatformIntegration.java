package org.prelle.realmrunner.platform;

import java.util.function.Consumer;

/**
 * Default {@link PlatformIntegration} used when no platform SDK (such as Steamworks)
 * is bundled or active.
 */
public class NoOpPlatformIntegration implements PlatformIntegration {

	public static final NoOpPlatformIntegration INSTANCE = new NoOpPlatformIntegration();

	@Override
	public boolean isAvailable() {
		return false;
	}

	@Override
	public boolean isSteamDeck() {
		return false;
	}

	@Override
	public boolean isBigPictureMode() {
		return false;
	}

	@Override
	public boolean openOnScreenKeyboard(String initialText, int maxLength, Consumer<String> onResult) {
		return false;
	}

	@Override
	public void setRichPresence(String key, String value) {
		// No-op
	}

	@Override
	public void clearRichPresence() {
		// No-op
	}

	@Override
	public void runCallbacks() {
		// No-op
	}

	@Override
	public void shutdown() {
		// No-op
	}
}
