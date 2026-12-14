package org.prelle.realmrunner.network;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.System.Logger.Level;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.SourceDataLine;
import javax.sound.sampled.UnsupportedAudioFileException;

import javazoom.jl.decoder.JavaLayerException;
import javazoom.jl.player.JavaSoundAudioDevice;
import javazoom.jl.player.Player;

/**
 * Plays audio in pure Java, without native codecs of the operating system:
 * <ul>
 *   <li>MP3 is decoded with JLayer</li>
 *   <li>WAV, AIFF and AU are decoded with <code>javax.sound</code></li>
 * </ul>
 * The volume is applied to the samples in software, since many audio
 * systems (e.g. PipeWire) do not offer a gain control for Java lines.
 * <p>
 * Used directly by the terminal client and as fallback by clients whose
 * primary player cannot handle a file.
 */
public class JavaSoundManager extends SoundManager {

	//-------------------------------------------------------------------
	/**
	 * Create and register as the SoundManager of the application.
	 */
	public JavaSoundManager() {
		super();
	}

	//-------------------------------------------------------------------
	/**
	 * @param register Register as the SoundManager of the application.
	 *    Use FALSE when this instance is only a fallback of another one.
	 */
	public JavaSoundManager(boolean register) {
		super(register);
	}

	//-------------------------------------------------------------------
	/**
	 * @return TRUE, if the file format can be played
	 */
	public static boolean canPlay(Path file) {
		if (isMP3(file)) {
			return true;
		}
		try {
			AudioSystem.getAudioFileFormat(file.toFile());
			return true;
		} catch (UnsupportedAudioFileException | IOException e) {
			return false;
		}
	}

	//-------------------------------------------------------------------
	private static boolean isMP3(Path file) {
		return file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".mp3");
	}

	//-------------------------------------------------------------------
	private static double toFactor(int percent) {
		return Math.max(0, Math.min(100, percent)) / 100.0;
	}

	//-------------------------------------------------------------------
	/**
	 * @see org.prelle.realmrunner.network.SoundManager#startInternal(org.prelle.realmrunner.network.MUDSession, org.prelle.realmrunner.network.SoundManager.PlayCommand)
	 */
	@Override
	protected NowPlaying startInternal(MUDSession session, PlayCommand command) {
		NowPlaying item = new NowPlaying();
		return startInto(session, command, item) ? item : null;
	}

	//-------------------------------------------------------------------
	/**
	 * Start playing and attach the playback to an existing item. Allows other
	 * SoundManagers to hand over an item they failed to play.
	 *
	 * @return FALSE, if the format is not supported
	 */
	public boolean startInto(MUDSession session, PlayCommand command, NowPlaying item) {
		if (!canPlay(command.path)) {
			logger.log(Level.WARNING, "Unsupported audio format: {0}", command.path);
			return false;
		}
		item.setPath(command.path);
		item.setRemainingLoops(command.loops);
		item.setOriginalVolume(command.volume);
		Track track = new Track(session, item, command.path, command.loops, toFactor(command.volume));
		item.setMediaPlayerObject(track);
		Thread.ofPlatform().daemon().name("JavaSound-" + command.path.getFileName()).start(track);
		return true;
	}

	//-------------------------------------------------------------------
	/**
	 * @see org.prelle.realmrunner.network.SoundManager#stopInternal(org.prelle.realmrunner.network.MUDSession, org.prelle.realmrunner.network.SoundManager.PlayCommand, org.prelle.realmrunner.network.SoundManager.NowPlaying)
	 */
	@Override
	public void stopInternal(MUDSession session, PlayCommand command, NowPlaying playing) {
		if (playing.getMediaPlayerObject() instanceof Track track) {
			track.stop();
		}
	}

	//-------------------------------------------------------------------
	/**
	 * @see org.prelle.realmrunner.network.SoundManager#muteInternal(org.prelle.realmrunner.network.SoundManager.NowPlaying)
	 */
	@Override
	public void muteInternal(NowPlaying item) {
		if (item.getMediaPlayerObject() instanceof Track track) {
			track.volume = 0.0;
		}
	}

	//-------------------------------------------------------------------
	/**
	 * @see org.prelle.realmrunner.network.SoundManager#unmuteInternal(org.prelle.realmrunner.network.SoundManager.NowPlaying)
	 */
	@Override
	public void unmuteInternal(NowPlaying item) {
		if (item.getMediaPlayerObject() instanceof Track track) {
			track.volume = toFactor(item.getOriginalVolume());
		}
	}

	//-------------------------------------------------------------------
	/**
	 * Multiply 16 bit signed little endian samples with the volume factor.
	 */
	static void scale(byte[] buf, int len, double factor) {
		if (factor >= 1.0) return;
		for (int i = 0; i + 1 < len; i += 2) {
			int sample = (short) ((buf[i] & 0xFF) | (buf[i + 1] << 8));
			sample = (int) (sample * factor);
			buf[i]     = (byte) sample;
			buf[i + 1] = (byte) (sample >>> 8);
		}
	}

	//-------------------------------------------------------------------
	//-------------------------------------------------------------------
	/**
	 * One playing file, running in its own thread.
	 */
	private class Track implements Runnable {

		private final MUDSession session;
		private final NowPlaying item;
		private final Path path;
		private final int loops;
		volatile double volume;
		private volatile boolean stopped;
		private volatile Player mp3Player;
		private volatile SourceDataLine line;

		//-------------------------------------------------------------------
		Track(MUDSession session, NowPlaying item, Path path, int loops, double volume) {
			this.session = session;
			this.item = item;
			this.path = path;
			this.loops = loops;
			this.volume = volume;
		}

		//-------------------------------------------------------------------
		void stop() {
			stopped = true;
			Player player = mp3Player;
			if (player != null) {
				player.close();
			}
			SourceDataLine l = line;
			if (l != null) {
				l.stop();
				l.flush();
			}
		}

		//-------------------------------------------------------------------
		@Override
		public void run() {
			try {
				int remaining = (loops < 0) ? -1 : Math.max(1, loops);
				while (!stopped && remaining != 0) {
					if (isMP3(path)) {
						playMP3();
					} else {
						playSampled();
					}
					if (remaining > 0) {
						remaining--;
						item.setRemainingLoops(remaining);
					}
				}
			} catch (Exception e) {
				logger.log(Level.ERROR, "Error playing " + path, e);
			} finally {
				if (!stopped) {
					finished(session, item);
				}
			}
		}

		//-------------------------------------------------------------------
		private void playMP3() throws IOException, JavaLayerException {
			try (InputStream in = new BufferedInputStream(Files.newInputStream(path))) {
				Player player = new Player(in, new ScalingAudioDevice(this));
				mp3Player = player;
				if (!stopped) {
					player.play();
				}
				player.close();
			} finally {
				mp3Player = null;
			}
		}

		//-------------------------------------------------------------------
		private void playSampled() throws IOException, UnsupportedAudioFileException, LineUnavailableException {
			try (AudioInputStream source = AudioSystem.getAudioInputStream(path.toFile())) {
				AudioFormat src = source.getFormat();
				AudioFormat pcm = new AudioFormat(AudioFormat.Encoding.PCM_SIGNED,
						src.getSampleRate(), 16, src.getChannels(), src.getChannels() * 2, src.getSampleRate(), false);
				try (AudioInputStream in = AudioSystem.getAudioInputStream(pcm, source);
					 SourceDataLine l = (SourceDataLine) AudioSystem.getLine(new DataLine.Info(SourceDataLine.class, pcm))) {
					l.open(pcm);
					l.start();
					line = l;
					byte[] buf = new byte[8192];
					int read;
					while (!stopped && (read = in.read(buf, 0, buf.length)) > 0) {
						scale(buf, read, volume);
						l.write(buf, 0, read);
					}
					if (!stopped) {
						l.drain();
					}
				} finally {
					line = null;
				}
			}
		}
	}

	//-------------------------------------------------------------------
	//-------------------------------------------------------------------
	/**
	 * JLayer output device that applies the current volume of the track.
	 */
	private static class ScalingAudioDevice extends JavaSoundAudioDevice {

		private final Track track;
		private short[] scaled = new short[0];

		//-------------------------------------------------------------------
		ScalingAudioDevice(Track track) {
			this.track = track;
		}

		//-------------------------------------------------------------------
		@Override
		protected void writeImpl(short[] samples, int offs, int len) throws JavaLayerException {
			double factor = track.volume;
			if (factor >= 1.0) {
				super.writeImpl(samples, offs, len);
				return;
			}
			if (scaled.length < len) {
				scaled = new short[len];
			}
			for (int i = 0; i < len; i++) {
				scaled[i] = (short) (samples[offs + i] * factor);
			}
			super.writeImpl(scaled, 0, len);
		}
	}

}
