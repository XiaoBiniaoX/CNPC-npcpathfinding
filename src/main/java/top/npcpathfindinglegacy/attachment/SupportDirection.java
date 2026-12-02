package top.npcpathfindinglegacy.attachment;

import top.npcpathfindinglegacy.pathfinding.TerrainSnapshot.Point;

/** The outward surface normal, i.e. local +Y. Gravity is its negative. */
public enum SupportDirection {
    DOWN(0, -1, 0), UP(0, 1, 0), NORTH(0, 0, -1), SOUTH(0, 0, 1), WEST(-1, 0, 0), EAST(1, 0, 0);

    public final int x, y, z;
    SupportDirection(int x, int y, int z) { this.x = x; this.y = y; this.z = z; }
    public SupportDirection opposite() { return values()[ordinal() ^ 1]; }
    public int dot(SupportDirection other) { return x * other.x + y * other.y + z * other.z; }
    public Point toWorld(double right, double up, double forward) {
        return switch (this) {
            case UP -> new Point(right, up, forward);
            case DOWN -> new Point(right, -up, -forward);
            case EAST -> new Point(up, -right, forward);
            case WEST -> new Point(-up, right, forward);
            case SOUTH -> new Point(right, -forward, up);
            case NORTH -> new Point(right, forward, -up);
        };
    }
    public Point toLocal(double x, double y, double z) {
        Point right = toWorld(1, 0, 0), forward = toWorld(0, 0, 1);
        return new Point(x * right.x() + y * right.y() + z * right.z(), x * this.x + y * this.y + z * this.z,
            x * forward.x() + y * forward.y() + z * forward.z());
    }
}
