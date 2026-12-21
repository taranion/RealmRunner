package org.prelle.mudclient.jfx.trigger;

import java.io.IOException;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.util.ArrayList;
import java.util.List;

import org.prelle.realmrunner.feature.trigger.TriggerEngine;
import org.prelle.realmrunner.feature.trigger.TriggerMatcher;
import org.prelle.realmrunner.feature.trigger.TriggerMatcher.GroupValue;
import org.prelle.realmrunner.feature.trigger.TriggerMatcher.MatchPreview;
import org.prelle.realmrunner.feature.trigger.TriggerMatcher.TestResult;
import org.prelle.realmrunner.feature.trigger.TriggerRule;
import org.prelle.realmrunner.feature.trigger.TriggerScope;
import org.prelle.realmrunner.feature.trigger.TriggerStore;
import org.prelle.realmrunner.network.MUDSession;

import atlantafx.base.controls.ToggleSwitch;
import atlantafx.base.theme.Styles;
import javafx.animation.PauseTransition;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Separator;
import javafx.scene.control.Spinner;
import javafx.scene.control.SpinnerValueFactory;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

/**
 * Editor view for managing world-level and account-level regex triggers,
 * featuring debounced live validation against pasted sample game output and
 * preview of captured groups and rendered commands.
 */
public class TriggerEditorView extends VBox {

	private static final Logger logger = System.getLogger("realmrunner.triggers");
	private static final Duration VALIDATION_DEBOUNCE = Duration.millis(250);

	private MUDSession session;
	private TriggerScope activeScope = TriggerScope.WORLD;

	private final List<TriggerRule> worldRules = new ArrayList<>();
	private final List<TriggerRule> accountRules = new ArrayList<>();
	private final ObservableList<TriggerRule> displayedRules = FXCollections.observableArrayList();

	private final ToggleGroup scopeGroup = new ToggleGroup();
	private final ToggleButton tbWorld = new ToggleButton("World");
	private final ToggleButton tbAccount = new ToggleButton("Account");
	private final Label lbScopeHint = new Label();

	private final ListView<TriggerRule> lvRules = new ListView<>(displayedRules);
	private final Button btnAdd = new Button("+ New");
	private final Button btnDuplicate = new Button("Duplicate");
	private final Button btnDelete = new Button("Delete");
	private final Button btnUp = new Button("↑");
	private final Button btnDown = new Button("↓");

	private final VBox editorForm = new VBox(10);
	private final Label lbEmptyEditor = new Label("Select a trigger or click \"+ New\" to create one.");
	private final Label lbRuleScope = new Label();
	private final Button btnMoveScope = new Button("Move to Account");
	private final TextField tfName = new TextField();
	private final CheckBox cbEnabled = new CheckBox("Enabled");
	private final CheckBox cbCaseInsensitive = new CheckBox("Case-insensitive");
	private final CheckBox cbStopProcessing = new CheckBox("Stop further triggers on match");
	private final CheckBox cbMultiline = new CheckBox("Multi-line");
	private final Spinner<Integer> spLineWindow = new Spinner<>();
	private final TextField tfPattern = new TextField();
	private final Label lbPatternError = new Label();
	private final Hyperlink hlEnableMultiline = new Hyperlink("Enable multi-line");
	private final HBox multilineHintBox = new HBox(6);
	private final TextField tfCommand = new TextField();
	private final TextArea taSample = new TextArea();

	private final Label lbMatchStatus = new Label();
	private final VBox groupsBox = new VBox(4);
	private final Label lbCommandPreview = new Label();
	private final HBox commandPreviewBox = new HBox(8);

	private final Label lbSaveStatus = new Label();
	private final Button btnRevert = new Button("Revert");
	private final Button btnSave = new Button("Save");

	private final PauseTransition validationTimer = new PauseTransition(VALIDATION_DEBOUNCE);
	private TriggerRule selectedRule;
	private boolean updatingForm;
	private boolean dirty;

	//-------------------------------------------------------------------
	public TriggerEditorView() {
		getStyleClass().add("trigger-editor-view");
		setSpacing(10);
		setPadding(new Insets(12, 14, 12, 14));

		initComponents();
		initLayout();
		initInteractivity();
		setEditorEnabled(false);
	}

	//-------------------------------------------------------------------
	private void initComponents() {
		tbWorld.setToggleGroup(scopeGroup);
		tbAccount.setToggleGroup(scopeGroup);
		tbWorld.setSelected(true);
		tbWorld.getStyleClass().add(Styles.LEFT_PILL);
		tbAccount.getStyleClass().add(Styles.RIGHT_PILL);

		lbScopeHint.getStyleClass().add("trigger-muted");

		lvRules.setPlaceholder(new Label("No triggers defined for this scope."));
		lvRules.setCellFactory(_ -> new TriggerRuleCell(
				() -> activeScope,
				this::canUseAccountScope,
				this::toggleRuleEnabled,
				this::moveRuleToOtherScope,
				this::deleteRule));
		lvRules.getStyleClass().add("trigger-rule-list");

		btnAdd.getStyleClass().addAll(Styles.SMALL, Styles.BUTTON_OUTLINED);
		btnDuplicate.getStyleClass().addAll(Styles.SMALL, Styles.FLAT);
		btnDelete.getStyleClass().addAll(Styles.SMALL, Styles.FLAT, Styles.DANGER);
		btnUp.getStyleClass().addAll(Styles.SMALL, Styles.FLAT);
		btnDown.getStyleClass().addAll(Styles.SMALL, Styles.FLAT);
		btnUp.setTooltip(new Tooltip("Move up (higher priority)"));
		btnDown.setTooltip(new Tooltip("Move down (lower priority)"));

		lbRuleScope.getStyleClass().add("trigger-muted");
		btnMoveScope.getStyleClass().addAll(Styles.SMALL, Styles.BUTTON_OUTLINED);

		tfName.setPromptText("e.g. Auto-greet player");
		tfPattern.setPromptText("e.g. ^(?<who>\\w+) tells you 'hello'$");
		tfPattern.getStyleClass().add("trigger-mono");
		tfCommand.setPromptText("e.g. tell ${who} Hi $1!   ($0, $1, ${name}, $$)");
		tfCommand.getStyleClass().add("trigger-mono");

		spLineWindow.setValueFactory(new SpinnerValueFactory.IntegerSpinnerValueFactory(
				TriggerRule.MIN_LINE_WINDOW, TriggerRule.MAX_LINE_WINDOW, TriggerRule.DEFAULT_LINE_WINDOW));
		spLineWindow.setPrefWidth(72);
		spLineWindow.setEditable(false);
		spLineWindow.disableProperty().bind(cbMultiline.selectedProperty().not());

		lbPatternError.getStyleClass().add("trigger-status-error");
		lbPatternError.setWrapText(true);
		lbPatternError.setVisible(false);
		lbPatternError.setManaged(false);

		Label lbMlHint = new Label("Pattern looks multi-line.");
		lbMlHint.getStyleClass().add("trigger-muted");
		multilineHintBox.setAlignment(Pos.CENTER_LEFT);
		multilineHintBox.getChildren().addAll(lbMlHint, hlEnableMultiline);
		multilineHintBox.setVisible(false);
		multilineHintBox.setManaged(false);

		taSample.setPromptText("Paste sample game output here to test the regex and inspect captured groups...");
		taSample.setPrefRowCount(4);
		taSample.setWrapText(false);
		taSample.getStyleClass().add("trigger-mono");

		lbMatchStatus.getStyleClass().add("trigger-match-status");
		lbCommandPreview.getStyleClass().add("trigger-mono");
		lbCommandPreview.setWrapText(true);

		Label lbCmdPreviewTitle = new Label("Command preview:");
		lbCmdPreviewTitle.getStyleClass().add("trigger-muted");
		commandPreviewBox.setAlignment(Pos.CENTER_LEFT);
		commandPreviewBox.getChildren().addAll(lbCmdPreviewTitle, lbCommandPreview);
		commandPreviewBox.setVisible(false);
		commandPreviewBox.setManaged(false);

		lbEmptyEditor.getStyleClass().add("trigger-muted");
		lbEmptyEditor.setPadding(new Insets(24));

		lbSaveStatus.getStyleClass().add("trigger-muted");
		btnSave.getStyleClass().add(Styles.ACCENT);
		btnRevert.getStyleClass().add(Styles.BUTTON_OUTLINED);
	}

	//-------------------------------------------------------------------
	private void initLayout() {
		// Top scope switcher bar
		Label lbTitle = new Label("Triggers");
		lbTitle.getStyleClass().add(Styles.TITLE_4);
		HBox scopePills = new HBox(0, tbWorld, tbAccount);
		scopePills.setAlignment(Pos.CENTER_LEFT);
		Region headerSpacer = new Region();
		HBox.setHgrow(headerSpacer, Priority.ALWAYS);
		HBox header = new HBox(12, lbTitle, scopePills, lbScopeHint, headerSpacer);
		header.setAlignment(Pos.CENTER_LEFT);

		// Left rule list pane
		HBox listToolbar = new HBox(4, btnAdd, btnDuplicate, btnDelete);
		Region tbSpacer = new Region();
		HBox.setHgrow(tbSpacer, Priority.ALWAYS);
		listToolbar.getChildren().addAll(tbSpacer, btnUp, btnDown);
		listToolbar.setAlignment(Pos.CENTER_LEFT);

		VBox listPane = new VBox(8, listToolbar, lvRules);
		listPane.setPadding(new Insets(10));
		listPane.setMinWidth(250);
		listPane.setPrefWidth(290);
		VBox.setVgrow(lvRules, Priority.ALWAYS);

		// Right editor form
		HBox flagsRow = new HBox(14, cbEnabled, cbCaseInsensitive, cbStopProcessing);
		flagsRow.setAlignment(Pos.CENTER_LEFT);

		Label lbWindow = new Label("Lines window:");
		lbWindow.getStyleClass().add("trigger-muted");
		lbWindow.disableProperty().bind(cbMultiline.selectedProperty().not());
		HBox multilineRow = new HBox(10, cbMultiline, lbWindow, spLineWindow);
		multilineRow.setAlignment(Pos.CENTER_LEFT);

		GridPane fields = new GridPane();
		fields.setHgap(10);
		fields.setVgap(8);

		Label lbName = new Label("Name");
		Label lbPattern = new Label("Regex");
		Label lbCommand = new Label("Command");
		lbName.setMinWidth(72);
		lbPattern.setMinWidth(72);
		lbCommand.setMinWidth(72);

		VBox patternBox = new VBox(3, tfPattern, lbPatternError, multilineHintBox);
		fields.add(lbName, 0, 0);
		fields.add(tfName, 1, 0);
		fields.add(lbPattern, 0, 1);
		fields.add(patternBox, 1, 1);
		fields.add(lbCommand, 0, 2);
		fields.add(tfCommand, 1, 2);
		GridPane.setHgrow(tfName, Priority.ALWAYS);
		GridPane.setHgrow(patternBox, Priority.ALWAYS);
		GridPane.setHgrow(tfCommand, Priority.ALWAYS);

		Label lbVarHint = new Label("Variables: $0 (full match), $1..$n (numbered groups), ${name} (named groups), $$ (literal $).");
		lbVarHint.getStyleClass().add("trigger-muted");
		lbVarHint.setWrapText(true);

		Label lbSampleTitle = new Label("Test with sample game output");
		lbSampleTitle.getStyleClass().add(Styles.TITLE_4);

		VBox previewCard = new VBox(6, lbMatchStatus, groupsBox, commandPreviewBox);
		previewCard.setPadding(new Insets(10));
		previewCard.getStyleClass().add("trigger-preview-card");

		Region scopeRowSpacer = new Region();
		HBox.setHgrow(scopeRowSpacer, Priority.ALWAYS);
		HBox scopeRow = new HBox(10, lbRuleScope, scopeRowSpacer, btnMoveScope);
		scopeRow.setAlignment(Pos.CENTER_LEFT);

		editorForm.getChildren().addAll(
				scopeRow,
				fields,
				lbVarHint,
				flagsRow,
				multilineRow,
				new Separator(),
				lbSampleTitle,
				taSample,
				previewCard);
		editorForm.setPadding(new Insets(12));

		VBox rightContainer = new VBox(lbEmptyEditor, editorForm);
		ScrollPane rightScroll = new ScrollPane(rightContainer);
		rightScroll.setFitToWidth(true);
		rightScroll.getStyleClass().add("trigger-editor-scroll");

		SplitPane split = new SplitPane(listPane, rightScroll);
		split.setDividerPositions(0.32);
		split.getStyleClass().add("rr-card");
		VBox.setVgrow(split, Priority.ALWAYS);

		// Footer
		Region footerSpacer = new Region();
		HBox.setHgrow(footerSpacer, Priority.ALWAYS);
		HBox footer = new HBox(10, lbSaveStatus, footerSpacer, btnRevert, btnSave);
		footer.setAlignment(Pos.CENTER_RIGHT);

		getChildren().addAll(header, split, footer);
	}

	//-------------------------------------------------------------------
	private void initInteractivity() {
		validationTimer.setOnFinished(_ -> runValidationNow());

		scopeGroup.selectedToggleProperty().addListener((_, oldToggle, newToggle) -> {
			if (newToggle == null) {
				// Prevent deselecting both pills
				if (oldToggle != null) {
					oldToggle.setSelected(true);
				}
				return;
			}
			TriggerScope next = (newToggle == tbAccount) ? TriggerScope.ACCOUNT : TriggerScope.WORLD;
			if (next != activeScope) {
				activeScope = next;
				refreshDisplayedList(null);
			}
		});

		lvRules.getSelectionModel().selectedItemProperty().addListener((_, _, rule) -> loadRuleIntoForm(rule));

		btnAdd.setOnAction(_ -> {
			TriggerRule created = new TriggerRule("New Trigger", "", "");
			activeRuleList().add(created);
			markDirty();
			refreshDisplayedList(created);
			tfName.requestFocus();
			tfName.selectAll();
		});

		btnDuplicate.setOnAction(_ -> {
			if (selectedRule == null) return;
			TriggerRule dup = selectedRule.duplicate();
			dup.setName((dup.getName().isBlank() ? "Trigger" : dup.getName()) + " (copy)");
			List<TriggerRule> list = activeRuleList();
			int idx = list.indexOf(selectedRule);
			list.add(idx >= 0 ? idx + 1 : list.size(), dup);
			markDirty();
			refreshDisplayedList(dup);
		});

		btnDelete.setOnAction(_ -> deleteRule(selectedRule));

		btnUp.setOnAction(_ -> moveSelected(-1));
		btnDown.setOnAction(_ -> moveSelected(1));
		btnMoveScope.setOnAction(_ -> moveSelectedToOtherScope());

		tfName.textProperty().addListener((_, _, v) -> {
			if (updatingForm || selectedRule == null) return;
			selectedRule.setName(v != null ? v : "");
			lvRules.refresh();
			markDirty();
		});

		tfPattern.textProperty().addListener((_, _, v) -> {
			if (updatingForm || selectedRule == null) return;
			selectedRule.setPattern(v != null ? v : "");
			lvRules.refresh();
			markDirty();
			scheduleValidation();
		});

		tfCommand.textProperty().addListener((_, _, v) -> {
			if (updatingForm || selectedRule == null) return;
			selectedRule.setCommand(v != null ? v : "");
			markDirty();
			scheduleValidation();
		});

		taSample.textProperty().addListener((_, _, v) -> {
			if (updatingForm || selectedRule == null) return;
			selectedRule.setSampleText(v);
			markDirty();
			scheduleValidation();
		});

		cbEnabled.selectedProperty().addListener((_, _, v) -> {
			if (updatingForm || selectedRule == null) return;
			selectedRule.setEnabled(v);
			lvRules.refresh();
			markDirty();
		});

		cbCaseInsensitive.selectedProperty().addListener((_, _, v) -> {
			if (updatingForm || selectedRule == null) return;
			selectedRule.setCaseInsensitive(v);
			markDirty();
			scheduleValidation();
		});

		cbStopProcessing.selectedProperty().addListener((_, _, v) -> {
			if (updatingForm || selectedRule == null) return;
			selectedRule.setStopProcessing(v);
			markDirty();
		});

		cbMultiline.selectedProperty().addListener((_, _, v) -> {
			if (updatingForm || selectedRule == null) return;
			selectedRule.setMultiline(v);
			markDirty();
			scheduleValidation();
		});

		spLineWindow.valueProperty().addListener((_, _, v) -> {
			if (updatingForm || selectedRule == null || v == null) return;
			selectedRule.setLineWindow(v);
			markDirty();
		});

		hlEnableMultiline.setOnAction(_ -> cbMultiline.setSelected(true));

		btnSave.setOnAction(_ -> saveAll());
		btnRevert.setOnAction(_ -> reloadFromSession());
	}

	//-------------------------------------------------------------------
	public void bindSession(MUDSession session) {
		this.session = session;
		String worldName = (session != null && session.getWorld() != null) ? session.getWorld() : "World";
		String accountLogin = (session != null) ? session.getAccountLogin() : null;

		tbWorld.setText("World: " + worldName);
		if (accountLogin != null) {
			tbAccount.setText("Account: " + accountLogin);
			tbAccount.setDisable(false);
			tbAccount.setTooltip(new Tooltip("Rules applied only when playing as " + accountLogin + " (evaluated before world rules)."));
			lbScopeHint.setText("Account rules run before world rules.");
		} else {
			tbAccount.setText("Account");
			tbAccount.setDisable(true);
			tbAccount.setTooltip(new Tooltip("Connect with a saved account to define account-specific triggers."));
			lbScopeHint.setText("Connect with an account to enable account-specific triggers.");
			activeScope = TriggerScope.WORLD;
			tbWorld.setSelected(true);
		}
		reloadFromSession();
	}

	//-------------------------------------------------------------------
	/**
	 * Opens a new trigger pre-filled with sample text (e.g. from terminal selection),
	 * also copying an escaped regex version into the pattern field so it matches right away.
	 */
	public void openNewTriggerWithSample(String sampleText) {
		String normalized = TriggerMatcher.normalizeLineEndings(sampleText);
		TriggerRule rule = new TriggerRule("New Trigger", escapeForRegex(normalized), "");
		rule.setSampleText(normalized);
		if (normalized.contains("\n")) {
			rule.setMultiline(true);
		}
		activeRuleList().add(rule);
		markDirty();
		refreshDisplayedList(rule);
		runValidationNow();
		tfPattern.requestFocus();
		tfPattern.positionCaret(tfPattern.getText().length());
	}

	//-------------------------------------------------------------------
	private static String escapeForRegex(String text) {
		if (text == null || text.isEmpty()) {
			return "";
		}
		StringBuilder sb = new StringBuilder(text.length() + 16);
		for (int i = 0; i < text.length(); i++) {
			char ch = text.charAt(i);
			if (ch == '\n') {
				sb.append("\\n");
			} else if ("\\.^$*+?()[]{}|".indexOf(ch) >= 0) {
				sb.append('\\').append(ch);
			} else {
				sb.append(ch);
			}
		}
		return sb.toString();
	}

	//-------------------------------------------------------------------
	public void reloadFromSession() {
		worldRules.clear();
		accountRules.clear();
		if (session != null && session.getTriggerEngine() != null) {
			worldRules.addAll(session.getTriggerEngine().getRules(TriggerScope.WORLD));
			if (session.getAccountLogin() != null) {
				accountRules.addAll(session.getTriggerEngine().getRules(TriggerScope.ACCOUNT));
			}
		}
		dirty = false;
		updateSaveState("Loaded.");
		refreshDisplayedList(null);
	}

	//-------------------------------------------------------------------
	public void saveAll() {
		if (session == null) {
			updateSaveState("No active session.");
			return;
		}
		TriggerEngine engine = session.getTriggerEngine();
		if (engine != null) {
			engine.setAllRules(worldRules, accountRules);
		}
		try {
			TriggerStore.saveWorldTriggers(session.getWorld(), worldRules);
			String accountLogin = session.getAccountLogin();
			if (accountLogin != null) {
				TriggerStore.saveAccountTriggers(session.getWorld(), accountLogin, accountRules);
			}
			dirty = false;
			updateSaveState("Saved and active.");
		} catch (IOException e) {
			logger.log(Level.WARNING, "Failed saving triggers for {0}: {1}", session.getWorld(), e.getMessage());
			updateSaveState("Active in session, save failed: " + e.getMessage());
		}
	}

	//-------------------------------------------------------------------
	private List<TriggerRule> activeRuleList() {
		return activeScope == TriggerScope.ACCOUNT ? accountRules : worldRules;
	}

	//-------------------------------------------------------------------
	private void refreshDisplayedList(TriggerRule select) {
		displayedRules.setAll(activeRuleList());
		if (select != null && displayedRules.contains(select)) {
			lvRules.getSelectionModel().select(select);
		} else if (!displayedRules.isEmpty()) {
			lvRules.getSelectionModel().select(0);
		} else {
			loadRuleIntoForm(null);
		}
		updateListButtons();
	}

	//-------------------------------------------------------------------
	private void moveSelected(int delta) {
		if (selectedRule == null) return;
		List<TriggerRule> list = activeRuleList();
		int idx = list.indexOf(selectedRule);
		int target = idx + delta;
		if (idx < 0 || target < 0 || target >= list.size()) return;
		list.remove(idx);
		list.add(target, selectedRule);
		markDirty();
		refreshDisplayedList(selectedRule);
	}

	//-------------------------------------------------------------------
	private void moveSelectedToOtherScope() {
		moveRuleToOtherScope(selectedRule);
	}

	//-------------------------------------------------------------------
	private void moveRuleToOtherScope(TriggerRule moving) {
		if (moving == null) return;
		TriggerScope targetScope = (activeScope == TriggerScope.WORLD) ? TriggerScope.ACCOUNT : TriggerScope.WORLD;
		if (targetScope == TriggerScope.ACCOUNT && !canUseAccountScope()) {
			return;
		}
		List<TriggerRule> source = activeRuleList();
		int idx = source.indexOf(moving);
		if (idx < 0) return;
		List<TriggerRule> target = (targetScope == TriggerScope.ACCOUNT) ? accountRules : worldRules;
		source.remove(idx);
		target.add(moving);
		TriggerRule next = source.isEmpty() ? null : source.get(Math.min(idx, source.size() - 1));
		dirty = true;
		String destLabel = targetScope == TriggerScope.ACCOUNT ? "Account" : "World";
		updateSaveState("Moved \"" + moving.displayName() + "\" to " + destLabel + " (unsaved)");
		refreshDisplayedList(next);
	}

	//-------------------------------------------------------------------
	private void deleteRule(TriggerRule rule) {
		if (rule == null) return;
		List<TriggerRule> list = activeRuleList();
		int idx = list.indexOf(rule);
		if (idx < 0) return;
		list.remove(idx);
		TriggerRule next = list.isEmpty() ? null : list.get(Math.min(idx, list.size() - 1));
		markDirty();
		refreshDisplayedList(next);
	}

	//-------------------------------------------------------------------
	private void toggleRuleEnabled(TriggerRule rule, boolean enabled) {
		if (rule == null || rule.isEnabled() == enabled) return;
		rule.setEnabled(enabled);
		if (rule == selectedRule) {
			updatingForm = true;
			try {
				cbEnabled.setSelected(enabled);
			} finally {
				updatingForm = false;
			}
		}
		if (session != null && session.getTriggerEngine() != null) {
			var live = session.getTriggerEngine().setRuleEnabled(activeScope, rule.getId(), enabled);
			if (live.isPresent()) {
				try {
					if (activeScope == TriggerScope.WORLD) {
						TriggerStore.saveWorldTriggers(session.getWorld(), session.getTriggerEngine().getRules(activeScope));
					} else if (session.getAccountLogin() != null) {
						TriggerStore.saveAccountTriggers(session.getWorld(), session.getAccountLogin(), session.getTriggerEngine().getRules(activeScope));
					}
					lbSaveStatus.setText(enabled
							? "Enabled \"" + rule.displayName() + "\"."
							: "Disabled \"" + rule.displayName() + "\".");
				} catch (IOException e) {
					logger.log(Level.WARNING, "Failed saving trigger state for {0}: {1}", rule.displayName(), e.getMessage());
					markDirty();
				}
			} else {
				markDirty();
			}
		} else {
			markDirty();
		}
		lvRules.refresh();
	}

	//-------------------------------------------------------------------
	/**
	 * Reflects an external enable/disable change (e.g. clicking [Disable] in terminal echo).
	 */
	public void updateRuleEnabledState(TriggerScope scope, String ruleId, boolean enabled) {
		List<TriggerRule> list = (scope == TriggerScope.ACCOUNT) ? accountRules : worldRules;
		for (TriggerRule r : list) {
			if (ruleId.equals(r.getId())) {
				r.setEnabled(enabled);
				if (r == selectedRule) {
					updatingForm = true;
					try {
						cbEnabled.setSelected(enabled);
					} finally {
						updatingForm = false;
					}
				}
				lvRules.refresh();
				lbSaveStatus.setText(enabled
						? "Enabled \"" + r.displayName() + "\"."
						: "Disabled \"" + r.displayName() + "\".");
				return;
			}
		}
	}

	//-------------------------------------------------------------------
	private boolean canUseAccountScope() {
		return session != null && session.getAccountLogin() != null;
	}

	//-------------------------------------------------------------------
	private void loadRuleIntoForm(TriggerRule rule) {
		validationTimer.stop();
		this.selectedRule = rule;
		updatingForm = true;
		try {
			if (rule == null) {
				setEditorEnabled(false);
				updateListButtons();
				return;
			}
			setEditorEnabled(true);
			tfName.setText(rule.getName());
			tfPattern.setText(rule.getPattern());
			tfCommand.setText(rule.getCommand());
			taSample.setText(rule.getSampleText() != null ? rule.getSampleText() : "");
			cbEnabled.setSelected(rule.isEnabled());
			cbCaseInsensitive.setSelected(rule.isCaseInsensitive());
			cbStopProcessing.setSelected(rule.isStopProcessing());
			cbMultiline.setSelected(rule.isMultiline());
			spLineWindow.getValueFactory().setValue(Math.max(
					TriggerRule.MIN_LINE_WINDOW,
					Math.min(TriggerRule.MAX_LINE_WINDOW, rule.getLineWindow())));
		} finally {
			updatingForm = false;
		}
		updateListButtons();
		runValidationNow();
	}

	//-------------------------------------------------------------------
	private void setEditorEnabled(boolean enabled) {
		editorForm.setVisible(enabled);
		editorForm.setManaged(enabled);
		lbEmptyEditor.setVisible(!enabled);
		lbEmptyEditor.setManaged(!enabled);
	}

	//-------------------------------------------------------------------
	private void updateListButtons() {
		int idx = selectedRule != null ? activeRuleList().indexOf(selectedRule) : -1;
		int size = activeRuleList().size();
		btnDuplicate.setDisable(selectedRule == null);
		btnDelete.setDisable(selectedRule == null);
		btnUp.setDisable(idx <= 0);
		btnDown.setDisable(idx < 0 || idx >= size - 1);

		boolean hasAccount = session != null && session.getAccountLogin() != null;
		if (activeScope == TriggerScope.WORLD) {
			lbRuleScope.setText("Scope: World");
			btnMoveScope.setText("Move to Account →");
			btnMoveScope.setDisable(selectedRule == null || !hasAccount);
			btnMoveScope.setTooltip(new Tooltip(hasAccount
					? "Move this trigger to account \"" + session.getAccountLogin() + "\""
					: "Connect with a saved account to move triggers to account scope."));
		} else {
			lbRuleScope.setText("Scope: Account (" + (hasAccount ? session.getAccountLogin() : "-") + ")");
			btnMoveScope.setText("← Move to World");
			btnMoveScope.setDisable(selectedRule == null);
			btnMoveScope.setTooltip(new Tooltip("Move this trigger to world scope (shared by all accounts)."));
		}
	}

	//-------------------------------------------------------------------
	private void markDirty() {
		dirty = true;
		updateSaveState("Unsaved changes");
	}

	//-------------------------------------------------------------------
	private void updateSaveState(String statusText) {
		lbSaveStatus.setText(statusText);
		btnSave.setDisable(!dirty && session != null);
		btnRevert.setDisable(!dirty);
	}

	//-------------------------------------------------------------------
	private void scheduleValidation() {
		validationTimer.playFromStart();
	}

	//-------------------------------------------------------------------
	private void runValidationNow() {
		if (selectedRule == null) {
			return;
		}
		TestResult result = TriggerMatcher.testAgainstSample(selectedRule, taSample.getText());
		groupsBox.getChildren().clear();

		multilineHintBox.setVisible(result.multilineSuggested());
		multilineHintBox.setManaged(result.multilineSuggested());

		lbMatchStatus.getStyleClass().removeAll("trigger-status-ok", "trigger-status-error", "trigger-muted");
		tfPattern.getStyleClass().remove("trigger-pattern-invalid");

		if (!result.validRegex()) {
			String msg = result.errorMessage() != null ? result.errorMessage() : "Invalid regular expression.";
			boolean empty = selectedRule.getPattern() == null || selectedRule.getPattern().isEmpty();
			lbPatternError.setText(msg);
			lbPatternError.setVisible(!empty);
			lbPatternError.setManaged(!empty);
			if (!empty) {
				tfPattern.getStyleClass().add("trigger-pattern-invalid");
				lbMatchStatus.setText("Invalid regex: " + msg);
				lbMatchStatus.getStyleClass().add("trigger-status-error");
			} else {
				lbMatchStatus.setText("Enter a regex pattern to validate.");
				lbMatchStatus.getStyleClass().add("trigger-muted");
			}
			commandPreviewBox.setVisible(false);
			commandPreviewBox.setManaged(false);
			return;
		}

		lbPatternError.setVisible(false);
		lbPatternError.setManaged(false);

		String sample = taSample.getText();
		if (sample == null || sample.isEmpty()) {
			lbMatchStatus.setText("Valid regex. Paste sample output above to test.");
			lbMatchStatus.getStyleClass().add("trigger-muted");
			commandPreviewBox.setVisible(false);
			commandPreviewBox.setManaged(false);
			return;
		}

		if (!result.matched()) {
			lbMatchStatus.setText("No match against sample output.");
			lbMatchStatus.getStyleClass().add("trigger-muted");
			commandPreviewBox.setVisible(false);
			commandPreviewBox.setManaged(false);
			return;
		}

		int count = result.matches().size();
		lbMatchStatus.setText(count == 1 ? "Match found!" : count + " matches found (showing first).");
		lbMatchStatus.getStyleClass().add("trigger-status-ok");

		MatchPreview first = result.matches().get(0);
		for (GroupValue group : first.groups()) {
			Label key = new Label(group.placeholder());
			key.getStyleClass().addAll("trigger-mono", "trigger-group-key");
			key.setMinWidth(110);

			Label val = new Label(group.matched() ? "\"" + group.value() + "\"" : "(not matched)");
			val.getStyleClass().add("trigger-mono");
			if (!group.matched()) {
				val.getStyleClass().add("trigger-muted");
			}
			val.setWrapText(true);

			HBox row = new HBox(10, key, val);
			row.setAlignment(Pos.TOP_LEFT);
			groupsBox.getChildren().add(row);
		}

		if (selectedRule.getCommand() != null && !selectedRule.getCommand().isEmpty()) {
			lbCommandPreview.setText(first.renderedCommand());
			commandPreviewBox.setVisible(true);
			commandPreviewBox.setManaged(true);
		} else {
			commandPreviewBox.setVisible(false);
			commandPreviewBox.setManaged(false);
		}
	}

	//-------------------------------------------------------------------
	private static class TriggerRuleCell extends ListCell<TriggerRule> {
		private final Label lbName = new Label();
		private final Label lbPattern = new Label();
		private final ToggleSwitch tsActive = new ToggleSwitch();
		private final VBox textBox = new VBox(1, lbName, lbPattern);
		private final HBox root = new HBox(8, textBox, tsActive);

		private final java.util.function.Supplier<TriggerScope> scopeSupplier;
		private final java.util.function.BooleanSupplier canUseAccount;
		private final ContextMenu menu = new ContextMenu();
		private final MenuItem toggleItem = new MenuItem();
		private final MenuItem moveItem = new MenuItem();
		private final MenuItem deleteItem = new MenuItem("Delete");
		private boolean updatingCell;

		TriggerRuleCell(
				java.util.function.Supplier<TriggerScope> scopeSupplier,
				java.util.function.BooleanSupplier canUseAccount,
				java.util.function.BiConsumer<TriggerRule, Boolean> onToggle,
				java.util.function.Consumer<TriggerRule> onMove,
				java.util.function.Consumer<TriggerRule> onDelete) {
			this.scopeSupplier = scopeSupplier;
			this.canUseAccount = canUseAccount;

			tsActive.setFocusTraversable(false);
			tsActive.selectedProperty().addListener((_, _, selected) -> {
				if (updatingCell) return;
				TriggerRule item = getItem();
				if (item != null) {
					onToggle.accept(item, selected);
				}
			});
			lbPattern.getStyleClass().addAll("trigger-mono", "trigger-muted");
			lbPattern.setStyle("-fx-font-size: 11px;");
			root.setAlignment(Pos.CENTER_LEFT);
			HBox.setHgrow(textBox, Priority.ALWAYS);

			toggleItem.setOnAction(_ -> {
				TriggerRule item = getItem();
				if (item != null) onToggle.accept(item, !item.isEnabled());
			});
			moveItem.setOnAction(_ -> {
				TriggerRule item = getItem();
				if (item != null) onMove.accept(item);
			});
			deleteItem.setOnAction(_ -> {
				TriggerRule item = getItem();
				if (item != null) onDelete.accept(item);
			});
			menu.getItems().addAll(toggleItem, moveItem, deleteItem);
			menu.setOnShowing(_ -> refreshMenu());
		}

		private void refreshMenu() {
			TriggerRule item = getItem();
			toggleItem.setText(item != null && item.isEnabled() ? "Disable" : "Enable");
			boolean inWorld = scopeSupplier.get() == TriggerScope.WORLD;
			moveItem.setText(inWorld ? "Move to Account" : "Move to World");
			moveItem.setDisable(inWorld && !canUseAccount.getAsBoolean());
		}

		@Override
		protected void updateItem(TriggerRule item, boolean empty) {
			super.updateItem(item, empty);
			if (empty || item == null) {
				setGraphic(null);
				setText(null);
				setContextMenu(null);
			} else {
				updatingCell = true;
				try {
					tsActive.setSelected(item.isEnabled());
				} finally {
					updatingCell = false;
				}
				lbName.setText(item.displayName());
				lbPattern.setText(item.getPattern() != null && !item.getPattern().isBlank() ? item.getPattern() : "(no pattern)");
				textBox.setOpacity(item.isEnabled() ? 1.0 : 0.55);
				setGraphic(root);
				refreshMenu();
				setContextMenu(menu);
			}
		}
	}
}
