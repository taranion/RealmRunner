package org.prelle.realmrunner.mapper.graph;

import java.util.Locale;

/**
 * Standard MUD directions with spatial deltas and opposites.
 */
public enum Direction {
    NORTH(0, -1, 0, "north", "n"),
    NORTHEAST(1, -1, 0, "northeast", "ne"),
    EAST(1, 0, 0, "east", "e"),
    SOUTHEAST(1, 1, 0, "southeast", "se"),
    SOUTH(0, 1, 0, "south", "s"),
    SOUTHWEST(-1, 1, 0, "southwest", "sw"),
    WEST(-1, 0, 0, "west", "w"),
    NORTHWEST(-1, -1, 0, "northwest", "nw"),
    UP(0, 0, 1, "up", "u"),
    DOWN(0, 0, -1, "down", "d"),
    IN(0, 0, 0, "in", "in"),
    OUT(0, 0, 0, "out", "out"),
    OTHER(0, 0, 0, "other", "other");

    private final int dx;
    private final int dy;
    private final int dz;
    private final String fullName;
    private final String shortName;

    Direction(int dx, int dy, int dz, String fullName, String shortName) {
        this.dx = dx;
        this.dy = dy;
        this.dz = dz;
        this.fullName = fullName;
        this.shortName = shortName;
    }

    public int getDx() {
        return dx;
    }

    public int getDy() {
        return dy;
    }

    public int getDz() {
        return dz;
    }

    public String getFullName() {
        return fullName;
    }

    public String getShortName() {
        return shortName;
    }

    public Coord3D getDelta() {
        return new Coord3D(dx, dy, dz);
    }

    public Direction opposite() {
        return switch (this) {
            case NORTH -> SOUTH;
            case SOUTH -> NORTH;
            case EAST -> WEST;
            case WEST -> EAST;
            case NORTHEAST -> SOUTHWEST;
            case SOUTHWEST -> NORTHEAST;
            case NORTHWEST -> SOUTHEAST;
            case SOUTHEAST -> NORTHWEST;
            case UP -> DOWN;
            case DOWN -> UP;
            case IN -> OUT;
            case OUT -> IN;
            case OTHER -> OTHER;
        };
    }

    public boolean isCardinal() {
        return this == NORTH || this == SOUTH || this == EAST || this == WEST;
    }

    public boolean isVertical() {
        return this == UP || this == DOWN;
    }

    public static Direction parse(String value) {
        if (value == null || value.isBlank()) {
            return OTHER;
        }
        String clean = value.trim().toLowerCase(Locale.ROOT);
        for (Direction dir : values()) {
            if (dir.fullName.equalsIgnoreCase(clean) || dir.shortName.equalsIgnoreCase(clean)) {
                return dir;
            }
        }
        return OTHER;
    }
}
