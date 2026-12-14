package org.prelle.realmrunner.gmcp;

import java.util.List;
import java.util.Map;

import org.prelle.mud4j.gmcp.mudstandards.character.AbstractTraitDef;
import org.prelle.mud4j.gmcp.mudstandards.character.TraitValue;
import org.prelle.mud4j.gmcp.mudstandards.character.TransmittedTrait;
import org.prelle.mudevents.PipeEvent;

/**
 * The current state of the characters stats or skills (<code>mudstd.char.stats.*</code>
 * resp. <code>mudstd.char.skills.*</code>): the last received definition merged with
 * all received values. Emitted whenever the definition or a value changed.
 *
 * @param kind       Stats or skills
 * @param definition The last received definition - may be NULL if only values have been received yet
 * @param values     All known values, mapped by id
 */
public record CharTraitsEvent(Kind kind, AbstractTraitDef definition, Map<String, TraitValue> values) implements PipeEvent {

	public static enum Kind { STATS, SKILLS }

	//-------------------------------------------------------------------
	public CharTraitsEvent {
		values = (values != null) ? Map.copyOf(values) : Map.of();
	}

	//-------------------------------------------------------------------
	/**
	 * @return the defined stats resp. skills, in display order
	 */
	public List<? extends TransmittedTrait> traits() {
		return (definition != null) ? definition.getTraits() : List.of();
	}

	//-------------------------------------------------------------------
	public TraitValue valueOf(String id) {
		return (id != null) ? values.get(id) : null;
	}
}
