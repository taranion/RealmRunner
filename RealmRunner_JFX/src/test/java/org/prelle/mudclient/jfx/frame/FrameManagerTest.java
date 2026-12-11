package org.prelle.mudclient.jfx.frame;

import javafx.application.Platform;
import javafx.scene.control.Label;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TabPane;
import javafx.geometry.Orientation;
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
        java.util.concurrent.atomic.AtomicReference<Throwable> error = new java.util.concurrent.atomic.AtomicReference<>();
        Platform.runLater(() -> {
            try {
                action.run();
            } catch (Throwable t) {
                error.set(t);
            } finally {
                latch.countDown();
            }
        });
        assertTrue(latch.await(5, TimeUnit.SECONDS), "JavaFX thread timed out");
        if (error.get() instanceof AssertionError ae) throw ae;
        if (error.get() != null) fail(error.get());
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

                // Second top frame splits the remaining terminal area: [channels, [rsrc, console]]
                WebView channelsNode = (WebView) manager.getFrame("channels").getContentNode();
                SplitPane outer = assertInstanceOf(SplitPane.class, dockPane.getRootNode());
                assertSame(channelsNode, outer.getItems().get(0));
                SplitPane inner = assertInstanceOf(SplitPane.class, outer.getItems().get(1));
                assertSame(manager.getFrame("rsrc").getContentNode(), inner.getItems().get(0));
                assertSame(dockPane.getConsoleArea(), inner.getItems().get(1));

                // rsrc must have prefHeight=59
                WebView rsrcNode = (WebView) manager.getFrame("rsrc").getContentNode();
                assertEquals(59.0, rsrcNode.getPrefHeight(), 0.01);

                // Close one frame
                manager.closeFrame("rsrc");
                assertEquals(1, manager.getActiveFrames().size());
                outer = assertInstanceOf(SplitPane.class, dockPane.getRootNode());
                assertEquals(java.util.List.of(channelsNode, dockPane.getConsoleArea()), outer.getItems());

                // Close second frame
                manager.closeFrame("channels");
                assertEquals(0, manager.getActiveFrames().size());
                assertSame(dockPane.getConsoleArea(), dockPane.getRootNode());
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

            SplitPane root = assertInstanceOf(SplitPane.class, dockPane.getRootNode());
            SplitPane sub = assertInstanceOf(SplitPane.class, root.getItems().get(0));
            assertEquals(Orientation.VERTICAL, sub.getOrientation());
            assertEquals(java.util.List.of(parentContent, childContent), sub.getItems());

            manager.closeAll();
            assertEquals(0, manager.getActiveFrames().size());
        });
    }

    private static MUDFrame frame(String id, FramePosition pos) {
        return new MUDFrame(id, id, pos, FrameContentType.CUSTOM, new Label(id));
    }

    /**
     * Order left, right, top, bottom, bottom: left and right span the full height,
     * top and bottoms only the area between them.
     */
    @Test
    public void testSplitOrderDefinesLayout() throws InterruptedException {
        runFxAndWait(() -> {
            MUDDockPane dockPane = new MUDDockPane(new Region());
            FrameManager manager = new FrameManager(dockPane);
            manager.openFrame(frame("left", FramePosition.LEFT));
            manager.openFrame(frame("right", FramePosition.RIGHT));
            manager.openFrame(frame("top", FramePosition.TOP));
            manager.openFrame(frame("input", FramePosition.BOTTOM));
            manager.openFrame(frame("rsrc", FramePosition.BOTTOM));

            SplitPane s1 = assertInstanceOf(SplitPane.class, dockPane.getRootNode());
            assertEquals(Orientation.HORIZONTAL, s1.getOrientation());
            assertSame(dockPane.getDockNode("left"), s1.getItems().get(0));

            SplitPane s2 = assertInstanceOf(SplitPane.class, s1.getItems().get(1));
            assertEquals(Orientation.HORIZONTAL, s2.getOrientation());
            assertSame(dockPane.getDockNode("right"), s2.getItems().get(1));

            SplitPane s3 = assertInstanceOf(SplitPane.class, s2.getItems().get(0));
            assertEquals(Orientation.VERTICAL, s3.getOrientation());
            assertSame(dockPane.getDockNode("top"), s3.getItems().get(0));

            SplitPane s4 = assertInstanceOf(SplitPane.class, s3.getItems().get(1));
            assertSame(dockPane.getDockNode("input"), s4.getItems().get(1));

            SplitPane s5 = assertInstanceOf(SplitPane.class, s4.getItems().get(0));
            assertSame(dockPane.getConsoleArea(), s5.getItems().get(0));
            assertSame(dockPane.getDockNode("rsrc"), s5.getItems().get(1));

            // Removing "top" collapses its split, the rest stays in place
            manager.closeFrame("top");
            assertSame(s4, s2.getItems().get(0));

            manager.closeAll();
            assertSame(dockPane.getConsoleArea(), dockPane.getRootNode());
        });
    }

    private static MUDFrame sized(String id, FramePosition pos, Integer w, Integer h) {
        MUDFrame f = new MUDFrame(id, id, pos, FrameContentType.CUSTOM, new javafx.scene.layout.StackPane(new Label(id)));
        f.setWidth(w);
        f.setHeight(h);
        return f;
    }

    private static void layout(javafx.scene.Parent p) {
        for (int i = 0; i < 5; i++) {
            p.applyCss();
            p.layout();
        }
    }

    /** Requested pixel sizes must be met after layout, independent of nesting depth */
    @Test
    public void testRequestedSizesAfterLayout() throws InterruptedException {
        runFxAndWait(() -> {
            MUDDockPane dockPane = new MUDDockPane(new Region());
            new javafx.scene.Scene(dockPane, 1600, 1000);
            layout(dockPane);
            FrameManager manager = new FrameManager(dockPane);
            manager.openFrame(sized("left", FramePosition.LEFT, 400, null));
            layout(dockPane);
            manager.openFrame(sized("right", FramePosition.RIGHT, 420, null));
            manager.openFrame(sized("top", FramePosition.TOP, null, 428));
            manager.openFrame(sized("input", FramePosition.BOTTOM, null, 46));
            manager.openFrame(sized("rsrc", FramePosition.BOTTOM, null, 46));
            layout(dockPane);

            assertEquals(400, ((Region) dockPane.getDockNode("left")).getWidth(), 3);
            assertEquals(420, ((Region) dockPane.getDockNode("right")).getWidth(), 3);
            assertEquals(428, ((Region) dockPane.getDockNode("top")).getHeight(), 3);
            assertEquals(46, ((Region) dockPane.getDockNode("input")).getHeight(), 3);
            assertEquals(46, ((Region) dockPane.getDockNode("rsrc")).getHeight(), 3);

            // Window resize: frames keep their size, the console absorbs the difference
            dockPane.getScene().getWindow();
            dockPane.resize(1400, 800);
            layout(dockPane);
            assertEquals(428, ((Region) dockPane.getDockNode("top")).getHeight(), 3);
            assertEquals(46, ((Region) dockPane.getDockNode("input")).getHeight(), 3);
            assertEquals(400, ((Region) dockPane.getDockNode("left")).getWidth(), 3);
        });
    }

    @Test
    public void testTabsInParent() throws InterruptedException {
        runFxAndWait(() -> {
            MUDDockPane dockPane = new MUDDockPane(new Region());
            FrameManager manager = new FrameManager(dockPane);
            manager.openFrame(frame("right", FramePosition.RIGHT));

            MUDFrame quests = frame("quests", FramePosition.TAB);
            quests.setParentId("right");
            manager.openFrame(quests);
            MUDFrame skills = frame("skills", FramePosition.TAB);
            skills.setParentId("quests");
            manager.openFrame(skills);

            SplitPane root = assertInstanceOf(SplitPane.class, dockPane.getRootNode());
            assertEquals(2, root.getItems().size());
            TabPane tabs = assertInstanceOf(TabPane.class, root.getItems().get(1));
            assertEquals(3, tabs.getTabs().size());
            assertEquals("right", tabs.getTabs().get(0).getText());
            assertSame(dockPane.getDockNode("skills"), tabs.getTabs().get(2).getContent());

            // Splitting a tabbed frame splits the whole TabPane
            MUDFrame below = frame("below", FramePosition.BOTTOM);
            below.setParentId("quests");
            manager.openFrame(below);
            SplitPane sub = assertInstanceOf(SplitPane.class, root.getItems().get(1));
            assertSame(tabs, sub.getItems().get(0));
            manager.closeFrame("below");
            assertSame(tabs, root.getItems().get(1));

            manager.closeFrame("quests");
            manager.closeFrame("skills");
            // Single remaining tab collapses back into a plain node
            assertSame(dockPane.getDockNode("right"), root.getItems().get(1));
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
