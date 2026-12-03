package top.npcpathfindinglegacy.attachment;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import top.npcpathfindinglegacy.pathfinding.TerrainSnapshot.Point;
import java.util.function.Predicate;

/** Shared orientation math for collision boxes and rendered NPC models. */
public final class SupportGeometry {
    private SupportGeometry() {}

    public static Quaternionf rotation(SupportDirection up) {
        return switch (up) {
            case UP -> new Quaternionf();
            case DOWN -> new Quaternionf().rotationX((float)Math.PI);
            case EAST -> new Quaternionf().rotationZ(-(float)Math.PI / 2);
            case WEST -> new Quaternionf().rotationZ((float)Math.PI / 2);
            case SOUTH -> new Quaternionf().rotationX((float)Math.PI / 2);
            case NORTH -> new Quaternionf().rotationX(-(float)Math.PI / 2);
        };
    }

    public static AABB box(Vec3 foot, SupportDirection up, double width, double height, double depth) {
        var center = up.toWorld(0, height / 2, 0);
        var right = up.toWorld(width, 0, 0);
        var vertical = up.toWorld(0, height, 0);
        var forward = up.toWorld(0, 0, depth);
        return AABB.ofSize(new Vec3(foot.x + center.x(), foot.y + center.y(), foot.z + center.z()),
            Math.abs(right.x()) + Math.abs(vertical.x()) + Math.abs(forward.x()),
            Math.abs(right.y()) + Math.abs(vertical.y()) + Math.abs(forward.y()),
            Math.abs(right.z()) + Math.abs(vertical.z()) + Math.abs(forward.z()));
    }

    public static AABB box(Point foot, SupportDirection up, double width, double height, double depth) {
        return box(new Vec3(foot.x(), foot.y(), foot.z()), up, width, height, depth);
    }

    /** Clearance from an adjoining plane when turning a rectangular body around its corner. */
    public static double turnClearance(SupportDirection up, SupportDirection towards, double width, double height, double depth) {
        var right = up.toWorld(width / 2, 0, 0);
        var forward = up.toWorld(0, 0, depth / 2);
        return Math.max(height / 2, Math.abs(right.x() * towards.x + right.y() * towards.y + right.z() * towards.z)
            + Math.abs(forward.x() * towards.x + forward.y() * towards.y + forward.z() * towards.z));
    }

    public static Point fitSurfacePoint(Point foot, SupportDirection up, double width, double depth, Predicate<Point> valid) {
        if (valid.test(foot) || width <= 1 && depth <= 1) return foot;
        var right = up.toWorld(1, 0, 0);
        var forward = up.toWorld(0, 0, 1);
        for (int distance = 1; distance <= 8; distance++)
            for (int r = -2; r <= 2; r++) for (int f = -2; f <= 2; f++) {
                if (r * r + f * f != distance) continue;
                Point candidate = new Point(foot.x() + (right.x() * r + forward.x() * f) * 0.25,
                    foot.y() + (right.y() * r + forward.y() * f) * 0.25,
                    foot.z() + (right.z() * r + forward.z() * f) * 0.25);
                if (valid.test(candidate)) return candidate;
            }
        return foot;
    }
}
