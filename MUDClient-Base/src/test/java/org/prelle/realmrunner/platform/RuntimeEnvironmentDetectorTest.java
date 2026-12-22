package org.prelle.realmrunner.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;

class RuntimeEnvironmentDetectorTest {

	private static PlatformIntegration stubPlatform(boolean available, boolean deck, boolean bigPicture) {
		return new PlatformIntegration() {
			@Override public boolean isAvailable() { return available; }
			@Override public boolean isSteamDeck() { return deck; }
			@Override public boolean isBigPictureMode() { return bigPicture; }
			@Override public boolean openOnScreenKeyboard(String t, int m, Consumer<String> cb) { return false; }
			@Override public void setRichPresence(String k, String v) {}
			@Override public void clearRichPresence() {}
			@Override public void runCallbacks() {}
			@Override public void shutdown() {}
		};
	}

	@Test
	void defaultsToDesktop() {
		assertEquals(UIMode.DESKTOP,
				RuntimeEnvironmentDetector.detect(List.of(), UIMode.AUTO, NoOpPlatformIntegration.INSTANCE, Map.of()));
	}

	@Test
	void cliFlagOverridesConfigAndEnv() {
		assertEquals(UIMode.DESKTOP,
				RuntimeEnvironmentDetector.detect(
						List.of("--ui-mode=desktop"),
						UIMode.GAMEPAD,
						stubPlatform(true, true, true),
						Map.of("SteamDeck", "1")));

		assertEquals(UIMode.GAMEPAD,
				RuntimeEnvironmentDetector.detect(
						List.of("--deck"),
						UIMode.DESKTOP,
						NoOpPlatformIntegration.INSTANCE,
						Map.of()));
	}

	@Test
	void configOverridesEnvAndPlatform() {
		assertEquals(UIMode.DESKTOP,
				RuntimeEnvironmentDetector.detect(
						List.of(),
						UIMode.DESKTOP,
						stubPlatform(true, true, false),
						Map.of("SteamTenfoot", "1")));

		assertEquals(UIMode.GAMEPAD,
				RuntimeEnvironmentDetector.detect(
						List.of(),
						UIMode.GAMEPAD,
						NoOpPlatformIntegration.INSTANCE,
						Map.of()));
	}

	@Test
	void detectsSteamworksFlags() {
		assertEquals(UIMode.GAMEPAD,
				RuntimeEnvironmentDetector.detect(List.of(), UIMode.AUTO, stubPlatform(true, true, false), Map.of()));
		assertEquals(UIMode.GAMEPAD,
				RuntimeEnvironmentDetector.detect(List.of(), UIMode.AUTO, stubPlatform(true, false, true), Map.of()));
		assertEquals(UIMode.DESKTOP,
				RuntimeEnvironmentDetector.detect(List.of(), UIMode.AUTO, stubPlatform(false, true, true), Map.of()));
	}

	@Test
	void detectsEnvironmentHeuristics() {
		assertEquals(UIMode.GAMEPAD,
				RuntimeEnvironmentDetector.detect(List.of(), UIMode.AUTO, null, Map.of("SteamDeck", "1")));
		assertEquals(UIMode.GAMEPAD,
				RuntimeEnvironmentDetector.detect(List.of(), UIMode.AUTO, null, Map.of("SteamTenfoot", "1")));
		assertEquals(UIMode.GAMEPAD,
				RuntimeEnvironmentDetector.detect(List.of(), UIMode.AUTO, null, Map.of("SteamGamepadUI", "1")));
		assertEquals(UIMode.GAMEPAD,
				RuntimeEnvironmentDetector.detect(List.of(), UIMode.AUTO, null, Map.of("XDG_CURRENT_DESKTOP", "gamescope")));
		assertEquals(UIMode.GAMEPAD,
				RuntimeEnvironmentDetector.detect(List.of(), UIMode.AUTO, null, Map.of("DESKTOP_SESSION", "gamescope-wayland")));
	}
}
