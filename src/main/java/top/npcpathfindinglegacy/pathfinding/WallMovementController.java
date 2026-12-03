package top.npcpathfindinglegacy.pathfinding;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import noppes.npcs.entity.EntityNPCInterface;
import top.npcpathfindinglegacy.attachment.AttachmentState;
import top.npcpathfindinglegacy.attachment.SupportDirection;
import top.npcpathfindinglegacy.pathfinding.PlannedRoute.Action;

/** Wall attachment and ledge exit; never launches parkour or enables sprinting. */
final class WallMovementController {
    private final EnhancedPathNavigator navigation;
    private final EntityNPCInterface npc;
    private final TerrainSampler terrain;
    private Vec3 climbMotion;

    WallMovementController(EnhancedPathNavigator navigation, EntityNPCInterface npc, TerrainSampler terrain) {
        this.navigation = navigation; this.npc = npc; this.terrain = terrain;
    }

    void reset() { climbMotion = null; }
    boolean directMovement() { return climbMotion != null || AttachmentState.of(npc).attached(); }

    void follow() {
        reset();
        Vec3 target = navigation.nextPosition();
        if (navigation.nextAction() != Action.WALL) {
            boolean sprint = navigation.maySprint();
            npc.setSprinting(sprint);
            double scale = sprint ? 1.15 : 1.0;
            npc.getMoveControl().setWantedPosition(target.x, target.y, target.z,
                Math.min(sprint ? 1.15 : 1.0, navigation.moveSpeed() * scale));
            return;
        }
        BlockPos feet = navigation.currentFeetPos();
        Direction wall = terrain.wallDirection(feet);
        if (wall == null) wall = terrain.wallDirection(feet.below());
        if (wall == null && !npc.onGround()) { navigation.recoverJump(null, null); return; }
        if (wall != null) {
            AttachmentState state = AttachmentState.of(npc);
            SupportDirection normal = SupportDirection.from(wall.getOpposite());
            BlockPos support = terrain.wallSupportBlock(feet, wall);
            if (state.attached() && state.up() != normal) state.detach();
            if (!state.attached() && !state.attachFromWallAnchor(normal, npc.position(), support)) {
                navigation.recoverJump(null, null);
                return;
            }
            if (state.attached() && state.up() == normal) {
                if (!state.drive(target, normal, navigation.moveSpeed())) navigation.recoverJump(null, null);
                climbMotion = state.motion();
                return;
            }
        }
        npc.setSprinting(false);
        double dx = target.x - npc.getX(), dz = target.z - npc.getZ();
        double dy = target.y - npc.getBoundingBox().minY;
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        double speed = Math.min(0.12, horizontal * 0.4);
        double x = horizontal > 1.0E-4 ? dx / horizontal * speed : 0;
        double z = horizontal > 1.0E-4 ? dz / horizontal * speed : 0;
        boolean ledgeExit = terrain.standable(navigation.getPath().getNextNodePos(), false)
            && horizontal > 0.35 && target.y > npc.getBoundingBox().minY - 0.1;
        double y = Mth.clamp((dy + (ledgeExit ? 0.08 : 0)) * 0.5, -0.12, 0.16);
        if (!ledgeExit) {
            double length = Math.sqrt(horizontal * horizontal + dy * dy);
            double factor = length < 1.0E-4 ? 0 : Math.min(0.4, (dy < 0 ? 0.12 : 0.16) / length);
            x = dx * factor; y = dy * factor; z = dz * factor;
        }
        if (ledgeExit && npc.getBoundingBox().minY < target.y + 0.02) { x = 0; z = 0; }
        // The clearance target already positions the body beside the wall.
        double sprintScale = navigation.maySprint() ? 1.3 : 1.0;
        climbMotion = new Vec3(x * sprintScale, y * sprintScale, z * sprintScale);
        applyClimb();
    }

    private void applyClimb() {
        navigation.haltMovement();
        npc.setSprinting(navigation.maySprint() && climbMotion.lengthSqr() > 1.0E-6);
        npc.setDeltaMovement(climbMotion);
        npc.fallDistance = 0; npc.hasImpulse = true;
    }

    void hold() {
        if (AttachmentState.of(npc).attached()) {
            reset();
            AttachmentState.of(npc).setMotion(Vec3.ZERO);
            return;
        }
        climbMotion = Vec3.ZERO;
        applyClimb();
    }

    void applyPostAiMovement() {
        npc.setSprinting(navigation.maySprint() && climbMotion != null && climbMotion.lengthSqr() > 1.0E-6);
        if (AttachmentState.of(npc).attached()) npc.setJumping(false);
        if (climbMotion != null) applyClimb();
    }
}
