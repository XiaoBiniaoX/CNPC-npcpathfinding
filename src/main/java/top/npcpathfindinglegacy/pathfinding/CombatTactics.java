package top.npcpathfindinglegacy.pathfinding;

/** Immutable combat input; entity and world state stay on the server thread. */
public record CombatTactics(GridPos threat, boolean retreat, double minimumRange, double maximumRange, boolean requiresSight,
                           TerrainSnapshot.Point exactThreat, double eyeHeight, double targetEyeHeight) {
    public CombatTactics(GridPos threat, boolean retreat, double minimumRange, double maximumRange) {
        this(threat, retreat, minimumRange, maximumRange, true, null, 0, 0);
    }
    public boolean ranged() { return !retreat && maximumRange > 0; }

    public boolean accepts(TerrainSnapshot terrain, GridPos position) {
        if (exactThreat != null) {
            var point = terrain.point(position);
            double distance = point.distance(exactThreat);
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
}
