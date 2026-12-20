package org.prelle.realmrunner.link;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.prelle.realmrunner.link.MUDLink.Action;
import org.prelle.realmrunner.link.MUDLink.MenuEntry;

/**
 * Tests links following the Mudlet OSC 8 hyperlink standard
 */
public class MUDLinkTest {

	//-------------------------------------------------------------------
	@Test
	void encodeLikeEncodeURIComponent() {
		assertEquals("cast%20fireball%3F%20%2B%20%C3%BC", MUDLink.encode("cast fireball? + ü"));
		assertEquals("cast fireball? + ü", MUDLink.decode("cast%20fireball%3F%20%2B%20%C3%BC"));
		// '+' is not a space
		assertEquals("a+b", MUDLink.decode("a+b"));
	}

	//-------------------------------------------------------------------
	@Test
	void sendAndPrompt() {
		MUDLink send = MUDLink.parse("send:cast%20fireball");
		assertEquals(Action.SEND, send.action());
		assertEquals("send:cast%20fireball", send.clickURI());
		assertEquals("cast fireball", MUDLink.commandOf(send.clickURI(), false));
		assertEquals("Send: cast fireball", send.displayTooltip());

		MUDLink prompt = MUDLink.parse("prompt:cast%20fireball");
		assertEquals(Action.PROMPT, prompt.action());
		assertEquals("Prompt: cast fireball", prompt.displayTooltip());

		// send: without command sends an empty line
		assertEquals("", MUDLink.commandOf("send:", false));
	}

	//-------------------------------------------------------------------
	@Test
	void configFromStandard() {
		MUDLink link = MUDLink.parse("send:attack?config=%7B%22style%22%3A%7B%22color%22%3A%22red%22%7D%7D");
		assertEquals("send:attack", link.uri());
		assertTrue(link.config().has("style"), "Unknown members are kept");
		assertNull(link.tooltip());

		link = MUDLink.parse("send:examine%20gate?config=" + MUDLink.encode("{\"tooltip\": \"Examine the iron gate\"}"));
		assertEquals("Examine the iron gate", link.displayTooltip());
	}

	//-------------------------------------------------------------------
	@Test
	void menuRunsFirstItem() {
		String config = "{\"title\": {\"text\": \"Stew\", \"style\": {\"bold\": true}},"
				+ " \"menu\": [{\"Eat\": \"send:eat%20stew\"}, \"-\", {\"Smell\": \"smell stew\"}, {\"Bad\": \"local:\"}, 42]}";
		MUDLink link = MUDLink.parse("send:eat%20stew?config=" + MUDLink.encode(config));
		assertEquals("Stew", link.title());
		assertEquals(List.of(new MenuEntry("Eat", "send:eat%20stew"), MenuEntry.separator(), new MenuEntry("Smell", "smell stew")),
				link.menu(), "local: items and other items are dropped");
		assertFalse(link.opensMenuOnClick());
		assertEquals("send:eat%20stew", link.clickURI());
		assertTrue(link.displayTooltip().endsWith("Right-click for menu"));
		// A menu item without scheme is sent as written
		assertEquals(Action.COMMAND, link.menu().get(2).action());
		assertEquals("smell stew", link.menu().get(2).command());
	}

	//-------------------------------------------------------------------
	@Test
	void localLinkOpensMenu() {
		MUDLink link = new MUDLink("local:", null, null, List.of(new MenuEntry("Help", "send:help")));
		assertTrue(link.opensMenuOnClick());
		assertNull(link.clickURI());
		// local: without menu does nothing
		assertNull(MUDLink.parse("local:").clickURI());
	}

	//-------------------------------------------------------------------
	@Test
	void unsupportedSchemesAreNoLinks() {
		assertFalse(MUDLink.parse("file:///etc/passwd").isSupported());
		assertFalse(MUDLink.parse("javascript:alert(1)").isSupported());
		assertFalse(MUDLink.parse("look").isSupported(), "Only menu items may omit the scheme");
		assertTrue(MUDLink.parse("https://www.example.com").isSupported());
		assertTrue(MUDLink.parse("mailto:a@example.com").isSupported());
	}

	//-------------------------------------------------------------------
	@Test
	void webAddressKeepsOwnParameters() {
		MUDLink link = MUDLink.parse("https://example.com/a?b=1&config=" + MUDLink.encode("{\"tooltip\":\"T\"}") + "&c=2");
		assertEquals("https://example.com/a?b=1&c=2", link.uri());
		assertEquals("T", link.tooltip());
		// Only a JSON object counts as configuration
		assertEquals("https://example.com/?config=abc", MUDLink.parse("https://example.com/?config=abc").uri());
	}

	//-------------------------------------------------------------------
	@Test
	void roundTrip() {
		MUDLink link = new MUDLink("local:", "Help", "click to see menu",
				List.of(new MenuEntry("help", MUDLink.sendURI("help")), MenuEntry.separator(), new MenuEntry("help index", MUDLink.sendURI("help index"))));
		String uri = link.toOsc8URI();
		assertTrue(uri.startsWith("local:?config=%7B"), uri);
		assertTrue(uri.chars().allMatch(c -> c > 0x20 && c < 0x7f), "Only printable ASCII: " + uri);
		MUDLink parsed = MUDLink.parse(uri);
		assertEquals(link.uri(), parsed.uri());
		assertEquals(link.title(), parsed.title());
		assertEquals(link.tooltip(), parsed.tooltip());
		assertEquals(link.menu(), parsed.menu());
		// Without configuration the URI stays unchanged
		assertEquals("send:look", new MUDLink("send:look", null, null, null).toOsc8URI());
	}

}
