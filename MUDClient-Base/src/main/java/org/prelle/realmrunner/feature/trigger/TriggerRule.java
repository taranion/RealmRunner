package org.prelle.realmrunner.feature.trigger;

import java.util.Objects;
import java.util.UUID;

import lombok.Getter;
import lombok.Setter;

/**
 * Definition of a single regex-based trigger rule that reacts to incoming MUD
 * output and dispatches a command template.
 */
@Getter
@Setter
public class TriggerRule {

	public static final int DEFAULT_LINE_WINDOW = 3;
	public static final int MIN_LINE_WINDOW = 2;
	public static final int MAX_LINE_WINDOW = 20;

	private String id;
	private String name;
	private String pattern;
	private String command;
	private boolean enabled = true;
	private boolean caseInsensitive = false;
	private boolean multiline = false;
	private int lineWindow = DEFAULT_LINE_WINDOW;
	private boolean stopProcessing = false;
	private String sampleText;

	//-------------------------------------------------------------------
	public TriggerRule() {
		this.id = UUID.randomUUID().toString();
		this.name = "";
		this.pattern = "";
		this.command = "";
	}

	//-------------------------------------------------------------------
	public TriggerRule(String name, String pattern, String command) {
		this();
		this.name = name != null ? name : "";
		this.pattern = pattern != null ? pattern : "";
		this.command = command != null ? command : "";
	}

	//-------------------------------------------------------------------
	/**
	 * Copy constructor creating a distinct copy with the same id.
	 */
	public TriggerRule copy() {
		TriggerRule copy = new TriggerRule();
		copy.id = (this.id != null && !this.id.isBlank()) ? this.id : UUID.randomUUID().toString();
		copy.name = this.name;
		copy.pattern = this.pattern;
		copy.command = this.command;
		copy.enabled = this.enabled;
		copy.caseInsensitive = this.caseInsensitive;
		copy.multiline = this.multiline;
		copy.lineWindow = this.lineWindow;
		copy.stopProcessing = this.stopProcessing;
		copy.sampleText = this.sampleText;
		return copy;
	}

	//-------------------------------------------------------------------
	/**
	 * Creates a duplicate rule with a fresh UUID.
	 */
	public TriggerRule duplicate() {
		TriggerRule dup = copy();
		dup.id = UUID.randomUUID().toString();
		return dup;
	}

	//-------------------------------------------------------------------
	/**
	 * Ensures required fields and bounds are valid (e.g. after JSON loading).
	 */
	public TriggerRule normalize() {
		if (id == null || id.isBlank()) {
			id = UUID.randomUUID().toString();
		}
		if (name == null) name = "";
		if (pattern == null) pattern = "";
		if (command == null) command = "";
		if (lineWindow < MIN_LINE_WINDOW) {
			lineWindow = DEFAULT_LINE_WINDOW;
		} else if (lineWindow > MAX_LINE_WINDOW) {
			lineWindow = MAX_LINE_WINDOW;
		}
		return this;
	}

	//-------------------------------------------------------------------
	public int effectiveLineWindow() {
		if (!multiline) {
			return 1;
		}
		return Math.max(MIN_LINE_WINDOW, Math.min(MAX_LINE_WINDOW, lineWindow));
	}

	//-------------------------------------------------------------------
	public String displayName() {
		if (name != null && !name.isBlank()) {
			return name;
		}
		if (pattern != null && !pattern.isBlank()) {
			return pattern;
		}
		return "(unnamed trigger)";
	}

	//-------------------------------------------------------------------
	@Override
	public boolean equals(Object o) {
		if (this == o) return true;
		if (!(o instanceof TriggerRule other)) return false;
		return Objects.equals(id, other.id);
	}

	//-------------------------------------------------------------------
	@Override
	public int hashCode() {
		return Objects.hashCode(id);
	}

	//-------------------------------------------------------------------
	@Override
	public String toString() {
		return displayName();
	}
}
