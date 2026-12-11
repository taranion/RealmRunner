package org.prelle.mudclient.jfx;

import java.util.concurrent.atomic.AtomicReference;

/**
 * Helps tests that run assertions inside {@code Platform.runLater}: failures thrown on the
 * JavaFX thread are not seen by JUnit, so they are captured here and rethrown on the test thread.
 */
public final class FxTestUtil {

    private static final AtomicReference<Throwable> FX_ERROR = new AtomicReference<>();

    private FxTestUtil() {}

    /** Call from a catch block on the JavaFX thread */
    public static void record(Throwable t) {
        FX_ERROR.compareAndSet(null, t);
    }

    /** Call on the test thread after the latch has been awaited */
    public static void rethrow() {
        Throwable t = FX_ERROR.getAndSet(null);
        if (t instanceof Error e) throw e;
        if (t instanceof RuntimeException re) throw re;
        if (t != null) throw new AssertionError("Failure on JavaFX thread", t);
    }
}
