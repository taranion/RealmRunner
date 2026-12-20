package org.prelle.realmrunner.debug;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.prelle.ansi.C0Code;
import org.prelle.ansi.C0Fragment;
import org.prelle.ansi.PrintableFragment;
import org.prelle.mudevents.PipeEvent;
import org.prelle.mudevents.ansi.ANSIEvent;

/**
 * Tests the ring buffer of {@link PipeEventRecorder}
 */
public class PipeEventRecorderTest {

	private record Numbered(int nr) implements PipeEvent {}

	//-------------------------------------------------------------------
	@Test
	void passesEventsUnchanged() {
		PipeEventRecorder recorder = new PipeEventRecorder();
		PipeEvent event = new Numbered(1);
		List<PipeEvent> result = recorder.onReceiveFromRemote(event);
		assertEquals(1, result.size());
		assertSame(event, result.get(0));
	}

	//-------------------------------------------------------------------
	@Test
	void keepsOnlyTheLastEvents() {
		PipeEventRecorder recorder = new PipeEventRecorder();
		AtomicInteger calls = new AtomicInteger();
		recorder.setListener(calls::incrementAndGet);
		for (int i = 1; i <= 150; i++) {
			recorder.onReceiveFromRemote(new Numbered(i));
		}
		List<PipeEventRecorder.Entry> entries = recorder.getEntries();
		assertEquals(PipeEventRecorder.DEFAULT_CAPACITY, entries.size());
		assertEquals(new Numbered(51), entries.get(0).event());
		assertEquals(new Numbered(150), entries.get(entries.size() - 1).event());
		assertEquals(150, calls.get());
	}

	//-------------------------------------------------------------------
	@Test
	void textEventsAreNotRecordedByDefault() {
		PipeEventRecorder recorder = new PipeEventRecorder();
		recorder.onReceiveFromRemote(new ANSIEvent(new PrintableFragment("Hello")));
		recorder.onReceiveFromRemote(new ANSIEvent(new C0Fragment(C0Code.LF)));
		recorder.onReceiveFromRemote(new Numbered(1));
		assertEquals(1, recorder.getEntries().size());

		recorder.setFilter(PipeEventRecorder.ALL);
		recorder.onReceiveFromRemote(new ANSIEvent(new PrintableFragment("Hello")));
		assertEquals(2, recorder.getEntries().size());

		// Switching back removes recorded text events
		recorder.setFilter(PipeEventRecorder.WITHOUT_TEXT);
		assertEquals(1, recorder.getEntries().size());
		assertEquals(new Numbered(1), recorder.getEntries().get(0).event());
	}

	//-------------------------------------------------------------------
	@Test
	void osc8HyperlinksAreFilteredWithTextEvents() {
		PipeEventRecorder recorder = new PipeEventRecorder();
		recorder.onReceiveFromRemote(new ANSIEvent(new org.prelle.ansi.StringMessageFragment(org.prelle.ansi.C1Code.OSC, "8;;send:help%20look")));
		recorder.onReceiveFromRemote(new ANSIEvent(new org.prelle.ansi.StringMessageFragment(org.prelle.ansi.C1Code.OSC, "8;;")));
		recorder.onReceiveFromRemote(new ANSIEvent(new org.prelle.ansi.StringMessageFragment(org.prelle.ansi.C1Code.OSC, "2;Window Title")));
		assertEquals(1, recorder.getEntries().size());
	}

}
