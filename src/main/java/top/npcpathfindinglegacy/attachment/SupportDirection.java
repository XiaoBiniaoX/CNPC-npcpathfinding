package top.npcpathfindinglegacy.attachment;

import net.minecraft.core.Direction;

/** Outward support normal; local +Y points along this direction. */
public enum SupportDirection {
    DOWN(0, -1, 0, Direction.DOWN), UP(0, 1, 0, Direction.UP),
    NORTH(0, 0, -1, Direction.NORTH), SOUTH(0, 0, 1, Direction.SOUTH),
    WEST(-1, 0, 0, Direction.WEST), EAST(1, 0, 0, Direction.EAST);

    public final int x, y, z;
    private final Direction direction;

    SupportDirection(int x, int y, int z, Direction direction) {
        this.x = x; this.y = y; this.z = z; this.direction = direction;
    }

    public Direction direction() { return direction; }
    public SupportDirection opposite() { return values()[ordinal() ^ 1]; }
    public int dot(SupportDirection other) { return x * other.x + y * other.y + z * other.z; }
    public static SupportDirection from(Direction direction) {
        return switch (direction) {
            case DOWN -> DOWN;
            case UP -> UP;
            case NORTH -> NORTH;
            case SOUTH -> SOUTH;
            case WEST -> WEST;
            case EAST -> EAST;
        };
    }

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
        return new Point(x * right.x() + y * right.y() + z * right.z(),
            x * this.x + y * this.y + z * this.z,
            x * forward.x() + y * forward.y() + z * forward.z());
    }

    public record Point(double x, double y, double z) {}
}
