package top.npcpathfindinglegacy.attachment;

import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.phys.AABB;
import top.cnpcplus.api.hitbox.NpcHitboxSize;
import top.npcpathfindinglegacy.pathfinding.TerrainSnapshot.Point;

/** Wrap the final CNPC/CNPCplus dimensions; preserve its independent X and Z sizes. */
public final class AttachedDimensions extends EntityDimensions {
    public final EntityDimensions original;
    public final SupportDirection up;
    public final double localWidth, localHeight, localDepth;

    public AttachedDimensions(EntityDimensions original, SupportDirection up) {
        this(original, up, original.makeBoundingBox(0, 0, 0));
    }
    public AttachedDimensions(EntityDimensions original, SupportDirection up, NpcHitboxSize size) {
        this(original, up, size.x(), size.y(), size.z());
    }
    private AttachedDimensions(EntityDimensions original, SupportDirection up, double width, double height, double depth) {
        this(original, up, SupportGeometry.box(new Point(0, 0, 0), SupportDirection.UP, width, height, depth));
    }
    private AttachedDimensions(EntityDimensions original, SupportDirection up, AABB local) {
        super(worldWidth(up, local), (float)SupportGeometry.box(new Point(0, 0, 0), up,
            local.getXsize(), local.getYsize(), local.getZsize()).getYsize(), original.fixed);
        this.original = original; this.up = up;
        localWidth = local.getXsize(); localHeight = local.getYsize(); localDepth = local.getZsize();
    }
    private static float worldWidth(SupportDirection up, AABB local) {
        AABB box = SupportGeometry.box(new Point(0, 0, 0), up, local.getXsize(), local.getYsize(), local.getZsize());
        return (float)Math.max(box.getXsize(), box.getZsize());
    }
    @Override public AABB makeBoundingBox(double x, double y, double z) {
        return SupportGeometry.box(new Point(x, y, z), up, localWidth, localHeight, localDepth);
    }
    @Override public EntityDimensions scale(float horizontal, float vertical) {
        return new AttachedDimensions(original.scale(horizontal, vertical), up,
            localWidth * horizontal, localHeight * vertical, localDepth * horizontal);
    }
    public static EntityDimensions unwrap(EntityDimensions size) {
        return size instanceof AttachedDimensions attached ? attached.original : size;
    }
}
