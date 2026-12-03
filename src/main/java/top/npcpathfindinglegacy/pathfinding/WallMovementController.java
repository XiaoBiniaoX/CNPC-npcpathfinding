package top.npcpathfindinglegacy.pathfinding;

import net.minecraft.util.math.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import noppes.npcs.entity.EntityNPCInterface;
import top.npcpathfindinglegacy.pathfinding.PlannedRoute.Action;

/** Wall attachment and ledge exit; sprint only scales the selected movement action. */
final class WallMovementController {
    private final EnhancedPathNavigator navigation;
    private final EntityNPCInterface npc;
    private final TerrainSampler terrain;
    private Vec3d climbMotion;

    WallMovementController(EnhancedPathNavigator navigation, EntityNPCInterface npc, TerrainSampler terrain) {
        this.navigation = navigation; this.npc = npc; this.terrain = terrain;
    }

    void reset() { climbMotion = null; }
    boolean directMotion() { return climbMotion != null; }

    void follow() {
        reset();
        Vec3d target = navigation.nextPosition();
        if (navigation.nextAction() != Action.WALL) {
            boolean sprint = navigation.maySprint();
            npc.setSprinting(sprint);
            npc.getMoveHelper().setMoveTo(target.x, target.y, target.z,
                Math.min(sprint ? 1.15 : 1,navigation.moveSpeed() * (sprint ? 1.15 : 1)));
            return;
        }
        BlockPos feet = navigation.currentFeetPos();
        EnumFacing wall = terrain.wallDirection(feet);
        if (wall == null) wall = terrain.wallDirection(feet.down());
        if (wall == null && !npc.onGround) { navigation.recoverJump(null, null); return; }
        double dx = target.x - npc.posX, dz = target.z - npc.posZ;
        double dy = target.y - npc.getEntityBoundingBox().minY;
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        double speed = Math.min(0.12, horizontal * 0.4);
        double x = horizontal > 1.0E-4 ? dx / horizontal * speed : 0;
        double z = horizontal > 1.0E-4 ? dz / horizontal * speed : 0;
        net.minecraft.pathfinding.PathPoint next = navigation.getPath().getPathPointFromIndex(navigation.getPath().getCurrentPathIndex());
        boolean ledgeExit = terrain.standable(new BlockPos(next.x,next.y,next.z), false)
            && horizontal > 0.35 && target.y > npc.getEntityBoundingBox().minY - 0.1;
        double y = MathHelper.clamp((dy + (ledgeExit ? 0.08 : 0)) * 0.5, -0.12, 0.16);
        if (!ledgeExit) {
            double length = Math.sqrt(horizontal * horizontal + dy * dy);
            double factor = length < 1.0E-4 ? 0 : Math.min(0.4, (dy < 0 ? 0.12 : 0.16) / length);
            x = dx * factor; y = dy * factor; z = dz * factor;
        }
        if (ledgeExit && npc.getEntityBoundingBox().minY < target.y + 0.02) { x = 0; z = 0; }
        // The clearance target already positions the body beside the wall. Pushing inward
        // would keep wide bodies overlapping the platform and prevent downward entry.
        double scale = navigation.maySprint() ? 1.3 : 1;
        climbMotion = new Vec3d(x * scale, y * scale, z * scale);
        applyClimb();
    }

    private void applyClimb() {
        navigation.haltMovement();
        npc.setSprinting(navigation.maySprint() && climbMotion.lengthSquared() > 1.0E-6);
        top.npcpathfindinglegacy.compat.LegacyMath.motion(npc,climbMotion);
        npc.fallDistance = 0; npc.velocityChanged = true;
    }

    void hold() { climbMotion = Vec3d.ZERO; applyClimb(); }

    void applyPostAiMovement() {
        npc.setSprinting(navigation.maySprint() && climbMotion != null && climbMotion.lengthSquared() > 1.0E-6);
        if (climbMotion != null) applyClimb();
    }
}
