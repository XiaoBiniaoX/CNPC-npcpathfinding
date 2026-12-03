package top.npcpathfindinglegacy.pathfinding;

import net.minecraft.util.math.AxisAlignedBB;

/** Immutable combat input; entity and world state stay on the server thread. */
public final class CombatTactics {
private final GridPos threat;
private final boolean retreat;
private final double minimumRange;
private final double maximumRange;
private final boolean requiresSight;
private final TerrainSnapshot.Point exactThreat;
private final double eyeHeight, targetEyeHeight;
private final AxisAlignedBB exactThreatBox;
public CombatTactics(GridPos threat, boolean retreat, double minimumRange, double maximumRange) {
this(threat,retreat,minimumRange,maximumRange,true,null,0,0);}
public CombatTactics(GridPos threat, boolean retreat, double minimumRange, double maximumRange, boolean requiresSight,
                     TerrainSnapshot.Point exactThreat, double eyeHeight, double targetEyeHeight) {
this(threat,retreat,minimumRange,maximumRange,requiresSight,exactThreat,eyeHeight,targetEyeHeight,null);}
public CombatTactics(GridPos threat, boolean retreat, double minimumRange, double maximumRange, boolean requiresSight,
                     TerrainSnapshot.Point exactThreat, double eyeHeight, double targetEyeHeight, AxisAlignedBB exactThreatBox) {
this.threat=threat;this.retreat=retreat;this.minimumRange=minimumRange;this.maximumRange=maximumRange;
this.requiresSight=requiresSight;this.exactThreat=exactThreat;this.eyeHeight=eyeHeight;this.targetEyeHeight=targetEyeHeight;this.exactThreatBox=exactThreatBox;}
public GridPos threat() { return threat; }
public boolean retreat() { return retreat; }
public double minimumRange() { return minimumRange; }
public double maximumRange() { return maximumRange; }
public boolean requiresSight() { return requiresSight; }
public TerrainSnapshot.Point exactThreat() { return exactThreat; }
public double eyeHeight() { return eyeHeight; }
public double targetEyeHeight() { return targetEyeHeight; }
public AxisAlignedBB exactThreatBox() { return exactThreatBox; }
    public double distanceFrom(AxisAlignedBB body,TerrainSnapshot.Point foot) {
        return exactThreatBox!=null?distance(body,exactThreatBox):foot.distance(exactThreat!=null?exactThreat:
            new TerrainSnapshot.Point(threat.x()+0.5,threat.y()+0.5,threat.z()+0.5));
    }
    public static double distance(AxisAlignedBB a,AxisAlignedBB b) {
        double x=Math.max(0,Math.max(a.minX-b.maxX,b.minX-a.maxX));
        double y=Math.max(0,Math.max(a.minY-b.maxY,b.minY-a.maxY));
        double z=Math.max(0,Math.max(a.minZ-b.maxZ,b.minZ-a.maxZ));
        return Math.sqrt(x*x+y*y+z*z);
    }
@Override public int hashCode() { return java.util.Objects.hash(threat,retreat,minimumRange,maximumRange); }
@Override public boolean equals(Object value) { if (this==value) return true; if (!(value instanceof CombatTactics)) return false; CombatTactics other=(CombatTactics)value; return java.util.Objects.equals(threat,other.threat) && java.util.Objects.equals(retreat,other.retreat) && java.util.Objects.equals(minimumRange,other.minimumRange) && java.util.Objects.equals(maximumRange,other.maximumRange); }

    public boolean ranged() { return !retreat && maximumRange > 0; }

    public boolean accepts(TerrainSnapshot terrain, GridPos position) {
        if (exactThreat != null) {
            TerrainSnapshot.Point point = terrain.point(position);
            double distance = distanceFrom(terrain.bodyBox(position),point);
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
