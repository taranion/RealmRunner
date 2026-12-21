package org.prelle.terminal.console;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;
import static java.lang.foreign.ValueLayout.JAVA_SHORT;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.GroupLayout;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Timer;
import java.util.TimerTask;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import org.prelle.mudevents.BinaryDataEvent;
import org.prelle.mudevents.MUDEventPipeline;
import org.prelle.mudevents.PipeEvent;
import org.prelle.terminal.ReceiveBuffer;
import org.prelle.terminal.TerminalEmulator;
import org.prelle.terminal.TerminalMode;

/**
 * Native Unix (Linux / macOS) console backed by Java FFM termios and ioctl calls.
 */
public class UnixConsoleFFM implements TerminalEmulator {

	private final static Logger logger = System.getLogger("terminal.unix");

	private static final Linker linker = Linker.nativeLinker();
	private static final SymbolLookup libc = linker.defaultLookup();

	private static final boolean IS_MAC = System.getProperty("os.name", "")
			.toLowerCase(Locale.ROOT).contains("mac")
			|| System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("darwin");

	private static final int TERM_STRUCT_SIZE = IS_MAC ? 72 : 64;
	private static final long LFLAG_OFFSET = IS_MAC ? 24L : 12L;
	private static final long TIOCGWINSZ = IS_MAC ? 0x40087468L : 0x5413L;
	private static final int STDIN_FILENO = 0;

	static enum LocalFlag {
		ISIG(IS_MAC ? 0x00000080L : 0x00000001L),
		/* Enable canonical mode */
		ICANON(IS_MAC ? 0x00000100L : 0x00000002L),
		/* Echo input characters. */
		ECHO(0x00000008L),
		;

		private final long value;
		LocalFlag(long value) { this.value = value; }
	}

	private final Object writeLock = new Object();
	private final AtomicBoolean closed = new AtomicBoolean(false);
	private final AtomicBoolean started = new AtomicBoolean(false);

	private boolean ttyAvailable;
	private byte[] savedTermios;
	private volatile TerminalMode logicalMode = TerminalMode.LINE_MODE;
	private volatile boolean logicalLocalEcho = true;

	private MemorySegment termios;
	private MemorySegment winsize;
	private OutputStream out;
	private InputStream in;

	private Arena arena;
	private MethodHandle tcgetattr;
	private MethodHandle tcsetattr;
	private MethodHandle ioctl;
	private Timer sizeTimer;
	private Thread restoreHook;
	private Thread readerThread;
	private MUDEventPipeline pipeOut;
	private volatile Consumer<byte[]> rawInputListener;

	private int terminalWidth = -1;
	private int terminalHeight = -1;
	private final List<Consumer<int[]>> consoleSizeListeners = new ArrayList<>();

	private final GroupLayout winsizeLayout = MemoryLayout.structLayout(
			JAVA_SHORT.withName("ws_row"),
			JAVA_SHORT.withName("ws_col"),
			JAVA_SHORT.withName("ws_xpixel"),
			JAVA_SHORT.withName("ws_ypixel")
	);

	//-------------------------------------------------------------------
	public static void main(String[] args) {
		try (var ignored = (AutoCloseable) () -> {}) {
			UnixConsoleFFM console = new UnixConsoleFFM();
			console.close();
		} catch (Exception e) {
			logger.log(Level.ERROR, "Failed testing UnixConsoleFFM", e);
		}
	}

	//-------------------------------------------------------------------
	public UnixConsoleFFM() {
		arena = Arena.ofShared();

		termios = arena.allocate(TERM_STRUCT_SIZE);
		winsize = arena.allocate(winsizeLayout);

		tcgetattr = linker.downcallHandle(
				libc.find("tcgetattr").orElseThrow(),
				FunctionDescriptor.of(JAVA_INT, JAVA_INT, ADDRESS)
		);
		tcsetattr = linker.downcallHandle(
				libc.find("tcsetattr").orElseThrow(),
				FunctionDescriptor.of(JAVA_INT, JAVA_INT, JAVA_INT, ADDRESS)
		);
		if (IS_MAC) {
			ioctl = linker.downcallHandle(
					libc.find("ioctl").orElseThrow(() -> new IllegalStateException("ioctl not found")),
					FunctionDescriptor.of(JAVA_INT, JAVA_INT, JAVA_LONG, ADDRESS),
					Linker.Option.firstVariadicArg(2)
			);
		} else {
			ioctl = linker.downcallHandle(
					libc.find("ioctl").orElseThrow(() -> new IllegalStateException("ioctl not found")),
					FunctionDescriptor.of(JAVA_INT, JAVA_INT, JAVA_LONG, ADDRESS)
			);
		}

		try {
			int result = (int) tcgetattr.invokeExact(STDIN_FILENO, termios);
			if (result == 0) {
				ttyAvailable = true;
				savedTermios = termios.toArray(java.lang.foreign.ValueLayout.JAVA_BYTE);
				logicalMode = ((readLFlag() & LocalFlag.ICANON.value) != 0)
						? TerminalMode.LINE_MODE
						: TerminalMode.RAW;
				logicalLocalEcho = (readLFlag() & LocalFlag.ECHO.value) != 0;
				logger.log(Level.INFO, "Saved termios (mac={0}, mode={1}, echo={2})",
						IS_MAC, logicalMode, logicalLocalEcho);
			} else {
				logger.log(Level.WARNING, "tcgetattr returned {0} - running without TTY control", result);
			}
		} catch (Throwable e) {
			logger.log(Level.WARNING, "tcgetattr failed - running without TTY control: {0}", e.getMessage());
		}

		out = System.out;
		in = System.in;

		restoreHook = new Thread(this::restoreTermios, "realmrunner-tty-restore");
		Runtime.getRuntime().addShutdownHook(restoreHook);

		listenForConsoleSizeChanges();
	}

	//-------------------------------------------------------------------
	public void setRawInputListener(Consumer<byte[]> listener) {
		this.rawInputListener = listener;
	}

	//-------------------------------------------------------------------
	public void writeRaw(byte[] data) {
		if (data == null || data.length == 0 || closed.get()) {
			return;
		}
		synchronized (writeLock) {
			try {
				out.write(data);
				out.flush();
			} catch (IOException e) {
				logger.log(Level.WARNING, "Failed writing to terminal: {0}", e.getMessage());
			}
		}
	}

	//-------------------------------------------------------------------
	public OutputStream getOutputStream() {
		return out;
	}

	//-------------------------------------------------------------------
	@Override
	public String getName() {
		return "NativeUnix";
	}

	//-------------------------------------------------------------------
	@Override
	public List<PipeEvent> onReceiveFromRemote(PipeEvent event) {
		if (event != null) {
			byte[] raw = event.asRawData();
			if (raw != null && raw.length > 0) {
				writeRaw(raw);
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
	private void restoreTermios() {
		if (!ttyAvailable || savedTermios == null) {
			return;
		}
		synchronized (this) {
			if (!arena.scope().isAlive()) {
				return;
			}
			try {
				MemorySegment.copy(savedTermios, 0, termios, java.lang.foreign.ValueLayout.JAVA_BYTE, 0, savedTermios.length);
				int result = (int) tcsetattr.invokeExact(STDIN_FILENO, 0, termios);
				if (result != 0) {
					logger.log(Level.WARNING, "tcsetattr restore returned {0}", result);
				}
			} catch (Throwable e) {
				logger.log(Level.WARNING, "Failed restoring termios: {0}", e.getMessage());
			}
		}
	}

	//-------------------------------------------------------------------
	private void listenForConsoleSizeChanges() {
		TimerTask updateNAWSTask = new TimerTask() {
			@Override
			public void run() {
				if (closed.get()) {
					return;
				}
				try {
					int[] size = getConsoleSize();
					if (size[0] <= 0 || size[1] <= 0) {
						return;
					}
					boolean changed = size[0] != terminalWidth || size[1] != terminalHeight;
					terminalWidth = size[0];
					terminalHeight = size[1];
					if (changed) {
						logger.log(Level.DEBUG, "Window size changed to {0}x{1}", size[0], size[1]);
						List<Consumer<int[]>> snapshot;
						synchronized (consoleSizeListeners) {
							snapshot = new ArrayList<>(consoleSizeListeners);
						}
						for (Consumer<int[]> listener : snapshot) {
							try {
								listener.accept(size);
							} catch (Exception e) {
								logger.log(Level.ERROR, "Error invoking console size listener", e);
							}
						}
					}
				} catch (Exception e) {
					logger.log(Level.DEBUG, "Failed checking console size: {0}", e.getMessage());
				}
			}
		};

		sizeTimer = new Timer("terminal-size-polling", true);
		sizeTimer.schedule(updateNAWSTask, 0, 500);
	}

	//-------------------------------------------------------------------
	private synchronized long getLFlag() {
		if (!ttyAvailable || closed.get() || !arena.scope().isAlive()) {
			return (logicalMode == TerminalMode.LINE_MODE ? LocalFlag.ICANON.value : 0L)
					| (logicalLocalEcho ? LocalFlag.ECHO.value : 0L);
		}
		try {
			int result = (int) tcgetattr.invokeExact(STDIN_FILENO, termios);
			if (result != 0) {
				logger.log(Level.WARNING, "tcgetattr returned {0}", result);
			}
		} catch (Throwable e) {
			logger.log(Level.ERROR, "Error invoking tcgetattr", e);
		}
		return readLFlag();
	}

	//-------------------------------------------------------------------
	private long readLFlag() {
		if (IS_MAC) {
			return termios.get(JAVA_LONG, LFLAG_OFFSET);
		}
		return Integer.toUnsignedLong(termios.get(JAVA_INT, LFLAG_OFFSET));
	}

	//-------------------------------------------------------------------
	private void writeLFlag(long lflag) {
		if (IS_MAC) {
			termios.set(JAVA_LONG, LFLAG_OFFSET, lflag);
		} else {
			termios.set(JAVA_INT, LFLAG_OFFSET, (int) lflag);
		}
	}

	//-------------------------------------------------------------------
	private synchronized void updateFlag(LocalFlag flag, boolean set) {
		long lflag = getLFlag();
		lflag = set ? (lflag | flag.value) : (lflag & ~flag.value);
		if (!ttyAvailable || closed.get() || !arena.scope().isAlive()) {
			return;
		}
		writeLFlag(lflag);
		try {
			int result = (int) tcsetattr.invokeExact(STDIN_FILENO, 0, termios);
			if (result != 0) {
				logger.log(Level.WARNING, "tcsetattr failed with code {0}", result);
			}
		} catch (Throwable e) {
			logger.log(Level.ERROR, "Error invoking tcsetattr", e);
		}
	}

	//-------------------------------------------------------------------
	@Override
	public TerminalMode getMode() {
		return logicalMode;
	}

	//-------------------------------------------------------------------
	@Override
	public TerminalEmulator setMode(TerminalMode mode) {
		logger.log(Level.DEBUG, "setMode({0})", mode);
		this.logicalMode = mode;
		updateFlag(LocalFlag.ICANON, mode != TerminalMode.RAW);
		return this;
	}

	//-------------------------------------------------------------------
	@Override
	public boolean isLocalEchoActive() {
		return logicalLocalEcho;
	}

	//-------------------------------------------------------------------
	@Override
	public TerminalEmulator setLocalEchoActive(boolean localEcho) {
		this.logicalLocalEcho = localEcho;
		updateFlag(LocalFlag.ECHO, localEcho);
		return this;
	}

	//-------------------------------------------------------------------
	@Override
	public synchronized int[] getConsoleSize() throws IOException {
		if (closed.get() || !arena.scope().isAlive()) {
			return new int[] {-1, -1};
		}
		try {
			int result = (int) ioctl.invokeExact(STDIN_FILENO, TIOCGWINSZ, winsize);
			if (result != 0) {
				return new int[] {-1, -1};
			}

			int rows = Short.toUnsignedInt(winsize.get(JAVA_SHORT,
					winsizeLayout.byteOffset(MemoryLayout.PathElement.groupElement("ws_row"))));
			int cols = Short.toUnsignedInt(winsize.get(JAVA_SHORT,
					winsizeLayout.byteOffset(MemoryLayout.PathElement.groupElement("ws_col"))));
			return new int[] {cols, rows};
		} catch (Throwable e) {
			logger.log(Level.DEBUG, "ioctl TIOCGWINSZ failed: {0}", e.getMessage());
		}
		return new int[] {-1, -1};
	}

	//-------------------------------------------------------------------
	public int[] getConsoleSize2() throws IOException, InterruptedException {
		ProcessBuilder pb = new ProcessBuilder("sh", "-c", "stty size < /dev/tty");
		pb.redirectErrorStream(true);
		Process process = pb.start();
		BufferedReader br = new BufferedReader(new InputStreamReader(process.getInputStream()));
		String output = br.readLine();
		process.waitFor();

		if (output != null) {
			String[] parts = output.split(" ");
			int rows = Integer.parseInt(parts[0]);
			int columns = Integer.parseInt(parts[1]);
			return new int[] {columns, rows};
		}
		return new int[] {-1, -1};
	}

	//-------------------------------------------------------------------
	@Override
	public Charset[] getEncodings() {
		for (String env : new String[] {"LC_ALL", "LC_CTYPE", "LANG"}) {
			String value = System.getenv(env);
			if (value != null && !value.isBlank()) {
				String upper = value.toUpperCase(Locale.ROOT);
				if (upper.contains("UTF-8") || upper.contains("UTF8")) {
					return new Charset[] {StandardCharsets.UTF_8, StandardCharsets.UTF_8};
				}
				if (upper.contains("8859-1") || upper.contains("ISO88591")) {
					return new Charset[] {StandardCharsets.ISO_8859_1, StandardCharsets.ISO_8859_1};
				}
			}
		}
		Charset fallback = Charset.defaultCharset();
		return new Charset[] {fallback, fallback};
	}

	//-------------------------------------------------------------------
	@Override
	public void addConsoleSizeListener(Consumer<int[]> listener) {
		synchronized (consoleSizeListeners) {
			if (!consoleSizeListeners.contains(listener)) {
				consoleSizeListeners.add(listener);
			}
		}
	}

	//-------------------------------------------------------------------
	@Override
	public void start() {
		if (!started.compareAndSet(false, true) || closed.get()) {
			return;
		}
		readerThread = Thread.ofVirtual().name("unix-stdin-reader").start(() -> {
			byte[] buffer = new byte[256];
			try {
				while (!closed.get()) {
					int read = in.read(buffer);
					if (read == -1) {
						break;
					}
					if (read == 0) {
						continue;
					}
					byte[] chunk = Arrays.copyOf(buffer, read);
					Consumer<byte[]> listener = rawInputListener;
					if (listener != null) {
						listener.accept(chunk);
					} else if (pipeOut != null) {
						pipeOut.sendToRemote(this, new BinaryDataEvent(chunk));
					}
				}
			} catch (IOException e) {
				if (!closed.get()) {
					logger.log(Level.WARNING, "Terminal input reader stopped: {0}", e.getMessage());
				}
			}
		});
	}

	//-------------------------------------------------------------------
	@Override
	public void sendUserInput(String text) {
		if (text == null) {
			return;
		}
		byte[] bytes = (text + "\r\n").getBytes(getEncodings()[1]);
		Consumer<byte[]> listener = rawInputListener;
		if (listener != null) {
			listener.accept(bytes);
		} else if (pipeOut != null) {
			pipeOut.sendToRemote(this, new BinaryDataEvent(bytes));
		}
	}

	//-------------------------------------------------------------------
	@Override
	public void releaseInputBuffer() {
		// Native terminal handles input streaming directly
	}

	//-------------------------------------------------------------------
	@Override
	public void close() {
		if (!closed.compareAndSet(false, true)) {
			return;
		}
		if (sizeTimer != null) {
			sizeTimer.cancel();
			sizeTimer = null;
		}
		if (readerThread != null) {
			readerThread.interrupt();
			readerThread = null;
		}
		restoreTermios();
		if (restoreHook != null) {
			try {
				Runtime.getRuntime().removeShutdownHook(restoreHook);
			} catch (IllegalStateException ignored) {
				// Already inside JVM shutdown
			}
			restoreHook = null;
		}
		synchronized (this) {
			if (arena != null && arena.scope().isAlive()) {
				arena.close();
			}
		}
	}

	//-------------------------------------------------------------------
	@Override
	public ReceiveBuffer getReadBuffer() {
		return null;
	}

	//-------------------------------------------------------------------
	@Override
	public void connectWith(MUDEventPipeline pipeOut) {
		this.pipeOut = pipeOut;
	}

}

