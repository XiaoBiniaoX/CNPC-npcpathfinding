package top.npcpathfindinglegacy.pathfinding;

import java.util.*;
import java.util.function.Predicate;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.phys.AABB;
import org.joml.Vector3f;
import top.npcpathfindinglegacy.attachment.*;
import top.npcpathfindinglegacy.pathfinding.TerrainSnapshot.Point;

/** Numeric production surface search, including the actual rectangular dimension wrapper. */
final class SurfaceRouteSelfCheck {
    private static final int MIN = -6, SIZE = 20;
    private static final int SOLID = TerrainSnapshot.SUPPORT | TerrainSnapshot.WALL_NORTH | TerrainSnapshot.WALL_SOUTH
        | TerrainSnapshot.WALL_EAST | TerrainSnapshot.WALL_WEST;
    static void run() {
        for (SupportDirection up : SupportDirection.values()) {
            Point original = new Point(1.2, 2.3, -3.4), v = up.toWorld(original.x(), original.y(), original.z());
            Point back = up.toLocal(v.x(), v.y(), v.z());
            require(back.distance(original) < 1.0E-6, "Frame inverse: " + up);
            Vector3f render = SupportGeometry.rotation(up).transform(new Vector3f(0, 1, 0));
            require(Math.abs(render.x - up.x) + Math.abs(render.y - up.y) + Math.abs(render.z - up.z) < 1.0E-5, "Render matches support normal");
            EntityDimensions rectangle = new EntityDimensions(1.1f, 1.8f, false) {
                @Override public AABB makeBoundingBox(double x, double y, double z) { return new AABB(x-.3, y, z-.55, x+.3, y+1.8, z+.55); }
            };
            AttachedDimensions wrapped = new AttachedDimensions(rectangle, up);
            AABB box = wrapped.makeBoundingBox(2, 3, 4);
            Point expected = up.toWorld(0, .9, 0);
            require(box.getCenter().distanceTo(new net.minecraft.world.phys.Vec3(2 + expected.x(), 3 + expected.y(), 4 + expected.z())) < 1.0E-6, "Foot anchor preserved");
            double[] axes = {box.getXsize(), box.getYsize(), box.getZsize()}; Arrays.sort(axes);
            require(Math.abs(axes[0]-.6) + Math.abs(axes[1]-1.1) + Math.abs(axes[2]-1.8) < 1.0E-6, "Independent axes preserved");
            TerrainSnapshot terrain = fixture(up, p -> (p.x()+.5)*up.x + (p.y()+.5)*up.y + (p.z()+.5)*up.z < 0);
            GridPos start = cell(up.toWorld(.5,.5,.5)), goal = cell(up.toWorld(3.5,.5,2.5));
            PlannedRoute route = plan(terrain, start, goal, 3);
            require(route != null && route.reached(), "Six-face route: " + up);
            require(route.steps().stream().allMatch(s -> s.support() == up), "Stay on support plane: " + up);
            checkSegments(terrain, route);
            double expectedCost = Math.sqrt(13) * (up == SupportDirection.UP ? 1.2 : 1);
            require(Math.abs(route.cost() - expectedCost) < 1.0E-5, "Actual 3D smoothed cost: " + up + " " + route.cost());
        }
        for (SupportDirection up : SupportDirection.values()) {
            AABB body = SupportGeometry.box(new Point(1.001, 2.5, 3.5), up, .6, 1.8, 1.1);
            AABB touching = body.move(up.x * 0.001, up.y * 0.001, up.z * 0.001);
            require(CombatTactics.distance(body, touching) < 0.002,
                "Melee gap uses final AABBs in every attachment frame: " + up);
        }
        TerrainSnapshot room = fixture(SupportDirection.UP, p -> p.y() < 0 || p.x() < 0 || p.y() >= 7);
        GridPos floor = new GridPos(0,0,2), ceiling = new GridPos(3,6,2);
        PlannedRoute round = plan(room, floor, ceiling, 3);
        require(round != null && round.reached(), "Floor-wall-ceiling route");
        require(round.steps().stream().anyMatch(s -> s.support() == SupportDirection.EAST), "Wall is an actual support plane");
        require(round.steps().stream().anyMatch(s -> s.support() == SupportDirection.DOWN), "Ceiling attachment");
        checkSegments(room, round);
        TerrainSnapshot outerCorner = fixture(SupportDirection.EAST, p -> p.x() < 3 && p.z() < 3);
        PlannedRoute corner = plan(outerCorner, new GridPos(3,5,1), new GridPos(2,7,3), 3);
        require(corner != null && corner.reached() && corner.steps().stream().anyMatch(s -> s.support() == SupportDirection.SOUTH),
            "Outside wall corner handover");
        checkSegments(outerCorner, corner);
        TerrainSnapshot reverseRoom = fixture(SupportDirection.DOWN, p -> p.y() < 0 || p.x() < 0 || p.y() >= 7);
        PlannedRoute reverse = plan(reverseRoom, ceiling, floor, 3);
        require(reverse != null && reverse.reached(), "Ceiling-wall-floor route"); checkSegments(reverseRoom, reverse);
        TerrainSnapshot lane = fixture(SupportDirection.UP, p -> p.y() < 0 || p.x() < 0);
        for (int pref = 1; pref <= 4; pref++) {
            PlannedRoute route = plan(lane, floor, floor.offset(0,0,9), pref);
            require(route != null && route.reached(), "Four preferences reach: " + pref);
            boolean wall = route.steps().stream().anyMatch(s -> s.support() != SupportDirection.UP);
            require(wall == (pref == 4), "Short lane preference and entry/exit cost: " + pref);
            checkSegments(lane, route);
        }
        TerrainSnapshot voids = fixture(SupportDirection.EAST, p -> p.x() < 0 && (p.y() < 2 || p.y() > 5));
        PlannedRoute gap = plan(voids, new GridPos(0,0,2), new GridPos(0,7,2), 3);
        require(gap == null || !gap.reached(), "No unsupported flying across missing wall");
        for (double[] size : new double[][]{{6.38,1.2,6.38},{5,1,2.4}})
            for (SupportDirection from : SupportDirection.values()) for (SupportDirection to : SupportDirection.values()) {
                if (from.dot(to) != 0) continue;
                TerrainSnapshot rectangular = fixture(from, p -> (p.x()+.5-3)*from.x+(p.y()+.5-3)*from.y+(p.z()+.5-3)*from.z < 0
                    || (p.x()+.5-3)*to.x+(p.y()+.5-3)*to.y+(p.z()+.5-3)*to.z < 0, size[0],size[1],size[2]);
                double a = SupportGeometry.turnClearance(from,to,size[0],size[1],size[2]);
                double b = SupportGeometry.turnClearance(to,from,size[0],size[1],size[2]);
                Point entry = new Point(3+from.x*.001+to.x*(a+.001),3+from.y*.001+to.y*(a+.001),3+from.z*.001+to.z*(a+.001));
                Point exit = new Point(3+to.x*.001+from.x*(b+.001),3+to.y*.001+from.y*(b+.001),3+to.z*.001+from.z*(b+.001));
                require(rectangular.surfaces().turn(entry,from,exit,to) != null, "Wide rectangular inner corner: "+from+" -> "+to);
                require(rectangular.surfaces().turn(exit,to,entry,from) != null, "Wide rectangular reverse corner: "+to+" -> "+from);
            }
        Thread.currentThread().interrupt();
        require(plan(room, floor, ceiling, 3) == null, "Surface search cancellation"); Thread.interrupted();
        System.out.println("Surface checks passed: six frames/rectangular dimensions, wide inner/reverse corners, floor-wall-ceiling/reverse, four preferences, 3D costs, support/collision sweeps, gaps and cancellation");
    }
    private static void checkSegments(TerrainSnapshot terrain, PlannedRoute route) {
        var world = terrain.surfaces();
        for (int i = 0; i < route.steps().size(); i++) {
            var s = route.steps().get(i);
            require(world.valid(s.foot(), s.support()), "Valid attachment: " + s);
            if (i == 0) continue;
            var a = route.steps().get(i-1);
            if (a.support() == s.support()) require(world.line(a.foot(), s.foot(), s.support()), "Continuous support/collision");
            else {
                AABB before = world.box(a.foot(), a.support()), after = world.box(s.foot(), s.support());
                require(before.getCenter().distanceTo(after.getCenter()) < .03 || a.foot().distance(s.foot()) < .03, "Connected frame handover");
            }
        }
    }
    private static PlannedRoute plan(TerrainSnapshot terrain, GridPos start, GridPos goal, int preference) {
        return new RoutePlanner(terrain, new RoutePlanner.Settings(2,50,50,0,0,1800,preference), Set.of()).search(start,goal,0);
    }
    private static GridPos cell(Point p) { return new GridPos((int)Math.floor(p.x()), (int)Math.floor(p.y()), (int)Math.floor(p.z())); }
    private static TerrainSnapshot fixture(SupportDirection up, Predicate<GridPos> solid) {
        return fixture(up,solid,.6,1.8,1.1);
    }
    private static TerrainSnapshot fixture(SupportDirection up, Predicate<GridPos> solid, double width, double height, double depth) {
        byte[] flags = new byte[SIZE*SIZE*SIZE];
        Map<GridPos, SurfaceSnapshot.Cell> cells = new HashMap<>();
        for (int y=0;y<SIZE;y++) for(int z=0;z<SIZE;z++) for(int x=0;x<SIZE;x++) {
            GridPos p = new GridPos(x+MIN,y+MIN,z+MIN); boolean full = solid.test(p);
            flags[(y*SIZE+z)*SIZE+x] = (byte)(full ? SOLID : TerrainSnapshot.BODY);
            cells.put(p, new SurfaceSnapshot.Cell(full ? List.of(new AABB(p.x(),p.y(),p.z(),p.x()+1,p.y()+1,p.z()+1)) : List.of(), full?63:0));
        }
        TerrainSnapshot terrain = new TerrainSnapshot(new GridPos(MIN,MIN,MIN), SIZE,SIZE,SIZE, false, flags,width,height,depth,null,null);
        terrain.setSurfaces(new SurfaceSnapshot(cells,width,height,depth,up)); return terrain;
    }
    private static void require(boolean value, String message) { if(!value)throw new AssertionError(message); }
}
