package top.npcpathfindinglegacy.pathfinding;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import noppes.npcs.entity.EntityNPCInterface;
import top.npcpathfindinglegacy.pathfinding.PlannedRoute.Action;

/** Shared ladder control and cost-aware walking. Ordinary steps use Minecraft's jump control. */
final class GroundMovementController {
    private final EnhancedPathNavigator navigation;
    private final EntityNPCInterface npc;
    private Vec3 ladderMotion;

    GroundMovementController(EnhancedPathNavigator navigation, EntityNPCInterface npc) {
        this.navigation = navigation; this.npc = npc;
    }

    void reset() { ladderMotion = null; }
    boolean directMovement() { return ladderMotion != null; }

    boolean followLadder() {
        reset();
        if (navigation.nextAction() != Action.LADDER && !npc.onClimbable()
            && !navigation.isClimbable(navigation.currentFeetPos())
            && !navigation.isClimbable(navigation.getPath().getNextNodePos())) return false;
        Vec3 target = navigation.nextPosition();
        double dx = target.x - npc.getX(), dz = target.z - npc.getZ();
        double dy = target.y - npc.getBoundingBox().minY;
        boolean sprint = navigation.wallMode() && navigation.maySprint();
        double horizontalLimit = sprint ? 0.15 : 0.12;
        ladderMotion = new Vec3(Mth.clamp(dx * 0.4, -horizontalLimit, horizontalLimit),
            Mth.clamp(dy * 0.6, -0.12, sprint ? 0.275 : 0.22), Mth.clamp(dz * 0.4, -horizontalLimit, horizontalLimit));
        applyLadder();
        return true;
    }

    void follow() {
        Vec3 target = navigation.nextPosition();
        boolean sprint = navigation.maySprint() && (navigation.wallMode() || navigation.chaseEntity() != null || navigation.combatMode())
            && navigation.nextAction() == Action.WALK && !npc.horizontalCollision;
        npc.setSprinting(sprint);
        double speed = navigation.moveSpeed() * (sprint ? 1.15 : 1.0);
        npc.getMoveControl().setWantedPosition(target.x, target.y, target.z, speed);
    }

    private void applyLadder() {
        navigation.haltMovement();
        npc.setSprinting(navigation.wallMode() && navigation.maySprint() && ladderMotion.lengthSqr() > 1.0E-6);
        npc.setDeltaMovement(ladderMotion); npc.fallDistance = 0; npc.hasImpulse = true;
    }

    void applyPostAiMovement() {
        if (!(navigation.wallMode() && navigation.maySprint() && ladderMotion != null && ladderMotion.lengthSqr() > 1.0E-6)
            && !navigation.maySprint()) npc.setSprinting(false);
        if (ladderMotion != null && navigation.getPath() != null && !navigation.getPath().isDone()) applyLadder();
    }
}
