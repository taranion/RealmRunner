package org.prelle.realmrunner.gmcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.prelle.mud4j.gmcp.GenericGMCPCommand;
import org.prelle.mud4j.gmcp.Core.Hello;

public class ServerHelloTest {

	@Test
	public void readsTypedCoreHello() {
		assertEquals(Optional.of("Nukefire"), ServerHello.extractName(new Hello(" Nukefire ", "1.0")));
	}

	@Test
	public void readsGenericCoreHello() {
		assertEquals(Optional.of("X"), ServerHello.extractName(new GenericGMCPCommand("Core.Hello", "{\"Client\":\"X\",\"Version\":\"1\"}")));
		assertEquals(Optional.of("Y"), ServerHello.extractName(new GenericGMCPCommand("core.hello", "{\"client\":\"Y\"}")));
	}

	@Test
	public void ignoresOtherOrBrokenMessages() {
		assertTrue(ServerHello.extractName(new GenericGMCPCommand("Server.Hello", "{\"client\":\"X\"}")).isEmpty());
		assertTrue(ServerHello.extractName(new GenericGMCPCommand("Core.Hello", "{}")).isEmpty());
		assertTrue(ServerHello.extractName(new GenericGMCPCommand("Core.Hello", "{\"client\":\"\"}")).isEmpty());
		assertTrue(ServerHello.extractName(new GenericGMCPCommand("Core.Hello", "not json")).isEmpty());
	}
}
