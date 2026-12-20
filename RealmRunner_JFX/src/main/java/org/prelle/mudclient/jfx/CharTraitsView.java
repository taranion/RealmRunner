package org.prelle.mudclient.jfx;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.prelle.mudevents.game.AbstractTraitDef;
import org.prelle.mudevents.game.TraitField;
import org.prelle.mudevents.game.TraitGroup;
import org.prelle.mudevents.game.TraitLayout;
import org.prelle.mudevents.game.TraitValue;
import org.prelle.mudevents.game.TransmittedSkill;
import org.prelle.mudevents.game.TransmittedTrait;
import org.prelle.realmrunner.gmcp.CharTraitsEvent;

import javafx.application.Platform;
import javafx.geometry.HPos;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/**
 * Displays the stats or the skills of the character, as transmitted by
 * <code>mudstd.char.stats.*</code> resp. <code>mudstd.char.skills.*</code>.
 * <p>
 * The layout hint of the definition is respected: <code>list</code> (default)
 * shows label and value per line, grouped; <code>grid</code> places the entries
 * in a matrix of rows and columns; <code>table</code> shows the requested columns
 * (including additional fields), grouped.
 * Modified values are highlighted (e.g. <code>12+2</code>).
 */
public class CharTraitsView extends VBox {

	private final static Logger logger = System.getLogger("realmrunner.traits");

	private final VBox content;
	private final Label placeholderLabel;

	private CharTraitsEvent current;
	/** Names of stats by id, used to show the stats a skill is based on */
	private Map<String, String> statNames = Map.of();

	//-------------------------------------------------------------------
	public CharTraitsView(String placeholder) {
		getStyleClass().add("traits-view");

		content = new VBox(6);
		content.getStyleClass().add("traits-content");
		content.setPadding(new Insets(4, 12, 4, 4));

		placeholderLabel = new Label(placeholder);
		placeholderLabel.getStyleClass().add("traits-placeholder");
		content.getChildren().add(placeholderLabel);

		ScrollPane scrollPane = new ScrollPane(content);
		scrollPane.getStyleClass().add("traits-scroll");
		scrollPane.setFitToWidth(true);
		scrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
		VBox.setVgrow(scrollPane, Priority.ALWAYS);

		getChildren().add(scrollPane);
	}

	//-------------------------------------------------------------------
	/**
	 * Show the content of the event
	 */
	public void handleTraits(CharTraitsEvent event) {
		if (event == null) return;
		if (!Platform.isFxApplicationThread()) {
			Platform.runLater(() -> handleTraits(event));
			return;
		}
		current = event;
		rebuild();
	}

	//-------------------------------------------------------------------
	/**
	 * Learn the names of the stats, so that skills can show the stats
	 * they are based on
	 */
	public void setStats(CharTraitsEvent statsEvent) {
		if (statsEvent == null) return;
		if (!Platform.isFxApplicationThread()) {
			Platform.runLater(() -> setStats(statsEvent));
			return;
		}
		Map<String, String> names = new HashMap<>();
		for (TransmittedTrait stat : statsEvent.traits()) {
			if (stat.getId() == null) continue;
			names.put(stat.getId(), (stat.getAbbrev() != null && !stat.getAbbrev().isBlank()) ? stat.getAbbrev() : stat.getDisplayLabel());
		}
		if (names.equals(statNames)) return;
		statNames = names;
		if (current != null) rebuild();
	}

	//-------------------------------------------------------------------
	private void rebuild() {
		content.getChildren().clear();
		AbstractTraitDef def = (current != null) ? current.definition() : null;
		if (def == null || def.getTraits().isEmpty()) {
			content.getChildren().add(placeholderLabel);
			return;
		}
		TraitLayout layout = def.getLayout();
		TraitLayout.Type type = (layout != null) ? layout.getTypeOrDefault() : TraitLayout.Type.LIST;
		logger.log(Level.DEBUG, "Show {0} {1} as {2}", def.getTraits().size(), current.kind(), type);
		switch (type) {
		case GRID  -> buildGrid(def, layout);
		case TABLE -> buildTable(def, layout);
		default    -> buildList(def);
		}
	}

	//-------------------------------------------------------------------
	/**
	 * Sort the entries into sections. The key NULL is used for entries without
	 * a (known) group, which are shown first and without a heading.
	 */
	static Map<String, List<TransmittedTrait>> groupTraits(AbstractTraitDef def, List<? extends TransmittedTrait> traits) {
		Map<String, String> groupLabels = new LinkedHashMap<>();
		if (def.getGroups() != null) {
			for (TraitGroup g : def.getGroups()) {
				if (g != null && g.getId() != null) groupLabels.put(g.getId(), (g.getLabel() != null) ? g.getLabel() : g.getId());
			}
		}
		Map<String, List<TransmittedTrait>> sections = new LinkedHashMap<>();
		sections.put(null, new ArrayList<>());
		// Keep the order of the group definitions
		groupLabels.values().forEach(label -> sections.put(label, new ArrayList<>()));
		for (TransmittedTrait trait : traits) {
			String group = trait.getGroup();
			String heading = null;
			if (group != null) {
				// Groups not defined use their id as heading
				heading = groupLabels.getOrDefault(group, group);
			}
			sections.computeIfAbsent(heading, k -> new ArrayList<>()).add(trait);
		}
		sections.values().removeIf(List::isEmpty);
		return sections;
	}

	//-------------------------------------------------------------------
	private void buildList(AbstractTraitDef def) {
		for (Map.Entry<String, List<TransmittedTrait>> section : groupTraits(def, def.getTraits()).entrySet()) {
			if (section.getKey() != null) {
				content.getChildren().add(groupHeading(section.getKey()));
			}
			GridPane grid = newGrid();
			ColumnConstraints labelCol = new ColumnConstraints();
			labelCol.setHgrow(Priority.ALWAYS);
			grid.getColumnConstraints().addAll(labelCol, new ColumnConstraints());
			int row = 0;
			for (TransmittedTrait trait : section.getValue()) {
				Label name = nameLabel(trait, trait.getDisplayLabel());
				String stats = statsOf(trait);
				if (stats != null) {
					name.setText(name.getText() + "  (" + stats + ")");
				}
				Node value = valueNode(trait, current.valueOf(trait.getId()));
				grid.add(name, 0, row);
				grid.add(value, 1, row);
				GridPane.setHalignment(value, HPos.RIGHT);
				row++;
			}
			content.getChildren().add(grid);
		}
	}

	//-------------------------------------------------------------------
	private void buildGrid(AbstractTraitDef def, TraitLayout layout) {
		List<TraitLayout.Column> columns = (layout.getColumns() != null) ? layout.getColumns() : List.of();
		List<TraitGroup> rows = (layout.getRows() != null) ? layout.getRows() : List.of();
		if (columns.isEmpty() || rows.isEmpty()) {
			buildList(def);
			return;
		}
		GridPane grid = newGrid();
		grid.getStyleClass().add("traits-matrix");
		// Column headers
		for (int c = 0; c < columns.size(); c++) {
			TraitLayout.Column col = columns.get(c);
			Label header = new Label((col.getLabel() != null) ? col.getLabel() : col.getId());
			header.getStyleClass().add("traits-header");
			grid.add(header, c + 1, 0);
		}
		List<TransmittedTrait> placed = new ArrayList<>();
		for (int r = 0; r < rows.size(); r++) {
			TraitGroup row = rows.get(r);
			Label rowLabel = new Label((row.getLabel() != null) ? row.getLabel() : row.getId());
			rowLabel.getStyleClass().add("traits-header");
			grid.add(rowLabel, 0, r + 1);
			for (int c = 0; c < columns.size(); c++) {
				String colId = columns.get(c).getId();
				VBox cell = new VBox(1);
				cell.getStyleClass().add("traits-cell");
				for (TransmittedTrait trait : def.getTraits()) {
					if (row.getId() != null && row.getId().equals(trait.getRow()) && colId != null && colId.equals(trait.getColumn())) {
						cell.getChildren().add(cellNode(trait));
						placed.add(trait);
					}
				}
				grid.add(cell, c + 1, r + 1);
			}
		}
		content.getChildren().add(grid);

		// Entries without a valid position
		List<TransmittedTrait> rest = def.getTraits().stream().filter(t -> !placed.contains(t)).collect(Collectors.toList());
		if (!rest.isEmpty()) {
			GridPane restGrid = newGrid();
			int r = 0;
			for (TransmittedTrait trait : rest) {
				restGrid.add(cellNode(trait), 0, r++);
			}
			content.getChildren().add(restGrid);
		}
	}

	//-------------------------------------------------------------------
	/**
	 * A grid cell entry: "Label: value"
	 */
	private Node cellNode(TransmittedTrait trait) {
		Label name = nameLabel(trait, trait.getDisplayLabel() + ":");
		Node value = valueNode(trait, current.valueOf(trait.getId()));
		GridPane line = new GridPane();
		line.setHgap(4);
		ColumnConstraints labelCol = new ColumnConstraints();
		labelCol.setHgrow(Priority.ALWAYS);
		line.getColumnConstraints().addAll(labelCol, new ColumnConstraints());
		line.add(name, 0, 0);
		line.add(value, 1, 0);
		GridPane.setHalignment(value, HPos.RIGHT);
		return line;
	}

	//-------------------------------------------------------------------
	private void buildTable(AbstractTraitDef def, TraitLayout layout) {
		List<String> columns = new ArrayList<>();
		if (layout.getColumns() != null) {
			layout.getColumns().stream().filter(c -> c != null && c.getId() != null).forEach(c -> columns.add(c.getId()));
		}
		if (columns.isEmpty()) {
			columns.add(TraitLayout.COL_LABEL);
			columns.add(TraitLayout.COL_VALUE);
		}
		Map<String, TraitField> fields = new HashMap<>();
		if (def.getFields() != null) {
			def.getFields().stream().filter(f -> f != null && f.getId() != null).forEach(f -> fields.put(f.getId(), f));
		}

		GridPane grid = newGrid();
		grid.getStyleClass().add("traits-table");
		for (int c = 0; c < columns.size(); c++) {
			ColumnConstraints cc = new ColumnConstraints();
			if (TraitLayout.COL_LABEL.equals(columns.get(c))) cc.setHgrow(Priority.ALWAYS);
			grid.getColumnConstraints().add(cc);
			Label header = new Label(columnHeader(columns.get(c), fields));
			header.getStyleClass().add("traits-header");
			grid.add(header, c, 0);
			GridPane.setHalignment(header, isNumericColumn(columns.get(c)) ? HPos.RIGHT : HPos.LEFT);
		}
		int row = 1;
		for (Map.Entry<String, List<TransmittedTrait>> section : groupTraits(def, def.getTraits()).entrySet()) {
			if (section.getKey() != null) {
				Label heading = groupHeading(section.getKey());
				grid.add(heading, 0, row++, columns.size(), 1);
			}
			for (TransmittedTrait trait : section.getValue()) {
				TraitValue val = current.valueOf(trait.getId());
				for (int c = 0; c < columns.size(); c++) {
					Node cell = tableCell(columns.get(c), trait, val);
					grid.add(cell, c, row);
					GridPane.setHalignment(cell, isNumericColumn(columns.get(c)) ? HPos.RIGHT : HPos.LEFT);
				}
				row++;
			}
		}
		content.getChildren().add(grid);
	}

	//-------------------------------------------------------------------
	private static boolean isNumericColumn(String column) {
		return !TraitLayout.COL_LABEL.equals(column) && !TraitLayout.COL_ABBREV.equals(column) && !TraitLayout.COL_STATS.equals(column);
	}

	//-------------------------------------------------------------------
	private String columnHeader(String column, Map<String, TraitField> fields) {
		return switch (column) {
		case TraitLayout.COL_LABEL  -> "Name";
		case TraitLayout.COL_ABBREV -> "";
		case TraitLayout.COL_STATS  -> "Attribute";
		case TraitLayout.COL_VALUE  -> "Value";
		default -> {
			TraitField field = fields.get(column);
			yield (field != null && field.getLabel() != null) ? field.getLabel() : column;
		}
		};
	}

	//-------------------------------------------------------------------
	private Node tableCell(String column, TransmittedTrait trait, TraitValue val) {
		return switch (column) {
		case TraitLayout.COL_LABEL  -> nameLabel(trait, trait.getDisplayLabel());
		case TraitLayout.COL_ABBREV -> nameLabel(trait, (trait.getAbbrev() != null) ? trait.getAbbrev() : "");
		case TraitLayout.COL_STATS  -> {
			String stats = statsOf(trait);
			Label lbl = new Label((stats != null) ? stats : "");
			lbl.getStyleClass().add("traits-stats");
			applyUnlearned(lbl, trait);
			yield lbl;
		}
		case TraitLayout.COL_VALUE  -> valueNode(trait, val);
		default -> {
			String text = (val != null) ? val.getExtraAsString(column) : null;
			Label lbl = new Label((text != null) ? text : "");
			lbl.getStyleClass().add("traits-extra");
			applyUnlearned(lbl, trait);
			yield lbl;
		}
		};
	}

	//-------------------------------------------------------------------
	private static GridPane newGrid() {
		GridPane grid = new GridPane();
		grid.getStyleClass().add("traits-grid");
		grid.setHgap(8);
		grid.setVgap(2);
		return grid;
	}

	//-------------------------------------------------------------------
	private static Label groupHeading(String text) {
		Label heading = new Label(text);
		heading.getStyleClass().add("traits-group");
		heading.setMaxWidth(Double.MAX_VALUE);
		return heading;
	}

	//-------------------------------------------------------------------
	private static void applyUnlearned(Label lbl, TransmittedTrait trait) {
		if (trait instanceof TransmittedSkill skill && !skill.isLearned()) {
			lbl.getStyleClass().add("traits-unlearned");
		}
	}

	//-------------------------------------------------------------------
	private static Label nameLabel(TransmittedTrait trait, String text) {
		Label name = new Label(text);
		name.getStyleClass().add("traits-name");
		applyUnlearned(name, trait);
		if (trait.getDesc() != null && !trait.getDesc().isBlank()) {
			name.setTooltip(new Tooltip(trait.getDesc()));
		}
		return name;
	}

	//-------------------------------------------------------------------
	/**
	 * @return the names of the stats a skill is based on, or NULL
	 */
	private String statsOf(TransmittedTrait trait) {
		if (!(trait instanceof TransmittedSkill skill) || skill.getStats() == null || skill.getStats().isEmpty()) {
			return null;
		}
		return skill.getStats().stream()
				.filter(id -> id != null)
				.map(id -> statNames.getOrDefault(id, id))
				.collect(Collectors.joining(", "));
	}

	//-------------------------------------------------------------------
	/**
	 * Text for a value: the display text if present, otherwise the base value
	 * followed by the modification (e.g. "12+2") and the maximum (e.g. "/18")
	 */
	static String valueText(TraitValue val) {
		if (val == null) return "";
		if (val.getDisplay() != null) return val.getDisplay();
		if (val.getValue() == null) return "";
		StringBuilder buf = new StringBuilder(TraitValue.format(val.getValue()));
		if (val.isModified()) {
			if (val.getMod().doubleValue() > 0) buf.append('+');
			buf.append(TraitValue.format(val.getMod()));
		}
		if (val.getMax() != null) {
			buf.append('/').append(TraitValue.format(val.getMax()));
		}
		return buf.toString();
	}

	//-------------------------------------------------------------------
	private static Node valueNode(TransmittedTrait trait, TraitValue val) {
		Label lbl = new Label(valueText(val));
		lbl.getStyleClass().add("traits-value");
		if (val != null && val.isModified()) {
			lbl.getStyleClass().add(val.getMod().doubleValue() > 0 ? "traits-mod-up" : "traits-mod-down");
			String mod = (val.getMod().doubleValue() > 0 ? "+" : "") + TraitValue.format(val.getMod());
			lbl.setTooltip(new Tooltip("Modified by " + mod));
		}
		applyUnlearned(lbl, trait);
		return lbl;
	}
}
