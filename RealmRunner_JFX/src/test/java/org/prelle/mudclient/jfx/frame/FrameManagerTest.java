package org.prelle.mudclient.jfx.frame;

import javafx.application.Platform;
import javafx.scene.control.Label;
import javafx.scene.layout.Region;
import javafx.scene.web.WebView;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.URL;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

public class FrameManagerTest {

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
    public void testFramePositionMapping() {
        assertEquals(FramePosition.TOP, FramePosition.fromString("top"));
        assertEquals(FramePosition.BOTTOM, FramePosition.fromString("bottom"));
        assertEquals(FramePosition.LEFT, FramePosition.fromString("left"));
        assertEquals(FramePosition.RIGHT, FramePosition.fromString("right"));
        assertEquals(FramePosition.FLOATING, FramePosition.fromString("floating"));
        assertEquals(FramePosition.EXTERNAL, FramePosition.fromString("window"));
        assertEquals(FramePosition.EXTERNAL, FramePosition.fromString("external"));
        assertEquals(FramePosition.RIGHT, FramePosition.fromString(null));
        assertEquals(FramePosition.RIGHT, FramePosition.fromString("unknown"));
    }

    @Test
    public void testMultipleFramesAtTopWithNullableWidth() throws Exception {
        runFxAndWait(() -> {
            try {
                Region dummyConsole = new Region();
                MUDDockPane dockPane = new MUDDockPane(dummyConsole);
                FrameManager manager = new FrameManager(dockPane);

                // 1. Open channels at top with null width and height
                URL url1 = URI.create("http://eden-test.rpgframework.de:4080/webview/comm-webview.html").toURL();
                manager.openWebview("channels", url1, "top", null, null, null);

                // 2. Open rsrc at top with null width and height=59 (the user's scenario!)
                URL url2 = URI.create("http://eden-test.rpgframework.de:4080/webview/resources-webview.html").toURL();
                manager.openWebview("rsrc", url2, "top", null, 59, null);

                // Both frames must be active
                assertNotNull(manager.getFrame("channels"));
                assertNotNull(manager.getFrame("rsrc"));
                assertEquals(2, manager.getActiveFrames().size());

                // Both nodes must be in the top dock pane simultaneously
                assertEquals(2, dockPane.getSidePane(FramePosition.TOP).getItems().size());

                // rsrc must have prefHeight=59
                WebView rsrcNode = (WebView) manager.getFrame("rsrc").getContentNode();
                assertEquals(59.0, rsrcNode.getPrefHeight(), 0.01);

                // Close one frame
                manager.closeFrame("rsrc");
                assertEquals(1, manager.getActiveFrames().size());
                assertEquals(1, dockPane.getSidePane(FramePosition.TOP).getItems().size());

                // Close second frame
                manager.closeFrame("channels");
                assertEquals(0, manager.getActiveFrames().size());
                assertEquals(0, dockPane.getSidePane(FramePosition.TOP).getItems().size());
            } catch (Exception e) {
                fail(e);
            }
        });
    }

    @Test
    public void testRecursiveSubSplitting() throws InterruptedException {
        runFxAndWait(() -> {
            Region dummyConsole = new Region();
            MUDDockPane dockPane = new MUDDockPane(dummyConsole);
            FrameManager manager = new FrameManager(dockPane);

            // Parent frame at LEFT
            Label parentContent = new Label("Left Panel");
            MUDFrame parent = new MUDFrame("panel1", "Panel 1", FramePosition.LEFT, FrameContentType.CUSTOM, parentContent);
            parent.setWidth(300);
            manager.openFrame(parent);

            // Child frame splitting parent horizontally
            Label childContent = new Label("Sub Panel");
            MUDFrame child = new MUDFrame("sub1", "Sub 1", FramePosition.BOTTOM, FrameContentType.CUSTOM, childContent);
            child.setParentId("panel1");
            child.setHeight(100);
            manager.openFrame(child);

            assertEquals(2, manager.getActiveFrames().size());
            assertNotNull(manager.getFrame("panel1"));
            assertNotNull(manager.getFrame("sub1"));

            manager.closeAll();
            assertEquals(0, manager.getActiveFrames().size());
        });
    }

    @Test
    public void testWebViewMissingContentTypeFallback() throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        Platform.runLater(() -> {
            try {
                Region dummyConsole = new Region();
                MUDDockPane dockPane = new MUDDockPane(dummyConsole);
                FrameManager manager = new FrameManager(dockPane);

                URL url = URI.create("http://eden-test.rpgframework.de:4080/webview/right-webview.html").toURL();
                manager.openWebview("right", url, "right", 428, null, null);

                MUDFrame frame = manager.getFrame("right");
                assertNotNull(frame);
                WebView webView = (WebView) frame.getContentNode();

                webView.getEngine().getLoadWorker().stateProperty().addListener((obs, oldState, newState) -> {
                    System.out.println("TEST OBSERVER: state = " + newState);
                    if (newState == javafx.concurrent.Worker.State.SUCCEEDED) {
                        System.out.println("TEST OBSERVER: SUCCEEDED with title: " + webView.getEngine().getTitle());
                        latch.countDown();
                    }
                });
            } catch (Exception e) {
                e.printStackTrace();
                fail(e);
            }
        });
        assertTrue(latch.await(10, TimeUnit.SECONDS), "Fallback loading timed out");
    }
}
