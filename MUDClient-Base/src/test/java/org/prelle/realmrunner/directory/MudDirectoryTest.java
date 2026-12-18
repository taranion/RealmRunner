package org.prelle.realmrunner.directory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.util.List;

import org.junit.jupiter.api.Test;

public class MudDirectoryTest {

	private final static String TELNET = """
		[{"host":"a.example","url":"telnet://a.example:4000","up":1,"options":"[\\"NAWS\\",\\"GMCP\\",\\"UNKNOWN-46\\"]"},
		 {"host":"b.example","url":"telnets://b.example:4001","up":1,"options":"[\\"NAWS\\",\\"GMCP\\",\\"MSSP\\",\\"MCCP2\\"]"},
		 {"host":"down.example","url":"telnet://down.example:23","up":0,"options":"[\\"NAWS\\",\\"GMCP\\",\\"MSSP\\",\\"MXP\\",\\"MSDP\\"]"},
		 {"host":"www.ws.example","url":"wss://ws.example/ws/telnet/","up":1,"options":"[\\"GMCP\\"]"}]
		""";

	private final static String GMCP = """
		[{"host":"a.example","url":"telnet://a.example:4000","module":"[\\"char.vitals 1\\",\\"room 1\\",\\"char.affects 1\\"]"},
		 {"host":"www.ws.example","url":"wss://ws.example/ws/telnet/","module":"[\\"core 1\\",\\"loci.menu 1\\"]"},
		 {"host":"gmcponly.example","url":"telnet://gmcponly.example:5000","module":"[\\"core 1\\"]"}]
		""";

	private final static List<String> KNOWN = List.of("char.vitals", "room", "core");

	private static List<MudListing> lociterm() {
		return MudDirectory.merge(List.of(LocitermSource.parse(TELNET, GMCP)), KNOWN::contains);
	}

	private static MudListing get(List<MudListing> list, String host) {
		return list.stream().filter(m -> m.host().equals(host)).findFirst().orElseThrow();
	}

	@Test
	public void parsesAndRatesLociterm() {
		List<MudListing> list = lociterm();
		MudListing a = get(list, "a.example");
		assertEquals(List.of("NAWS", "GMCP"), a.telnetOptions(), "UNKNOWN-xx must be dropped");
		assertEquals(List.of("char.vitals", "room", "char.affects"), a.gmcpModules());
		assertEquals(List.of("char.vitals", "room"), a.supportedGmcp());
		assertEquals(2*MudRating.TELNET_WEIGHT + 2*MudRating.GMCP_WEIGHT, a.score());
		assertEquals(List.of(LocitermSource.ID), a.sources());

		MudListing ws = get(list, "www.ws.example");
		assertTrue(ws.isWebsocket());
		assertTrue(ws.isEncrypted());
		assertEquals(List.of("core"), ws.supportedGmcp());
		assertEquals(443, ws.port());

		assertEquals(4001, get(list, "b.example").port());
		assertEquals(1, get(list, "gmcponly.example").supportedGmcp().size());
	}

	@Test
	public void dropsDownServersAndSortsByScore() {
		List<MudListing> list = lociterm();
		assertFalse(list.stream().anyMatch(m -> m.host().equals("down.example")));
		assertEquals(4, list.size());
		for (int i=1; i<list.size(); i++) {
			assertTrue(list.get(i-1).score() >= list.get(i).score());
		}
		assertEquals("a.example", list.get(0).host());
	}

	@Test
	public void mergesListingsOfDifferentSources() {
		MudListing fromLoci = new MudListing(null, "a.example", URI.create("telnet://a.example:4000"), null,
				List.of("NAWS"), List.of("room"), "lociterm");
		// Same server, other spelling of the URL, more knowledge
		MudListing fromOther = new MudListing("Alpha MUD", "A.Example", URI.create("telnet://A.EXAMPLE:4000"), "A fine MUD",
				List.of("NAWS", "MSSP"), List.of("core"), "other");
		List<MudListing> merged = MudDirectory.merge(List.of(List.of(fromLoci), List.of(fromOther)), KNOWN::contains);
		assertEquals(1, merged.size());
		MudListing m = merged.get(0);
		assertEquals("Alpha MUD", m.displayName());
		assertEquals("A fine MUD", m.description());
		assertEquals(List.of("NAWS", "MSSP"), m.telnetOptions());
		assertEquals(List.of("room", "core"), m.supportedGmcp());
		assertEquals(List.of("lociterm", "other"), m.sources());
	}

	@Test
	public void onlyMudOptionsAreRated() {
		// Generic telnet options do not count, MCCP variants count once
		assertEquals(4, MudRating.countMudOptions(List.of("LINEMODE", "XDISPLOC", "AUTHENTICATION", "NAWS", "MCCP1", "MCCP2", "TERMINAL TYPE")));
		MudListing generic = new MudListing(null, "g.example", URI.create("telnet://g.example:23"), null,
				List.of("BINARY", "ECHO", "STATUS", "LINEMODE", "XDISPLOC", "TSPEED", "NAWS"), List.of(), "x");
		assertEquals(2*MudRating.TELNET_WEIGHT, MudRating.rate(generic, _ -> false).score());
	}

	@Test
	public void realmRunnerKnowsStandardModules() {
		assertTrue(MudRating.isSupportedByRealmRunner("core"));
		assertTrue(MudRating.isSupportedByRealmRunner("char.vitals"));
		assertTrue(MudRating.isSupportedByRealmRunner("char.items"));
		assertFalse(MudRating.isSupportedByRealmRunner("loci.menu"));
	}

	@Test
	public void locitermIsAKnownSource() {
		assertTrue(MudDirectory.getSources().stream().anyMatch(s -> s.getId().equals(LocitermSource.ID)));
	}
}
