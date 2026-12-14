package org.prelle.realmrunner.mapper.graph;

/**
 * Someone in a room, as reported by the server (e.g. MudForge.Map), shown
 * as marker on the map.
 *
 * @param name Display name
 * @param kind What it is, for the marker color
 * @param boss TRUE for (mini)bosses
 */
public record RoomOccupant(String name, Kind kind, boolean boss) {

	/** RoomNode attribute holding a List&lt;RoomOccupant&gt; */
	public final static String ATTRIBUTE = "occupants";
	/** RoomNode attribute holding the kind of room (inn, shop, temple ...) */
	public final static String ATTRIBUTE_KIND = "roomKind";

	public enum Kind {
		/** Member of the player's group */
		GROUP,
		/** Other player */
		PLAYER,
		/** Attacks on sight or is fighting */
		HOSTILE,
		/** Shopkeeper */
		SHOP,
		/** Any other creature */
		CREATURE
	}
}
