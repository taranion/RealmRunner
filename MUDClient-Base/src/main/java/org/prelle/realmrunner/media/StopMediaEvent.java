package org.prelle.realmrunner.media;

import org.prelle.mudevents.PipeEvent;

/**
 * Protocol independent request to stop playing media - the client side
 * equivalent of GraphicMUD's <code>StopMediaEvent</code>.
 * <p>
 * Every field that is <code>null</code> matches all playing media, so a
 * <code>StopMediaEvent</code> without any criteria stops everything.
 *
 * @param name     Only stop the track with this file name
 * @param type     Only stop sound effects or music
 * @param key      Only stop the track(s) started with this key
 * @param tag      Only stop tracks with this tag
 * @param priority Only stop tracks with a priority lower than or equal to this
 * @param fadeout  Fade out over this many milliseconds instead of stopping
 *                 immediately (<code>null</code> or 0 = immediately)
 */
public record StopMediaEvent(
		String name,
		MediaType type,
		String key,
		String tag,
		Integer priority,
		Integer fadeout
		) implements PipeEvent {

	//-------------------------------------------------------------------
	/** Stop all media */
	public static StopMediaEvent all() {
		return new StopMediaEvent(null, null, null, null, null, null);
	}

	//-------------------------------------------------------------------
	/** Stop all media of the given type */
	public static StopMediaEvent all(MediaType type) {
		return new StopMediaEvent(null, type, null, null, null, null);
	}

}
