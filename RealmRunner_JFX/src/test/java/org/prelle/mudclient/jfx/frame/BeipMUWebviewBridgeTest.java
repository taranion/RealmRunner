package org.prelle.mudclient.jfx.frame;

import javafx.application.Platform;
import javafx.scene.web.WebEngine;
import javafx.scene.web.WebView;
import netscape.javascript.JSObject;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

public class BeipMUWebviewBridgeTest {

    @BeforeAll
    public static void initJFX() {
        try {
            Platform.startup(() -> {});
        } catch (IllegalStateException ignored) {
            // JavaFX already started
        }
    }

    private static void runFxAndWait(Runnable action) throws InterruptedException {
        CountDownLatch latch = new CountDownLatch(1);
        Platform.runLater(() -> {
            try {
                action.run();
            } finally {
                latch.countDown();
            }
        });
        assertTrue(latch.await(5, TimeUnit.SECONDS), "JavaFX thread timed out");
    }

    @Test
    public void testBridgeGMCPRegistrationAndDispatch() throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<String> sentPkg = new AtomicReference<>();
        AtomicReference<String> sentJson = new AtomicReference<>();
        AtomicReference<String> sentText = new AtomicReference<>();
        AtomicBoolean connected = new AtomicBoolean(true);

        Platform.runLater(() -> {
            try {
                WebView webView = new WebView();
                WebEngine engine = webView.getEngine();

                BeipMUWebviewBridge bridge = new BeipMUWebviewBridge(
                        "testFrame",
                        (p, j) -> {
                            sentPkg.set(p);
                            sentJson.set(j);
                        },
                        sentText::set,
                        connected::get
                );

                // Initialize bridge in JS context
                JSObject win = (JSObject) engine.executeScript("window");
                win.setMember("__realmrunner_bridge", bridge);
                engine.executeScript(
                        "if (!window.chrome) window.chrome = {};" +
                        "if (!window.chrome.webview) window.chrome.webview = {};" +
                        "if (!window.chrome.webview.hostObjects) window.chrome.webview.hostObjects = {};" +
                        "window.chrome.webview.hostObjects.client = window.__realmrunner_bridge;"
                );

                // 1. Test SendGMCP from JS
                engine.executeScript("window.chrome.webview.hostObjects.client.SendGMCP('Core.Supports.Add', '[\"Comm 2\"]');");
                assertEquals("Core.Supports.Add", sentPkg.get());
                assertEquals("[\"Comm 2\"]", sentJson.get());

                // 2. Test Send (text command) from JS
                engine.executeScript("window.chrome.webview.hostObjects.client.Send('look around');");
                assertEquals("look around", sentText.get());

                // 3. Test IsConnected from JS
                Object isConn = engine.executeScript("window.chrome.webview.hostObjects.client.IsConnected();");
                assertEquals(Boolean.TRUE, isConn);

                // 4. Test SetOnGMCP callback invocation
                engine.executeScript(
                        "window.receivedPkg = null;" +
                        "window.receivedJson = null;" +
                        "window.chrome.webview.hostObjects.client.SetOnGMCP('mudstd.resources', function(pkg, json) {" +
                        "    window.receivedPkg = pkg;" +
                        "    window.receivedJson = json;" +
                        "});"
                );

                // Dispatch matching GMCP event from Java
                bridge.onGMCPReceived("mudstd.resources.definitions", "{\"health\":100}");

                // Check in JS
                Platform.runLater(() -> {
                    try {
                        Object pkg = engine.executeScript("window.receivedPkg;");
                        Object json = engine.executeScript("window.receivedJson;");
                        assertEquals("mudstd.resources.definitions", pkg);
                        assertEquals("{\"health\":100}", json);
                        latch.countDown();
                    } catch (Exception e) {
                        e.printStackTrace();
                        fail(e);
                    }
                });

            } catch (Exception e) {
                e.printStackTrace();
                fail(e);
            }
        });

        assertTrue(latch.await(5, TimeUnit.SECONDS), "Bridge test timed out");
    }
}
