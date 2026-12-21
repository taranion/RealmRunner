package org.prelle.realmrunner.terminal;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.function.Consumer;

import org.prelle.mudevents.BinaryDataEvent;
import org.prelle.mudevents.MUDEventPipeline;
import org.prelle.mudevents.PipeEvent;
import org.prelle.terminal.ReceiveBuffer;
import org.prelle.terminal.TerminalEmulator;
import org.prelle.terminal.TerminalMode;

/**
 * Per-session virtual terminal multiplexer backed by a single physical CLI console.
 * Closing or starting a session does not tear down the underlying physical terminal.
 */
public class VirtualSessionTerminal implements TerminalEmulator {

	private static final int MAX_SCROLLBACK_LINES = 500;
	private static final int MAX_RAW_BUFFER_BYTES = 128 * 1024;

	private final Charset[] encodings;
	private final List<Consumer<int[]>> sizeListeners = new ArrayList<>();
	private final Deque<String> scrollback = new ArrayDeque<>();
	private final StringBuilder partialLine = new StringBuilder();
	private final ByteArrayOutputStream rawPassthroughBuffer = new ByteArrayOutputStream();

	private volatile TerminalMode mode = TerminalMode.LINE_MODE;
	private volatile boolean localEcho = true;
	private volatile boolean active;
	private volatile boolean unread;
	private volatile int width = 80;
	private volatile int height = 24;
	private MUDEventPipeline pipeline;

	private Consumer<byte[]> activeRawOutput;
	private Runnable activeLineOutput;

	//-------------------------------------------------------------------
	public VirtualSessionTerminal(Charset[] encodings) {
		this.encodings = (encodings != null && encodings.length >= 2)
				? encodings
				: new Charset[] {StandardCharsets.UTF_8, StandardCharsets.UTF_8};
	}

	//-------------------------------------------------------------------
	public void setRenderCallbacks(Consumer<byte[]> activeRawOutput, Runnable activeLineOutput) {
		this.activeRawOutput = activeRawOutput;
		this.activeLineOutput = activeLineOutput;
	}

	//-------------------------------------------------------------------
	public void setActive(boolean active) {
		this.active = active;
		if (active) {
			this.unread = false;
		}
	}

	//-------------------------------------------------------------------
	public boolean isActive() {
		return active;
	}

	//-------------------------------------------------------------------
	public boolean hasUnread() {
		return unread;
	}

	//-------------------------------------------------------------------
	public void clearUnread() {
		this.unread = false;
	}

	//-------------------------------------------------------------------
	public synchronized void updateVirtualSize(int cols, int rows) {
		if (cols <= 0 || rows <= 0) {
			return;
		}
		boolean changed = (cols != this.width || rows != this.height);
		this.width = cols;
		this.height = rows;
		if (changed) {
			List<Consumer<int[]>> snapshot = new ArrayList<>(sizeListeners);
			for (Consumer<int[]> listener : snapshot) {
				listener.accept(new int[] {cols, rows});
			}
		}
	}

	//-------------------------------------------------------------------
	public synchronized List<String> getScrollbackSnapshot() {
		List<String> lines = new ArrayList<>(scrollback);
		if (!partialLine.isEmpty()) {
			lines.add(partialLine.toString());
		}
		return lines;
	}

	//-------------------------------------------------------------------
	public synchronized byte[] consumeRawPassthroughBuffer() {
		byte[] data = rawPassthroughBuffer.toByteArray();
		rawPassthroughBuffer.reset();
		return data;
	}

	//-------------------------------------------------------------------
	public synchronized void appendSystemMessage(String message) {
		if (message == null) {
			return;
		}
		String[] split = message.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
		for (String line : split) {
			if (!partialLine.isEmpty()) {
				scrollback.addLast(partialLine.toString());
				partialLine.setLength(0);
				trimScrollback();
			}
			scrollback.addLast(line);
			trimScrollback();
		}
		if (active && activeLineOutput != null) {
			activeLineOutput.run();
		} else if (!active) {
			unread = true;
		}
	}

	//-------------------------------------------------------------------
	private void appendText(String text) {
		if (text == null || text.isEmpty()) {
			return;
		}
		synchronized (this) {
			for (int i = 0; i < text.length(); i++) {
				char ch = text.charAt(i);
				if (ch == '\r') {
					continue;
				}
				if (ch == '\n') {
					scrollback.addLast(partialLine.toString());
					partialLine.setLength(0);
					trimScrollback();
				} else {
					partialLine.append(ch);
				}
			}
		}
	}

	//-------------------------------------------------------------------
	private void trimScrollback() {
		while (scrollback.size() > MAX_SCROLLBACK_LINES) {
			scrollback.removeFirst();
		}
	}

	//-------------------------------------------------------------------
	@Override
	public String getName() {
		return "CLIVirtualTerminal";
	}

	//-------------------------------------------------------------------
	@Override
	public List<PipeEvent> onReceiveFromRemote(PipeEvent event) {
		if (event == null) {
			return List.of();
		}
		byte[] raw = event.asRawData();
		if (raw != null && raw.length > 0) {
			appendText(new String(raw, encodings[0]));
			if (active) {
				if (activeRawOutput != null) {
					activeRawOutput.accept(raw);
				} else if (activeLineOutput != null) {
					activeLineOutput.run();
				}
			} else {
				unread = true;
				synchronized (this) {
					if (rawPassthroughBuffer.size() + raw.length <= MAX_RAW_BUFFER_BYTES) {
						rawPassthroughBuffer.writeBytes(raw);
					}
				}
			}
		}
		return List.of();
	}

	//-------------------------------------------------------------------
	@Override
	public List<PipeEvent> onSendToRemote(PipeEvent event) {
		return List.of(event);
	}

	//-------------------------------------------------------------------
	@Override
	public TerminalMode getMode() {
		return mode;
	}

	//-------------------------------------------------------------------
	@Override
	public TerminalEmulator setMode(TerminalMode mode) {
		this.mode = (mode != null) ? mode : TerminalMode.LINE_MODE;
		return this;
	}

	//-------------------------------------------------------------------
	@Override
	public boolean isLocalEchoActive() {
		return localEcho;
	}

	//-------------------------------------------------------------------
	@Override
	public TerminalEmulator setLocalEchoActive(boolean value) {
		this.localEcho = value;
		return this;
	}

	//-------------------------------------------------------------------
	@Override
	public ReceiveBuffer getReadBuffer() {
		return null;
	}

	//-------------------------------------------------------------------
	@Override
	public int[] getConsoleSize() throws IOException {
		return new int[] {width, height};
	}

	//-------------------------------------------------------------------
	@Override
	public void addConsoleSizeListener(Consumer<int[]> listener) {
		synchronized (sizeListeners) {
			if (!sizeListeners.contains(listener)) {
				sizeListeners.add(listener);
			}
		}
	}

	//-------------------------------------------------------------------
	@Override
	public Charset[] getEncodings() {
		return encodings;
	}

	//-------------------------------------------------------------------
	@Override
	public void releaseInputBuffer() {
		// Streaming input
	}

	//-------------------------------------------------------------------
	@Override
	public void sendUserInput(String text) {
		if (pipeline == null || text == null) {
			return;
		}
		byte[] bytes = (text + "\r\n").getBytes(encodings[1]);
		pipeline.sendToRemote(this, new BinaryDataEvent(bytes));
	}

	//-------------------------------------------------------------------
	@Override
	public void connectWith(MUDEventPipeline pipeOut) {
		this.pipeline = pipeOut;
	}

	//-------------------------------------------------------------------
	@Override
	public void start() {
		// Physical console lifecycle is owned by MUDClientTerminal
	}

	//-------------------------------------------------------------------
	@Override
	public void close() {
		// Do not close the shared physical console when one session closes
	}
}
