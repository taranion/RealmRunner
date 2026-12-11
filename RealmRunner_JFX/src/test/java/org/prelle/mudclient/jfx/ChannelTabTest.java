package org.prelle.mudclient.jfx;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.prelle.mudevents.game.ChannelDefinition;
import org.prelle.mudevents.game.ChannelType;

import javafx.application.Platform;
import javafx.scene.shape.Circle;

public class ChannelTabTest {

	@BeforeAll
	public static void initJFX() {
		try {
			Platform.startup(() -> {});
		} catch (IllegalStateException ignored) {
			// Already initialized
		}
	}

	@Test
	public void testChannelTabWithDefinition() {
		ChannelDefinition def = new ChannelDefinition("ooc", "Out of Character", ChannelType.OOC, "#00ff00", 2);
		ChannelTab tab = new ChannelTab(def);

		assertEquals("ooc", tab.getChannelId());
		assertEquals("Out of Character", tab.getText());
		assertEquals(ChannelType.OOC, tab.getType());
		assertNotNull(tab.getGraphic());
		assertTrue(tab.getGraphic() instanceof Circle);
		assertTrue(tab.getStyleClass().contains("channel-type-ooc"));
	}

	@Test
	public void testUpdateDefinition() {
		ChannelTab tab = new ChannelTab("chat", "Chat");
		assertEquals("Chat", tab.getText());

		ChannelDefinition def = new ChannelDefinition("chat", "Plaudern", ChannelType.IC, "#00ffff", 6);
		tab.updateDefinition(def);

		assertEquals("Plaudern", tab.getText());
		assertEquals(ChannelType.IC, tab.getType());
		assertNotNull(tab.getGraphic());
		assertTrue(tab.getGraphic() instanceof Circle);
		assertTrue(tab.getStyleClass().contains("channel-type-ic"));
	}

	@Test
	public void testStripAnsi() {
		String colored = "\u001B[31mRed Text\u001B[0m";
		String stripped = ChannelTab.stripANSI(colored);
		assertEquals("Red Text", stripped);
	}
}
