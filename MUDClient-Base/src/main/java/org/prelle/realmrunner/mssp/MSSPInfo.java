package org.prelle.realmrunner.mssp;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalInt;

import org.prelle.telnet.mud.MUDServerStatusProtocol;
import org.prelle.telnet.mud.MUDServerStatusProtocol.MSSPDataEvent;

/**
 * Typed view over metadata received from a MUD server via the Telnet MSSP
 * option (Option 70, https://mudstandards.org/mud/mssp).
 * <p>
 * Parsing is delegated to {@link MUDServerStatusProtocol#parseVariables(byte[])}.
 * Variable names are normalized to upper case with spaces replaced by
 * underscores (e.g. {@code CRAWL DELAY} becomes {@code CRAWL_DELAY}).
 */
public record MSSPInfo(Map<String, List<String>> raw) {

	public static final MSSPInfo EMPTY = new MSSPInfo(Map.of());

	//-------------------------------------------------------------------
	public MSSPInfo {
		Map<String, List<String>> normalized = new LinkedHashMap<>();
		if (raw != null) {
			for (Map.Entry<String, List<String>> entry : raw.entrySet()) {
				String key = normalizeKey(entry.getKey());
				if (key == null || key.isEmpty() || entry.getValue() == null || entry.getValue().isEmpty()) {
					continue;
				}
				normalized.put(key, List.copyOf(entry.getValue()));
			}
		}
		raw = Collections.unmodifiableMap(normalized);
	}

	//-------------------------------------------------------------------
	public boolean isEmpty() {
		return raw.isEmpty();
	}

	//-------------------------------------------------------------------
	public static String normalizeKey(String key) {
		if (key == null) return null;
		return key.trim().toUpperCase(Locale.ROOT).replace(' ', '_');
	}

	//-------------------------------------------------------------------
	/**
	 * @return The last (default/preferred) value for the given variable, or NULL
	 */
	public String get(String key) {
		List<String> values = getAll(key);
		return values.isEmpty() ? null : values.getLast();
	}

	//-------------------------------------------------------------------
	/**
	 * @return All values reported for the given variable, least to most relevant
	 */
	public List<String> getAll(String key) {
		if (key == null) return List.of();
		return raw.getOrDefault(normalizeKey(key), List.of());
	}

	//-------------------------------------------------------------------
	/**
	 * @return Single-value view keeping the last reported value per variable
	 */
	public Map<String, String> toFlatMap() {
		return MUDServerStatusProtocol.flatten(raw);
	}

	//-------------------------------------------------------------------
	public static MSSPInfo fromEvent(MSSPDataEvent event) {
		if (event == null) return EMPTY;
		return fromMultiMap(event.getMultiData());
	}

	//-------------------------------------------------------------------
	public static MSSPInfo fromMultiMap(Map<String, List<String>> multi) {
		if (multi == null || multi.isEmpty()) return EMPTY;
		return new MSSPInfo(multi);
	}

	//-------------------------------------------------------------------
	public static MSSPInfo fromFlatMap(Map<String, String> flat) {
		if (flat == null || flat.isEmpty()) return EMPTY;
		Map<String, List<String>> map = new LinkedHashMap<>();
		for (Map.Entry<String, String> entry : flat.entrySet()) {
			if (entry.getKey() != null && entry.getValue() != null) {
				map.put(normalizeKey(entry.getKey()), List.of(entry.getValue()));
			}
		}
		return new MSSPInfo(map);
	}

	//-------------------------------------------------------------------
	/**
	 * Parse an MSSP subnegotiation payload via {@link MUDServerStatusProtocol}.
	 */
	public static MSSPInfo parse(byte[] payload) {
		return fromMultiMap(MUDServerStatusProtocol.parseVariables(payload));
	}

	//-------------------------------------------------------------------
	// Convenience getters for common MSSP variables
	//-------------------------------------------------------------------

	public String name()     { return nonBlank(get("NAME")); }
	public String icon()     { return nonBlank(get("ICON")); }
	public String website()  { return nonBlank(get("WEBSITE")); }
	public String language() { return nonBlank(get("LANGUAGE")); }
	public String discord()  { return nonBlank(get("DISCORD")); }
	public String genre()    { return nonBlank(get("GENRE")); }
	public String subgenre() { return nonBlank(get("SUBGENRE")); }
	public String gameplay() { return nonBlank(get("GAMEPLAY")); }
	public String codebase() { return nonBlank(get("CODEBASE")); }
	public String hostname() { return nonBlank(get("HOSTNAME")); }
	public String status()   { return nonBlank(get("STATUS")); }

	//-------------------------------------------------------------------
	/**
	 * @return The TLS/SSL port advertised in {@code SSL}, if it is a valid port number
	 */
	public OptionalInt sslPort() {
		OptionalInt port = parseInt(get("SSL"));
		if (port.isPresent() && port.getAsInt() >= 1 && port.getAsInt() <= 65535) {
			return port;
		}
		return OptionalInt.empty();
	}

	//-------------------------------------------------------------------
	public OptionalInt players() {
		OptionalInt count = parseInt(get("PLAYERS"));
		if (count.isPresent() && count.getAsInt() >= 0) {
			return count;
		}
		return OptionalInt.empty();
	}

	//-------------------------------------------------------------------
	private static String nonBlank(String value) {
		if (value == null) return null;
		String trimmed = value.trim();
		return trimmed.isEmpty() ? null : trimmed;
	}

	//-------------------------------------------------------------------
	private static OptionalInt parseInt(String value) {
		if (value == null || value.isBlank()) return OptionalInt.empty();
		try {
			return OptionalInt.of(Integer.parseInt(value.trim()));
		} catch (NumberFormatException e) {
			return OptionalInt.empty();
		}
	}
}
