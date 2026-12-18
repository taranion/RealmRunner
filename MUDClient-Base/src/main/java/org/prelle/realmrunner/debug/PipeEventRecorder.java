package org.prelle.realmrunner.debug;

import java.time.LocalTime;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

import org.prelle.mudevents.MUDEventProcessor;
import org.prelle.mudevents.PipeEvent;

/**
 * Remembers the last received {@link PipeEvent}s for debugging purposes,
 * without changing them.
 * <p>
 * The recorder sees the events at the position in the pipeline it has been
 * added to - events consumed by earlier processors are not recorded.
 * It is called from the network thread; listeners must switch to their
 * UI thread themselves.
 */
public class PipeEventRecorder implements MUDEventProcessor {

	public static final int DEFAULT_CAPACITY = 100;

	/** A recorded event and the time it passed */
	public record Entry(LocalTime time, PipeEvent event) {}

	private final int capacity;
	private final Deque<Entry> entries;
	private volatile Runnable listener;

	//-------------------------------------------------------------------
	public PipeEventRecorder() {
		this(DEFAULT_CAPACITY);
	}

	//-------------------------------------------------------------------
	public PipeEventRecorder(int capacity) {
		this.capacity = capacity;
		this.entries = new ArrayDeque<>(capacity);
	}

	//-------------------------------------------------------------------
	@Override
	public String getName() {
		return "Recorder";
	}

	//-------------------------------------------------------------------
	@Override
	public List<PipeEvent> onReceiveFromRemote(PipeEvent event) {
		synchronized (entries) {
			if (entries.size() >= capacity) {
				entries.removeFirst();
			}
			entries.addLast(new Entry(LocalTime.now(), event));
		}
		Runnable l = listener;
		if (l != null) {
			l.run();
		}
		return List.of(event);
	}

	//-------------------------------------------------------------------
	/**
	 * @return The recorded events, oldest first
	 */
	public List<Entry> getEntries() {
		synchronized (entries) {
			return List.copyOf(entries);
		}
	}

	//-------------------------------------------------------------------
	/**
	 * @param listener Called after each recorded event, on the thread
	 *    that delivered the event. <code>null</code> to remove.
	 */
	public void setListener(Runnable listener) {
		this.listener = listener;
	}

}
