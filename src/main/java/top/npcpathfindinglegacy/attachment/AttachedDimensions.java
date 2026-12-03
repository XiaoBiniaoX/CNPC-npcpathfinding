package top.npcpathfindinglegacy.attachment;

import bin.cnpcplus.api.hitbox.NpcHitboxDimensions;
import bin.cnpcplus.api.hitbox.NpcHitboxSize;
import net.minecraft.util.math.AxisAlignedBB;
import top.npcpathfindinglegacy.pathfinding.TerrainSnapshot.Point;

/** CNPCplus owns dimension refresh, setPosition rebuilding and restoration of the local foot anchor. */
public final class AttachedDimensions extends NpcHitboxDimensions {
    private final SupportDirection up;
    private final NpcHitboxSize local;
    public AttachedDimensions(SupportDirection up,NpcHitboxSize local) {
        this(up,local,SupportGeometry.box(new Point(0,0,0),up,local.x(),local.y(),local.z()));
    }
    private AttachedDimensions(SupportDirection up,NpcHitboxSize local,AxisAlignedBB box) {
        super(box.maxX-box.minX,box.maxY-box.minY,box.maxZ-box.minZ);
        this.up=up; this.local=local;
    }
    @Override public AxisAlignedBB makeBoundingBox(double x,double y,double z) {
        return SupportGeometry.box(new Point(x,y,z),up,local.x(),local.y(),local.z());
    }
}
