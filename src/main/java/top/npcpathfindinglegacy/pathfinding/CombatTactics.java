package top.npcpathfindinglegacy.pathfinding;

import net.minecraft.world.phys.AABB;

/** Immutable combat input; entity and world state stay on the server thread. */
public record CombatTactics(GridPos threat, boolean retreat, double minimumRange, double maximumRange, boolean requiresSight,
                           TerrainSnapshot.Point exactThreat, double eyeHeight, double targetEyeHeight, AABB exactThreatBox) {
    public CombatTactics(GridPos threat, boolean retreat, double minimumRange, double maximumRange, boolean requiresSight,
                         TerrainSnapshot.Point exactThreat, double eyeHeight, double targetEyeHeight) {
        this(threat, retreat, minimumRange, maximumRange, requiresSight, exactThreat, eyeHeight, targetEyeHeight, null);
    }
    public CombatTactics(GridPos threat, boolean retreat, double minimumRange, double maximumRange) {
        this(threat, retreat, minimumRange, maximumRange, true, null, 0, 0);
    }
    public boolean ranged() { return !retreat && maximumRange > 0; }

    public boolean accepts(TerrainSnapshot terrain, GridPos position) {
        if (exactThreat != null) {
            var point = terrain.point(position);
            double distance = exactThreatBox == null ? point.distance(exactThreat)
                : distance(terrain.bodyBox(position), exactThreatBox);
            return ranged() && distance >= minimumRange && distance <= maximumRange
                && (!requiresSight || terrain.lineOfSight(new TerrainSnapshot.Point(point.x(), point.y() + eyeHeight, point.z()),
                    new TerrainSnapshot.Point(exactThreat.x(), exactThreat.y() + targetEyeHeight, exactThreat.z())));
        }
        double distance = Math.sqrt(position.distanceSquared(threat));
        return ranged() && distance >= minimumRange && distance <= maximumRange
            && (!requiresSight || terrain.lineOfSight(position, threat));
    }

    public double proximityCost(GridPos position) {
        if (!retreat) return 0;
        double distance = Math.sqrt(position.distanceSquared(threat));
        return Math.max(0, 8 - distance) * 0.6;
    }

    public double heuristic(GridPos position) {
        double distance = Math.sqrt(position.distanceSquared(threat));
        return Math.max(0, Math.max(minimumRange - distance, distance - maximumRange));
    }

    public double distanceFrom(AABB body, TerrainSnapshot.Point position) {
        if (exactThreatBox != null) return distance(body, exactThreatBox);
        if (exactThreat == null) return position.distance(new TerrainSnapshot.Point(threat.x() + 0.5, threat.y() + 0.5, threat.z() + 0.5));
        return distanceToCenter(body, exactThreat);
    }

    public double distanceFrom(TerrainSnapshot.Point position) {
        return exactThreat == null
            ? position.distance(new TerrainSnapshot.Point(threat.x() + 0.5, threat.y() + 0.5, threat.z() + 0.5))
            : position.distance(exactThreat);
    }

    public static double distance(AABB first, AABB second) {
        double x = Math.max(0, Math.max(first.minX - second.maxX, second.minX - first.maxX));
        double y = Math.max(0, Math.max(first.minY - second.maxY, second.minY - first.maxY));
        double z = Math.max(0, Math.max(first.minZ - second.maxZ, second.minZ - first.maxZ));
        return Math.sqrt(x * x + y * y + z * z);
    }

    public static double distanceToCenter(AABB body, TerrainSnapshot.Point target) {
        double x = body.minX + body.getXsize() / 2 - target.x();
        double y = body.minY + body.getYsize() / 2 - target.y();
        double z = body.minZ + body.getZsize() / 2 - target.z();
        return Math.sqrt(x * x + y * y + z * z);
    }
}
