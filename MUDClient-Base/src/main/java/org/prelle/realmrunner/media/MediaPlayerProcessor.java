package org.prelle.realmrunner.media;

import java.io.IOException;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.net.URI;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.prelle.mudevents.MUDEventProcessor;
import org.prelle.mudevents.PipeEvent;
import org.prelle.realmrunner.network.DataFileManager;
import org.prelle.realmrunner.network.MUDSession;
import org.prelle.realmrunner.network.SoundManager;
import org.prelle.realmrunner.network.SoundManager.PlayCommand;
import org.prelle.realmrunner.network.SoundManager.SoundType;

import lombok.Getter;
import lombok.Setter;

/**
 * Central consumer of {@link PlayMediaEvent} and {@link StopMediaEvent},
 * regardless of the protocol they originated from.
 * <p>
 * Downloads (and caches) the media files into the world's data directory and
 * hands them to the {@link SoundManager} of the client flavor. Downloads run
 * on a dedicated thread, so the pipeline is never blocked; play and stop
 * requests are processed in the order they arrived.
 */
public class MediaPlayerProcessor implements MUDEventProcessor {

	private final static Logger logger = System.getLogger("mud.client.media");

	private final MUDSession session;
	private final ExecutorService worker = Executors.newSingleThreadExecutor(
			Thread.ofVirtual().name("media-", 0).factory());

	/** Play sound effects at all */
	@Getter @Setter
	private boolean soundEnabled = true;
	/** Play background music at all */
	@Getter @Setter
	private boolean musicEnabled = true;
	/** Base URL to use when a play request does not name one */
	@Getter
	private String defaultURL;

	//-------------------------------------------------------------------
	public MediaPlayerProcessor(MUDSession session) {
		this.session = session;
	}

	//-------------------------------------------------------------------
	@Override
	public String getName() {
		return "Media";
	}

	//-------------------------------------------------------------------
	@Override
	public List<PipeEvent> onReceiveFromRemote(PipeEvent event) {
		switch (event) {
		case PlayMediaEvent play -> worker.execute(() -> safely(() -> play(play), play));
		case StopMediaEvent stop -> worker.execute(() -> safely(() -> stop(stop), stop));
		default -> { return List.of(event); }
		}
		// Media events are fully handled here
		return List.of();
	}

	//-------------------------------------------------------------------
	/**
	 * Errors of the player implementation must not kill the worker thread,
	 * otherwise no further media would be processed.
	 */
	private static void safely(Runnable task, PipeEvent event) {
		try {
			task.run();
		} catch (Throwable e) {
			logger.log(Level.ERROR, "Failed processing " + event, e);
		}
	}

	//-------------------------------------------------------------------
	/**
	 * Stop all media of this session and the download thread.
	 */
	public void close() {
		worker.shutdownNow();
		SoundManager manager = SoundManager.getInstance();
		if (manager != null) {
			manager.close(session);
		}
	}

	//-------------------------------------------------------------------
	private boolean isEnabled(MediaType type) {
		return switch (type) {
		case SOUND -> soundEnabled;
		case MUSIC -> musicEnabled;
		case VIDEO -> false;
		};
	}

	//-------------------------------------------------------------------
	/**
	 * Build the URI to download the file from.
	 */
	static URI resolve(String baseURL, String name) {
		if (baseURL == null || baseURL.isBlank()) {
			return null;
		}
		String encodedName = name.replace(" ", "%20");
		// Some servers send the complete URL instead of a base URL
		if (baseURL.endsWith(name) || baseURL.endsWith(encodedName)) {
			return URI.create(baseURL.replace(" ", "%20"));
		}
		String base = baseURL.endsWith("/") ? baseURL : (baseURL + "/");
		if (encodedName.startsWith("/")) {
			encodedName = encodedName.substring(1);
		}
		return URI.create(base + encodedName);
	}

	//-------------------------------------------------------------------
	private void play(PlayMediaEvent play) {
		logger.log(Level.DEBUG, "Play {0}", play);
		if (play.url() != null && !play.url().isBlank()) {
			defaultURL = play.url();
		}
		if (play.name() == null || play.name().isBlank()) {
			// Only setting the default URL
			return;
		}
		if (!isEnabled(play.type())) {
			logger.log(Level.DEBUG, "Ignore {0} {1} - disabled", play.type(), play.name());
			return;
		}
		SoundManager manager = SoundManager.getInstance();
		if (manager == null) {
			logger.log(Level.WARNING, "No SoundManager available - cannot play {0}", play.name());
			return;
		}
		if (play.name().contains("*") || play.name().contains("?")) {
			logger.log(Level.WARNING, "Wildcards in media file names are not supported: {0}", play.name());
			return;
		}
		URI uri = resolve(defaultURL, play.name());
		if (uri == null) {
			logger.log(Level.WARNING, "No URL known to download {0} from", play.name());
			return;
		}

		PlayCommand command = new PlayCommand();
		command.soundType = (play.type() == MediaType.MUSIC) ? SoundType.MUSIC : SoundType.SOUND;
		command.filename  = play.name();
		command.volume    = play.volume();
		command.loops     = play.loops();
		command.priority  = play.priority();
		command.cont      = play.cont();
		command.type      = play.tag();
		command.key       = play.key();
		command.fullUrl   = uri.toString();
		try {
			command.path = DataFileManager.downloadFileTo(session, play.name(), uri);
		} catch (IOException | RuntimeException e) {
			logger.log(Level.ERROR, "Failed downloading {0}: {1}", uri, e.toString());
			return;
		}
		if (command.path == null) {
			logger.log(Level.WARNING, "Could not download {0}", uri);
			return;
		}
		manager.play(session, command);
	}

	//-------------------------------------------------------------------
	private void stop(StopMediaEvent stop) {
		logger.log(Level.DEBUG, "Stop {0}", stop);
		SoundManager manager = SoundManager.getInstance();
		if (manager == null) {
			return;
		}
		SoundType type = (stop.type() == null) ? null
				: (stop.type() == MediaType.MUSIC) ? SoundType.MUSIC : SoundType.SOUND;
		manager.stop(session, playing ->
				(stop.name() == null     || stop.name().equals(playing.getId()))
				&& (type == null         || type == playing.getSoundType())
				&& (stop.key() == null   || stop.key().equals(playing.getKey()))
				&& (stop.tag() == null   || stop.tag().equals(playing.getTag()))
				&& (stop.priority() == null || playing.getPriority() <= stop.priority()));
	}

}
