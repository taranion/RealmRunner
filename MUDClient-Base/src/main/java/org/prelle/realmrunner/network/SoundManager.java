package org.prelle.realmrunner.network;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;

import lombok.Getter;
import lombok.Setter;

/**
 * Plays audio files for MUD sessions. Each client flavor provides its own
 * implementation (JavaFX, JLayer, ...).
 * <p>
 * The SoundManager knows nothing about the protocols the server used to
 * request media - those are converted into protocol independent events in
 * the event pipeline and handed over by
 * {@link org.prelle.realmrunner.media.MediaPlayerProcessor}.
 * <p>
 * Rules applied for all implementations:
 * <ul>
 *   <li>Only one music track plays per session. Starting another one stops the
 *       current one.</li>
 *   <li>A track with a key replaces any other track with the same key.</li>
 *   <li>If a file is already playing and continuation is requested, it keeps
 *       playing; otherwise it is restarted.</li>
 * </ul>
 */
public abstract class SoundManager {

	protected final static Logger logger = System.getLogger("mud.sound");

	public static enum SoundType {
		SOUND,
		MUSIC
	}

	public static class PlayCommand {
		public SoundType soundType;
		public String filename;
		/** Number of repetitions, -1 for endless */
		public int loops;
		/** Volume in percent */
		public int volume;
		public int priority;
		public boolean cont;
		/** Tag / category */
		public String type;
		/** Optional identifier of the track */
		public String key;
		public String fullUrl;
		/** Local file to play */
		public Path path;
	}

	@Getter @Setter
	public static class NowPlaying {
		private SoundType soundType;
		private String id;
		private String key;
		private String tag;
		private int priority;
		private Path path;
		private int remainingLoops;
		private int originalVolume;
		/** The item which the underlying player implementation uses to handle the object */
		private Object mediaPlayerObject;
	}

	private static SoundManager instance;

	private static final Map<MUDSession, List<NowPlaying>> nowPlaying = new ConcurrentHashMap<>();

	//-------------------------------------------------------------------
	public SoundManager() {
		this(true);
	}

	//-------------------------------------------------------------------
	/**
	 * @param register Register as the SoundManager of the application.
	 *    Use FALSE for helper instances, e.g. fallback players.
	 */
	protected SoundManager(boolean register) {
		if (register) {
			SoundManager.instance = this;
		}
	}

	//-------------------------------------------------------------------
	public static SoundManager getInstance() {
		return instance;
	}

	//-------------------------------------------------------------------
	private static List<NowPlaying> playing(MUDSession session) {
		return nowPlaying.computeIfAbsent(session, s -> new CopyOnWriteArrayList<>());
	}

	//-------------------------------------------------------------------
	protected static NowPlaying isPlaying(MUDSession session, String id) {
		List<NowPlaying> list = nowPlaying.get(session);
		if (list == null) return null;
		return list.stream().filter(item -> Objects.equals(item.getId(), id)).findFirst().orElse(null);
	}

	//-------------------------------------------------------------------
	/**
	 * Return all media currently playing for the session.
	 */
	public static List<NowPlaying> getNowPlaying(MUDSession session) {
		List<NowPlaying> list = nowPlaying.get(session);
		return (list == null) ? List.of() : List.copyOf(list);
	}

	//-------------------------------------------------------------------
	/**
	 * Implementations stop and release the playing item.
	 *
	 * @param command The stop request, may be <code>null</code>
	 */
	public abstract void stopInternal(MUDSession session, PlayCommand command, NowPlaying playing);

	//-------------------------------------------------------------------
	/**
	 * Stop the file named in the command.
	 */
	public void stop(MUDSession session, PlayCommand command) {
		if (command == null) return;
		stop(session, item -> Objects.equals(item.getId(), command.filename));
	}

	//-------------------------------------------------------------------
	/**
	 * Stop all media of the session matching the filter.
	 */
	public void stop(MUDSession session, Predicate<NowPlaying> filter) {
		List<NowPlaying> list = nowPlaying.get(session);
		if (list == null) return;
		for (NowPlaying item : list) {
			if (filter.test(item)) {
				logger.log(Level.DEBUG, "Stop {0}", item.getId());
				stopInternal(session, null, item);
				list.remove(item);
			}
		}
	}

	//-------------------------------------------------------------------
	/**
	 * Implementations start playing the file and return the handle for it,
	 * or <code>null</code> if it cannot be played. They should call
	 * {@link #finished(MUDSession, NowPlaying)} once playback ends on its own.
	 */
	protected abstract NowPlaying startInternal(MUDSession session, PlayCommand command);

	//-------------------------------------------------------------------
	public void play(MUDSession session, PlayCommand command) {
		if (command == null) return;
		if (command.path == null) {
			logger.log(Level.WARNING, "SoundManager.play: No path for {0}", command.filename);
			return;
		}
		NowPlaying already = isPlaying(session, command.filename);
		if (already != null && command.cont) {
			// Already playing and continuation is requested, so we are done
			return;
		}
		// Stop what this track replaces: the same file, the same key or other music
		stop(session, item ->
				Objects.equals(item.getId(), command.filename)
				|| (command.key != null && command.key.equals(item.getKey()))
				|| (command.soundType == SoundType.MUSIC && item.getSoundType() == SoundType.MUSIC));

		NowPlaying started = startInternal(session, command);
		if (started != null) {
			started.setSoundType(command.soundType);
			started.setId(command.filename);
			started.setKey(command.key);
			started.setTag(command.type);
			started.setPriority(command.priority);
			playing(session).add(started);
		}
	}

	//-------------------------------------------------------------------
	/**
	 * Called by implementations when a track ended on its own.
	 */
	protected void finished(MUDSession session, NowPlaying item) {
		List<NowPlaying> list = nowPlaying.get(session);
		if (list != null) {
			list.remove(item);
		}
	}

	//-------------------------------------------------------------------
	public abstract void muteInternal(NowPlaying item);
	public abstract void unmuteInternal(NowPlaying item);

	//-------------------------------------------------------------------
	public void mute(MUDSession session) {
		for (NowPlaying item : getNowPlaying(session)) {
			muteInternal(item);
		}
	}

	//-------------------------------------------------------------------
	public void unmute(MUDSession session) {
		for (NowPlaying item : getNowPlaying(session)) {
			unmuteInternal(item);
		}
	}

	//-------------------------------------------------------------------
	public void close(MUDSession session) {
		List<NowPlaying> list = nowPlaying.remove(session);
		if (list == null) return;
		for (NowPlaying item : list) {
			stopInternal(session, null, item);
		}
	}

}
