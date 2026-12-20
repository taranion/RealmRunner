package org.prelle.realmrunner.mxp;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import org.prelle.mudevents.PipeEvent;

/**
 * The server defined, changed or deleted a custom MXP element
 * (<code>&lt;!ELEMENT&gt;</code>, <code>&lt;!ATTLIST&gt;</code>).
 * <p>
 * A new declaration of an element replaces the previous one with the same
 * name, a declaration with <code>DELETE</code> removes it.
 *
 * @param latest The declaration that has just been received, e.g.
 *               <code>&lt;!ELEMENT Ex '&lt;SEND&gt;'&gt;</code>
 * @param all    All declarations currently valid, in the order they were
 *               first received. Key is the type and lower case name of the
 *               element (e.g. <code>element:ex</code>), value the declaration.
 */
public record MXPDefinitionsEvent(String latest, Map<String, String> all) implements PipeEvent {

	//-------------------------------------------------------------------
	public MXPDefinitionsEvent {
		all = Collections.unmodifiableMap(new LinkedHashMap<>(all));
	}

	//-------------------------------------------------------------------
	/**
	 * @return All currently valid declarations, one per line
	 */
	public String allAsText() {
		return String.join("\n", all.values());
	}

	//-------------------------------------------------------------------
	/**
	 * Only show the latest declaration - the complete list is in {@link #all()}
	 */
	@Override
	public String toString() {
		return "MXPDefinitionsEvent[" + latest + " (" + all.size() + " definitions)]";
	}

}
