package org.prelle.mudclient.jfx.shell;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.util.Properties;

/**
 * Branding and startup profile for a RealmRunner build.
 *
 * <p>Generic RealmRunner builds use the defaults ({@code skipWelcomeScreen = false}).
 * Specialized game builds (such as <em>Steam Arcana</em>) can bundle an
 * {@code /app-profile.properties} resource to override title, world name, and target URI.
 */
public record AppProfile(
		String appTitle,
		boolean skipWelcomeScreen,
		String fixedWorldName,
		URI fixedServerUri) {

	public static final String RESOURCE_PATH = "/app-profile.properties";

	public static AppProfile defaultRealmRunner() {
		return new AppProfile("RealmRunner", false, null, null);
	}

	/**
	 * Loads {@code /app-profile.properties} from the classpath if present;
	 * otherwise returns {@link #defaultRealmRunner()}.
	 */
	public static AppProfile load() {
		try (InputStream in = AppProfile.class.getResourceAsStream(RESOURCE_PATH)) {
			if (in == null) {
				return defaultRealmRunner();
			}
			Properties props = new Properties();
			props.load(in);
			return fromProperties(props);
		} catch (IOException e) {
			return defaultRealmRunner();
		}
	}

	/**
	 * Builds an {@link AppProfile} from a {@link Properties} object.
	 */
	public static AppProfile fromProperties(Properties props) {
		if (props == null) {
			return defaultRealmRunner();
		}
		String title = nonBlank(props.getProperty("app.title"), "RealmRunner");
		boolean skipWelcome = Boolean.parseBoolean(props.getProperty("app.skipWelcomeScreen", "false"));
		String worldName = nonBlank(props.getProperty("app.fixedWorldName"), null);
		String rawUri = nonBlank(props.getProperty("app.fixedServerUri"), null);
		URI uri = (rawUri != null) ? URI.create(rawUri) : null;
		return new AppProfile(title, skipWelcome, worldName, uri);
	}

	/**
	 * @return {@code true} if the profile defines a direct-connect target
	 */
	public boolean hasDirectTarget() {
		return fixedServerUri != null;
	}

	private static String nonBlank(String value, String fallback) {
		if (value == null || value.isBlank()) {
			return fallback;
		}
		return value.trim();
	}
}
