package org.prelle.realmrunner.feature.trigger;

/**
 * Scope at which a trigger rule is stored and applied.
 */
public enum TriggerScope {
	/** Shared across all sessions and accounts for a given world. */
	WORLD,
	/** Specific to a single account/character login within a world. */
	ACCOUNT
}
