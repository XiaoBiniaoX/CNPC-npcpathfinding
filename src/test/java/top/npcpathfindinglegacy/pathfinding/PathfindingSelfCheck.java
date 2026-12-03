package top.npcpathfindinglegacy.pathfinding;

import java.util.Arrays;
import java.util.Set;
import top.npcpathfindinglegacy.pathfinding.PlannedRoute.Action;
import top.npcpathfindinglegacy.pathfinding.PlannedRoute.Edge;

/** Small deterministic checks that run without starting Minecraft or loading a world. */
public final class PathfindingSelfCheck {
    private static final int SOLID = TerrainSnapshot.SUPPORT | TerrainSnapshot.WALL_NORTH
        | TerrainSnapshot.WALL_SOUTH | TerrainSnapshot.WALL_WEST | TerrainSnapshot.WALL_EAST;
    private static final RoutePlanner.Settings LEGACY = new RoutePlanner.Settings(1, 50, 50, 4, 8, 5000);
    private static final RoutePlanner.Settings WALL = new RoutePlanner.Settings(2, 50, 50, 4, 8, 5000);
    private static final RoutePlanner.Settings OPTIMAL = new RoutePlanner.Settings(3, 50, 50, 4, 8, 5000);
    private static final RoutePlanner.Settings COMBAT = new RoutePlanner.Settings(4, 50, 50, 4, 8, 5000);

    public static void main(String[] args) throws java.io.IOException {
        top.npcpathfindinglegacy.attachment.AttachmentMixinSelfCheck.run();
        top.npcpathfindinglegacy.attachment.AttachmentSelfCheck.run();
        top.npcpathfindinglegacy.traffic.TrafficSelfCheck.run();
        DefaultPathfindingSelfCheck.run();
        MajorUpdateSelfCheck.run();
        WallRouteSelfCheck.run();
        SurfaceRouteSelfCheck.run();
        double meleeRangeSquared = MeleeAttackReach.maximumDistanceSquared(1, 0.6, 0.7);
        require(Math.abs(meleeRangeSquared - 2.14) < 1.0E-6
            && Math.abs(MeleeAttackReach.maximumDistanceSquared(2, 0.6, 0.7) - 4.7) < 1.0E-6
            && Math.abs(MeleeAttackReach.noSightDistanceSquared(0.6, 0.7) - 2.14) < 1.0E-6,
            "Melee chase range and close-range no-sight threshold must match this CNPC version's float formula");
        require(Math.abs(MeleeAttackReach.distanceSquared(1, 2, 3, 4, 6, 8) - 50) < 1.0E-9,
            "Melee distance must use attacker coordinates and the target AABB bottom point");
        require(!PathNavigationRules.done(true, true)
            && PathNavigationRules.done(false, true)
            && !PathNavigationRules.done(false, false),
            "Path-wand goals must stay active during deferred routing until the requested navigation is cleared");
        require(!PathNavigationRules.customCombatChase(false, true, false, false, false)
            && !PathNavigationRules.customCombatChase(true, false, true, true, false)
            && !PathNavigationRules.customCombatChase(true, false, true, false, true)
            && PathNavigationRules.customCombatChase(true, true, false, false, false),
            "Combat route holding must not override active tactics or the native no-tactic mode");
        PlannedRoute microRoute = new PlannedRoute(java.util.List.of(
            new PlannedRoute.Step(new GridPos(4, 1, 2), Action.WALK)), new GridPos(4, 1, 2), true, 0);
        require(PathNavigationRules.usableSearchResult(microRoute)
            && !PathNavigationRules.usableSearchResult(new PlannedRoute(microRoute.steps(), microRoute.target(), false, 0)),
            "Only a reached single-node search result may represent a final micro-adjustment");
        var waypoint = PathNavigationRules.waypointBlock(4.5, 1, 2.5);
        require(waypoint.equals(new net.minecraft.core.BlockPos(4, 1, 2))
            && MeleeAttackReach.distanceSquared(4.5, 1, 2.5, 4, 1, 2) < 3,
            "CNPC integer path points must navigate to their block centers and satisfy its original success radius");
        require(!PathNavigationRules.nodeReached(4.2, 1, 2.5, 4.5, 1, 2.5, 0.01, 0.1)
            && PathNavigationRules.nodeReached(4.59, 1.09, 2.5, 4.5, 1, 2.5, 0.01, 0.1),
            "Strict final following must not skip the centered path-wand waypoint");
        require(PathNavigationRules.waitAfterKnockbackDetach(true, false, false)
            && !PathNavigationRules.waitAfterKnockbackDetach(true, true, false)
            && !PathNavigationRules.waitAfterKnockbackDetach(true, false, true)
            && !PathNavigationRules.waitAfterKnockbackDetach(false, false, false),
            "A knockback-detached NPC must defer route capture until landing, but not when supported or swimming");
        for (int tendency = 0; tendency <= 100; tendency++) {
            for (int rise = 0; rise <= 1; rise++) {
                double velocity = JumpTrajectoryPlanner.parkourVelocity(tendency, rise);
                require(JumpTrajectoryPlanner.apexHeight(velocity) < 2,
                    "Actual legacy jump apex must stay below two blocks at every tendency");
                int flight = JumpTrajectoryPlanner.estimateFlightTicks(0, velocity, rise);
                double y = 0, motion = velocity;
                for (int tick = 1; tick <= flight; tick++) {
                    y += motion;
                    if (tick < flight) require(y > rise || motion > 0,
                        "Flight time must include the actual descending landing tick");
                    motion = (motion - 0.08) * 0.98;
                }
                require(y <= rise && motion < 0, "Flight must end when descending through the platform surface");
            }
        }
        ParkourRecovery recovery = new ParkourRecovery();
        GridPos takeoff = new GridPos(0, 3, 0), player = new GridPos(6, 3, 0);
        recovery.failed(takeoff);
        require(recovery.target(player).equals(takeoff), "Failed parkour must return to takeoff first");
        GridPos movedPlayer = player.offset(2, 0, 0);
        recovery.failed(new GridPos(2, 1, 0));
        require(recovery.target(movedPlayer).equals(takeoff), "Chase updates and return failures must keep the takeoff target");
        recovery.returned();
        require(recovery.target(movedPlayer).equals(movedPlayer), "After returning, resume the latest chase target");
        Fixture ledge = new Fixture(8, 9, 1);
        ledge.floor();
        PlannedRoute alreadyAtGoal = plan(ledge, LEGACY, new GridPos(2, 1, 0), new GridPos(2, 1, 0), Set.of());
        require(alreadyAtGoal != null && alreadyAtGoal.reached() && alreadyAtGoal.steps().size() == 1,
            "A successful start-equals-goal search must retain its single final micro-adjustment point");
        for (int x = 1; x < 8; x++) { ledge.set(x, 1, 0, SOLID); ledge.set(x, 2, 0, SOLID); }
        GridPos start = new GridPos(0, 1, 0), goal = new GridPos(4, 3, 0);
        PlannedRoute old = plan(ledge, LEGACY, start, goal, Set.of());
        require(old == null || !old.reached(), "Legacy must not climb a two-block ledge");
        PlannedRoute climb = plan(ledge, WALL, start, goal, Set.of());
        require(climb != null && climb.reached(), "Wall mode must reach a ledge without ladders");
        require(climb.steps().stream().anyMatch(s -> s.action() == Action.WALL), "Wall climbing must be represented");
        require(climb.steps().stream().noneMatch(s -> s.action() == Action.PARKOUR),
            "Wall mode must not generate parkour transitions");
        PlannedRoute onWall = plan(ledge, WALL, new GridPos(0, 2, 0), goal, Set.of());
        require(onWall != null && onWall.reached() && onWall.steps().get(0).action() == Action.WALL,
            "Replanning from mid-wall must keep the initial attachment");

        Fixture platforms = new Fixture(8, 9, 1);
        for (int x : new int[]{0, 3, 6}) platforms.set(x, 0, 0, SOLID);
        GridPos finish = new GridPos(6, 1, 0);
        PlannedRoute parkour = plan(platforms, LEGACY, start, finish, Set.of());
        require(parkour != null && parkour.reached(), "Legacy must preserve chained parkour");
        require(parkour.steps().stream().anyMatch(s -> s.action() == Action.PARKOUR), "Gaps must be jumped");
        PlannedRoute retry = plan(platforms, LEGACY, start, finish, Set.of(new Edge(start, new GridPos(3, 1, 0))));
        require(retry != null && retry.reached(), "A failed jump must remain retryable when it is the only route");
        PlannedRoute noJump = plan(platforms, WALL, start, finish, Set.of());
        require(noJump == null || !noJump.reached(), "Wall mode must not cross an unsupported gap");
        PlannedRoute noParkour = plan(platforms, OPTIMAL, start, finish, Set.of());
        require(noParkour == null || !noParkour.reached(), "Optimal ladder mode must not cross a parkour gap");
        PlannedRoute combatParkour = plan(platforms, COMBAT, start, finish, Set.of());
        require(combatParkour != null && combatParkour.reached()
            && combatParkour.steps().stream().anyMatch(s -> s.action() == Action.PARKOUR),
            "Combat mode must chase over reachable gaps using controlled parkour");
        Fixture ascending = new Fixture(10, 10, 7);
        ascending.floor();
        int[][] pads = {{1, 2, 1}, {4, 3, 2}, {7, 4, 4}};
        for (int[] pad : pads) for (int y = 1; y < pad[1]; y++) ascending.set(pad[0], y, pad[2], SOLID);
        GridPos firstPad = new GridPos(1, 2, 1), lastPad = new GridPos(7, 4, 4);
        PlannedRoute raisedParkour = plan(ascending, LEGACY, firstPad, lastPad, Set.of());
        require(raisedParkour != null && raisedParkour.reached(),
            "Legacy must chase onto offset, successively higher platforms above a lower floor");
        require(raisedParkour.steps().stream().filter(s -> s.action() == Action.PARKOUR).count() >= 2,
            "Ascending offset platforms must be connected with controlled jumps");
        PlannedRoute raisedOptimal = plan(ascending, OPTIMAL, firstPad, lastPad, Set.of());
        require(raisedOptimal == null || !raisedOptimal.reached(), "Offset parkour stays exclusive to legacy mode");
        Fixture ladders = new Fixture(5, 9, 1);
        ladders.floor();
        for (int x = 1; x < 5; x++) for (int y = 1; y <= 4; y++) ladders.set(x, y, 0, SOLID);
        for (int y = 1; y <= 4; y++) ladders.set(0, y, 0, TerrainSnapshot.BODY | TerrainSnapshot.LADDER);
        PlannedRoute ladderRoute = plan(ladders, OPTIMAL, start, new GridPos(4, 5, 0), Set.of());
        require(ladderRoute != null && ladderRoute.reached()
            && ladderRoute.steps().stream().anyMatch(s -> s.action() == Action.LADDER), "Optimal mode must climb ladders");
        require(ladderRoute.steps().stream().noneMatch(s -> s.action() == Action.PARKOUR || s.action() == Action.WALL),
            "Optimal ladder mode must not generate parkour or wall climbing");
        PlannedRoute combatLadder = plan(ladders, COMBAT, start, new GridPos(4, 5, 0), Set.of());
        require(combatLadder != null && combatLadder.reached()
            && combatLadder.steps().stream().anyMatch(s -> s.action() == Action.LADDER),
            "Combat mode must retain ladder routes");
        for (int mode = 1; mode <= 7; mode++) {
            RoutePlanner.Settings settings = new RoutePlanner.Settings(mode, 50, 50, 4, 8, 5000);
            PlannedRoute route = plan(ladders, settings, start, new GridPos(4, 5, 0), Set.of());
            require(route != null && route.reached(), "Every enhanced mode must route up the ladder/wall fixture: " + mode);
            int currentMode = mode;
            require(route.steps().stream().anyMatch(step -> step.action() == Action.LADDER
                || currentMode == 2 && step.action() == Action.WALL),
                "Mode " + mode + " must use its supported climbing transition");
        }
        require(TerrainSnapshot.hasSupportTop(0.0625),
            "A low collision top such as carpet or a pressure plate must count as support");
        require(!TerrainSnapshot.hasSupportTop(1.5),
            "A fence must not be treated as a floor");

        Fixture fence = new Fixture(9, 8, 5);
        fence.floor();
        fence.set(4, 1, 2, 0); fence.set(4, 2, 2, 0); // Tall fence collision occupies the cell.
        TerrainSnapshot fenceTerrain = fence.freeze();
        GridPos fenceStart = new GridPos(1, 1, 2), fenceGoal = new GridPos(7, 1, 2);
        for (int mode = 1; mode <= 7; mode++) {
            PlannedRoute route = new RoutePlanner(fenceTerrain,
                new RoutePlanner.Settings(mode, 50, 50, 4, 8, 5000), Set.of()).search(fenceStart, fenceGoal, 0);
            require(route != null && route.reached(), "Mode " + mode + " must find a route around a fence");
            require(route.steps().stream().noneMatch(step -> step.position().x() == 4
                && step.position().z() == 2 && step.position().y() == 1),
                "Mode " + mode + " must not route through the fence");
            for (int i = 1; i < route.steps().size(); i++) {
                GridPos from = route.steps().get(i - 1).position(), to = route.steps().get(i).position();
                if (from.y() == to.y() && route.steps().get(i).action() == Action.WALK)
                    require(fenceTerrain.groundLineClear(from, to), "Mode " + mode + " shortcut must keep clearance around the fence");
            }
        }
        Fixture diagonalGap = new Fixture(3, 8, 3);
        diagonalGap.set(0, 0, 0, SOLID); diagonalGap.set(1, 0, 1, SOLID);
        PlannedRoute cornerGap = plan(diagonalGap, WALL, start, new GridPos(1, 1, 1), Set.of());
        require(cornerGap == null || !cornerGap.reached(), "Wall mode must not cut diagonally across a gap");
        PlannedRoute diagonalJump = plan(diagonalGap, LEGACY, start, new GridPos(1, 1, 1), Set.of());
        require(diagonalJump != null && diagonalJump.reached()
            && diagonalJump.steps().get(1).action() == Action.PARKOUR,
            "A diagonal gap must launch a controlled jump instead of walking off the edge");
        Fixture sideCollision = new Fixture(4, 6, 3);
        sideCollision.set(2, 1, 1, SOLID);
        TerrainSnapshot body = sideCollision.freeze();
        require(body.jumpBodyClear(1.5, 1, 1.5) && !body.jumpBodyClear(1.8, 1, 1.5),
            "Jump collision must include the body beyond its center cell");

        byte[] narrowZBlocks = new byte[5 * 4 * 5];
        Arrays.fill(narrowZBlocks, (byte)TerrainSnapshot.BODY);
        narrowZBlocks[(1 * 5 + 2) * 5 + 1] = 0;
        TerrainSnapshot longNarrow = new TerrainSnapshot(new GridPos(0, 0, 0), 5, 4, 5,
            2, 1, 0, false, narrowZBlocks, 2.0, 0.6, 1.8, null, null);
        require(longNarrow.bodyClear(new GridPos(1, 1, 1)) && longNarrow.jumpBodyClear(1.5, 1, 1.5),
            "A long, narrow hitbox must not be expanded to a square along Z");
        byte[] wideXBlocks = new byte[5 * 4 * 5];
        Arrays.fill(wideXBlocks, (byte)TerrainSnapshot.BODY);
        wideXBlocks[(1 * 5 + 1) * 5 + 2] = 0;
        TerrainSnapshot wideX = new TerrainSnapshot(new GridPos(0, 0, 0), 5, 4, 5,
            2, 1, 0, false, wideXBlocks, 2.0, 0.6, 1.8, null, null);
        require(!wideX.bodyClear(new GridPos(1, 1, 1)) && !wideX.jumpBodyClear(1.5, 1, 1.5),
            "A long hitbox must retain its actual X-axis clearance requirements");
        byte[] heightBlocks = new byte[5 * 4 * 5];
        Arrays.fill(heightBlocks, (byte)TerrainSnapshot.BODY);
        heightBlocks[(2 * 5 + 1) * 5 + 1] = 0;
        TerrainSnapshot shortBody = new TerrainSnapshot(new GridPos(0, 0, 0), 5, 4, 5,
            1, 0, 0, false, heightBlocks, 0.6, 0.6, 0.8, null, null);
        TerrainSnapshot tallBody = new TerrainSnapshot(new GridPos(0, 0, 0), 5, 4, 5,
            3, 0, 0, false, heightBlocks, 0.6, 0.6, 2.5, null, null);
        require(shortBody.bodyClear(new GridPos(1, 1, 1)) && shortBody.jumpBodyClear(1.5, 1, 1.5)
            && !tallBody.bodyClear(new GridPos(1, 1, 1)) && !tallBody.jumpBodyClear(1.5, 1, 1.5),
            "Short and tall NPC hitboxes must use their actual vertical clearance");

        byte[] wideLadderBlocks = new byte[5 * 5 * 5];
        for (int x = 2; x <= 4; x++) {
            wideLadderBlocks[(0 * 5 + 2) * 5 + x] = (byte)TerrainSnapshot.SUPPORT;
            for (int y = 1; y <= 3; y++) wideLadderBlocks[(y * 5 + 2) * 5 + x] = (byte)TerrainSnapshot.BODY;
        }
        for (int y = 0; y <= 3; y++) wideLadderBlocks[(y * 5 + 2) * 5 + 1]
            = (byte)(TerrainSnapshot.SUPPORT | TerrainSnapshot.WALL_EAST);
        for (int y = 1; y <= 3; y++) wideLadderBlocks[(y * 5 + 2) * 5 + 2]
            = (byte)(TerrainSnapshot.BODY | TerrainSnapshot.LADDER);
        java.util.Map<GridPos, TerrainSnapshot.NodeOffset> ladderOffsets = new java.util.HashMap<>();
        for (int y = 1; y <= 3; y++) ladderOffsets.put(new GridPos(2, y, 2), new TerrainSnapshot.NodeOffset(0.3885, 0));
        TerrainSnapshot wideLadder = new TerrainSnapshot(new GridPos(0, 0, 0), 5, 5, 5,
            false, wideLadderBlocks, 1.4, 0.9, 0.6, null, null, ladderOffsets);
        require(!wideLadder.jumpBodyClear(2.5, 1, 2.5)
            && wideLadder.bodyClear(new GridPos(2, 1, 2))
            && wideLadder.standable(new GridPos(2, 1, 2), true),
            "A model wide along X must clear the backing wall using the open-side ladder anchor");
        PlannedRoute wideLadderRoute = new RoutePlanner(wideLadder, OPTIMAL, Set.of())
            .search(new GridPos(3, 1, 2), new GridPos(2, 3, 2), 0);
        require(wideLadderRoute != null && wideLadderRoute.reached()
            && wideLadderRoute.steps().size() >= 3
            && wideLadderRoute.steps().get(1).action() == Action.WALK
            && wideLadderRoute.steps().stream().anyMatch(step -> step.action() == Action.LADDER),
            "A wide model must enter the ladder from the open side, then climb upward");

        byte[] wideWallBlocks = new byte[5 * 5 * 5];
        for (int x = 2; x <= 4; x++) {
            wideWallBlocks[(0 * 5 + 2) * 5 + x] = (byte)TerrainSnapshot.SUPPORT;
            for (int y = 1; y <= 3; y++) wideWallBlocks[(y * 5 + 2) * 5 + x] = (byte)TerrainSnapshot.BODY;
        }
        for (int y = 0; y <= 3; y++) wideWallBlocks[(y * 5 + 2) * 5 + 1]
            = (byte)(TerrainSnapshot.SUPPORT | TerrainSnapshot.WALL_EAST);
        java.util.Map<GridPos, TerrainSnapshot.NodeOffset> wallOffsets = new java.util.HashMap<>();
        for (int y = 1; y <= 3; y++) wallOffsets.put(new GridPos(2, y, 2), new TerrainSnapshot.NodeOffset(0.201, 0));
        TerrainSnapshot wideWall = new TerrainSnapshot(new GridPos(0, 0, 0), 5, 5, 5,
            false, wideWallBlocks, 1.4, 0.9, 0.6, null, null, wallOffsets);
        require(!wideWall.jumpBodyClear(2.5, 1, 2.5)
            && wideWall.bodyClear(new GridPos(2, 1, 2))
            && wideWall.wallSupported(new GridPos(2, 1, 2))
            && Math.abs(wideWall.point(new GridPos(2, 1, 2)).x() - 2.701) < 1.0E-6,
            "A wide model must clear the wall with its open-side wall anchor");
        PlannedRoute wideWallRoute = new RoutePlanner(wideWall, WALL, Set.of())
            .search(new GridPos(2, 1, 2), new GridPos(2, 3, 2), 0);
        require(wideWallRoute != null && wideWallRoute.reached()
            && wideWallRoute.steps().stream().anyMatch(step -> step.action() == Action.WALL),
            "Explicit wall mode must let a wide non-default model climb a wall");

        Fixture detour = new Fixture(9, 7, 5);
        detour.floor();
        for (int y = 1; y <= 2; y++) detour.set(4, y, 2, SOLID);
        PlannedRoute cheap = plan(detour, WALL, new GridPos(1, 1, 2), new GridPos(7, 1, 2), Set.of());
        require(cheap != null && cheap.reached(), "A ground detour must be reachable");
        require(cheap.steps().stream().noneMatch(s -> s.action() == Action.WALL),
            "A cheaper ground detour must beat climbing the shorter ledge route");

        Fixture combatArena = new Fixture(15, 7, 11);
        combatArena.floor();
        GridPos shooter = new GridPos(1, 1, 5), enemy = new GridPos(11, 1, 5);
        CombatTactics ranged = new CombatTactics(enemy, false, 4, 6);
        Fixture blockedMeleeArena = new Fixture(15, 7, 11);
        blockedMeleeArena.floor();
        blockedMeleeArena.set(9, 2, 5, 0);
        double meleeNoSight = Math.sqrt(MeleeAttackReach.noSightDistanceSquared(0.6, 0.7));
        CombatTactics meleeReach = new CombatTactics(new GridPos(10, 1, 5), false, 0,
            Math.sqrt(MeleeAttackReach.maximumDistanceSquared(2, 0.6, 0.7)), true,
            new TerrainSnapshot.Point(10.5, 1, 5.5), 1, 1, meleeNoSight);
        TerrainSnapshot meleeTerrain = blockedMeleeArena.freeze();
        require(meleeReach.accepts(meleeTerrain, new GridPos(9, 1, 5))
            && !meleeReach.accepts(meleeTerrain, new GridPos(8, 1, 5)),
            "Melee endpoints must bypass sight only inside CNPC's model-width threshold and honor configured reach outside it");
        PlannedRoute approach = new RoutePlanner(combatArena.freeze(), COMBAT, Set.of(), ranged).search(shooter, enemy, 0);
        require(approach != null && approach.reached(), "Ranged combat must find a firing position");
        GridPos firingPosition = approach.steps().get(approach.steps().size() - 1).position();
        require(ranged.accepts(combatArena.freeze(), firingPosition) && !firingPosition.equals(enemy),
            "Ranged route must end inside the firing band rather than on top of the enemy");
        PlannedRoute backoff = new RoutePlanner(combatArena.freeze(), COMBAT, Set.of(), ranged)
            .search(new GridPos(10, 1, 5), enemy, 0);
        require(backoff != null && backoff.reached()
            && ranged.accepts(combatArena.freeze(), backoff.steps().get(backoff.steps().size() - 1).position()),
            "A ranged NPC inside minimum range must move away to regain firing distance");
        for (int y = 1; y <= 3; y++) for (int z = 4; z <= 6; z++) combatArena.set(8, y, z, SOLID);
        PlannedRoute flank = new RoutePlanner(combatArena.freeze(), COMBAT, Set.of(), ranged).search(shooter, enemy, 0);
        require(flank != null && flank.reached()
            && ranged.accepts(combatArena.freeze(), flank.steps().get(flank.steps().size() - 1).position()),
            "A ranged NPC must flank an opaque obstacle to regain line of sight");
        GridPos escapeStart = new GridPos(6, 1, 5), escapeGoal = new GridPos(13, 1, 5);
        CombatTactics retreat = new CombatTactics(new GridPos(3, 1, 5), true, 0, 0);
        PlannedRoute escape = new RoutePlanner(combatArena.freeze(), COMBAT, Set.of(), retreat).search(escapeStart, escapeGoal, 0);
        require(escape != null && escape.reached()
            && escape.steps().get(escape.steps().size() - 1).position().equals(escapeGoal),
            "Retreat must follow the supplied escape destination rather than chase its threat");
        require(retreat.proximityCost(new GridPos(4, 1, 5)) > retreat.proximityCost(escapeGoal),
            "Escape routing must penalize movement close to the threat");
        PlannedRoute ordinary = plan(combatArena, COMBAT, shooter, escapeGoal, Set.of());
        require(ordinary != null && ordinary.reached(), "No combat context must retain ordinary script/patrol navigation");

        Fixture corridor = new Fixture(8, 7, 1);
        corridor.floor();
        corridor.set(4, 1, 0, 0); // unknown, hazardous or unloaded
        PlannedRoute blocked = plan(corridor, WALL, start, finish, Set.of());
        require(blocked == null || !blocked.reached(), "Unknown blocks must never be traversed");
        byte[] mutable = corridor.blocks.clone();
        TerrainSnapshot frozen = new TerrainSnapshot(new GridPos(0, 0, 0), 8, 7, 1, 2, 0, false, mutable);
        Arrays.fill(mutable, (byte) TerrainSnapshot.BODY);
        require(!frozen.bodyClear(new GridPos(4, 1, 0)), "Snapshot must not share mutable block storage");
        Thread.currentThread().interrupt();
        require(new RoutePlanner(frozen, WALL, Set.of()).search(start, finish, 0) == null,
            "Canceled work must stop searching");
        Thread.interrupted();
        System.out.println("Pathfinding checks passed: combat parkour/ladders, ranged approach/backoff/flanking, retreat, ordinary navigation, legacy modes, collision, cancellation");
    }

    private static PlannedRoute plan(Fixture fixture, RoutePlanner.Settings settings,
                                     GridPos start, GridPos goal, Set<Edge> failures) {
        return new RoutePlanner(fixture.freeze(), settings, failures).search(start, goal, 0);
    }

    private static void require(boolean valid, String message) {
        if (!valid) throw new AssertionError(message);
    }

    private static final class Fixture {
        final int x, y, z;
        final byte[] blocks;
        Fixture(int x, int y, int z) {
            this.x = x; this.y = y; this.z = z;
            blocks = new byte[x * y * z];
            Arrays.fill(blocks, (byte) TerrainSnapshot.BODY);
        }
        void set(int px, int py, int pz, int flags) { blocks[(py * z + pz) * x + px] = (byte) flags; }
        void floor() { for (int px = 0; px < x; px++) for (int pz = 0; pz < z; pz++) set(px, 0, pz, SOLID); }
        TerrainSnapshot freeze() { return new TerrainSnapshot(new GridPos(0, 0, 0), x, y, z, 2, 0, false, blocks); }
    }
}
