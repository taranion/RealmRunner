package org.prelle.realmrunner.directory;

import java.net.URI;
import java.util.List;

/**
 * One MUD server as offered by one or more {@link MudDirectorySource}s.
 *
 * @param name            Display name of the MUD, if the source knows it (may be NULL)
 * @param host            Host name
 * @param url             Connection URL (telnet://, telnets://, ws:// or wss://)
 * @param description     Short description, if the source knows one (may be NULL)
 * @param telnetOptions   Telnet options the server negotiates
 * @param gmcpModules     All GMCP modules the server announced (lower case, without version)
 * @param supportedGmcp   Subset of {@code gmcpModules} that RealmRunner understands -
 *                        filled by {@link MudRating}
 * @param sources         Identifiers of the sources that listed this server
 * @param score           Rating - higher is better. Filled by {@link MudRating}
 */
public record MudListing(
		String name,
		String host,
		URI url,
		String description,
		List<String> telnetOptions,
		List<String> gmcpModules,
		List<String> supportedGmcp,
		List<String> sources,
		int score) {

	//-------------------------------------------------------------------
	/**
	 * Convenience constructor for sources: not yet rated
	 */
	public MudListing(String name, String host, URI url, String description,
			List<String> telnetOptions, List<String> gmcpModules, String source) {
		this(name, host, url, description, List.copyOf(telnetOptions), List.copyOf(gmcpModules),
				List.of(), List.of(source), 0);
	}

	//-------------------------------------------------------------------
	/**
	 * @return The name if known, otherwise the host
	 */
	public String displayName() {
		return (name!=null && !name.isBlank()) ? name : host;
	}

	//-------------------------------------------------------------------
	/**
	 * @return Port from the URL, or the default port for its scheme
	 */
	public int port() {
		if (url.getPort()!=-1) return url.getPort();
		return switch (scheme()) {
			case "telnets" -> 992;
			case "wss"     -> 443;
			case "ws"      -> 80;
			default        -> 23;
		};
	}

	//-------------------------------------------------------------------
	public String scheme() {
		return url.getScheme()==null ? "telnet" : url.getScheme().toLowerCase();
	}

	//-------------------------------------------------------------------
	public boolean isWebsocket() {
		return scheme().equals("ws") || scheme().equals("wss");
	}

	//-------------------------------------------------------------------
	/**
	 * @return TRUE, if the connection is encrypted (telnets:// or wss://)
	 */
	public boolean isEncrypted() {
		return scheme().equals("telnets") || scheme().equals("wss");
	}

	//-------------------------------------------------------------------
	/**
	 * Key under which listings of different sources are merged
	 */
	public String mergeKey() {
		String s = url.getScheme()==null ? "telnet" : url.getScheme().toLowerCase();
		String path = url.getPath()==null ? "" : url.getPath();
		return s+"://"+url.getHost().toLowerCase()+":"+port()+path;
	}

}
