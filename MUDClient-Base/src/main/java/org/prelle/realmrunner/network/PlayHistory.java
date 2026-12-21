package org.prelle.realmrunner.network;

import java.io.IOException;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.prelle.realmrunner.mssp.MSSPInfo;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * Remembers which worlds were played when - also those that were entered
 * directly or picked from the MUD directory and are not part of the main
 * configuration.
 * <p>
 * Kept in its own file ({@value #FILE_NAME} in the configuration directory),
 * so that the hand-written main configuration is never rewritten.
 */
public class PlayHistory {

	private final static Logger logger = System.getLogger(PlayHistory.class.getPackageName());

	public final static String FILE_NAME = "history.json";

	/**
	 * One played or scanned world
	 * @param name                 Name of the world (key)
	 * @param protocol             How to connect
	 * @param server               Host name
	 * @param port                 Port
	 * @param url                  Full URL, if one was used (websocket, telnets) - may be NULL
	 * @param lastPlayed           When the last session was started - may be NULL if only scanned
	 * @param timesPlayed          Number of sessions started
	 * @param mssp                 Last received MSSP metadata - may be NULL
	 * @param msspUpdatedAt        When MSSP metadata was last received/updated - may be NULL
	 * @param websocketSubprotocol Negotiated or configured WebSocket subprotocol (e.g. "muddown") - may be NULL
	 * @param accounts             Stored login/password accounts for this world, sorted most-recently-used first
	 * @param connectionOverridden TRUE if connection settings were explicitly edited in the UI
	 */
	public static record PlayedWorld(String name, SessionProtocol protocol, String server, int port, URI url,
			Instant lastPlayed, int timesPlayed, MSSPInfo mssp, Instant msspUpdatedAt, String websocketSubprotocol,
			List<WorldAccount> accounts, boolean connectionOverridden) {

		//-------------------------------------------------------------------
		public PlayedWorld {
			accounts = sortedAccounts(accounts);
		}

		//-------------------------------------------------------------------
		/**
		 * Backwards-compatible constructor without WebSocket subprotocol or accounts.
		 */
		public PlayedWorld(String name, SessionProtocol protocol, String server, int port, URI url,
				Instant lastPlayed, int timesPlayed, MSSPInfo mssp, Instant msspUpdatedAt) {
			this(name, protocol, server, port, url, lastPlayed, timesPlayed, mssp, msspUpdatedAt, null, List.of(), false);
		}

		//-------------------------------------------------------------------
		/**
		 * Backwards-compatible constructor without accounts.
		 */
		public PlayedWorld(String name, SessionProtocol protocol, String server, int port, URI url,
				Instant lastPlayed, int timesPlayed, MSSPInfo mssp, Instant msspUpdatedAt, String websocketSubprotocol) {
			this(name, protocol, server, port, url, lastPlayed, timesPlayed, mssp, msspUpdatedAt, websocketSubprotocol, List.of(), false);
		}

		//-------------------------------------------------------------------
		/**
		 * @return A connection configuration for this world
		 */
		public Config toConfig() {
			Config cfg = new Config();
			cfg.setProtocol(protocol!=null ? protocol : SessionProtocol.TELNET);
			cfg.setServer(server);
			cfg.setPort(port);
			cfg.setUrl(url);
			cfg.setWebsocketSubprotocol(websocketSubprotocol);
			return cfg;
		}
	}

	private final Path file;
	private final Map<String,PlayedWorld> worlds = new LinkedHashMap<>();

	//-------------------------------------------------------------------
	/**
	 * @param file File to read from and write to. May be NULL for a history
	 *             that is not persisted.
	 */
	public PlayHistory(Path file) {
		this.file = file;
		if (file!=null && Files.exists(file)) {
			try {
				read(Files.readString(file, StandardCharsets.UTF_8));
			} catch (IOException | RuntimeException e) {
				logger.log(Level.WARNING, "Cannot read play history "+file, e);
			}
		}
	}

	//-------------------------------------------------------------------
	/**
	 * @return History stored in the RealmRunner configuration directory
	 */
	public static PlayHistory loadDefault() {
		Path dir = MainConfig.CONFIG_DIR;
		return new PlayHistory(dir!=null ? dir.resolve(FILE_NAME) : null);
	}

	//-------------------------------------------------------------------
	/**
	 * Remember that a session with the given world was started now
	 */
	public void recordPlay(String name, Config cfg) {
		recordPlay(name, cfg, null, Instant.now());
	}

	//-------------------------------------------------------------------
	public void recordPlay(String name, Config cfg, Instant when) {
		recordPlay(name, cfg, null, when);
	}

	//-------------------------------------------------------------------
	/**
	 * Remember that a session with the given world and optional account login
	 * was started now.
	 */
	public void recordPlay(String name, Config cfg, String login) {
		recordPlay(name, cfg, login, Instant.now());
	}

	//-------------------------------------------------------------------
	public synchronized void recordPlay(String name, Config cfg, String login, Instant when) {
		PlayedWorld old = worlds.remove(name);
		int count = (old!=null ? old.timesPlayed() : 0) + 1;
		MSSPInfo mssp = old!=null ? old.mssp() : null;
		Instant msspAt = old!=null ? old.msspUpdatedAt() : null;
		String wsSub = (cfg.getWebsocketSubprotocol()!=null && !cfg.getWebsocketSubprotocol().isBlank())
				? cfg.getWebsocketSubprotocol()
				: (old!=null ? old.websocketSubprotocol() : null);
		List<WorldAccount> accounts = old != null ? old.accounts() : List.of();
		if (login != null && !login.isBlank()) {
			accounts = markAccountUsed(accounts, login.trim(), when);
		}
		boolean overridden = old != null && old.connectionOverridden();
		worlds.put(name, new PlayedWorld(name, cfg.getProtocol(), cfg.getServer(), cfg.getPort(), cfg.getUrl(),
				when, count, mssp, msspAt, wsSub, accounts, overridden));
		save();
	}

	//-------------------------------------------------------------------
	/**
	 * Update the last-used timestamp for a saved account of the given world.
	 */
	public void recordAccountUse(String name, String login) {
		recordAccountUse(name, login, Instant.now());
	}

	//-------------------------------------------------------------------
	public synchronized void recordAccountUse(String name, String login, Instant when) {
		if (name == null || name.isBlank() || login == null || login.isBlank()) return;
		PlayedWorld old = worlds.get(name);
		if (old == null) return;
		List<WorldAccount> updated = markAccountUsed(old.accounts(), login.trim(), when);
		worlds.put(name, new PlayedWorld(old.name(), old.protocol(), old.server(), old.port(), old.url(),
				old.lastPlayed(), old.timesPlayed(), old.mssp(), old.msspUpdatedAt(),
				old.websocketSubprotocol(), updated, old.connectionOverridden()));
		save();
	}

	//-------------------------------------------------------------------
	/**
	 * Update connection settings and saved accounts for a world while keeping
	 * play statistics and MSSP metadata intact.
	 */
	public synchronized void updateWorldSettings(String name, Config cfg, List<WorldAccount> accounts) {
		if (name == null || name.isBlank() || cfg == null) return;
		PlayedWorld old = worlds.get(name);
		SessionProtocol proto = cfg.getProtocol() != null ? cfg.getProtocol() : SessionProtocol.TELNET;
		String server = cfg.getServer();
		int port = cfg.getPort();
		URI url = cfg.getUrl();
		String wsSub = (cfg.getWebsocketSubprotocol() != null && !cfg.getWebsocketSubprotocol().isBlank())
				? cfg.getWebsocketSubprotocol().trim()
				: null;
		Instant lastPlayed = old != null ? old.lastPlayed() : null;
		int timesPlayed = old != null ? old.timesPlayed() : 0;
		MSSPInfo mssp = old != null ? old.mssp() : null;
		Instant msspAt = old != null ? old.msspUpdatedAt() : null;
		worlds.put(name, new PlayedWorld(name, proto, server, port, url, lastPlayed, timesPlayed,
				mssp, msspAt, wsSub, accounts, true));
		save();
	}

	//-------------------------------------------------------------------
	/**
	 * Store or update MSSP metadata for a world without changing its play
	 * statistics. Works for both played and never-played configured worlds.
	 */
	public void updateMSSP(String name, Config cfg, MSSPInfo mssp) {
		updateMSSP(name, cfg, mssp, Instant.now());
	}

	//-------------------------------------------------------------------
	public synchronized void updateMSSP(String name, Config cfg, MSSPInfo mssp, Instant when) {
		if (name == null || name.isBlank() || mssp == null || mssp.isEmpty()) return;
		PlayedWorld old = worlds.get(name);
		SessionProtocol proto = (cfg != null && cfg.getProtocol() != null) ? cfg.getProtocol() : (old != null ? old.protocol() : SessionProtocol.TELNET);
		String server = (cfg != null && cfg.getServer() != null) ? cfg.getServer() : (old != null ? old.server() : null);
		int port = (cfg != null && cfg.getPort() > 0) ? cfg.getPort() : (old != null ? old.port() : 23);
		URI url = (cfg != null && cfg.getUrl() != null) ? cfg.getUrl() : (old != null ? old.url() : null);
		Instant lastPlayed = old != null ? old.lastPlayed() : null;
		int timesPlayed = old != null ? old.timesPlayed() : 0;
		String wsSub = (old != null && old.websocketSubprotocol() != null)
				? old.websocketSubprotocol()
				: (cfg != null ? cfg.getWebsocketSubprotocol() : null);
		List<WorldAccount> accounts = old != null ? old.accounts() : List.of();
		boolean overridden = old != null && old.connectionOverridden();
		worlds.put(name, new PlayedWorld(name, proto, server, port, url, lastPlayed, timesPlayed,
				mssp, when, wsSub, accounts, overridden));
		save();
	}

	//-------------------------------------------------------------------
	/**
	 * Store or update the negotiated WebSocket subprotocol (e.g. "muddown")
	 * for a world without changing its play statistics or MSSP data.
	 */
	public synchronized void updateWebSocketSubprotocol(String name, Config cfg, String subprotocol) {
		if (name == null || name.isBlank() || subprotocol == null || subprotocol.isBlank()) return;
		PlayedWorld old = worlds.get(name);
		if (old != null && subprotocol.equals(old.websocketSubprotocol())) return;
		SessionProtocol proto = (cfg != null && cfg.getProtocol() != null) ? cfg.getProtocol() : (old != null ? old.protocol() : SessionProtocol.WEBSOCKET);
		String server = (cfg != null && cfg.getServer() != null) ? cfg.getServer() : (old != null ? old.server() : null);
		int port = (cfg != null && cfg.getPort() > 0) ? cfg.getPort() : (old != null ? old.port() : 443);
		URI url = (cfg != null && cfg.getUrl() != null) ? cfg.getUrl() : (old != null ? old.url() : null);
		Instant lastPlayed = old != null ? old.lastPlayed() : null;
		int timesPlayed = old != null ? old.timesPlayed() : 0;
		MSSPInfo mssp = old != null ? old.mssp() : null;
		Instant msspAt = old != null ? old.msspUpdatedAt() : null;
		List<WorldAccount> accounts = old != null ? old.accounts() : List.of();
		boolean overridden = old != null && old.connectionOverridden();
		worlds.put(name, new PlayedWorld(name, proto, server, port, url, lastPlayed, timesPlayed,
				mssp, msspAt, subprotocol, accounts, overridden));
		save();
	}

	//-------------------------------------------------------------------
	/**
	 * @return All played worlds, most recently played first
	 */
	public synchronized List<PlayedWorld> getRecent() {
		List<PlayedWorld> list = new ArrayList<>(worlds.values());
		list.sort(Comparator.comparing(PlayedWorld::lastPlayed, Comparator.nullsLast(Comparator.reverseOrder())));
		return list;
	}

	//-------------------------------------------------------------------
	public synchronized Optional<PlayedWorld> get(String name) {
		return Optional.ofNullable(worlds.get(name));
	}

	//-------------------------------------------------------------------
	private void read(String json) {
		JsonElement root = JsonParser.parseString(json);
		if (!root.isJsonArray()) return;
		for (JsonElement e : root.getAsJsonArray()) {
			if (!e.isJsonObject()) continue;
			JsonObject o = e.getAsJsonObject();
			try {
				String name = o.get("name").getAsString();
				SessionProtocol proto = o.has("protocol") ? SessionProtocol.valueOf(o.get("protocol").getAsString()) : SessionProtocol.TELNET;
				String server = o.has("server") ? o.get("server").getAsString() : null;
				int port = o.has("port") ? o.get("port").getAsInt() : 23;
				URI url = o.has("url") ? URI.create(o.get("url").getAsString()) : null;
				Instant last = o.has("lastPlayed") ? Instant.parse(o.get("lastPlayed").getAsString()) : null;
				int count = o.has("timesPlayed") ? o.get("timesPlayed").getAsInt() : 0;
				MSSPInfo mssp = o.has("mssp") ? readMSSP(o.get("mssp")) : null;
				Instant msspAt = o.has("msspUpdatedAt") ? Instant.parse(o.get("msspUpdatedAt").getAsString()) : null;
				String wsSub = o.has("websocketSubprotocol") ? o.get("websocketSubprotocol").getAsString() : null;
				List<WorldAccount> accounts = o.has("accounts") ? readAccounts(o.get("accounts")) : List.of();
				boolean overridden = o.has("connectionOverridden") && o.get("connectionOverridden").getAsBoolean();
				worlds.put(name, new PlayedWorld(name, proto, server, port, url, last, count, mssp, msspAt, wsSub, accounts, overridden));
			} catch (RuntimeException ex) {
				logger.log(Level.WARNING, "Ignore invalid history entry "+o+": "+ex);
			}
		}
	}

	//-------------------------------------------------------------------
	private static List<WorldAccount> readAccounts(JsonElement elem) {
		if (elem == null || !elem.isJsonArray()) return List.of();
		List<WorldAccount> list = new ArrayList<>();
		for (JsonElement item : elem.getAsJsonArray()) {
			if (!item.isJsonObject()) continue;
			JsonObject ao = item.getAsJsonObject();
			try {
				String login = ao.has("login") ? ao.get("login").getAsString() : null;
				if (login == null || login.isBlank()) continue;
				String password = ao.has("password") && !ao.get("password").isJsonNull()
						? ao.get("password").getAsString()
						: "";
				Instant lastUsed = ao.has("lastUsed") && !ao.get("lastUsed").isJsonNull()
						? Instant.parse(ao.get("lastUsed").getAsString())
						: null;
				list.add(new WorldAccount(login, password, lastUsed));
			} catch (RuntimeException ex) {
				logger.log(Level.WARNING, "Ignore invalid account entry "+ao+": "+ex);
			}
		}
		return sortedAccounts(list);
	}

	//-------------------------------------------------------------------
	private static List<WorldAccount> sortedAccounts(List<WorldAccount> accounts) {
		if (accounts == null || accounts.isEmpty()) return List.of();
		List<WorldAccount> copy = new ArrayList<>();
		for (WorldAccount acc : accounts) {
			if (acc != null) copy.add(acc);
		}
		copy.sort(WorldAccount.MOST_RECENT_FIRST);
		return List.copyOf(copy);
	}

	//-------------------------------------------------------------------
	private static List<WorldAccount> markAccountUsed(List<WorldAccount> accounts, String login, Instant when) {
		List<WorldAccount> updated = new ArrayList<>();
		boolean found = false;
		for (WorldAccount acc : accounts) {
			if (acc.login().equals(login)) {
				updated.add(acc.withLastUsed(when));
				found = true;
			} else {
				updated.add(acc);
			}
		}
		if (!found) {
			return accounts;
		}
		return sortedAccounts(updated);
	}

	//-------------------------------------------------------------------
	private static MSSPInfo readMSSP(JsonElement elem) {
		if (elem == null || !elem.isJsonObject()) return null;
		Map<String, List<String>> map = new LinkedHashMap<>();
		for (Map.Entry<String, JsonElement> entry : elem.getAsJsonObject().entrySet()) {
			JsonElement val = entry.getValue();
			if (val.isJsonArray()) {
				List<String> values = new ArrayList<>();
				for (JsonElement item : val.getAsJsonArray()) {
					if (item.isJsonPrimitive()) values.add(item.getAsString());
				}
				if (!values.isEmpty()) map.put(entry.getKey(), values);
			} else if (val.isJsonPrimitive()) {
				map.put(entry.getKey(), List.of(val.getAsString()));
			}
		}
		return map.isEmpty() ? null : new MSSPInfo(map);
	}

	//-------------------------------------------------------------------
	String toJson() {
		JsonArray array = new JsonArray();
		for (PlayedWorld w : getRecent()) {
			JsonObject o = new JsonObject();
			o.addProperty("name", w.name());
			if (w.protocol()!=null) o.addProperty("protocol", w.protocol().name());
			if (w.server()!=null) o.addProperty("server", w.server());
			o.addProperty("port", w.port());
			if (w.url()!=null) o.addProperty("url", w.url().toString());
			if (w.lastPlayed()!=null) o.addProperty("lastPlayed", w.lastPlayed().toString());
			o.addProperty("timesPlayed", w.timesPlayed());
			if (w.mssp()!=null && !w.mssp().isEmpty()) {
				JsonObject msspObj = new JsonObject();
				for (Map.Entry<String, List<String>> entry : w.mssp().raw().entrySet()) {
					List<String> values = entry.getValue();
					if (values.size() == 1) {
						msspObj.addProperty(entry.getKey(), values.getFirst());
					} else {
						JsonArray vals = new JsonArray();
						values.forEach(vals::add);
						msspObj.add(entry.getKey(), vals);
					}
				}
				o.add("mssp", msspObj);
			}
			if (w.msspUpdatedAt()!=null) o.addProperty("msspUpdatedAt", w.msspUpdatedAt().toString());
			if (w.websocketSubprotocol()!=null && !w.websocketSubprotocol().isBlank()) {
				o.addProperty("websocketSubprotocol", w.websocketSubprotocol());
			}
			if (w.connectionOverridden()) {
				o.addProperty("connectionOverridden", true);
			}
			if (!w.accounts().isEmpty()) {
				JsonArray accArray = new JsonArray();
				for (WorldAccount acc : w.accounts()) {
					JsonObject ao = new JsonObject();
					ao.addProperty("login", acc.login());
					if (acc.password() != null && !acc.password().isEmpty()) {
						ao.addProperty("password", acc.password());
					}
					if (acc.lastUsed() != null) {
						ao.addProperty("lastUsed", acc.lastUsed().toString());
					}
					accArray.add(ao);
				}
				o.add("accounts", accArray);
			}
			array.add(o);
		}
		return new GsonBuilder().setPrettyPrinting().create().toJson(array);
	}

	//-------------------------------------------------------------------
	private void save() {
		if (file==null) return;
		try {
			Files.createDirectories(file.toAbsolutePath().getParent());
			Path tmp = file.resolveSibling(file.getFileName()+".tmp");
			Files.writeString(tmp, toJson(), StandardCharsets.UTF_8);
			restrictPermissions(tmp);
			Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
			restrictPermissions(file);
		} catch (IOException e) {
			logger.log(Level.WARNING, "Cannot write play history "+file, e);
		}
	}

	//-------------------------------------------------------------------
	private static void restrictPermissions(Path path) {
		try {
			Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rw-------"));
		} catch (UnsupportedOperationException | IOException ignored) {
			// Non-POSIX filesystem (e.g. Windows)
		}
	}

}
