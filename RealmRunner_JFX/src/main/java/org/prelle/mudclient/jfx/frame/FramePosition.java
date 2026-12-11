package org.prelle.mudclient.jfx.frame;

/**
 * Positions where a MUD frame can be docked or displayed.
 * Based on the mudstd.frame specification.
 */
public enum FramePosition {
    TOP,
    BOTTOM,
    LEFT,
    RIGHT,
    FLOATING,
    EXTERNAL,
    /** Not a split, but an additional tab in the parent frame */
    TAB;

    public static FramePosition fromString(String str) {
        if (str == null) return RIGHT;
        return switch (str.trim().toLowerCase()) {
            case "top", "up", "north" -> TOP;
            case "bottom", "down", "south" -> BOTTOM;
            case "left", "west" -> LEFT;
            case "right", "east" -> RIGHT;
            case "float", "floating", "overlay" -> FLOATING;
            case "tab", "tabbed" -> TAB;
            case "window", "external", "stage", "separate", "_blank" -> EXTERNAL;
            default -> RIGHT;
        };
    }
}
