package org.prelle.realmrunner.directory;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

import org.prelle.mud4j.gmcp.GMCPManager;
import org.prelle.mud4j.gmcp.GMCPPackage;
import org.prelle.realmrunner.gmcp.GMCPClient;

/**
 * Rates MUD listings: the more a server offers that RealmRunner can make use
 * of, the better.
 * <p>
 * Every MUD relevant telnet option (see {@link #MUD_OPTIONS}) counts
 * {@value #TELNET_WEIGHT} point(s), every GMCP module that RealmRunner itself
 * understands counts {@value #GMCP_WEIGHT}. Generic telnet options (TSPEED,
 * XDISPLOC, AUTHENTICATION, ...) and GMCP modules RealmRunner does not know
 * are listed, but not rated.
 */
public final class MudRating {

	public final static int TELNET_WEIGHT = 1;
	public final static int GMCP_WEIGHT   = 2;

	/**
	 * Telnet options that make a difference for playing a MUD. The MCCP
	 * variants count once, as "MCCP". LINEMODE tells that the server can
	 * work in character-at-a-time mode (e.g. steering with cursor keys).
	 */
	public final static Set<String> MUD_OPTIONS = Set.of(
			"GMCP", "MSDP", "MSSP", "MXP", "MCCP", "CHARSET", "NAWS",
			"TERMINAL TYPE", "MSP", "END OF RECORD", "ATCP", "NEW-ENVIRON", "LINEMODE");

	//-------------------------------------------------------------------
	private MudRating() {
	}

	//-------------------------------------------------------------------
	/**
	 * A GMCP module (e.g. "char.vitals" or "room") is supported, if it is either
	 * a GMCP package registered in RealmRunner, or a message of such a package.
	 */
	public static boolean isSupportedByRealmRunner(String module) {
		GMCPClient.registerDefaultPackages();
		if (GMCPManager.getCommandClass(module)!=null)
			return true;
		for (GMCPPackage pkg : GMCPManager.getPackages()) {
			if (module.equalsIgnoreCase(pkg.getId()))
				return true;
		}
		return false;
	}

	//-------------------------------------------------------------------
	/**
	 * @return Number of distinct MUD relevant options among the given ones
	 */
	public static int countMudOptions(List<String> telnetOptions) {
		Set<String> found = new LinkedHashSet<>();
		for (String opt : telnetOptions) {
			String norm = opt.startsWith("MCCP") ? "MCCP" : opt;
			if (MUD_OPTIONS.contains(norm)) found.add(norm);
		}
		return found.size();
	}

	//-------------------------------------------------------------------
	/**
	 * @param supported Decides whether RealmRunner understands a GMCP module
	 * @return A copy of the listing with {@code supportedGmcp} and {@code score} set
	 */
	public static MudListing rate(MudListing m, Predicate<String> supported) {
		List<String> supportedGmcp = m.gmcpModules().stream().filter(supported).toList();
		int score = countMudOptions(m.telnetOptions())*TELNET_WEIGHT + supportedGmcp.size()*GMCP_WEIGHT;
		return new MudListing(m.name(), m.host(), m.url(), m.description(), m.telnetOptions(),
				m.gmcpModules(), supportedGmcp, m.sources(), score);
	}

}
