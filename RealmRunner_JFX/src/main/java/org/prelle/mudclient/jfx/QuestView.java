package org.prelle.mudclient.jfx;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import org.prelle.mudevents.game.EntityAction;
import org.prelle.mudevents.game.Quest;
import org.prelle.mudevents.game.QuestListEvent;
import org.prelle.mudevents.game.QuestObjective;
import org.prelle.mudevents.game.QuestState;

import atlantafx.base.theme.Styles;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/**
 * Displays the quest log of the character (from GMCP <code>Char.Quests</code>,
 * <code>IRE.Tasks</code> or any other source producing a {@link QuestListEvent}).
 * <p>
 * Quests are grouped (by their group or, if missing, by their type). Every quest
 * is a card with an optional description and its objectives. Fulfilled objectives
 * get a check mark, counting objectives show their progress (<code>current/required</code>).
 * Actions of a quest (e.g. info, abandon) are offered as buttons that send their
 * command to the MUD.
 */
public class QuestView extends VBox {

	private final static Logger logger = System.getLogger("realmrunner.quests");

	private final VBox questList;
	private final Label placeholderLabel;
	private Consumer<String> commandSender;

	//-------------------------------------------------------------------
	public QuestView() {
		getStyleClass().add("quest-view");
		setSpacing(4);

		questList = new VBox(6);
		questList.getStyleClass().add("quest-list");
		questList.setPadding(new Insets(4));

		placeholderLabel = new Label("No quests.");
		placeholderLabel.getStyleClass().add("quest-placeholder");
		questList.getChildren().add(placeholderLabel);

		ScrollPane scrollPane = new ScrollPane(questList);
		scrollPane.getStyleClass().add("quest-scroll");
		scrollPane.setFitToWidth(true);
		scrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
		VBox.setVgrow(scrollPane, Priority.ALWAYS);

		getChildren().add(scrollPane);
	}

	//-------------------------------------------------------------------
	/**
	 * @param commandSender Receives the command of a quest action, when the user clicks it
	 */
	public void setCommandSender(Consumer<String> commandSender) {
		this.commandSender = commandSender;
	}

	//-------------------------------------------------------------------
	/**
	 * Replace the displayed quests with the content of the event
	 */
	public void handleQuestList(QuestListEvent event) {
		if (event == null) return;
		if (!Platform.isFxApplicationThread()) {
			Platform.runLater(() -> handleQuestList(event));
			return;
		}
		logger.log(Level.DEBUG, "Show {0} quests", event.quests().size());

		questList.getChildren().clear();
		if (event.quests().isEmpty()) {
			questList.getChildren().add(placeholderLabel);
			return;
		}

		Map<String, List<Quest>> sections = groupQuests(event.quests());
		boolean showHeaders = sections.size() > 1 || !sections.containsKey(null);
		for (Map.Entry<String, List<Quest>> section : sections.entrySet()) {
			if (showHeaders) {
				Label header = new Label(section.getKey() != null ? section.getKey() : "Quests");
				header.getStyleClass().add("quest-group");
				header.setMaxWidth(Double.MAX_VALUE);
				questList.getChildren().add(header);
			}
			for (Quest quest : section.getValue()) {
				questList.getChildren().add(createQuestCard(quest));
			}
		}
	}

	//-------------------------------------------------------------------
	/**
	 * Group quests by their group - or by type, if there is no group.
	 * Sections keep the order in which they first appear. Within a section
	 * active quests come first, otherwise the server order is kept.
	 */
	static Map<String, List<Quest>> groupQuests(List<Quest> quests) {
		Map<String, List<Quest>> sections = new LinkedHashMap<>();
		for (Quest quest : quests) {
			sections.computeIfAbsent(sectionName(quest), k -> new ArrayList<>()).add(quest);
		}
		sections.values().forEach(list -> list.sort(Comparator.comparing(Quest::isFinished)));
		return sections;
	}

	//-------------------------------------------------------------------
	private static String sectionName(Quest quest) {
		if (quest.group() != null && !quest.group().isBlank()) return quest.group();
		return switch (quest.type()) {
		case ACHIEVEMENT -> "Achievements";
		case TASK        -> "Tasks";
		default          -> null;
		};
	}

	//-------------------------------------------------------------------
	private VBox createQuestCard(Quest quest) {
		VBox card = new VBox(4);
		card.getStyleClass().add("quest-card");
		if (quest.state() == QuestState.COMPLETED) card.getStyleClass().add("quest-complete");
		if (quest.state() == QuestState.FAILED)    card.getStyleClass().add("quest-failed");

		Label name = new Label(quest.name() != null ? quest.name() : "?");
		name.getStyleClass().add("quest-name");
		name.setWrapText(true);
		name.setMaxWidth(Double.MAX_VALUE);
		HBox.setHgrow(name, Priority.ALWAYS);
		HBox header = new HBox(6, name);
		header.setAlignment(Pos.CENTER_LEFT);
		switch (quest.state()) {
		case FAILED    -> header.getChildren().add(createBadge("Failed", "quest-badge-failed"));
		case COMPLETED -> header.getChildren().add(createBadge("Complete", "quest-badge-complete"));
		default -> {}
		}
		card.getChildren().add(header);

		if (quest.description() != null && !quest.description().isBlank()) {
			Label desc = new Label(quest.description().strip());
			desc.getStyleClass().add("quest-description");
			desc.setWrapText(true);
			card.getChildren().add(desc);
		}

		for (QuestObjective objective : quest.objectives()) {
			card.getChildren().add(createObjectiveRow(objective));
		}

		if (!quest.actions().isEmpty()) {
			FlowPane actionsPane = new FlowPane(4, 4);
			actionsPane.setAlignment(Pos.CENTER_LEFT);
			for (EntityAction action : quest.actions()) {
				if (action != null && action.command() != null && !action.command().isBlank()) {
					actionsPane.getChildren().add(createActionButton(action));
				}
			}
			card.getChildren().add(actionsPane);
		}
		return card;
	}

	//-------------------------------------------------------------------
	private Label createBadge(String text, String styleClass) {
		Label badge = new Label(text);
		badge.getStyleClass().addAll("quest-badge", styleClass);
		badge.setMinWidth(Region.USE_PREF_SIZE);
		return badge;
	}

	//-------------------------------------------------------------------
	private Button createActionButton(EntityAction action) {
		String text = (action.emoji() != null && !action.emoji().isBlank() ? action.emoji() + " " : "")
				+ (action.name() != null ? action.name() : action.command());
		Button btn = new Button(text);
		btn.getStyleClass().addAll("quest-action-btn", Styles.SMALL);
		String color = action.color() != null ? action.color().toLowerCase() : "";
		if ("danger".equals(color)) {
			btn.getStyleClass().add(Styles.DANGER);
		} else if ("success".equals(color)) {
			btn.getStyleClass().add(Styles.SUCCESS);
		}
		btn.setTooltip(new Tooltip(action.command()));
		btn.setOnAction(ev -> {
			if (commandSender != null) {
				commandSender.accept(action.command());
			} else {
				logger.log(Level.WARNING, "No command sender set, cannot send: {0}", action.command());
			}
		});
		return btn;
	}

	//-------------------------------------------------------------------
	private HBox createObjectiveRow(QuestObjective objective) {
		Label state = new Label(stateText(objective));
		state.getStyleClass().add("quest-objective-state");
		state.getStyleClass().add(objective.done() ? "quest-objective-state-done" : "quest-objective-state-open");
		state.setMinWidth(Region.USE_PREF_SIZE);

		String text = objective.title() != null ? objective.title() : objective.description();
		Label title = new Label(text != null ? text : "");
		title.getStyleClass().add("quest-objective-desc");
		if (objective.done()) title.getStyleClass().add("quest-objective-done");
		title.setWrapText(true);
		HBox.setHgrow(title, Priority.ALWAYS);
		// The longer description is only shown on demand
		if (objective.title() != null && objective.description() != null && !objective.description().isBlank()) {
			Tooltip tip = new Tooltip(objective.description().strip());
			tip.setWrapText(true);
			tip.setMaxWidth(400);
			title.setTooltip(tip);
		}

		HBox row = new HBox(6, state, title);
		row.getStyleClass().add("quest-objective");
		row.setAlignment(Pos.TOP_LEFT);
		return row;
	}

	//-------------------------------------------------------------------
	static String stateText(QuestObjective objective) {
		if (objective.done()) return "✔";
		if (objective.hasProgress()) return (objective.current() != null ? objective.current() : 0) + "/" + objective.required();
		return "○";
	}

}
