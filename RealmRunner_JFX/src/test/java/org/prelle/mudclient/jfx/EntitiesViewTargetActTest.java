package org.prelle.mudclient.jfx;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.prelle.mudevents.game.EntityAction;
import org.prelle.mudevents.game.EntityItem;

class EntitiesViewTargetActTest {

	@Test
	void serverProvidedActionsTakePriority() {
		List<EntityAction> serverActions = List.of(
				new EntityAction("Talk", "talk merchant", "💬", "success"),
				new EntityAction("Trade", "list", "🪙", "normal"));
		EntityItem merchant = new EntityItem("m1", "Old Merchant", null, "mobile", "merchant", serverActions);

		List<EntityAction> resolved = EntitiesView.resolveActions(merchant);
		assertEquals(serverActions, resolved);
	}

	@Test
	void itemDefaultsToLookExamineAndGet() {
		EntityItem sword = new EntityItem("i1", "Iron Sword", null, "item", "sword", List.of());

		List<String> commands = EntitiesView.resolveActions(sword).stream()
				.map(EntityAction::command)
				.toList();
		assertEquals(List.of("look sword", "examine sword", "get sword"), commands);
	}

	@Test
	void mobileDefaultsToLookExamineAndAttack() {
		EntityItem goblin = new EntityItem("mob1", "Angry Goblin", null, "mobile", "goblin", null);

		List<String> commands = EntitiesView.resolveActions(goblin).stream()
				.map(EntityAction::command)
				.toList();
		assertEquals(List.of("look goblin", "examine goblin", "attack goblin"), commands);
	}

	@Test
	void playerDefaultsToLookAndExamineOnly() {
		EntityItem player = new EntityItem("p1", "Valares", null, "player", null, List.of());

		List<String> commands = EntitiesView.resolveActions(player).stream()
				.map(EntityAction::command)
				.toList();
		assertEquals(List.of("look Valares", "examine Valares"), commands);
	}

	@Test
	void nullEntityYieldsEmptyActions() {
		assertTrue(EntitiesView.resolveActions(null).isEmpty());
	}
}
