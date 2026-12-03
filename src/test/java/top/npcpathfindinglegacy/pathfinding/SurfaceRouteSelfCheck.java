package top.npcpathfindinglegacy.pathfinding;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.world.phys.AABB;
import top.npcpathfindinglegacy.attachment.SupportDirection;
import top.npcpathfindinglegacy.attachment.SupportGeometry;
import top.npcpathfindinglegacy.attachment.SurfaceSnapshot;
import top.npcpathfindinglegacy.pathfinding.PlannedRoute.Action;
import top.npcpathfindinglegacy.pathfinding.TerrainSnapshot.Point;

/** Exercises the production mode-2 entry with the frozen shapes supplied by TerrainSampler. */
final class SurfaceRouteSelfCheck {
    private static final int MIN = -6, SIZE = 20;
    private static final int SOLID = TerrainSnapshot.SUPPORT | TerrainSnapshot.WALL_NORTH | TerrainSnapshot.WALL_SOUTH
        | TerrainSnapshot.WALL_EAST | TerrainSnapshot.WALL_WEST;

    static void run() {
        for (SupportDirection up : SupportDirection.values()) {
            TerrainSnapshot terrain = fixture(up, p -> (p.x() + .5) * up.x + (p.y() + .5) * up.y + (p.z() + .5) * up.z < 0);
            GridPos start = cell(up.toWorld(.5, .5, .5)), goal = cell(up.toWorld(3.5, .5, 2.5));
            PlannedRoute route = plan(terrain, start, goal, 3);
            require(route != null && route.reached(), "Six-face production route: " + up);
            require(route.steps().stream().allMatch(s -> s.support() == up), "Stay on the selected support: " + up);
            checkSegments(terrain, route);
            require(Math.abs(route.cost() - Math.sqrt(13) * (up == SupportDirection.UP ? 1.2 : 1)) < 1.0E-5,
                "Actual 3D smoothed cost: " + up);
        }

        // No knockback or pre-existing wall frame: the task starts upright, away from the wall.
        TerrainSnapshot room = fixture(SupportDirection.UP, p -> p.y() < 0 || p.x() < 0 || p.y() >= 7);
        GridPos floor = new GridPos(3, 0, 2), ceiling = new GridPos(3, 6, 2);
        PlannedRoute round = plan(room, floor, ceiling, 3);
        require(round != null && round.reached(), "Proactive floor-wall-ceiling route from an upright start");
        require(round.steps().get(0).support() == SupportDirection.UP, "Start on the floor without a hit impulse");
        require(round.steps().stream().anyMatch(s -> s.support() == SupportDirection.EAST), "Plan the wall entry before movement");
        require(round.steps().stream().anyMatch(s -> s.support() == SupportDirection.DOWN), "Plan ceiling attachment");
        checkSegments(room, round);

        TerrainSnapshot platform = fixture(SupportDirection.UP, p -> p.y() < 0 || p.x() < 0 && p.y() < 5);
        PlannedRoute climb = plan(platform, floor, new GridPos(-2, 5, 2), 3);
        require(climb != null && climb.reached(), "Proactively approach a wall, climb and exit onto its top");
        require(climb.steps().stream().anyMatch(s -> s.support() == SupportDirection.EAST)
            && climb.steps().get(climb.steps().size() - 1).support() == SupportDirection.UP,
            "Wall ascent must return to upright on the top platform");
        checkSegments(platform, climb);

        TerrainSnapshot reverseRoom = fixture(SupportDirection.DOWN, p -> p.y() < 0 || p.x() < 0 || p.y() >= 7);
        PlannedRoute reverse = plan(reverseRoom, ceiling, floor, 3);
        require(reverse != null && reverse.reached(), "Ceiling-wall-floor route");
        checkSegments(reverseRoom, reverse);
        TerrainSnapshot outer = fixture(SupportDirection.EAST, p -> p.x() < 3 && p.z() < 3);
        PlannedRoute corner = plan(outer, new GridPos(3, 5, 1), new GridPos(2, 7, 3), 3);
        require(corner != null && corner.reached() && corner.steps().stream().anyMatch(s -> s.support() == SupportDirection.SOUTH),
            "Outside wall corner handover");
        checkSegments(outer, corner);

        TerrainSnapshot lane = fixture(SupportDirection.UP, p -> p.y() < 0 || p.x() < 0);
        for (int preference = 1; preference <= 4; preference++) {
            GridPos start = new GridPos(0, 0, 2);
            PlannedRoute route = plan(lane, start, start.offset(0, 0, 9), preference);
            require(route != null && route.reached(), "Four preferences reach: " + preference);
            boolean wall = route.steps().stream().anyMatch(s -> s.support() != SupportDirection.UP);
            require(wall == (preference == 4), "Preference includes entry/exit cost and actual wall travel: " + preference);
            checkSegments(lane, route);
        }
        TerrainSnapshot floorOnly = fixture(SupportDirection.UP, p -> p.y() < 0);
        PlannedRoute fallback = plan(floorOnly, floor, floor.offset(5, 0, 0), 4);
        require(fallback != null && fallback.reached() && fallback.steps().stream().allMatch(s -> s.support() == SupportDirection.UP),
            "Wall preference still falls back to a reachable floor route");

        TerrainSnapshot ladder = fixture(SupportDirection.UP, p -> p.y() < 0 || p.x() < 0, .6, 1.8, 1.1,
            p -> p.x() == 0 && p.z() == 2 && p.y() >= 0 && p.y() <= 5);
        PlannedRoute ladderRoute = plan(ladder, new GridPos(0, 0, 2), new GridPos(0, 4, 2), 1);
        require(ladderRoute != null && ladderRoute.reached()
            && ladderRoute.steps().stream().anyMatch(s -> s.action() == Action.LADDER), "Surface search retains native ladder neighbors");
        require(ladderRoute.steps().stream().allMatch(s -> s.support() == SupportDirection.UP && s.foot() != null),
            "Ladder route retains upright explicit feet for the shared controller");

        TerrainSnapshot gapWorld = fixture(SupportDirection.EAST, p -> p.x() < 0 && (p.y() < 2 || p.y() > 5));
        PlannedRoute gap = plan(gapWorld, new GridPos(0, 0, 2), new GridPos(0, 7, 2), 3);
        require(gap == null || !gap.reached(), "No flying across missing wall support");
        for (double[] size : new double[][]{{6.38, 1.2, 6.38}, {5, 1, 2.4}})
            for (SupportDirection from : SupportDirection.values()) for (SupportDirection to : SupportDirection.values()) {
                if (from.dot(to) != 0) continue;
                TerrainSnapshot rectangular = fixture(from,
                    p -> (p.x() + .5 - 3) * from.x + (p.y() + .5 - 3) * from.y + (p.z() + .5 - 3) * from.z < 0
                        || (p.x() + .5 - 3) * to.x + (p.y() + .5 - 3) * to.y + (p.z() + .5 - 3) * to.z < 0,
                    size[0], size[1], size[2]);
                double a = SupportGeometry.turnClearance(from, to, size[0], size[1], size[2]);
                double b = SupportGeometry.turnClearance(to, from, size[0], size[1], size[2]);
                Point entry = new Point(3 + from.x * .001 + to.x * (a + .001),
                    3 + from.y * .001 + to.y * (a + .001), 3 + from.z * .001 + to.z * (a + .001));
                Point exit = new Point(3 + to.x * .001 + from.x * (b + .001),
                    3 + to.y * .001 + from.y * (b + .001), 3 + to.z * .001 + from.z * (b + .001));
                require(rectangular.surfaces().turn(entry, from, exit, to) != null, "Wide rectangular turn: " + from + " -> " + to);
                require(rectangular.surfaces().turn(exit, to, entry, from) != null, "Reverse rectangular turn: " + to + " -> " + from);
            }

        Point target = new Point(1.25, 5, 2.5);
        CombatTactics combat = new CombatTactics(new GridPos(1, 5, 2), false, 0, 1.6, false,
            target, new Point(target.x(), target.y() + 1.5, target.z()), 1.5, 1.5, 0);
        PlannedRoute attack = new RoutePlanner(lane, new RoutePlanner.Settings(2, 50, 50, 0, 0, 1800, 3), Set.of(), combat)
            .search(floor, combat.threat(), 0);
        require(attack != null && attack.reached(), "An elevated entity target must proactively select a wall attack position");
        var end = attack.steps().get(attack.steps().size() - 1);
        require(end.support() != SupportDirection.UP && combat.acceptsDistance(end.foot().distance(target)),
            "Attack endpoint must use the actual wall foot position and this CNPC version's distance rule");
        checkSegments(lane, attack);

        Thread.currentThread().interrupt();
        require(plan(room, floor, ceiling, 3) == null, "Surface cancellation");
        Thread.interrupted();
        System.out.println("Surface checks passed: proactive floor-wall/top/ceiling and entity chase, six frames, corners, rectangular sizes, four preferences/fallback, ladders, real 3D costs, support/collision and cancellation");
    }

    private static void checkSegments(TerrainSnapshot terrain, PlannedRoute route) {
        var world = terrain.surfaces();
        for (int i = 0; i < route.steps().size(); i++) {
            var step = route.steps().get(i);
            require(step.support() != null && step.foot() != null && world.valid(step.foot(), step.support()), "Valid explicit support and foot: " + step);
            if (i == 0) continue;
            var previous = route.steps().get(i - 1);
            if (previous.support() == step.support()) require(world.line(previous.foot(), step.foot(), step.support()), "Continuous collision and support");
            else {
                AABB before = world.box(previous.foot(), previous.support()), after = world.box(step.foot(), step.support());
                boolean connected = before.getCenter().distanceTo(after.getCenter()) < .03 || previous.foot().distance(step.foot()) < .03;
                require(connected && previous.support().dot(step.support()) == 0, "Connected frame handover");
            }
        }
    }

    private static PlannedRoute plan(TerrainSnapshot terrain, GridPos start, GridPos goal, int preference) {
        return new RoutePlanner(terrain, new RoutePlanner.Settings(2, 50, 50, 0, 0, 1800, preference), Set.of()).search(start, goal, 0);
    }
    private static GridPos cell(SupportDirection.Point p) { return new GridPos((int)Math.floor(p.x()), (int)Math.floor(p.y()), (int)Math.floor(p.z())); }
    private static TerrainSnapshot fixture(SupportDirection up, Predicate<GridPos> solid) { return fixture(up, solid, .6, 1.8, 1.1); }
    private static TerrainSnapshot fixture(SupportDirection up, Predicate<GridPos> solid, double width, double height, double depth) {
        return fixture(up, solid, width, height, depth, p -> false);
    }
    private static TerrainSnapshot fixture(SupportDirection up, Predicate<GridPos> solid, double width, double height, double depth,
                                          Predicate<GridPos> ladder) {
        byte[] flags = new byte[SIZE * SIZE * SIZE];
        Map<GridPos, SurfaceSnapshot.Cell> cells = new HashMap<>();
        for (int y = 0; y < SIZE; y++) for (int z = 0; z < SIZE; z++) for (int x = 0; x < SIZE; x++) {
            GridPos p = new GridPos(x + MIN, y + MIN, z + MIN);
            boolean full = solid.test(p);
            flags[(y * SIZE + z) * SIZE + x] = (byte)(full ? SOLID : TerrainSnapshot.BODY | (ladder.test(p) ? TerrainSnapshot.LADDER : 0));
            cells.put(p, new SurfaceSnapshot.Cell(full ? List.of(new AABB(p.x(), p.y(), p.z(), p.x() + 1, p.y() + 1, p.z() + 1)) : List.of(), full ? 63 : 0));
        }
        TerrainSnapshot terrain = new TerrainSnapshot(new GridPos(MIN, MIN, MIN), SIZE, SIZE, SIZE, false, flags,
            width, height, depth, null, null, Map.of());
        terrain.setSurfaces(new SurfaceSnapshot(cells, width, height, depth, up));
        return terrain;
    }
    private static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }
}
