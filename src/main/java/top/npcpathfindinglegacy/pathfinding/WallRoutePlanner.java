package top.npcpathfindinglegacy.pathfinding;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import top.npcpathfindinglegacy.pathfinding.PlannedRoute.Action;
import top.npcpathfindinglegacy.pathfinding.PlannedRoute.Edge;
import top.npcpathfindinglegacy.pathfinding.PlannedRoute.Step;

/** Numeric-only multimodal search. Movement state makes entry/exit costs part of the search. */
final class WallRoutePlanner {
    static final double TRANSITION_COST = 2.0;
    private record State(GridPos pos, Action movement, int used) {}
    private record Node(State state, Node parent, Action action, double cost, double estimate) {}
    private final TerrainSnapshot terrain;
    private final RoutePlanner.Settings settings;
    private final Set<Edge> failures;
    private final CombatTactics combat;
    private final int seed;
    private final RoutePlanner ground;
    private final Map<GridPos, List<RoutePlanner.Move>> neighbors = new HashMap<>();

    WallRoutePlanner(TerrainSnapshot terrain, RoutePlanner.Settings settings, Set<Edge> failures, CombatTactics combat, int seed) {
        this.terrain = terrain; this.settings = settings; this.failures = failures; this.combat = combat; this.seed = seed;
        ground = new RoutePlanner(terrain, new RoutePlanner.Settings(3, 50, 50, 0, settings.maxDrop(), settings.maxNodes()), Set.of());
    }

    PlannedRoute search(GridPos requestedStart, GridPos goal, int accuracy) {
        if (terrain.surfaces() != null)
            return new top.npcpathfindinglegacy.attachment.SurfacePlanner(terrain, settings, failures, combat, seed,
                pos -> ground.movesFrom(pos).stream().map(move -> new Step(move.to(), move.action())).toList())
                .search(requestedStart, goal, accuracy);
        GridPos start = requestedStart;
        if (!occupiable(start)) {
            start = null;
            for (int d = 1; d <= 3 && start == null; d++) {
                if (occupiable(requestedStart.offset(0, -d, 0))) start = requestedStart.offset(0, -d, 0);
                else if (d == 1 && occupiable(requestedStart.above())) start = requestedStart.above();
            }
        }
        if (start == null) return null;
        // Each candidate has its own bounded search; strict preferences cannot lose their
        // preferred route just because another movement type consumed the node budget.
        PlannedRoute wallRoute = null, mixedRoute = null;
        if (settings.wallPreference() == 4) {
            wallRoute = search(start, goal, accuracy, 4, true);
            mixedRoute = search(start, goal, accuracy, 7, true);
            if (wallRoute != null && wallRoute.reached() || mixedRoute != null && mixedRoute.reached())
                return wallRoute == null || !wallRoute.reached() ? mixedRoute
                    : mixedRoute == null || !mixedRoute.reached() || wallRoute.cost() <= mixedRoute.cost() ? wallRoute : mixedRoute;
        }
        PlannedRoute groundRoute = search(start, goal, accuracy, 1, false);
        if (settings.wallPreference() == 1 && groundRoute != null && groundRoute.reached()) return groundRoute;
        PlannedRoute[] candidates = {groundRoute, search(start, goal, accuracy, 3, false),
            settings.wallPreference() == 4 ? wallRoute : search(start, goal, accuracy, 4, true),
            settings.wallPreference() == 4 ? mixedRoute : search(start, goal, accuracy, 7, true)};
        PlannedRoute best = null, partial = null;
        int rank = Integer.MAX_VALUE;
        for (int i = 0; i < candidates.length; i++) {
            PlannedRoute candidate = candidates[i];
            if (candidate == null) continue;
            if (!candidate.reached()) {
                if (partial == null || remaining(candidate.steps().get(candidate.steps().size() - 1).position(), goal, accuracy)
                    < remaining(partial.steps().get(partial.steps().size() - 1).position(), goal, accuracy)) partial = candidate;
                continue;
            }
            int preference = settings.wallPreference() == 4 && i < 2 ? 1 : 0;
            if (preference < rank || preference == rank && (best == null || candidate.cost() < best.cost())) {
                best = candidate; rank = preference;
            }
        }
        return best != null ? best : partial;
    }

    private PlannedRoute search(GridPos start, GridPos goal, int accuracy, int allowed, boolean requireWall) {
        Action initial = terrain.standable(start, false) ? Action.WALK : terrain.ladder(start) ? Action.LADDER : Action.WALL;
        if (allowed == 1 && initial != Action.WALK || allowed == 3 && initial == Action.WALL
            || allowed == 4 && !terrain.wallSupported(start)) return null;
        PriorityQueue<Node> open = new PriorityQueue<>(Comparator.comparingDouble(Node::estimate)
            .thenComparingInt(n -> RoutePlanner.tieOrder(n.state.pos, seed)));
        Map<State, Node> known = new HashMap<>();
        Node first = new Node(new State(start, initial, 0), null, initial, 0, remaining(start, goal, accuracy));
        open.add(first); known.put(first.state, first);
        Node partial = first;
        int visited = 0;
        // ponytail: bounded local search; keeps one best label per position/type/history mask.
        while (!open.isEmpty() && visited < settings.maxNodes()) {
            if (Thread.currentThread().isInterrupted()) return null;
            Node current = open.poll();
            if (known.get(current.state) != current) continue;
            visited++;
            GridPos from = current.state.pos;
            if (remaining(from, goal, accuracy) < remaining(partial.state.pos, goal, accuracy)) partial = current;
            if (reached(from, goal, accuracy)) {
                if (!requireWall || (current.state.used & 4) != 0 || current == first)
                    return smooth(reconstruct(current, goal, true));
                continue; // Reaching the task ends it: never climb afterwards just to gain preference.
            }
            for (RoutePlanner.Move move : moves(from)) {
                GridPos to = move.to();
                if (Math.abs(to.y() - start.y()) > 24 || to.manhattan(goal) > start.manhattan(goal) + 32) continue;
                // Do not revisit a coordinate to manufacture a 'wall route' with an up/down loop.
                boolean repeated = false;
                for (Node ancestor = current; ancestor != null; ancestor = ancestor.parent)
                    if (ancestor.state.pos.equals(to)) { repeated = true; break; }
                if (repeated) continue;
                Action movement = movement(move.action());
                int type = movement == Action.WALL ? 4 : movement == Action.LADDER ? 2 : 1;
                if ((type & allowed) == 0) continue;
                int used = current.state.used | (type & 4);
                Action rest = terrain.standable(to, false) ? Action.WALK : movement;
                State state = new State(to, rest, used);
                double cost = current.cost + terrain.point(from).distance(terrain.point(to)) * weight(movement)
                    + (movement == current.state.movement ? 0 : TRANSITION_COST)
                    + (movement == rest ? 0 : TRANSITION_COST)
                    + (failures.contains(new Edge(from, to)) ? 12 : 0);
                Node previous = known.get(state);
                if (previous != null && previous.cost <= cost + 1.0E-6) continue;
                Node next = new Node(state, current, move.action(), cost, cost + remaining(to, goal, accuracy));
                known.put(state, next); open.add(next);
            }
        }
        return partial == first || start.manhattan(partial.state.pos) < 2 ? null : smooth(reconstruct(partial, goal, false));
    }

    private List<RoutePlanner.Move> moves(GridPos from) {
        List<RoutePlanner.Move> cached = neighbors.get(from);
        if (cached != null) return cached;
        List<RoutePlanner.Move> result = new ArrayList<>();
        boolean grounded = terrain.standable(from, false);
        if (terrain.standable(from, true)) {
            for (RoutePlanner.Move move : ground.movesFrom(from)) {
                Action action = move.action();
                if (!terrain.standable(move.to(), false) && terrain.ladder(move.to())) action = Action.LADDER;
                result.add(new RoutePlanner.Move(move.to(), action, 0));
            }
        }
        int walls = terrain.wallMask(from);
        boolean attached = terrain.wallSupported(from);
        for (int direction = 0; direction < TerrainSnapshot.HORIZONTAL.length; direction++) {
            int[] d = TerrainSnapshot.HORIZONTAL[direction];
            GridPos side = from.offset(d[0], 0, d[1]);
            if (attached) {
                if (terrain.standable(side, false)) result.add(new RoutePlanner.Move(side, Action.WALK, 0));
                else if (terrain.ladder(side) && terrain.bodyClear(side)) result.add(new RoutePlanner.Move(side, Action.LADDER, 0));
                if ((walls & (1 << direction)) != 0 && terrain.standable(side.above(), false) && terrain.bodyClear(from.above()))
                    result.add(new RoutePlanner.Move(side.above(), Action.WALL, 0));
                for (int dy = -1; dy <= 1; dy++) {
                    GridPos to = side.offset(0, dy, 0);
                    if ((!grounded || !terrain.standable(to, false)) && terrain.wallSupported(to)
                        && terrain.climbLineClear(from, to, false)) result.add(new RoutePlanner.Move(to, Action.WALL, 0));
                }
            }
            if (grounded && terrain.bodyClear(side) && terrain.wallSupported(side.below())
                && (terrain.wallMask(side.below()) & (1 << (direction ^ 1))) != 0)
                result.add(new RoutePlanner.Move(side.below(), Action.WALL, 0));
        }
        if (attached) {
            if (terrain.wallSupported(from.above())) result.add(new RoutePlanner.Move(from.above(), Action.WALL, 0));
            if (terrain.wallSupported(from.below()) || terrain.standable(from.below(), false))
                result.add(new RoutePlanner.Move(from.below(), Action.WALL, 0));
        }
        // Attachment offsets can move the orthogonal clearance probes away from a corner.
        // Even adjacent walking nodes must sweep the actual rectangular body between them.
        result.removeIf(move -> {
            if (move.action() != Action.WALK) return false;
            var a = terrain.point(from); var b = terrain.point(move.to());
            if (Math.abs(a.y() - b.y()) > 1.0E-6) return false; // Steps use their own vertical motion.
            int samples = Math.max(1, (int)Math.ceil(a.distance(b) * 10));
            for (int i = 0; i <= samples; i++) {
                double t = i / (double)samples;
                if (!terrain.jumpBodyClear(a.x() + (b.x() - a.x()) * t, a.y(), a.z() + (b.z() - a.z()) * t)) return true;
            }
            return false;
        });
        neighbors.put(from, result);
        return result;
    }

    private boolean occupiable(GridPos pos) { return terrain.standable(pos, true) || terrain.wallSupported(pos); }
    private boolean reached(GridPos pos, GridPos goal, int accuracy) {
        return combat != null && combat.ranged() ? combat.accepts(terrain, pos) : pos.distanceSquared(goal) <= accuracy * accuracy;
    }
    private double remaining(GridPos pos, GridPos goal, int accuracy) {
        return combat != null && combat.ranged() ? combat.heuristic(pos) : Math.max(0, Math.sqrt(pos.distanceSquared(goal)) - accuracy);
    }
    private static Action movement(Action action) { return action == Action.WALL || action == Action.LADDER ? action : Action.WALK; }
    private double weight(Action action) {
        if (action == Action.LADDER) return 1.1;
        return (settings.wallPreference() <= 2) == (action == Action.WALK) ? 1.0 : 1.2;
    }
    private PlannedRoute reconstruct(Node last, GridPos goal, boolean reached) {
        List<Step> steps = new ArrayList<>();
        for (Node node = last; node != null; node = node.parent) steps.add(new Step(node.state.pos, node.action));
        Collections.reverse(steps);
        return new PlannedRoute(steps, goal, reached, last.cost);
    }

    /** Same post-A* shortcut approach as Theta, extended to continuous attached 3D segments. */
    PlannedRoute smooth(PlannedRoute route) {
        List<Step> original = route.steps(), result = new ArrayList<>();
        int current = 0;
        result.add(original.get(0));
        while (current < original.size() - 1) {
            int farthest = current + 1;
            Action action = original.get(farthest).action();
            if (original.get(current).action() == action) {
                for (int next = current + 2; next < original.size(); next++) {
                    if (original.get(next).action() != action) break;
                    GridPos from = original.get(current).position(), to = original.get(next).position();
                    boolean clear = action == Action.WALK ? terrain.wallGroundLineClear(from, to)
                        : (action == Action.WALL || action == Action.LADDER) && terrain.climbLineClear(from, to, action == Action.LADDER);
                    if (clear) farthest = next;
                }
            }
            result.add(original.get(farthest)); current = farthest;
        }
        double cost = 0;
        Action previous = movement(result.get(0).action());
        for (int i = 1; i < result.size(); i++) {
            Action action = movement(result.get(i).action());
            Action rest = terrain.standable(result.get(i).position(), false) ? Action.WALK : action;
            cost += terrain.point(result.get(i - 1).position()).distance(terrain.point(result.get(i).position())) * weight(action)
                + (previous == action ? 0 : TRANSITION_COST) + (rest == action ? 0 : TRANSITION_COST);
            previous = rest;
        }
        return new PlannedRoute(result, route.target(), route.reached(), cost);
    }
}
