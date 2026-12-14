package org.prelle.realmrunner.gmcp;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.prelle.mud4j.gmcp.GMCPManager;
import org.prelle.mudevents.PipeEvent;
import org.prelle.mudevents.game.Quest;
import org.prelle.mudevents.game.QuestListEvent;
import org.prelle.mudevents.game.QuestState;
import org.prelle.mudevents.game.QuestType;

/**
 * IRE.Tasks.* is translated into a QuestListEvent with the complete quest log
 */
public class IRETasksTest {

	private final static String LIST = "[{\"id\":\"184\",\"name\":\"For the sake of the village\",\"type\":\"quests\","
			+ "\"cmd\":\"quest For the sake of the village\",\"desc\":\"Help the elder.\",\"status\":\"0\",\"group\":\"Current Quests\"},"
			+ "{\"id\":\"313\",\"name\":\"Apostate\",\"type\":\"achievements\",\"cmd\":\"achievement apostate\","
			+ "\"desc\":\"Destroy a Shrine.\",\"status\":\"0\",\"group\":\"Sects\"}]";

	private static QuestListEvent questList(List<PipeEvent> out) {
		return out.stream().filter(e -> e instanceof QuestListEvent).map(e -> (QuestListEvent)e).findFirst().orElseThrow();
	}

	@Test
	public void testList() {
		GMCPClient client = new GMCPClient();
		QuestListEvent ev = questList(client.onReceiveFromRemote(GMCPManager.decode("IRE.Tasks.List", LIST)));
		assertEquals(2, ev.quests().size());
		Quest quest = ev.quests().get(0);
		assertEquals("184", quest.id());
		assertEquals("For the sake of the village", quest.name());
		assertEquals("Help the elder.", quest.description());
		assertEquals(QuestType.QUEST, quest.type());
		assertEquals("Current Quests", quest.group());
		assertEquals(QuestState.ACTIVE, quest.state());
		assertEquals(1, quest.actions().size());
		assertEquals("Info", quest.actions().get(0).name());
		assertEquals("quest For the sake of the village", quest.actions().get(0).command());
		assertTrue(quest.objectives().isEmpty());
		assertEquals(QuestType.ACHIEVEMENT, ev.quests().get(1).type());
	}

	@Test
	public void testUpdateAndCompleted() {
		GMCPClient client = new GMCPClient();
		client.onReceiveFromRemote(GMCPManager.decode("IRE.Tasks.List", LIST));

		// Update changes a single entry, the complete list is emitted
		QuestListEvent ev = questList(client.onReceiveFromRemote(GMCPManager.decode("IRE.Tasks.Update",
				"[{\"id\":\"184\",\"name\":\"For the sake of the village\",\"type\":\"quests\",\"desc\":\"Find the cart.\",\"status\":\"0\"}]")));
		assertEquals(2, ev.quests().size());
		assertEquals("Find the cart.", ev.quests().get(0).description());

		// Completed marks entries as done, even without status
		ev = questList(client.onReceiveFromRemote(GMCPManager.decode("IRE.Tasks.Completed",
				"[{\"id\":\"313\",\"name\":\"Apostate\",\"type\":\"achievements\"}]")));
		assertEquals(2, ev.quests().size());
		assertEquals(QuestState.COMPLETED, ev.quests().get(1).state());

		// A new list replaces everything
		ev = questList(client.onReceiveFromRemote(GMCPManager.decode("IRE.Tasks.List", "[]")));
		assertTrue(ev.quests().isEmpty());
	}
}
