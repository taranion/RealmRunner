package org.prelle.mudclient.jfx.welcome;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.OptionalInt;

import org.prelle.realmrunner.mssp.MSSPInfo;
import org.prelle.realmrunner.network.Config;
import org.prelle.realmrunner.network.MainConfig;
import org.prelle.realmrunner.network.PlayHistory;
import org.prelle.realmrunner.network.PlayHistory.PlayedWorld;
import org.prelle.realmrunner.network.SessionProtocol;
import org.prelle.realmrunner.network.WebsocketMUDConnection;

/**
 * A world the user knows: configured in the main configuration and/or
 * played before.
 *
 * @param name                 Name of the world
 * @param config               How to connect
 * @param lastPlayed           When it was played last - NULL if never
 * @param timesPlayed          How often it was played
 * @param mssp                 Last received MSSP metadata - NULL if not yet known
 * @param msspUpdatedAt        When MSSP metadata was last received - NULL if never
 * @param websocketSubprotocol Negotiated or configured WebSocket subprotocol - NULL if unknown
 */
public record KnownWorld(String name, Config config, Instant lastPlayed, int timesPlayed,
		MSSPInfo mssp, Instant msspUpdatedAt, String websocketSubprotocol) {

	//-------------------------------------------------------------------
	/**
	 * Backwards-compatible constructor without explicit WebSocket subprotocol.
	 */
	public KnownWorld(String name, Config config, Instant lastPlayed, int timesPlayed,
			MSSPInfo mssp, Instant msspUpdatedAt) {
		this(name, config, lastPlayed, timesPlayed, mssp, msspUpdatedAt,
				config != null ? config.getWebsocketSubprotocol() : null);
	}

	//-------------------------------------------------------------------
	/**
	 * Played worlds first (most recent first), then the configured worlds
	 * that were never played, in the order of the configuration.
	 */
	public static List<KnownWorld> collect(MainConfig config, PlayHistory history) {
		Map<String,Config> configured = new LinkedHashMap<>();
		if (config!=null) {
			for (Entry<String,Config> e : config.getWorlds()) configured.put(e.getKey(), e.getValue());
		}
		List<KnownWorld> result = new ArrayList<>();
		if (history!=null) {
			for (PlayedWorld played : history.getRecent()) {
				// A configured world keeps its full configuration (login etc.)
				Config cfg = configured.remove(played.name());
				if (cfg==null) cfg = played.toConfig();
				String wsSub = (cfg.getWebsocketSubprotocol() != null && !cfg.getWebsocketSubprotocol().isBlank())
						? cfg.getWebsocketSubprotocol()
						: played.websocketSubprotocol();
				result.add(new KnownWorld(played.name(), cfg, played.lastPlayed(), played.timesPlayed(),
						played.mssp(), played.msspUpdatedAt(), wsSub));
			}
		}
		for (Entry<String,Config> e : configured.entrySet()) {
			result.add(new KnownWorld(e.getKey(), e.getValue(), null, 0, null, null,
					e.getValue() != null ? e.getValue().getWebsocketSubprotocol() : null));
		}
		return result;
	}

	//-------------------------------------------------------------------
	public boolean hasMSSP() {
		return mssp != null && !mssp.isEmpty();
	}

	//-------------------------------------------------------------------
	/**
	 * @return TRUE if this world is known to support MUDdown over WebSocket
	 */
	public boolean isMuddown() {
		return WebsocketMUDConnection.SUBPROTOCOL_MUDDOWN.equalsIgnoreCase(websocketSubprotocol);
	}

	//-------------------------------------------------------------------
	public String genre() {
		if (mssp == null) return null;
		String g = mssp.genre();
		return (g != null && !"None".equalsIgnoreCase(g)) ? g : null;
	}

	//-------------------------------------------------------------------
	public String language() {
		return mssp != null ? mssp.language() : null;
	}

	//-------------------------------------------------------------------
	public String website() {
		return mssp != null ? mssp.website() : null;
	}

	//-------------------------------------------------------------------
	public String discord() {
		return mssp != null ? mssp.discord() : null;
	}

	//-------------------------------------------------------------------
	public OptionalInt sslPort() {
		return mssp != null ? mssp.sslPort() : OptionalInt.empty();
	}

	//-------------------------------------------------------------------
	/**
	 * @return The address as the user would type it, e.g. "telnet://host:4000"
	 */
	public String address() {
		if (config.getUrl()!=null) return config.getUrl().toString();
		String scheme = config.getProtocol()==SessionProtocol.WEBSOCKET ? "wss" : "telnet";
		return scheme+"://"+config.getServer()+":"+config.getPort();
	}

	//-------------------------------------------------------------------
	/**
	 * @return Short text like "today", "yesterday", "3 days ago" or a date;
	 *         "never played" when the world has not been played
	 */
	public String lastPlayedText() {
		if (lastPlayed==null) return "never played";
		LocalDate day = lastPlayed.atZone(ZoneId.systemDefault()).toLocalDate();
		LocalDate today = LocalDate.now();
		long days = Duration.between(day.atStartOfDay(), today.atStartOfDay()).toDays();
		if (days<=0) return "played today";
		if (days==1) return "played yesterday";
		if (days<14) return "played "+days+" days ago";
		return "played "+day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM));
	}

}
