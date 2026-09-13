package org.prelle.mudclient.jfx.frame;

import javafx.application.Platform;
import netscape.javascript.JSObject;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Java bridge object exposed to JavaScript as window.chrome.webview.hostObjects.client
 * according to the BeipMU WebView specification.
 */
public class BeipMUWebviewBridge {

    private static final Logger logger = System.getLogger("realmrunner.frame.bridge");

    private final String frameId;
    private final BiConsumer<String, String> gmcpSender;
    private final Consumer<String> textSender;
    private final BooleanSupplier connectedSupplier;

    private final Map<String, List<JSObject>> gmcpCallbacks = new ConcurrentHashMap<>();
    private final List<JSObject> connectCallbacks = new CopyOnWriteArrayList<>();
    private final List<JSObject> closeCallbacks = new CopyOnWriteArrayList<>();

    public BeipMUWebviewBridge(String frameId, BiConsumer<String, String> gmcpSender, Consumer<String> textSender, BooleanSupplier connectedSupplier) {
        this.frameId = frameId;
        this.gmcpSender = gmcpSender;
        this.textSender = textSender;
        this.connectedSupplier = connectedSupplier;
    }

    public String getFrameId() {
        return frameId;
    }

    // =========================================================================
    // BeipMU Public JavaScript API (invoked from webview JS)
    // =========================================================================

    /**
     * Registers a callback for incoming GMCP packages with the given prefix.
     * In JS: client.SetOnGMCP("mudstd.resources", OnGMCP);
     */
    public void SetOnGMCP(String pkgPrefix, JSObject callback) {
        if (pkgPrefix == null || callback == null) return;
        logger.log(Level.INFO, "[Bridge:{0}] SetOnGMCP registered for prefix: {1}", frameId, pkgPrefix);
        gmcpCallbacks.computeIfAbsent(pkgPrefix.trim(), k -> new CopyOnWriteArrayList<>()).add(callback);
    }

    /**
     * Sends a GMCP command to the MUD server.
     * In JS: client.SendGMCP("Core.Supports.Add", JSON.stringify(["Comm 2"]));
     */
    public void SendGMCP(String pkg, String json) {
        logger.log(Level.INFO, "[Bridge:{0}] SendGMCP: pkg={1}, json={2}", frameId, pkg, json);
        if (gmcpSender != null && pkg != null) {
            gmcpSender.accept(pkg.trim(), json);
        }
    }

    /**
     * Sends a text command to the MUD server.
     * In JS: client.Send("look");
     */
    public void Send(String text) {
        logger.log(Level.INFO, "[Bridge:{0}] Send: text={1}", frameId, text);
        if (textSender != null && text != null) {
            textSender.accept(text);
        }
    }

    /**
     * Returns true if the client is connected to the MUD server.
     * In JS: await client.IsConnected();
     */
    public boolean IsConnected() {
        boolean connected = connectedSupplier != null && connectedSupplier.getAsBoolean();
        logger.log(Level.DEBUG, "[Bridge:{0}] IsConnected -> {1}", frameId, connected);
        return connected;
    }

    /**
     * Registers a callback for when the connection to the server is established.
     * In JS: client.SetOnConnect(callback);
     */
    public void SetOnConnect(JSObject callback) {
        if (callback == null) return;
        logger.log(Level.DEBUG, "[Bridge:{0}] SetOnConnect registered", frameId);
        connectCallbacks.add(callback);
        if (IsConnected()) {
            Platform.runLater(() -> invokeJsFunction(callback, "SetOnConnect"));
        }
    }

    /**
     * Registers a callback for when the frame/window is closed.
     * In JS: client.SetOnClose(callback);
     */
    public void SetOnClose(JSObject callback) {
        if (callback == null) return;
        logger.log(Level.DEBUG, "[Bridge:{0}] SetOnClose registered", frameId);
        closeCallbacks.add(callback);
    }

    // =========================================================================
    // Java Dispatcher API (invoked from RealmRunner)
    // =========================================================================

    /**
     * Dispatches an incoming GMCP packet to registered JavaScript callbacks.
     */
    public void onGMCPReceived(String pkg, String json) {
        if (pkg == null) return;
        String trimmedPkg = pkg.trim();
        Platform.runLater(() -> {
            for (Map.Entry<String, List<JSObject>> entry : gmcpCallbacks.entrySet()) {
                String prefix = entry.getKey();
                if (trimmedPkg.equals(prefix) || trimmedPkg.startsWith(prefix + ".")) {
                    for (JSObject cb : entry.getValue()) {
                        invokeJsFunction(cb, "OnGMCP", trimmedPkg, json != null ? json : "{}");
                    }
                }
            }
        });
    }

    public void onConnected() {
        Platform.runLater(() -> {
            for (JSObject cb : connectCallbacks) {
                invokeJsFunction(cb, "OnConnect");
            }
        });
    }

    public void onClosed() {
        Platform.runLater(() -> {
            for (JSObject cb : closeCallbacks) {
                invokeJsFunction(cb, "OnClose");
            }
            gmcpCallbacks.clear();
            connectCallbacks.clear();
            closeCallbacks.clear();
        });
    }

    private void invokeJsFunction(JSObject function, String context, Object... args) {
        try {
            Object[] callArgs = new Object[args.length + 1];
            callArgs[0] = null; // 'this' context for Function.prototype.call
            System.arraycopy(args, 0, callArgs, 1, args.length);
            function.call("call", callArgs);
        } catch (Exception e) {
            logger.log(Level.WARNING, "[Bridge:{0}] Error invoking JS callback for {1}: {2}", frameId, context, e.getMessage());
        }
    }
}
