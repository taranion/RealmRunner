package org.prelle.realmrunner.media;

/**
 * Kind of media a server asks the client to play, independent of the
 * protocol (GMCP Client.Media, MSP, MXP, Pueblo) it was transmitted with.
 */
public enum MediaType {
	/** Short sound effect - several may play at the same time */
	SOUND,
	/** Background music - only one track plays at a time */
	MUSIC,
	/** Video - currently not supported by any client flavor */
	VIDEO
}
