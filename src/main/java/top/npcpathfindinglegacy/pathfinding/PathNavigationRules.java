package top.npcpathfindinglegacy.pathfinding;

import net.minecraft.core.BlockPos;

/** Pure navigation semantics shared with deterministic regression checks. */
final class PathNavigationRules {
    private PathNavigationRules() {}

    static boolean done(boolean targetRequested, boolean pathDone) { return !targetRequested && pathDone; }

    static boolean usableSearchResult(PlannedRoute route) {
        return route != null && !route.steps().isEmpty() && (route.steps().size() >= 2 || route.reached());
    }

    static boolean nodeReached(double x, double y, double z, double targetX, double targetY, double targetZ,
                               double radiusSquared, double heightTolerance) {
        double dx = x - targetX, dz = z - targetZ;
        return dx * dx + dz * dz <= radiusSquared && Math.abs(y - targetY) <= heightTolerance;
    }

    static BlockPos waypointBlock(double x, double y, double z) { return BlockPos.containing(x, y, z); }

    static boolean waitAfterKnockbackDetach(boolean detachedByKnockback, boolean onGround, boolean inWater) {
        return detachedByKnockback && !onGround && !inWater;
    }

    static boolean customCombatChase(boolean hasTarget, boolean wallMode, boolean combatMode,
                                     boolean tacticalOverride, boolean noTactic) {
        return hasTarget && (wallMode || combatMode && !tacticalOverride && !noTactic);
    }
}
