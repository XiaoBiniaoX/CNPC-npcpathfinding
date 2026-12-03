package top.npcpathfindinglegacy.pathfinding;

/** Distance limits used by this CNPC version's EntityAIAttackTarget. */
public final class MeleeAttackReach {
    private MeleeAttackReach() {}

    public static double maximumDistanceSquared(int configuredRange, double attackerWidth, double targetWidth) {
        float width = (float)attackerWidth;
        float target = (float)targetWidth;
        float configured = (float)(configuredRange * configuredRange) + target;
        float modelMinimum = width * 2.0f * width * 2.0f + target;
        return Math.max(configured, modelMinimum);
    }

    public static double noSightDistanceSquared(double attackerWidth, double targetWidth) {
        float width = (float)attackerWidth;
        return width * 2.0f * width * 2.0f + (float)targetWidth;
    }

    public static double distanceSquared(double x, double y, double z,
                                         double targetX, double targetMinY, double targetZ) {
        double dx = x - targetX, dy = y - targetMinY, dz = z - targetZ;
        return dx * dx + dy * dy + dz * dz;
    }
}
