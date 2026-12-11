package org.prelle.mudclient.jfx.frame;

import javafx.application.Platform;
import javafx.concurrent.Worker;
import javafx.scene.Scene;
import javafx.scene.layout.BorderPane;
import javafx.scene.web.WebEngine;
import javafx.scene.web.WebView;
import javafx.stage.Stage;
import netscape.javascript.JSObject;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.net.URL;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Controller and lifecycle manager for MUD frames.
 * Supports:
 * - mudstd.frame specification (docking, recursive child splitting, tabs, floating, external)
 * <p>
 * Docked frames without parent split the remaining terminal area in the order they are opened.
 * - BeipMU WebView GMCP (WebviewOpen / WebviewClose)
 * - MXP Frames
 */
public class FrameManager {

    private static final Logger logger = System.getLogger("realmrunner.frame");

    private final MUDDockPane dockPane;
    private final Map<String, MUDFrame> activeFrames = new LinkedHashMap<>();
    private final Map<String, Stage> activeStages = new LinkedHashMap<>();
    private final Map<String, BeipMUWebviewBridge> activeBridges = new LinkedHashMap<>();

    private BiConsumer<String, String> gmcpSender;
    private Consumer<String> textSender;
    private BooleanSupplier connectedSupplier = () -> true;

    public FrameManager(MUDDockPane dockPane) {
        this.dockPane = dockPane;
    }

    public void setSessionHandlers(BiConsumer<String, String> gmcpSender, Consumer<String> textSender, BooleanSupplier connectedSupplier) {
        this.gmcpSender = gmcpSender;
        this.textSender = textSender;
        this.connectedSupplier = connectedSupplier;
    }

    public void notifyConnected() {
        for (BeipMUWebviewBridge bridge : activeBridges.values()) {
            bridge.onConnected();
        }
    }

    public void dispatchGMCP(String pkg, String json) {
        if (pkg == null) return;
        for (BeipMUWebviewBridge bridge : activeBridges.values()) {
            bridge.onGMCPReceived(pkg, json);
        }
    }

    public BeipMUWebviewBridge getBridge(String id) {
        return activeBridges.get(id);
    }

    public MUDDockPane getDockPane() {
        return dockPane;
    }

    public Map<String, MUDFrame> getActiveFrames() {
        return Collections.unmodifiableMap(activeFrames);
    }

    public MUDFrame getFrame(String id) {
        return activeFrames.get(id);
    }

    /**
     * Handles BeipMU WebviewOpen GMCP command with nullable dimensions.
     */
    public void openWebview(String id, URL url, String dock, Integer width, Integer height, Map<String, String> headers) {
        if (id == null || url == null) {
            logger.log(Level.WARNING, "Invalid WebviewOpen parameters: id={0}, url={1}", id, url);
            return;
        }

        FramePosition position = FramePosition.fromString(dock);
        String title = id.substring(0, 1).toUpperCase() + (id.length() > 1 ? id.substring(1) : "");

        runOnFxThread(() -> {
            WebView webView = createConfiguredWebView(id, url);

            MUDFrame frame = new MUDFrame(id, title, position, FrameContentType.WEBVIEW, webView);
            frame.setWidth(width);
            frame.setHeight(height);
            openFrame(frame);
        });
    }

    private WebView createConfiguredWebView(String id, URL url) {
        WebView webView = new WebView();
        WebEngine engine = webView.getEngine();

        engine.setOnError(event -> logger.log(Level.WARNING, "[WebView:{0}] JS Error: {1}", id, event.getMessage()));
        engine.setOnAlert(event -> logger.log(Level.INFO, "[WebView:{0}] JS Alert: {1}", id, event.getData()));

        BeipMUWebviewBridge bridge = new BeipMUWebviewBridge(
                id,
                (pkg, json) -> {
                    if (gmcpSender != null) {
                        gmcpSender.accept(pkg, json);
                    }
                },
                text -> {
                    if (textSender != null) {
                        textSender.accept(text);
                    }
                },
                () -> (connectedSupplier != null) ? connectedSupplier.getAsBoolean() : true
        );
        activeBridges.put(id, bridge);

        AtomicBoolean fallbackAttempted = new AtomicBoolean(false);

        engine.documentProperty().addListener((obs, oldDoc, newDoc) -> {
            if (newDoc != null) {
                injectBridge(engine, bridge, id);
            }
        });

        engine.getLoadWorker().stateProperty().addListener((obs, oldState, newState) -> {
            logger.log(Level.INFO, "[WebView:{0}] State changed to {1} (msg: {2})", id, newState, engine.getLoadWorker().getMessage());
            if (newState == Worker.State.SUCCEEDED) {
                logger.log(Level.INFO, "[WebView:{0}] Successfully loaded: {1}", id, url);
                injectBridge(engine, bridge, id);
            } else if (newState == Worker.State.FAILED) {
                Throwable ex = engine.getLoadWorker().getException();
                logger.log(Level.WARNING, "[WebView:{0}] Load failed: {1}", id, ex != null ? ex.getMessage() : "unknown error");
            } else if (newState == Worker.State.CANCELLED) {
                // If cancelled (e.g. server sent no Content-Type header), try fallback loading
                if (!fallbackAttempted.getAndSet(true)) {
                    logger.log(Level.WARNING, "[WebView:{0}] Load was CANCELLED by browser engine. Attempting fallback fetch for: {1}", id, url);
                    fallbackLoadContent(webView, id, url);
                }
            }
        });

        engine.getLoadWorker().exceptionProperty().addListener((obs, oldEx, newEx) -> {
            if (newEx != null) {
                logger.log(Level.WARNING, "[WebView:{0}] Exception: {1}", id, newEx.getMessage(), newEx);
            }
        });

        engine.load(url.toExternalForm());
        return webView;
    }

    private void injectBridge(WebEngine engine, BeipMUWebviewBridge bridge, String id) {
        try {
            JSObject win = (JSObject) engine.executeScript("window");
            if (win != null) {
                win.setMember("__realmrunner_bridge", bridge);
                engine.executeScript(
                        "if (!window.chrome) window.chrome = {};" +
                        "if (!window.chrome.webview) window.chrome.webview = {};" +
                        "if (!window.chrome.webview.hostObjects) window.chrome.webview.hostObjects = {};" +
                        "window.chrome.webview.hostObjects.client = window.__realmrunner_bridge;" +
                        "if (typeof window.__realmrunner_flush_queue === 'function') window.__realmrunner_flush_queue();"
                );
                logger.log(Level.INFO, "[WebView:{0}] Injected BeipMU bridge successfully", id);
            }
        } catch (Exception e) {
            logger.log(Level.DEBUG, "[WebView:{0}] Bridge injection deferred/failed: {1}", id, e.getMessage());
        }
    }

    private void fallbackLoadContent(WebView webView, String id, URL url) {
        Thread.ofVirtual().start(() -> {
            try {
                HttpClient client = HttpClient.newBuilder()
                        .followRedirects(HttpClient.Redirect.NORMAL)
                        .build();
                HttpRequest req = HttpRequest.newBuilder().uri(url.toURI()).build();
                HttpResponse<String> resp = client.send(req, HttpResponse.BodyHandlers.ofString());
                if (resp.statusCode() == 200) {
                    String html = resp.body();
                    String baseUrl = url.toExternalForm();
                    int lastSlash = baseUrl.lastIndexOf('/');
                    String baseHref = (lastSlash >= 0) ? baseUrl.substring(0, lastSlash + 1) : baseUrl;
                    String baseTag = "<base href=\"" + baseHref + "\">";

                    String stubScript = "<script>" +
                            "if (!window.chrome) window.chrome = {};" +
                            "if (!window.chrome.webview) window.chrome.webview = {};" +
                            "if (!window.chrome.webview.hostObjects) window.chrome.webview.hostObjects = {};" +
                            "if (!window.chrome.webview.hostObjects.client) {" +
                            "    const queue = [];" +
                            "    window.chrome.webview.hostObjects.client = new Proxy({}, {" +
                            "        get(target, prop) {" +
                            "            if (window.__realmrunner_bridge && typeof window.__realmrunner_bridge[prop] === 'function') {" +
                            "                return function(...args) { return window.__realmrunner_bridge[prop](...args); };" +
                            "            }" +
                            "            if (prop === 'IsConnected') {" +
                            "                return async function() {" +
                            "                    return window.__realmrunner_bridge ? window.__realmrunner_bridge.IsConnected() : true;" +
                            "                };" +
                            "            }" +
                            "            return function(...args) {" +
                            "                if (window.__realmrunner_bridge && typeof window.__realmrunner_bridge[prop] === 'function') {" +
                            "                    return window.__realmrunner_bridge[prop](...args);" +
                            "                }" +
                            "                queue.push({prop, args});" +
                            "            };" +
                            "        }" +
                            "    });" +
                            "    window.__realmrunner_flush_queue = function() {" +
                            "        while (queue.length > 0) {" +
                            "            const item = queue.shift();" +
                            "            if (window.__realmrunner_bridge && typeof window.__realmrunner_bridge[item.prop] === 'function') {" +
                            "                window.__realmrunner_bridge[item.prop](...item.args);" +
                            "            }" +
                            "        }" +
                            "    };" +
                            "}" +
                            "</script>";

                    if (html.toLowerCase().contains("<head>")) {
                        html = html.replaceFirst("(?i)<head>", "<head>" + baseTag + stubScript);
                    } else {
                        html = baseTag + stubScript + html;
                    }
                    final String finalHtml = html;
                    Platform.runLater(() -> {
                        logger.log(Level.INFO, "[WebView:{0}] Loading content with base href: {1}", id, baseHref);
                        webView.getEngine().loadContent(finalHtml, "text/html");
                    });
                } else {
                    logger.log(Level.WARNING, "[WebView:{0}] Fallback fetch failed with HTTP {1}", id, resp.statusCode());
                }
            } catch (Exception e) {
                logger.log(Level.WARNING, "[WebView:{0}] Fallback fetch exception: {1}", id, e.getMessage());
            }
        });
    }

    /**
     * Opens or updates an active MUDFrame.
     */
    public void openFrame(MUDFrame frame) {
        if (frame == null || frame.getId() == null) return;

        runOnFxThread(() -> {
            if (activeFrames.containsKey(frame.getId())) {
                closeFrame(frame.getId());
            }

            activeFrames.put(frame.getId(), frame);
            logger.log(Level.INFO, "Opening frame: id={0}, title={1}, position={2}, type={3}, w={4}, h={5}",
                    frame.getId(), frame.getTitle(), frame.getPosition(), frame.getContentType(), frame.getWidth(), frame.getHeight());

            if (frame.getParentId() != null) {
                Integer size = (frame.getPosition() == FramePosition.TOP || frame.getPosition() == FramePosition.BOTTOM)
                        ? frame.getHeight() : frame.getWidth();
                dockPane.splitExistingFrame(frame.getParentId(), frame, frame.getPosition(), size);
                return;
            }

            switch (frame.getPosition()) {
                case TOP, BOTTOM, LEFT, RIGHT, TAB -> {
                    dockPane.addDockFrame(frame.getPosition(), frame);
                }
                case FLOATING -> {
                    dockPane.showFloating(frame.getId(), frame.getTitle(), frame.getContentNode(),
                            frame.getWidth(), frame.getHeight(), () -> {
                                logger.log(Level.INFO, "User closed floating frame: {0}", frame.getId());
                                activeFrames.remove(frame.getId());
                            });
                }
                case EXTERNAL -> {
                    Stage stage = new Stage();
                    stage.setTitle(frame.getTitle());
                    int w = (frame.getWidth() != null && frame.getWidth() > 0) ? frame.getWidth() : 600;
                    int h = (frame.getHeight() != null && frame.getHeight() > 0) ? frame.getHeight() : 450;
                    BorderPane root = new BorderPane(frame.getContentNode());
                    Scene scene = new Scene(root, w, h);
                    stage.setScene(scene);
                    stage.setOnHidden(e -> {
                        logger.log(Level.INFO, "User closed external window for frame: {0}", frame.getId());
                        activeStages.remove(frame.getId());
                        activeFrames.remove(frame.getId());
                    });
                    activeStages.put(frame.getId(), stage);
                    stage.show();
                }
            }
        });
    }

    /**
     * Closes an active frame by ID.
     */
    public void closeFrame(String id) {
        if (id == null) return;

        runOnFxThread(() -> {
            MUDFrame frame = activeFrames.remove(id);
            if (frame == null) return;

            logger.log(Level.INFO, "Closing frame: id={0}", id);

            dockPane.removeDockFrame(frame);

            Stage stage = activeStages.remove(id);
            if (stage != null && stage.isShowing()) {
                stage.close();
            }

            dockPane.removeFloating(id);

            BeipMUWebviewBridge bridge = activeBridges.remove(id);
            if (bridge != null) {
                bridge.onClosed();
            }
        });
    }

    /**
     * Closes all active frames (called when session terminates).
     */
    public void closeAll() {
        runOnFxThread(() -> {
            for (String id : activeFrames.keySet()) {
                MUDFrame frame = activeFrames.get(id);
                if (frame != null) {
                    dockPane.removeDockFrame(frame);
                }
                Stage stage = activeStages.get(id);
                if (stage != null && stage.isShowing()) {
                    stage.close();
                }
                dockPane.removeFloating(id);
            }
            for (BeipMUWebviewBridge bridge : activeBridges.values()) {
                bridge.onClosed();
            }
            activeBridges.clear();
            activeStages.clear();
            activeFrames.clear();
        });
    }

    private void runOnFxThread(Runnable action) {
        if (Platform.isFxApplicationThread()) {
            action.run();
        } else {
            Platform.runLater(action);
        }
    }
}
