package org.prelle.realmrunner.media;

import org.prelle.mudevents.PipeEvent;

/**
 * Protocol independent request to play a media file - the client side
 * equivalent of GraphicMUD's <code>PlayMediaEvent</code>.
 * <p>
 * Protocol processors (GMCP Client.Media, MSP, ...) convert their wire format
 * into this event. {@link MediaPlayerProcessor} consumes it and delegates
 * the playback to the {@link org.prelle.realmrunner.network.SoundManager}
 * of the client flavor.
 *
 * @param name     File name, relative to <code>url</code>
 * @param url      Base URL to download the file from. May be <code>null</code>,
 *                 in which case the last known default URL is used.
 * @param type     Sound effect or music
 * @param volume   Volume in percent (1-100)
 * @param loops    Number of repetitions, <code>-1</code> for endless
 * @param priority Priority (0-100), higher priority wins
 * @param cont     If TRUE and the file is already playing, let it continue
 *                 instead of restarting it
 * @param key      Optional identifier. A new track with the same key replaces
 *                 the previous one; stop requests may refer to it.
 * @param tag      Optional category (e.g. "combat", "weather")
 */
public record PlayMediaEvent(
		String name,
		String url,
		MediaType type,
		int volume,
		int loops,
		int priority,
		boolean cont,
		String key,
		String tag
		) implements PipeEvent {

	public static final int DEFAULT_VOLUME   = 50;
	public static final int DEFAULT_PRIORITY = 50;
	public static final int LOOP_FOREVER     = -1;

}
