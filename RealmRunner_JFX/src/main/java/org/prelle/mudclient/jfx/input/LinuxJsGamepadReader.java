package org.prelle.mudclient.jfx.input;

import java.io.Closeable;
import java.io.EOFException;
import java.io.FileInputStream;
import java.io.IOException;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

import org.prelle.realmrunner.input.InputAction;

/**
 * Lightweight, zero-dependency Linux {@code /dev/input/js0} reader tailored for
 * Steam Deck / Xbox 360 virtual controllers.
 *
 * <p>Polls for the device so it seamlessly handles hot-plugging (Steam creates
 * the virtual {@code Microsoft X-Box 360 pad} device dynamically at game launch).
 */
public class LinuxJsGamepadReader implements Closeable {

	private static final Logger logger = System.getLogger("realmrunner.gamepad");

	public static final int JS_EVENT_BUTTON = 0x01;
	public static final int JS_EVENT_AXIS = 0x02;
	public static final int JS_EVENT_INIT = 0x80;

	public static final int AXIS_DEADZONE = 18000; // ~0.55 of 32767
	public static final int DPAD_THRESHOLD = 16000;
	public static final long DEFAULT_REPEAT_DELAY_MS = 350L;

	private final Path devicePath;
	private final Consumer<InputAction> actionConsumer;
	private final long repeatDelayMs;
	private final LongSupplier clockMs;

	private final AtomicBoolean running = new AtomicBoolean(false);
	private Thread readerThread;

	private int stickX;
	private int stickY;
	private int dpadX;
	private int dpadY;
	private InputAction activeStickDir;
	private InputAction activeDpadDir;
	private final Map<InputAction, Long> lastDirectionTime = new EnumMap<>(InputAction.class);

	public LinuxJsGamepadReader(Consumer<InputAction> actionConsumer) {
		this(Path.of("/dev/input/js0"), actionConsumer, DEFAULT_REPEAT_DELAY_MS, System::currentTimeMillis);
	}

	public LinuxJsGamepadReader(
			Path devicePath,
			Consumer<InputAction> actionConsumer,
			long repeatDelayMs,
			LongSupplier clockMs) {
		this.devicePath = devicePath;
		this.actionConsumer = actionConsumer;
		this.repeatDelayMs = Math.max(0L, repeatDelayMs);
		this.clockMs = (clockMs != null) ? clockMs : System::currentTimeMillis;
	}

	/**
	 * Starts the background polling/reading daemon thread on Linux.
	 */
	public void start() {
		String os = System.getProperty("os.name", "").toLowerCase();
		if (!os.contains("linux")) {
			return;
		}
		if (!running.compareAndSet(false, true)) {
			return;
		}
		readerThread = Thread.ofPlatform()
				.daemon(true)
				.name("LinuxJsGamepadReader")
				.start(this::runLoop);
	}

	@Override
	public void close() {
		running.set(false);
		if (readerThread != null) {
			readerThread.interrupt();
		}
	}

	private void runLoop() {
		byte[] buf = new byte[8];
		ByteBuffer bb = ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN);

		while (running.get()) {
			if (!Files.isReadable(devicePath)) {
				sleepQuietly(1500L);
				continue;
			}
			logger.log(Level.INFO, "Opened gamepad device {0}", devicePath);
			try (FileInputStream in = new FileInputStream(devicePath.toFile())) {
				while (running.get()) {
					readFully(in, buf);
					bb.clear();
					bb.getInt(); // timestamp ms
					short value = bb.getShort();
					int type = Byte.toUnsignedInt(bb.get());
					int number = Byte.toUnsignedInt(bb.get());
					handleEvent(type, number, value).ifPresent(this::dispatch);
				}
			} catch (EOFException e) {
				logger.log(Level.INFO, "Gamepad device closed: {0}", devicePath);
			} catch (IOException e) {
				if (running.get()) {
					logger.log(Level.DEBUG, "Gamepad read stopped on {0}: {1}", devicePath, e.getMessage());
				}
			}
			resetAxes();
			sleepQuietly(1500L);
		}
	}

	private void dispatch(InputAction action) {
		if (actionConsumer != null && action != null) {
			actionConsumer.accept(action);
		}
	}

	/**
	 * Decodes a single Linux {@code js_event} into an optional {@link InputAction}.
	 * Package-private for deterministic unit testing.
	 */
	Optional<InputAction> handleEvent(int rawType, int number, short value) {
		if ((rawType & JS_EVENT_INIT) != 0) {
			return Optional.empty();
		}
		int type = rawType & ~JS_EVENT_INIT;
		if (type == JS_EVENT_BUTTON) {
			if (value == 0) {
				return Optional.empty(); // react on button press only
			}
			return mapButton(number);
		}
		if (type == JS_EVENT_AXIS) {
			return mapAxis(number, value);
		}
		return Optional.empty();
	}

	static Optional<InputAction> mapButton(int button) {
		return switch (button) {
			case 0 -> Optional.of(InputAction.CONFIRM);           // A
			case 1 -> Optional.of(InputAction.CANCEL);            // B
			case 2 -> Optional.of(InputAction.OPEN_KEYBOARD);     // X
			case 3 -> Optional.of(InputAction.OPEN_QUICK_MENU);   // Y
			case 4 -> Optional.of(InputAction.FOCUS_PREV_PANEL);  // L1 / LB
			case 5 -> Optional.of(InputAction.FOCUS_NEXT_PANEL);  // R1 / RB
			case 6 -> Optional.of(InputAction.TOGGLE_MAP);        // View / Back
			case 7 -> Optional.of(InputAction.OPEN_SETTINGS);     // Menu / Start
			default -> Optional.empty();
		};
	}

	private int rStickX;
	private int rStickY;
	private InputAction activeRightDir;

	private Optional<InputAction> mapAxis(int axis, int value) {
		InputAction next;
		switch (axis) {
			// Left analog stick -> raw cursor keys (character-at-a-time)
			case 0 -> {
				stickX = value;
				next = resolveCursorDirection(stickX, stickY, AXIS_DEADZONE);
				return emitStickDir(next, false);
			}
			case 1 -> {
				stickY = value;
				next = resolveCursorDirection(stickX, stickY, AXIS_DEADZONE);
				return emitStickDir(next, false);
			}
			// Right analog stick -> quickbar selection
			case 3 -> {
				rStickX = value;
				next = resolveQuickDirection(rStickX, rStickY, AXIS_DEADZONE);
				return emitRightStickDir(next);
			}
			case 4 -> {
				rStickY = value;
				next = resolveQuickDirection(rStickX, rStickY, AXIS_DEADZONE);
				return emitRightStickDir(next);
			}
			// D-Pad -> room-based movement commands (n / s / w / e)
			case 6 -> {
				dpadX = value;
				next = resolveDirection(dpadX, dpadY, DPAD_THRESHOLD);
				return emitStickDir(next, true);
			}
			case 7 -> {
				dpadY = value;
				next = resolveDirection(dpadX, dpadY, DPAD_THRESHOLD);
				return emitStickDir(next, true);
			}
			default -> {
				return Optional.empty();
			}
		}
	}

	private Optional<InputAction> emitStickDir(InputAction next, boolean dpad) {
		InputAction current = dpad ? activeDpadDir : activeStickDir;
		if (next == null) {
			if (dpad) {
				activeDpadDir = null;
			} else {
				activeStickDir = null;
			}
			return Optional.empty();
		}
		if (next == current && !allowRepeat(next)) {
			return Optional.empty();
		}
		if (dpad) {
			activeDpadDir = next;
		} else {
			activeStickDir = next;
		}
		lastDirectionTime.put(next, clockMs.getAsLong());
		return Optional.of(next);
	}

	private Optional<InputAction> emitRightStickDir(InputAction next) {
		if (next == null) {
			activeRightDir = null;
			return Optional.empty();
		}
		if (next == activeRightDir && !allowRepeat(next)) {
			return Optional.empty();
		}
		activeRightDir = next;
		lastDirectionTime.put(next, clockMs.getAsLong());
		return Optional.of(next);
	}

	private static InputAction resolveCursorDirection(int x, int y, int threshold) {
		int absX = Math.abs(x);
		int absY = Math.abs(y);
		if (absX < threshold && absY < threshold) {
			return null;
		}
		if (absY >= absX) {
			return (y < 0) ? InputAction.CURSOR_UP : InputAction.CURSOR_DOWN;
		}
		return (x < 0) ? InputAction.CURSOR_LEFT : InputAction.CURSOR_RIGHT;
	}

	private static InputAction resolveQuickDirection(int x, int y, int threshold) {
		int absX = Math.abs(x);
		int absY = Math.abs(y);
		if (absX < threshold && absY < threshold) {
			return null;
		}
		if (absX >= absY) {
			return (x < 0) ? InputAction.QUICK_PREV : InputAction.QUICK_NEXT;
		}
		return (y < 0) ? InputAction.QUICK_PREV : InputAction.QUICK_NEXT;
	}

	private static InputAction resolveDirection(int x, int y, int threshold) {
		int absX = Math.abs(x);
		int absY = Math.abs(y);
		if (absX < threshold && absY < threshold) {
			return null;
		}
		if (absY >= absX) {
			return (y < 0) ? InputAction.MOVE_N : InputAction.MOVE_S;
		}
		return (x < 0) ? InputAction.MOVE_W : InputAction.MOVE_E;
	}

	private boolean allowRepeat(InputAction action) {
		long now = clockMs.getAsLong();
		Long prev = lastDirectionTime.get(action);
		return prev == null || (now - prev) >= repeatDelayMs;
	}

	private void resetAxes() {
		stickX = 0;
		stickY = 0;
		rStickX = 0;
		rStickY = 0;
		dpadX = 0;
		dpadY = 0;
		activeStickDir = null;
		activeRightDir = null;
		activeDpadDir = null;
	}

	private static void readFully(FileInputStream in, byte[] buf) throws IOException {
		int offset = 0;
		while (offset < buf.length) {
			int n = in.read(buf, offset, buf.length - offset);
			if (n < 0) {
				throw new EOFException("EOF reading joystick event");
			}
			offset += n;
		}
	}

	private static void sleepQuietly(long ms) {
		try {
			Thread.sleep(ms);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}
}
