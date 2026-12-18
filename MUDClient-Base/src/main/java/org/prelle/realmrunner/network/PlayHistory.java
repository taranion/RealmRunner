package org.prelle.realmrunner.network;

import java.io.IOException;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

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
	 * One played world
	 * @param name        Name of the world (key)
	 * @param protocol    How to connect
	 * @param server      Host name
	 * @param port        Port
	 * @param url         Full URL, if one was used (websocket, telnets) - may be NULL
	 * @param lastPlayed  When the last session was started
	 * @param timesPlayed Number of sessions started
	 */
	public static record PlayedWorld(String name, SessionProtocol protocol, String server, int port, URI url,
			Instant lastPlayed, int timesPlayed) {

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
		recordPlay(name, cfg, Instant.now());
	}

	//-------------------------------------------------------------------
	public synchronized void recordPlay(String name, Config cfg, Instant when) {
		PlayedWorld old = worlds.remove(name);
		int count = (old!=null ? old.timesPlayed() : 0) + 1;
		worlds.put(name, new PlayedWorld(name, cfg.getProtocol(), cfg.getServer(), cfg.getPort(), cfg.getUrl(), when, count));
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
				worlds.put(name, new PlayedWorld(name, proto, server, port, url, last, count));
			} catch (RuntimeException ex) {
				logger.log(Level.WARNING, "Ignore invalid history entry "+o+": "+ex);
			}
		}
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
			Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		} catch (IOException e) {
			logger.log(Level.WARNING, "Cannot write play history "+file, e);
		}
	}

}
