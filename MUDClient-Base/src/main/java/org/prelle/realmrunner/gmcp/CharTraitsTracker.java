package org.prelle.realmrunner.gmcp;

import java.util.LinkedHashMap;
import java.util.Map;

import org.prelle.mud4j.gmcp.mudstandards.character.AbstractTraitDef;
import org.prelle.mud4j.gmcp.mudstandards.character.MudStdCharSkillsDef;
import org.prelle.mud4j.gmcp.mudstandards.character.MudStdCharSkillsValues;
import org.prelle.mud4j.gmcp.mudstandards.character.MudStdCharStatsDef;
import org.prelle.mud4j.gmcp.mudstandards.character.MudStdCharStatsValues;
import org.prelle.mud4j.gmcp.mudstandards.character.TraitValue;
import org.prelle.realmrunner.gmcp.CharTraitsEvent.Kind;

/**
 * Keeps the state of <code>mudstd.char.stats.*</code> and <code>mudstd.char.skills.*</code>.
 * A definition replaces the previous definition, values are merged per id
 * (a received entry replaces the previous entry with that id).
 */
public class CharTraitsTracker {

	private static class State {
		AbstractTraitDef definition;
		final Map<String, TraitValue> values = new LinkedHashMap<>();
	}

	private final State stats  = new State();
	private final State skills = new State();

	//-------------------------------------------------------------------
	public synchronized CharTraitsEvent apply(MudStdCharStatsDef def) {
		stats.definition = def;
		return toEvent(Kind.STATS, stats);
	}

	//-------------------------------------------------------------------
	public synchronized CharTraitsEvent apply(MudStdCharStatsValues values) {
		merge(stats, values);
		return toEvent(Kind.STATS, stats);
	}

	//-------------------------------------------------------------------
	public synchronized CharTraitsEvent apply(MudStdCharSkillsDef def) {
		skills.definition = def;
		return toEvent(Kind.SKILLS, skills);
	}

	//-------------------------------------------------------------------
	public synchronized CharTraitsEvent apply(MudStdCharSkillsValues values) {
		merge(skills, values);
		return toEvent(Kind.SKILLS, skills);
	}

	//-------------------------------------------------------------------
	/**
	 * @return the current state of stats resp. skills
	 */
	public synchronized CharTraitsEvent current(Kind kind) {
		return toEvent(kind, (kind == Kind.STATS) ? stats : skills);
	}

	//-------------------------------------------------------------------
	private static void merge(State state, Iterable<TraitValue> values) {
		if (values == null) return;
		for (TraitValue val : values) {
			if (val == null || val.getId() == null) continue;
			state.values.put(val.getId(), val);
		}
	}

	//-------------------------------------------------------------------
	private static CharTraitsEvent toEvent(Kind kind, State state) {
		return new CharTraitsEvent(kind, state.definition, state.values);
	}
}
