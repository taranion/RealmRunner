package org.prelle.realmrunner.wasm;

import java.lang.System.Logger;
import java.lang.System.LoggerFinder;
import java.text.MessageFormat;
import java.util.ResourceBundle;

/**
 * ServiceLoader implementation of System.LoggerFinder for WebAssembly execution.
 * Avoids StackWalker caller frame checks in GraalVM WASM mode.
 */
public class WasmLoggerFinder extends LoggerFinder {

    private static final Logger WASM_LOGGER = new Logger() {
        @Override
        public String getName() {
            return "WasmLogger";
        }

        @Override
        public boolean isLoggable(Level level) {
            return level != Level.TRACE && level != Level.DEBUG;
        }

        @Override
        public void log(Level level, ResourceBundle bundle, String msg, Throwable thrown) {
            System.out.println("[" + level + "] " + msg + (thrown != null ? " - " + thrown.getMessage() : ""));
        }

        @Override
        public void log(Level level, ResourceBundle bundle, String format, Object... params) {
            if (params != null && params.length > 0) {
                try {
                    System.out.println("[" + level + "] " + MessageFormat.format(format, params));
                } catch (Exception e) {
                    System.out.println("[" + level + "] " + format);
                }
            } else {
                System.out.println("[" + level + "] " + format);
            }
        }
    };

    @Override
    public Logger getLogger(String name, Module module) {
        return WASM_LOGGER;
    }
}
