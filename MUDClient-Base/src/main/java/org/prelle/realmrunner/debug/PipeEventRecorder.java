package org.prelle.realmrunner.debug;

import java.time.LocalTime;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;

import org.prelle.ansi.C0Fragment;
import org.prelle.ansi.C1Code;
import org.prelle.ansi.PrintableFragment;
import org.prelle.ansi.StringMessageFragment;
import org.prelle.ansi.commands.SelectGraphicRendition;
import org.prelle.mudevents.MUDEventProcessor;
import org.prelle.mudevents.PipeEvent;
import org.prelle.mudevents.ansi.ANSIEvent;

/**
 * Remembers the last received {@link PipeEvent}s for debugging purposes,
 * without changing them.
 * <p>
 * The recorder sees the events at the position in the pipeline it has been
 * added to - events consumed by earlier processors are not recorded.
 * By default normal text (printable text, line breaks and color changes)
 * is not recorded, see {@link #setFilter(Predicate)}.
 * <p>
 * It is called from the network thread; listeners must switch to their
 * UI thread themselves.
 */
public class PipeEventRecorder implements MUDEventProcessor {

	public static final int DEFAULT_CAPACITY = 100;

	/** Records everything but normal text */
	public static final Predicate<PipeEvent> WITHOUT_TEXT = event -> !isTextEvent(event);
	/** Records everything */
	public static final Predicate<PipeEvent> ALL = event -> true;

	/**
	 * A recorded event
	 *
	 * @param number Increasing number of the recorded event - unique per recorder
	 * @param time   Time the event passed
	 * @param event  The event
	 */
	public record Entry(long number, LocalTime time, PipeEvent event) {}

	private final int capacity;
	private final Deque<Entry> entries;
	private long counter;
	private volatile Predicate<PipeEvent> filter = WITHOUT_TEXT;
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
	/**
	 * @return TRUE for events that only carry normal text: printable text,
	 *    control characters like line breaks, color/style changes and OSC 8 hyperlinks
	 */
	public static boolean isTextEvent(PipeEvent event) {
		if (!(event instanceof ANSIEvent ansi)) {
			return false;
		}
		return ansi.getFragment() instanceof PrintableFragment
				|| ansi.getFragment() instanceof C0Fragment
				|| ansi.getFragment() instanceof SelectGraphicRendition
				|| (ansi.getFragment() instanceof StringMessageFragment smf
						&& smf.getCode() == C1Code.OSC
						&& smf.getData() != null
						&& smf.getData().startsWith("8;"));
	}

	//-------------------------------------------------------------------
	@Override
	public String getName() {
		return "Recorder";
	}

	//-------------------------------------------------------------------
	@Override
	public List<PipeEvent> onReceiveFromRemote(PipeEvent event) {
		if (filter.test(event)) {
			synchronized (entries) {
				if (entries.size() >= capacity) {
					entries.removeFirst();
				}
				entries.addLast(new Entry(++counter, LocalTime.now(), event));
			}
			notifyListener();
		}
		return List.of(event);
	}

	//-------------------------------------------------------------------
	private void notifyListener() {
		Runnable l = listener;
		if (l != null) {
			l.run();
		}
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
	 * Decide which events are recorded. Already recorded events that don't
	 * match the new filter are removed.
	 *
	 * @param filter e.g. {@link #WITHOUT_TEXT} or {@link #ALL}
	 */
	public void setFilter(Predicate<PipeEvent> filter) {
		this.filter = Objects.requireNonNull(filter);
		synchronized (entries) {
			entries.removeIf(entry -> !filter.test(entry.event()));
		}
		notifyListener();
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
