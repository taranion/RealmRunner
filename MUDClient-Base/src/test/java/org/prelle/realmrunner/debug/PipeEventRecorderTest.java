package org.prelle.realmrunner.debug;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.prelle.mudevents.PipeEvent;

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

}
