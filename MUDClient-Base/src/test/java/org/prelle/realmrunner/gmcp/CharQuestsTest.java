package org.prelle.realmrunner.gmcp;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.prelle.mud4j.gmcp.GMCPManager;
import org.prelle.mudevents.PipeEvent;
import org.prelle.mudevents.game.Quest;
import org.prelle.mudevents.game.QuestListEvent;
import org.prelle.mudevents.game.QuestObjective;
import org.prelle.mudevents.game.QuestState;
import org.prelle.mudevents.game.QuestType;

/**
 * Char.Quests is translated into a QuestListEvent
 */
public class CharQuestsTest {

	@Test
	public void testQuests() {
		GMCPClient client = new GMCPClient();
		List<PipeEvent> out = client.onReceiveFromRemote(GMCPManager.decode("Char.Quests",
				"{\"quests\":[{\"failed\":0,\"force_show\":1,\"priority\":1,\"objectives\":["
				+ "{\"current\":0,\"done\":0,\"required\":1,\"desc\":\"Look around you with look\",\"cmd\":\"look\"},"
				+ "{\"current\":2,\"done\":0,\"required\":5,\"desc\":\"Kill five rats\"}],"
				+ "\"name\":\"Finding Your Feet\",\"complete\":0,\"id\":\"arrival\"},"
				+ "{\"failed\":1,\"complete\":0,\"id\":\"lost\",\"objectives\":[]},"
				+ "{\"failed\":0,\"complete\":1,\"id\":\"done\",\"name\":\"Done\"}]}"));
		QuestListEvent ev = out.stream().filter(e -> e instanceof QuestListEvent).map(e -> (QuestListEvent)e).findFirst().orElseThrow();
		assertEquals(3, ev.quests().size());
		Quest arrival = ev.quests().get(0);
		assertEquals("arrival", arrival.id());
		assertEquals("Finding Your Feet", arrival.name());
		assertEquals(QuestType.QUEST, arrival.type());
		assertEquals(QuestState.ACTIVE, arrival.state());
		assertEquals(1, arrival.priority());
		assertTrue(arrival.actions().isEmpty());
		assertEquals(2, arrival.objectives().size());

		QuestObjective look = arrival.objectives().get(0);
		assertEquals("Look around you with look", look.title());
		assertFalse(look.done());
		assertFalse(look.hasProgress(), "Single step objectives are binary");
		assertNull(look.required());

		QuestObjective rats = arrival.objectives().get(1);
		assertTrue(rats.hasProgress());
		assertEquals(2, rats.current());
		assertEquals(5, rats.required());

		Quest lost = ev.quests().get(1);
		assertEquals(QuestState.FAILED, lost.state());
		assertEquals("lost", lost.name(), "Missing name falls back to id");
		assertTrue(lost.objectives().isEmpty());

		assertEquals(QuestState.COMPLETED, ev.quests().get(2).state());
	}
}
