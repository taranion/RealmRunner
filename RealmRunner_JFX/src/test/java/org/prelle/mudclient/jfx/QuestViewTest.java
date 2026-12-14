package org.prelle.mudclient.jfx;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.prelle.mudevents.game.Quest;
import org.prelle.mudevents.game.QuestObjective;
import org.prelle.mudevents.game.QuestState;
import org.prelle.mudevents.game.QuestType;

public class QuestViewTest {

	private static Quest quest(String id, QuestType type, String group, QuestState state) {
		return new Quest(id, id, null, type, group, state, null, List.of(), List.of());
	}

	@Test
	public void testStateText() {
		assertEquals("✔", QuestView.stateText(new QuestObjective("a", "A", null, true, 5, 5)));
		assertEquals("2/5", QuestView.stateText(new QuestObjective("a", "A", null, false, 2, 5)));
		assertEquals("○", QuestView.stateText(new QuestObjective("a", "A", null, false)));
		assertEquals("○", QuestView.stateText(new QuestObjective("a", "A", null, false, 0, 1)), "Single step is binary");
	}

	@Test
	public void testGrouping() {
		Map<String, List<Quest>> sections = QuestView.groupQuests(List.of(
				quest("q1", QuestType.QUEST, "Current Quests", QuestState.COMPLETED),
				quest("a1", QuestType.ACHIEVEMENT, null, QuestState.ACTIVE),
				quest("q2", QuestType.QUEST, "Current Quests", QuestState.ACTIVE)));
		assertEquals(List.of("Current Quests", "Achievements"), new ArrayList<>(sections.keySet()));
		assertEquals("q2", sections.get("Current Quests").get(0).id(), "Active quests first");
	}

	@Test
	public void testNoGroups() {
		Map<String, List<Quest>> sections = QuestView.groupQuests(List.of(
				quest("q1", QuestType.QUEST, null, QuestState.ACTIVE)));
		assertTrue(sections.containsKey(null));
		assertEquals(1, sections.size());
	}
}
