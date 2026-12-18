package org.prelle.realmrunner.directory;

import java.io.IOException;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * The server lists published by Lociterm: which telnet options each server
 * negotiates ({@value #TELNET}) and which GMCP modules it announced
 * ({@value #GMCP}). Both lists are merged into one listing per server.
 */
public class LocitermSource implements MudDirectorySource {

	private final static Logger logger = System.getLogger(LocitermSource.class.getPackageName());

	public final static String ID = "lociterm";
	final static String TELNET = "https://lociterm.com/telnetsupport.json";
	final static String GMCP   = "https://lociterm.com/gmcpsupport.json";

	//-------------------------------------------------------------------
	public LocitermSource() {
	}

	//-------------------------------------------------------------------
	@Override
	public String getId() { return ID; }

	//-------------------------------------------------------------------
	@Override
	public String getName() { return "lociterm.com"; }

	//-------------------------------------------------------------------
	@Override
	public URI getHomepage() { return URI.create("https://lociterm.com/"); }

	//-------------------------------------------------------------------
	@Override
	public List<MudListing> load() throws IOException, InterruptedException {
		try (HttpClient client = HttpClient.newBuilder()
				.connectTimeout(Duration.ofSeconds(10))
				.followRedirects(HttpClient.Redirect.NORMAL)
				.build()) {
			String telnet = fetch(client, URI.create(TELNET));
			String gmcp;
			try {
				gmcp = fetch(client, URI.create(GMCP));
			} catch (IOException e) {
				// The GMCP list is new - work without it if it is not available
				logger.log(Level.WARNING, "Could not load "+GMCP+": "+e);
				gmcp = "[]";
			}
			return parse(telnet, gmcp);
		}
	}

	//-------------------------------------------------------------------
	static String fetch(HttpClient client, URI uri) throws IOException, InterruptedException {
		HttpRequest req = HttpRequest.newBuilder(uri)
				.timeout(Duration.ofSeconds(20))
				.header("Accept", "application/json")
				.GET().build();
		HttpResponse<String> resp = client.send(req, HttpResponse.BodyHandlers.ofString());
		if (resp.statusCode()!=200)
			throw new IOException("HTTP "+resp.statusCode()+" for "+uri);
		return resp.body();
	}

	//-------------------------------------------------------------------
	private static class Builder {
		String host;
		URI url;
		boolean up = true;
		List<String> telnet = new ArrayList<>();
		List<String> gmcp   = new ArrayList<>();
	}

	//-------------------------------------------------------------------
	/**
	 * Merge both JSON documents into one (unrated) listing per server.
	 * Servers marked as down are dropped, as well as UNKNOWN-xx telnet options.
	 */
	static List<MudListing> parse(String telnetJson, String gmcpJson) {
		Map<String,Builder> byKey = new LinkedHashMap<>();

		for (JsonObject obj : objects(telnetJson)) {
			Builder b = builderFor(byKey, obj);
			if (b==null) continue;
			if (obj.has("up") && !obj.get("up").isJsonNull()) {
				b.up = obj.get("up").getAsInt()!=0;
			}
			for (String opt : stringList(obj.get("options"))) {
				if (opt.startsWith("UNKNOWN-") || b.telnet.contains(opt)) continue;
				b.telnet.add(opt);
			}
		}

		for (JsonObject obj : objects(gmcpJson)) {
			Builder b = builderFor(byKey, obj);
			if (b==null) continue;
			for (String mod : stringList(obj.get("module"))) {
				// "char.vitals 1" -> "char.vitals"
				String name = mod.trim().split("\\s+")[0].toLowerCase(Locale.ROOT);
				if (!name.isEmpty() && !b.gmcp.contains(name))
					b.gmcp.add(name);
			}
		}

		List<MudListing> result = new ArrayList<>();
		for (Builder b : byKey.values()) {
			if (!b.up) continue;
			result.add(new MudListing(null, b.host, b.url, null, b.telnet, b.gmcp, ID));
		}
		return result;
	}

	//-------------------------------------------------------------------
	private static Builder builderFor(Map<String,Builder> byKey, JsonObject obj) {
		String host = string(obj, "host");
		String url  = string(obj, "url");
		if (url==null && host==null) return null;
		URI uri;
		try {
			uri = URI.create(url!=null ? url : "telnet://"+host);
		} catch (IllegalArgumentException e) {
			logger.log(Level.DEBUG, "Ignore invalid URL "+url);
			return null;
		}
		if (uri.getHost()==null) return null;
		if (host==null) host = uri.getHost();
		String key = uri.toString().toLowerCase(Locale.ROOT);
		Builder b = byKey.computeIfAbsent(key, _ -> new Builder());
		if (b.url==null) {
			b.url  = uri;
			b.host = host;
		}
		return b;
	}

	//-------------------------------------------------------------------
	private static String string(JsonObject obj, String key) {
		JsonElement e = obj.get(key);
		if (e==null || e.isJsonNull()) return null;
		String s = e.getAsString().trim();
		return s.isEmpty() ? null : s;
	}

	//-------------------------------------------------------------------
	private static List<JsonObject> objects(String json) {
		List<JsonObject> list = new ArrayList<>();
		if (json==null || json.isBlank()) return list;
		JsonElement root = JsonParser.parseString(json);
		if (!root.isJsonArray()) return list;
		for (JsonElement e : root.getAsJsonArray()) {
			if (e.isJsonObject()) list.add(e.getAsJsonObject());
		}
		return list;
	}

	//-------------------------------------------------------------------
	/**
	 * Lociterm encodes the lists as a JSON string containing a JSON array.
	 * Accept a real array as well.
	 */
	private static List<String> stringList(JsonElement e) {
		List<String> list = new ArrayList<>();
		if (e==null || e.isJsonNull()) return list;
		JsonArray array;
		if (e.isJsonArray()) {
			array = e.getAsJsonArray();
		} else {
			String s = e.getAsString();
			if (s.isBlank()) return list;
			try {
				JsonElement inner = JsonParser.parseString(s);
				if (!inner.isJsonArray()) return list;
				array = inner.getAsJsonArray();
			} catch (RuntimeException ex) {
				return list;
			}
		}
		for (JsonElement item : array) {
			if (item.isJsonPrimitive()) list.add(item.getAsString());
		}
		return list;
	}

}
