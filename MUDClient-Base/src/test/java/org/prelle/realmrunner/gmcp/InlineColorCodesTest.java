package org.prelle.realmrunner.gmcp;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.prelle.mud4j.gmcp.GMCPManager;
import org.prelle.mudevents.PipeEvent;
import org.prelle.mudevents.game.ChannelMessageEvent;

public class InlineColorCodesTest {

	private final static String E = "\u001b[";

	@Test
	public void testXterm256AndLetters() {
		String out = InlineColorCodes.toAnsi("$x238[$x196D$x202I$x238] $cDemon: Welcome valares$w  ");
		assertEquals(E+"38;5;238m[" + E+"38;5;196mD" + E+"38;5;202mI" + E+"38;5;238m] " + E+"36mDemon: Welcome valares" + E+"0m  " + E+"0m", out);
	}

	@Test
	public void testBrightAndLiteralDollar() {
		assertEquals(E+"91mAlarm" + E+"0m costs $$5".replace("$$", "$") + E+"0m",
				InlineColorCodes.toAnsi("$RAlarm$w costs $$5"));
	}

	@Test
	public void testPlainTextUnchanged() {
		assertEquals("It costs $5 and $100", InlineColorCodes.toAnsi("It costs $5 and $100"));
		assertEquals("Use $whatever you like", InlineColorCodes.toAnsi("Use $whatever you like"));
		assertNull(InlineColorCodes.toAnsi(null));
	}

	@Test
	public void testChannelMessageConverted() {
		GMCPClient client = new GMCPClient();
		List<PipeEvent> out = client.onReceiveFromRemote(GMCPManager.decode("comm.channel",
				"{ \"chan\": \"gossip\", \"msg\": \"$x238[$x135G$x238] $cDemon: Welcome valares$w  \", \"player\": \"Valares\" }"));
		ChannelMessageEvent ev = assertInstanceOf(ChannelMessageEvent.class, out.get(0));
		assertTrue(ev.message().startsWith(E+"38;5;238m["));
		assertFalse(ev.message().contains("$x"));
	}

	@Test
	public void testStripItemNames() {
		assertEquals("staff of insight", InlineColorCodes.strip("$Ystaff $wof $Binsight$n"));
		assertEquals("an Adventurer's Helm", InlineColorCodes.strip("$wan $YA$Gd$Yv$Ge$Yn$Gt$Yu$Gr$Ye$Gr$Y'$Gs $YH$Ge$Yl$Gm$n"));
		assertEquals("The Royal Seal", InlineColorCodes.strip("The $BR$Yo$By$Ya$Bl $CS$ceal$N"));
		assertEquals("(Uncommon) an Adventurer's Cape", InlineColorCodes.strip("$G($WUncommon$G)$w $wan $YA$Gd$Yv$Ge$Yn$Gt$Yu$Gr$Ye$Gr$Y'$Gs $YC$Ga$Yp$Ge$n"));
		assertEquals("a crystal fountain", InlineColorCodes.strip("a crystal fountain"));
		assertEquals("Use $whatever", InlineColorCodes.strip("Use $whatever"));
	}
}
