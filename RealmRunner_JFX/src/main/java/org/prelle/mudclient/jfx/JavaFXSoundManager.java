package org.prelle.mudclient.jfx;

import java.lang.System.Logger.Level;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.prelle.realmrunner.network.JavaSoundManager;
import org.prelle.realmrunner.network.MUDSession;
import org.prelle.realmrunner.network.SoundManager;

import javafx.scene.media.Media;
import javafx.scene.media.MediaException;
import javafx.scene.media.MediaPlayer;

/**
 * Uses the "javafx.scene.media" package to play sound files.
 * <p>
 * On Linux, JavaFX decodes compressed formats (MP3, AAC) with the FFmpeg
 * libraries of the operating system and only supports the FFmpeg versions it
 * ships a plugin for. When JavaFX cannot play a file, the pure Java
 * {@link JavaSoundManager} takes over. File types JavaFX failed with are
 * remembered and passed to the fallback directly from then on.
 */
public class JavaFXSoundManager extends SoundManager {

	private final JavaSoundManager fallback = new JavaSoundManager(false);

	/** File extensions JavaFX failed to play */
	private final Set<String> unsupportedByJavaFX = ConcurrentHashMap.newKeySet();

	//-------------------------------------------------------------------
	public JavaFXSoundManager() {
	}

	//-------------------------------------------------------------------
	private static double toVolume(int percent) {
		return Math.max(0, Math.min(100, percent)) / 100.0;
	}

	//-------------------------------------------------------------------
	private static String extension(Path path) {
		String name = path.getFileName().toString();
		int dot = name.lastIndexOf('.');
		return (dot < 0) ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
	}

	//-------------------------------------------------------------------
	/**
	 * Hand the item over to the pure Java player.
	 */
	private boolean useFallback(MUDSession session, PlayCommand command, NowPlaying item, String reason) {
		unsupportedByJavaFX.add(extension(command.path));
		if (!JavaSoundManager.canPlay(command.path)) {
			logger.log(Level.ERROR, "Cannot play {0}: {1} - and no fallback for this format", command.path, reason);
			return false;
		}
		logger.log(Level.INFO, "JavaFX cannot play {0} ({1}) - using pure Java player", command.path.getFileName(), reason);
		return fallback.startInto(session, command, item);
	}

	//-------------------------------------------------------------------
	/**
	 * @see org.prelle.realmrunner.network.SoundManager#startInternal(org.prelle.realmrunner.network.MUDSession, org.prelle.realmrunner.network.SoundManager.PlayCommand)
	 */
	@Override
	protected NowPlaying startInternal(MUDSession session, PlayCommand command) {
		logger.log(Level.DEBUG, "Play {0} ", command.path.toUri());
		NowPlaying nowPlayingItem = new NowPlaying();

		if (unsupportedByJavaFX.contains(extension(command.path))) {
			return fallback.startInto(session, command, nowPlayingItem) ? nowPlayingItem : null;
		}

		MediaPlayer mediaPlayer;
		try {
			mediaPlayer = new MediaPlayer(new Media(command.path.toUri().toString()));
		} catch (MediaException e) {
			return useFallback(session, command, nowPlayingItem, e.getType() + " " + e.getMessage()) ? nowPlayingItem : null;
		}
		mediaPlayer.setVolume(toVolume(command.volume));
		mediaPlayer.setCycleCount((command.loops < 0) ? MediaPlayer.INDEFINITE : Math.max(1, command.loops));

		nowPlayingItem.setPath(command.path);
		nowPlayingItem.setRemainingLoops(command.loops);
		nowPlayingItem.setOriginalVolume(command.volume);
		nowPlayingItem.setMediaPlayerObject(mediaPlayer);

		mediaPlayer.setOnError(() -> {
			mediaPlayer.dispose();
			// The item may have been stopped meanwhile
			if (nowPlayingItem.getMediaPlayerObject() != mediaPlayer) {
				return;
			}
			if (!useFallback(session, command, nowPlayingItem, String.valueOf(mediaPlayer.getError()))) {
				finished(session, nowPlayingItem);
			}
		});
		// Only invoked after the last cycle (never for endless loops)
		mediaPlayer.setOnEndOfMedia(() -> {
			finished(session, nowPlayingItem);
			mediaPlayer.dispose();
		});
		mediaPlayer.play();
		return nowPlayingItem;
	}

	//-------------------------------------------------------------------
	/**
	 * @see org.prelle.realmrunner.network.SoundManager#stopInternal(org.prelle.realmrunner.network.MUDSession, org.prelle.realmrunner.network.SoundManager.PlayCommand, org.prelle.realmrunner.network.SoundManager.NowPlaying)
	 */
	@Override
	public void stopInternal(MUDSession session, PlayCommand command, NowPlaying playing) {
		if (playing.getMediaPlayerObject() instanceof MediaPlayer player) {
			playing.setMediaPlayerObject(null);
			player.stop();
			player.dispose();
		} else {
			fallback.stopInternal(session, command, playing);
		}
	}

	//-------------------------------------------------------------------
	/**
	 * @see org.prelle.realmrunner.network.SoundManager#muteInternal(org.prelle.realmrunner.network.SoundManager.NowPlaying)
	 */
	@Override
	public void muteInternal(NowPlaying item) {
		if (item.getMediaPlayerObject() instanceof MediaPlayer player) {
			player.setVolume(0.0);
		} else {
			fallback.muteInternal(item);
		}
	}

	//-------------------------------------------------------------------
	/**
	 * @see org.prelle.realmrunner.network.SoundManager#unmuteInternal(org.prelle.realmrunner.network.SoundManager.NowPlaying)
	 */
	@Override
	public void unmuteInternal(NowPlaying item) {
		if (item.getMediaPlayerObject() instanceof MediaPlayer player) {
			player.setVolume(toVolume(item.getOriginalVolume()));
		} else {
			fallback.unmuteInternal(item);
		}
	}

}
