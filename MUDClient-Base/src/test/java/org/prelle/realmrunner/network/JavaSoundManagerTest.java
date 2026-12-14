package org.prelle.realmrunner.network;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Tests the format detection and volume scaling of {@link JavaSoundManager}.
 */
public class JavaSoundManagerTest {

	@TempDir
	Path tempDir;

	//-------------------------------------------------------------------
	@Test
	public void scaleHalfVolume() {
		// Samples 1000 and -1000 as 16 bit signed little endian
		byte[] buf = { (byte) 0xE8, 0x03, 0x18, (byte) 0xFC };
		JavaSoundManager.scale(buf, buf.length, 0.5);
		// 500 and -500
		assertArrayEquals(new byte[] { (byte) 0xF4, 0x01, 0x0C, (byte) 0xFE }, buf);
	}

	//-------------------------------------------------------------------
	@Test
	public void scaleFullVolumeKeepsSamples() {
		byte[] buf = { (byte) 0xE8, 0x03, 0x18, (byte) 0xFC };
		JavaSoundManager.scale(buf, buf.length, 1.0);
		assertArrayEquals(new byte[] { (byte) 0xE8, 0x03, 0x18, (byte) 0xFC }, buf);
	}

	//-------------------------------------------------------------------
	@Test
	public void canPlayWav() throws Exception {
		AudioFormat format = new AudioFormat(8000, 16, 1, true, false);
		byte[] silence = new byte[1600];
		Path wav = tempDir.resolve("test.wav");
		try (AudioInputStream in = new AudioInputStream(new ByteArrayInputStream(silence), format, silence.length / 2)) {
			AudioSystem.write(in, AudioFileFormat.Type.WAVE, wav.toFile());
		}
		assertTrue(JavaSoundManager.canPlay(wav));
	}

	//-------------------------------------------------------------------
	@Test
	public void canPlayMP3ByExtension() {
		assertTrue(JavaSoundManager.canPlay(Path.of("music/Theme.MP3")));
	}

	//-------------------------------------------------------------------
	@Test
	public void cannotPlayUnknownFormat() throws Exception {
		Path ogg = tempDir.resolve("test.ogg");
		Files.writeString(ogg, "OggS this is not really audio");
		assertFalse(JavaSoundManager.canPlay(ogg));
	}

}
