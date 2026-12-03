package top.npcpathfindinglegacy.pathfinding;

/** Immutable combat input; entity and world state stay on the server thread. */
public record CombatTactics(GridPos threat, boolean retreat, double minimumRange, double maximumRange, boolean requiresSight,
                           TerrainSnapshot.Point exactThreat, TerrainSnapshot.Point exactThreatEye,
                           double eyeHeight, double targetEyeHeight,
                           double noSightRange) {
    public CombatTactics(GridPos threat, boolean retreat, double minimumRange, double maximumRange) {
        this(threat, retreat, minimumRange, maximumRange, true, null, null, 0, 0, 0);
    }
    public CombatTactics(GridPos threat, boolean retreat, double minimumRange, double maximumRange,
                         boolean requiresSight, TerrainSnapshot.Point exactThreat, double eyeHeight, double targetEyeHeight) {
        this(threat, retreat, minimumRange, maximumRange, requiresSight, exactThreat, null,
            eyeHeight, targetEyeHeight, 0);
    }
    public CombatTactics(GridPos threat, boolean retreat, double minimumRange, double maximumRange,
                         boolean requiresSight, TerrainSnapshot.Point exactThreat, double eyeHeight,
                         double targetEyeHeight, double noSightRange) {
        this(threat, retreat, minimumRange, maximumRange, requiresSight, exactThreat, null,
            eyeHeight, targetEyeHeight, noSightRange);
    }
    public boolean ranged() { return !retreat && maximumRange > 0; }

    public boolean accepts(TerrainSnapshot terrain, GridPos position) {
        return accepts(terrain, position, false);
    }

    public boolean accepts(TerrainSnapshot terrain, GridPos position, boolean attached) {
        if (exactThreat != null) {
            var point = terrain.point(position, attached);
            double distance = point.distance(exactThreat);
            return ranged() && distance >= minimumRange && distance <= maximumRange
                && (!requiresSight || distance < noSightRange
                    || terrain.lineOfSight(terrain.eyePoint(position, attached, eyeHeight),
                        exactThreatEye != null ? exactThreatEye
                            : new TerrainSnapshot.Point(exactThreat.x(), exactThreat.y() + targetEyeHeight, exactThreat.z())));
        }
        double distance = Math.sqrt(position.distanceSquared(threat));
        return ranged() && distance >= minimumRange && distance <= maximumRange
            && (!requiresSight || terrain.lineOfSight(position, threat));
    }

    public boolean acceptsDistance(double distance) {
        return ranged() && distance >= minimumRange && distance <= maximumRange;
    }

    public boolean acceptsDistance(double distance, boolean hasSight) {
        return acceptsDistance(distance) && (!requiresSight || distance < noSightRange || hasSight);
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
