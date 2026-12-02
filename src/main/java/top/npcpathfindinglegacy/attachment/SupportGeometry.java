package top.npcpathfindinglegacy.attachment;

import net.minecraft.world.phys.AABB;
import org.joml.Quaternionf;
import top.npcpathfindinglegacy.pathfinding.TerrainSnapshot.Point;

/** One frame definition shared by collision, frozen planning and rendering. */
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
    public static AABB box(Point foot, SupportDirection up, double width, double height, double depth) {
        Point center = up.toWorld(0, height / 2, 0);
        Point right = up.toWorld(width, 0, 0), vertical = up.toWorld(0, height, 0), forward = up.toWorld(0, 0, depth);
        return AABB.ofSize(new net.minecraft.world.phys.Vec3(foot.x() + center.x(), foot.y() + center.y(), foot.z() + center.z()),
            Math.abs(right.x()) + Math.abs(vertical.x()) + Math.abs(forward.x()),
            Math.abs(right.y()) + Math.abs(vertical.y()) + Math.abs(forward.y()),
            Math.abs(right.z()) + Math.abs(vertical.z()) + Math.abs(forward.z()));
    }
}
