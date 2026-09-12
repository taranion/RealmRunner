package org.prelle.realmrunner.mapper.graph;

/**
 * Represents a 3D coordinate point (x, y, z) in the world map.
 * In standard cartesian representation:
 * - X: West (-) to East (+)
 * - Y: South (-) to North (+)
 * - Z: Down (-) to Up (+) / floor levels
 */
public record Coord3D(int x, int y, int z) {

    public static final Coord3D ZERO = new Coord3D(0, 0, 0);

    public Coord3D plus(int dx, int dy, int dz) {
        return new Coord3D(this.x + dx, this.y + dy, this.z + dz);
    }

    public Coord3D plus(Coord3D other) {
        if (other == null) {
            return this;
        }
        return plus(other.x, other.y, other.z);
    }

    public Coord3D plus(Direction direction) {
        if (direction == null) {
            return this;
        }
        return plus(direction.getDx(), direction.getDy(), direction.getDz());
    }

    public Coord3D minus(Coord3D other) {
        if (other == null) {
            return this;
        }
        return new Coord3D(this.x - other.x, this.y - other.y, this.z - other.z);
    }

    public int manhattanDistance(Coord3D other) {
        if (other == null) {
            return 0;
        }
        return Math.abs(this.x - other.x) + Math.abs(this.y - other.y) + Math.abs(this.z - other.z);
    }

    public double distance(Coord3D other) {
        if (other == null) {
            return 0.0;
        }
        int dx = this.x - other.x;
        int dy = this.y - other.y;
        int dz = this.z - other.z;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    @Override
    public String toString() {
        return "(" + x + ", " + y + ", " + z + ")";
    }
}
