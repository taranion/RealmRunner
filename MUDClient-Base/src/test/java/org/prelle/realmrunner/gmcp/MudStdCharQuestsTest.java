package org.prelle.realmrunner.gmcp;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.prelle.mud4j.gmcp.GMCPManager;
import org.prelle.mudevents.PipeEvent;
import org.prelle.mudevents.game.Quest;
import org.prelle.mudevents.game.QuestListEvent;
import org.prelle.mudevents.game.QuestState;

/**
 * mudstd.char.quests is translated into a QuestListEvent
 */
public class MudStdCharQuestsTest {

	private static QuestListEvent questList(List<PipeEvent> out) {
		return out.stream().filter(e -> e instanceof QuestListEvent).map(e -> (QuestListEvent)e).findFirst().orElseThrow();
	}

	@Test
	public void testQuests() {
		GMCPClient client = new GMCPClient();
		QuestListEvent ev = questList(client.onReceiveFromRemote(GMCPManager.decode("mudstd.char.quests",
				"[{\"id\":\"arrival\",\"name\":\"Finding Your Feet\",\"group\":\"Main Story\","
				+ "\"actions\":[{\"name\":\"Abandon\",\"command\":\"quest abandon arrival\",\"color\":\"danger\"}],"
				+ "\"objectives\":[{\"id\":\"look\",\"title\":\"Look around\",\"done\":true},"
				+ "{\"id\":\"rats\",\"title\":\"Clear the cellar\",\"done\":false,\"current\":2,\"required\":5}]},"
				+ "{\"id\":\"apostate\",\"name\":\"Apostate\",\"type\":\"achievement\",\"state\":\"completed\"}]")));
		assertEquals(2, ev.quests().size());
		Quest arrival = ev.quests().get(0);
		assertEquals("Main Story", arrival.group());
		assertEquals("quest abandon arrival", arrival.actions().get(0).command());
		assertEquals("danger", arrival.actions().get(0).color());
		assertEquals(2, arrival.objectives().size());
		assertEquals(5, arrival.objectives().get(1).required());
		assertEquals(QuestState.COMPLETED, ev.quests().get(1).state());

		// Each message replaces the complete log
		ev = questList(client.onReceiveFromRemote(GMCPManager.decode("mudstd.char.quests", "[{\"id\":\"new\",\"name\":\"New\"}]")));
		assertEquals(List.of("new"), ev.quests().stream().map(Quest::id).toList());
	}
}
