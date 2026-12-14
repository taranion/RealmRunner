package org.prelle.realmrunner.media;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.prelle.ansi.C0Code;
import org.prelle.ansi.C0Fragment;
import org.prelle.ansi.PrintableFragment;
import org.prelle.mudevents.PipeEvent;
import org.prelle.mudevents.ansi.ANSIEvent;

/**
 * Tests the conversion of MSP triggers into {@link PlayMediaEvent} and
 * {@link StopMediaEvent}.
 */
public class MSPProcessorTest {

	//-------------------------------------------------------------------
	private static List<PipeEvent> feed(MSPProcessor msp, PipeEvent... events) {
		List<PipeEvent> result = new ArrayList<>();
		for (PipeEvent ev : events) {
			result.addAll(msp.onReceiveFromRemote(ev));
		}
		return result;
	}

	//-------------------------------------------------------------------
	private static ANSIEvent text(String text) {
		return new ANSIEvent(new PrintableFragment(text));
	}

	//-------------------------------------------------------------------
	private static ANSIEvent c0(C0Code code) {
		return new ANSIEvent(new C0Fragment(code));
	}

	//-------------------------------------------------------------------
	private static String printedText(List<PipeEvent> events) {
		StringBuilder buf = new StringBuilder();
		for (PipeEvent ev : events) {
			if (ev instanceof ANSIEvent ansi && ansi.getFragment() instanceof PrintableFragment p) {
				buf.append(p.getText());
			}
		}
		return buf.toString();
	}

	//-------------------------------------------------------------------
	@Test
	public void parseAllParameters() {
		PlayMediaEvent play = MSPProcessor.parse(MediaType.MUSIC,
				"audio/01_Ultima_Theme.mp3 V =  75 L= -1 C =1 T=music U=http://example.org:4080", null);
		assertEquals("audio/01_Ultima_Theme.mp3", play.name());
		assertEquals(MediaType.MUSIC, play.type());
		assertEquals(75, play.volume());
		assertEquals(PlayMediaEvent.LOOP_FOREVER, play.loops());
		assertTrue(play.cont());
		assertEquals("music", play.tag());
		assertEquals("http://example.org:4080", play.url());
	}

	//-------------------------------------------------------------------
	@Test
	public void parseQuotedAndDefaults() {
		PlayMediaEvent play = MSPProcessor.parse(MediaType.SOUND,
				"'doors/open.wav' V=30", "http://default.example/msp/");
		assertEquals("doors/open.wav", play.name());
		assertEquals(30, play.volume());
		assertEquals(1, play.loops());
		assertEquals(PlayMediaEvent.DEFAULT_PRIORITY, play.priority());
		assertFalse(play.cont(), "Sounds do not continue by default");
		assertEquals("http://default.example/msp/", play.url());
	}

	//-------------------------------------------------------------------
	@Test
	public void triggerOnOwnLineIsRemovedCompletely() {
		MSPProcessor msp = new MSPProcessor();
		List<PipeEvent> out = feed(msp,
				text("Hello"), c0(C0Code.CR), c0(C0Code.LF),
				text("!!SOUND(thunder.wav V=80 U=http://example.org/sounds)"), c0(C0Code.CR), c0(C0Code.LF),
				text("World"));

		assertEquals("HelloWorld", printedText(out));
		List<PlayMediaEvent> plays = out.stream().filter(PlayMediaEvent.class::isInstance).map(PlayMediaEvent.class::cast).toList();
		assertEquals(1, plays.size());
		assertEquals("thunder.wav", plays.get(0).name());
		assertEquals(MediaType.SOUND, plays.get(0).type());
		assertEquals(80, plays.get(0).volume());
		// Only the line ending of the "Hello" line remains
		assertEquals(2, out.stream().filter(ev -> ev instanceof ANSIEvent a && a.getFragment() instanceof C0Fragment).count());
	}

	//-------------------------------------------------------------------
	@Test
	public void triggerWithinTextKeepsLine() {
		MSPProcessor msp = new MSPProcessor();
		List<PipeEvent> out = feed(msp,
				text("Thunder !!SOUND(thunder.wav) rolls"), c0(C0Code.CR), c0(C0Code.LF));

		assertEquals("Thunder  rolls", printedText(out));
		assertEquals(1, out.stream().filter(PlayMediaEvent.class::isInstance).count());
		assertEquals(2, out.stream().filter(ev -> ev instanceof ANSIEvent a && a.getFragment() instanceof C0Fragment).count());
	}

	//-------------------------------------------------------------------
	@Test
	public void triggerSplitOverPackets() {
		MSPProcessor msp = new MSPProcessor();
		List<PipeEvent> out = feed(msp,
				text("before !"),
				text("!MUS"),
				text("IC(battle.mid L=2"),
				text(" C=0) after"));

		assertEquals("before  after", printedText(out));
		PlayMediaEvent play = (PlayMediaEvent) out.stream().filter(PlayMediaEvent.class::isInstance).findFirst().orElseThrow();
		assertEquals("battle.mid", play.name());
		assertEquals(MediaType.MUSIC, play.type());
		assertEquals(2, play.loops());
		assertFalse(play.cont());
	}

	//-------------------------------------------------------------------
	@Test
	public void exclamationMarksThatAreNoTrigger() {
		MSPProcessor msp = new MSPProcessor();
		List<PipeEvent> out = feed(msp, text("Wow!!"), c0(C0Code.CR), c0(C0Code.LF));
		assertEquals("Wow!!", printedText(out));
		assertEquals(0, out.stream().filter(PlayMediaEvent.class::isInstance).count());
	}

	//-------------------------------------------------------------------
	@Test
	public void offStopsAndSetsDefaultURL() {
		MSPProcessor msp = new MSPProcessor();
		List<PipeEvent> out = feed(msp, text("!!MUSIC(Off U=http://example.org:5000/sounds)"));
		StopMediaEvent stop = assertInstanceOf(StopMediaEvent.class, out.get(0));
		assertEquals(MediaType.MUSIC, stop.type());
		assertNull(stop.name());
		assertEquals("http://example.org:5000/sounds", msp.getDefaultURL());

		out = feed(msp, text("!!SOUND(rain.wav)"));
		PlayMediaEvent play = assertInstanceOf(PlayMediaEvent.class, out.get(0));
		assertEquals("http://example.org:5000/sounds", play.url());
	}

	//-------------------------------------------------------------------
	@Test
	public void resolveURL() {
		assertEquals(URI.create("http://example.org/sounds/doors/open.wav"),
				MediaPlayerProcessor.resolve("http://example.org/sounds", "doors/open.wav"));
		assertEquals(URI.create("http://example.org/sounds/doors/open.wav"),
				MediaPlayerProcessor.resolve("http://example.org/sounds/", "/doors/open.wav"));
		assertEquals(URI.create("http://example.org/msp/doors/open.wav"),
				MediaPlayerProcessor.resolve("http://example.org/msp/doors/open.wav", "doors/open.wav"));
		assertEquals(URI.create("http://example.org/a/my%20song.mp3"),
				MediaPlayerProcessor.resolve("http://example.org/a", "my song.mp3"));
		assertNull(MediaPlayerProcessor.resolve(null, "x.wav"));
	}

}
