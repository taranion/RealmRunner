package org.prelle.mudclient.jfx;

import javafx.application.Platform;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.prelle.mudevents.Resource;
import org.prelle.mudevents.ResourceDefinition;

import static org.junit.jupiter.api.Assertions.*;

public class ResourceBarTest {

    @BeforeAll
    public static void initJFX() {
        try {
            Platform.startup(() -> {});
        } catch (IllegalStateException ignored) {
            // Already initialized
        }
    }

    @Test
    public void testResourceBarInitialization() {
        ResourceBar bar = new ResourceBar("hp", "Hit Points", "HP", "#e53935");
        assertEquals("hp", bar.getKey());
        assertEquals("Hit Points", bar.getDisplayName());
    }

    @Test
    public void testSimpleVitalUpdate() {
        ResourceBar bar = new ResourceBar("hp", "Hit Points", "HP", "#e53935");
        bar.update(50.0, 100.0);
        assertEquals("hp", bar.getKey());
    }

    @Test
    public void testMultiSegmentResourceUpdate() {
        ResourceBar bar = new ResourceBar("mana", "Mana", "MP", "#1e88e5");
        ResourceDefinition def = new ResourceDefinition("mana", "Mana", "MP", "#1e88e5");
        Resource resource = new Resource("mana", 100, 50, 10, 20);
        resource.setDefinition(def);

        bar.update(resource);
        assertEquals("mana", bar.getKey());
        assertEquals("Mana", bar.getDisplayName());
    }
}
