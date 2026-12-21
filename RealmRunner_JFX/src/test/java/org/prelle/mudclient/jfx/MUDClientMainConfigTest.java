package org.prelle.mudclient.jfx;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;

import org.junit.jupiter.api.Test;
import org.prelle.realmrunner.network.Config;
import org.prelle.realmrunner.network.MainConfig;
import org.prelle.realmrunner.network.SessionProtocol;
import org.yaml.snakeyaml.Yaml;

class MUDClientMainConfigTest {

	@Test
	void uriRoundTripsAsStringAndToleratesEmptyMap() {
		Yaml yaml = MUDClientMain.createYaml();

		MainConfig main = new MainConfig();
		Config ws = new Config();
		ws.setProtocol(SessionProtocol.WEBSOCKET);
		ws.setServer("muddown.com");
		ws.setPort(443);
		ws.setUrl(URI.create("wss://muddown.com/ws"));
		ws.setEchoTrigger(true);
		main.addWorld("muddown", ws);

		String dumped = yaml.dump(main);
		assertFalse(dumped.contains("url: {}"), "URI must not be dumped as empty mapping: " + dumped);
		assertTrue(dumped.contains("url: wss://muddown.com/ws"), "URI should be dumped as string: " + dumped);

		MainConfig reloaded = MUDClientMain.createYaml().loadAs(dumped, MainConfig.class);
		Config reloadedWs = reloaded.getWorld().get("muddown");
		assertEquals(URI.create("wss://muddown.com/ws"), reloadedWs.getUrl());
		assertEquals(SessionProtocol.WEBSOCKET, reloadedWs.getProtocol());
		assertTrue(reloadedWs.isEchoTriggerEnabled());

		String legacy = """
				localEcho: true
				world:
				  petria:
				    port: 6600
				    protocol: TELNET
				    server: game.petriamud.com
				    url: {}
				""";
		MainConfig loadedLegacy = MUDClientMain.createYaml().loadAs(legacy, MainConfig.class);
		assertNull(loadedLegacy.getWorld().get("petria").getUrl());
		assertEquals("game.petriamud.com", loadedLegacy.getWorld().get("petria").getServer());
	}
}
