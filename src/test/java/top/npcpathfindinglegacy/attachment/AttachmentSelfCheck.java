package top.npcpathfindinglegacy.attachment;

import net.minecraft.world.phys.Vec3;
import net.minecraft.world.entity.EntityDimensions;
import org.joml.Vector3f;
import top.cnpcplus.api.hitbox.NpcHitboxShape;

/** Geometry checks for every attachment frame without starting a world. */
public final class AttachmentSelfCheck {
    private AttachmentSelfCheck() {}

    public static void run() {
        for (SupportDirection up : SupportDirection.values()) {
            Vector3f normal = SupportGeometry.rotation(up).transform(new Vector3f(0, 1, 0));
            require(close(normal.x, up.x) && close(normal.y, up.y) && close(normal.z, up.z),
                "Rendered local +Y must match the support normal " + up);

            var world = up.toWorld(0.25, -0.5, 0.75);
            var local = up.toLocal(world.x(), world.y(), world.z());
            require(close(local.x(), 0.25) && close(local.y(), -0.5) && close(local.z(), 0.75),
                "Support-frame coordinate conversion must round-trip " + up);

            var box = SupportGeometry.box(new Vec3(10, 20, 30), up, 2, 4, 6);
            double expectedX = up.x != 0 ? 4 : up.y != 0 ? 2 : 2;
            double expectedY = up.x != 0 ? 2 : up.y != 0 ? 4 : 6;
            double expectedZ = up.z != 0 ? 4 : up.y != 0 ? 6 : 6;
            require(close(box.getXsize(), expectedX) && close(box.getYsize(), expectedY)
                && close(box.getZsize(), expectedZ), "Collision box must rotate all three local dimensions " + up);
            var dimensions = EntityDimensions.scalable(6, 4);
            var shape = new NpcHitboxShape(dimensions, SupportGeometry.box(Vec3.ZERO, up, 2, 4, 6));
            require(shape.makeBoundingBox(10, 20, 30).equals(box) && shape.dimensions() == dimensions,
                "CNPCplus final shapes must preserve the foot anchor and base attack dimensions " + up);
        }
    }

    private static boolean close(double a, double b) { return Math.abs(a - b) < 1.0E-5; }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
