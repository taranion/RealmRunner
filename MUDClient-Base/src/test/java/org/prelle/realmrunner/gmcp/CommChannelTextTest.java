package org.prelle.realmrunner.gmcp;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.prelle.mud4j.gmcp.GMCPManager;
import org.prelle.mudevents.PipeEvent;
import org.prelle.mudevents.game.ChannelMessageEvent;

/**
 * IRE style Comm.Channel.Text becomes a ChannelMessageEvent (shown in the channel tabs)
 */
public class CommChannelTextTest {

	@Test
	public void testChannelText() {
		GMCPClient client = new GMCPClient();
		List<PipeEvent> out = client.onReceiveFromRemote(GMCPManager.decode("Comm.Channel.Text",
				"{\"channel\":\"vivi\",\"talker\":\"Vivi Lux\",\"text\":\"\\u001b[38;5;219m✦\\u001b[39m in your earpiece\"}"));
		assertEquals(1, out.size());
		ChannelMessageEvent ev = assertInstanceOf(ChannelMessageEvent.class, out.get(0));
		assertEquals("vivi", ev.channelId());
		assertEquals("Vivi Lux", ev.sender());
		assertEquals("\u001b[38;5;219m✦\u001b[39m in your earpiece", ev.message());
	}

	@Test
	public void testCommChannelWithLine() {
		GMCPClient client = new GMCPClient();
		List<PipeEvent> out = client.onReceiveFromRemote(GMCPManager.decode("Comm.Channel",
				"{\"channel\":\"newbie\",\"msg\":\"Welcome Taranion\",\"sender\":\"Argus\",\"line\":\"-{Newbie}- Argus: Welcome Taranion\",\"player\":\"Argus\",\"chan\":\"newbie\"}"));
		ChannelMessageEvent ev = assertInstanceOf(ChannelMessageEvent.class, out.get(0));
		assertEquals("newbie", ev.channelId());
		assertEquals("Argus", ev.sender());
		assertEquals("-{Newbie}- Argus: Welcome Taranion", ev.message());
	}
}
