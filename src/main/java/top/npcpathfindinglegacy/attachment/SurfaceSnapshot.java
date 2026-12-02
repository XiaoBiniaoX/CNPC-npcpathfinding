package top.npcpathfindinglegacy.attachment;

import java.util.List;
import java.util.Map;
import net.minecraft.world.phys.AABB;
import top.npcpathfindinglegacy.pathfinding.GridPos;
import top.npcpathfindinglegacy.pathfinding.TerrainSnapshot;
import top.npcpathfindinglegacy.pathfinding.TerrainSnapshot.Point;

/** Frozen numeric collision shapes and sturdy faces; no world, entity or block state reaches a worker. */
public final class SurfaceSnapshot {
    public record Cell(List<AABB> boxes, int faces) { public Cell { boxes = List.copyOf(boxes); } }
    private final Map<GridPos, Cell> cells;
    public final double width, height, depth;
    public final SupportDirection startUp;
    public SurfaceSnapshot(Map<GridPos, Cell> cells, double width, double height, double depth, SupportDirection startUp) {
        this.cells = Map.copyOf(cells); this.width = width; this.height = height; this.depth = depth; this.startUp = startUp;
    }
    public Point point(TerrainSnapshot terrain, GridPos cell, SupportDirection up) {
        if (up == SupportDirection.UP) {
            Point p = terrain.point(cell);
            return new Point(p.x(), p.y() + 0.001, p.z());
        }
        return new Point(cell.x() + 0.5 - up.x * 0.499, cell.y() + 0.5 - up.y * 0.499, cell.z() + 0.5 - up.z * 0.499);
    }
    public AABB box(Point foot, SupportDirection up) { return SupportGeometry.box(foot, up, width, height, depth); }
    public boolean clear(AABB body) {
        AABB b = body.deflate(1.0E-5);
        // Include lower blocks whose fence/wall shapes extend into the queried cell.
        for (int y = (int)Math.floor(b.minY) - 1; y <= (int)Math.floor(b.maxY); y++)
            for (int x = (int)Math.floor(b.minX); x <= (int)Math.floor(b.maxX); x++)
                for (int z = (int)Math.floor(b.minZ); z <= (int)Math.floor(b.maxZ); z++) {
                    Cell cell = cells.get(new GridPos(x, y, z));
                    if (cell == null) return false;
                    for (AABB shape : cell.boxes) if (shape.intersects(b)) return false;
                }
        return true;
    }
    public boolean contact(Point foot, SupportDirection up) {
        AABB pad = SupportGeometry.box(new Point(foot.x() - up.x * 0.045, foot.y() - up.y * 0.045, foot.z() - up.z * 0.045),
            up, width * 0.85, 0.05, depth * 0.85);
        for (int y = (int)Math.floor(pad.minY); y <= (int)Math.floor(pad.maxY); y++)
            for (int x = (int)Math.floor(pad.minX); x <= (int)Math.floor(pad.maxX); x++)
                for (int z = (int)Math.floor(pad.minZ); z <= (int)Math.floor(pad.maxZ); z++) {
                    Cell cell = cells.get(new GridPos(x, y, z));
                    if (cell == null || (cell.faces & (1 << up.ordinal())) == 0) continue;
                    for (AABB shape : cell.boxes) if (shape.intersects(pad)) return true;
                }
        return false;
    }
    public boolean valid(Point foot, SupportDirection up) { return contact(foot, up) && clear(box(foot, up)); }
    public boolean line(Point a, Point b, SupportDirection up) {
        int samples = Math.max(1, (int)Math.ceil(a.distance(b) * 10));
        for (int i = 0; i <= samples; i++) if (!valid(lerp(a, b, i / (double)samples), up)) return false;
        return true;
    }
    public static Point lerp(Point a, Point b, double t) {
        return new Point(a.x() + (b.x() - a.x()) * t, a.y() + (b.y() - a.y()) * t, a.z() + (b.z() - a.z()) * t);
    }
    /** Two discrete support frames may hand over at a shared body center or a shared outer edge. */
    public Point[] turn(Point a, SupportDirection from, Point b, SupportDirection to) {
        if (from.dot(to) != 0) return null;
        double h = height / 2;
        double correction = (b.x() - a.x()) * to.x + (b.y() - a.y()) * to.y + (b.z() - a.z()) * to.z + h;
        Point entry = new Point(a.x() + to.x * correction, a.y() + to.y * correction, a.z() + to.z * correction);
        Point exit = new Point(entry.x() + (from.x - to.x) * h, entry.y() + (from.y - to.y) * h, entry.z() + (from.z - to.z) * h);
        if (line(a, entry, from) && line(exit, b, to)) return new Point[]{entry, exit};
        // At an outer edge both foot pads can touch the adjoining faces at the same anchor.
        correction -= h;
        entry = new Point(a.x() + to.x * correction, a.y() + to.y * correction, a.z() + to.z * correction);
        return line(a, entry, from) && line(entry, b, to) ? new Point[]{entry, entry} : null;
    }
}
