package top.npcpathfindinglegacy.pathfinding;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;
import noppes.npcs.entity.EntityNPCInterface;
import top.npcpathfindinglegacy.NpcPathfindingConfig;
import top.npcpathfindinglegacy.NpcPathfindingLegacy;
import top.npcpathfindinglegacy.attachment.AttachmentState;
import top.npcpathfindinglegacy.attachment.SupportDirection;
import top.npcpathfindinglegacy.pathfinding.PlannedRoute.Action;
import top.npcpathfindinglegacy.pathfinding.PlannedRoute.Edge;
import top.npcpathfindinglegacy.tactics.TacticsRuntime;
import top.npcpathfindinglegacy.traffic.TrafficController;

/** Server-thread coordinator: requests, snapshots, result validation and route following. */
public final class EnhancedPathNavigator extends GroundPathNavigation {
    private final EntityNPCInterface npc;
    private final TerrainSampler terrain;
    private final LegacyMovementController legacyMovement;
    private final WallMovementController wallMovement;
    private final GroundMovementController groundMovement;
    private final ParkourRecovery parkourRecovery = new ParkourRecovery();
    private final Map<Edge, Long> failedEdges = new HashMap<>();
    private boolean wallMode;
    private boolean trafficFallback;
    private int mode = 1;
    private boolean waitingForLanding;
    private BlockPos requestedTarget;
    private Entity chaseEntity;
    private PlannedRoute activeRoute;
    private BlockPos pendingTarget;
    private BlockPos pendingFinalTarget, readyFinalTarget, activeFinalTarget;
    private boolean pendingPrefetch, readyPrefetch;
    private GridPos pendingStart;
    private int pendingAccuracy;
    private int pendingTieSeed;
    private RoutePlanner.Settings pendingSettings;
    private CombatTactics pendingTactics, readyTactics, activeTactics;
    private Set<Edge> pendingFailures;
    private TerrainSampler.Builder snapshot;
    private Future<PlannedRoute> calculation;
    private PlannedRoute readyRoute;
    private long readyTick, workStartedTick;
    private int retryTicks, failedSearches, recoveryTicks;
    private Vec3 recoveryMotion = Vec3.ZERO;
    private double bodyWidth, bodyHeight, bodyDepth;

    public EnhancedPathNavigator(EntityNPCInterface npc, Level level) {
        super(npc, level);
        this.npc = npc;
        terrain = new TerrainSampler(npc, level);
        legacyMovement = new LegacyMovementController(this, npc);
        wallMovement = new WallMovementController(this, npc, terrain);
        groundMovement = new GroundMovementController(this, npc);
        refreshCapabilities();
    }

    public void refreshCapabilities() {
        int newMode = npc.ais instanceof IDataAIPathfinding data ? data.npcpathfindinglegacy$getMode() : 1;
        if (mode != newMode) { stop(); mode = newMode; }
        wallMode = mode == 2;
        setCanFloat(npc.ais != null && npc.ais.canSwim);
        setCanOpenDoors(npc.ais != null && (npc.ais.doorInteract == 0 || npc.ais.doorInteract == 1));
        refreshBodyDimensions();
    }

    private void refreshBodyDimensions() {
        var body = wallMode ? AttachmentState.of(npc).localBox() : npc.getBoundingBox();
        if (Math.abs(bodyWidth - body.getXsize()) < 1.0E-5
            && Math.abs(bodyHeight - body.getYsize()) < 1.0E-5
            && Math.abs(bodyDepth - body.getZsize()) < 1.0E-5) return;
        bodyWidth = body.getXsize(); bodyHeight = body.getYsize(); bodyDepth = body.getZsize();
        // A model/pose/hitbox edit invalidates sampled clearance and in-flight controller state.
        BlockPos target = requestedTarget;
        Entity chase = chaseEntity;
        stop();
        TrafficController.cancel(npc);
        requestedTarget = target; chaseEntity = chase;
    }

    public boolean wallMode() { return wallMode; }
    public boolean legacyMode() { return mode == 1; }
    public boolean combatMode() { return mode == 4; }
    public boolean controlledMode() { return legacyMode() || combatMode(); }
    public boolean controlsJump() { return waitingForLanding || (wallMode && nextAction() != Action.STEP) || (controlledMode() && legacyMovement.busy()); }
    public boolean trafficDirectMotion() {
        return surfaceControlled() || legacyMovement.busy() || wallMovement.directMovement()
            || groundMovement.directMovement() || recoveryTicks > 0;
    }
    public boolean trafficLockedMotion() { return surfaceControlled() || legacyMovement.busy() || recoveryTicks > 0; }
    public boolean surfaceControlled() { return wallMode && AttachmentState.of(npc).attached(); }
    public boolean maySprint() {
        boolean sprintSetting = npc.ais instanceof IDataAIPathfinding data && data.npcpathfindinglegacy$getAllowSprint();
        boolean allowed = wallMode ? sprintSetting : (mode != 3 && mode < 5) || sprintSetting;
        return allowed && requestedTarget != null && path != null && !path.isDone() && !waitingForLanding;
    }
    double moveSpeed() { return speedModifier; }
    Entity chaseEntity() { return chaseEntity; }
    BlockPos currentFeetPos() { return terrain.feetPosition(); }
    double standY(BlockPos pos) { return terrain.standY(pos); }
    boolean canStand(BlockPos pos) { return terrain.standable(pos, true); }
    boolean isClimbable(BlockPos pos) { return terrain.ladder(pos); }

    private boolean serverThread() {
        return !level.isClientSide && level.getServer() != null && level.getServer().isSameThread();
    }

    @Override
    public Path createPath(BlockPos target, int accuracy) {
        if (!serverThread() || target == null || !terrain.loaded(target)) return null;
        BlockPos goal = terrain.resolveTarget(target, wallMode);
        if (TacticsRuntime.redirects(npc)) return new DeferredPath(goal, currentFeetPos());
        if (mode == 7 && !trafficFallback && activeRoute != null && path != null && !path.isDone() && sameGoal(activeFinalTarget, goal))
            return new DeferredPath(goal, currentFeetPos());
        BlockPos planningGoal = parkourRecovery.returning() ? planningTarget() : goal;
        if (!parkourRecovery.returning() && readyRoute != null
            && readyRoute.target().equals(grid(goal)) && readyIsUsable()) return toPath(readyRoute);
        prepare(planningGoal, accuracy);
        // CNPC goals expect a non-null query result. This token is never installed or followed.
        return new DeferredPath(goal, currentFeetPos());
    }

    @Override
    public Path createPath(Entity entity, int accuracy) {
        if (!serverThread() || entity == null || entity.isRemoved()) return null;
        Path result = createPath(predictTarget(entity), accuracy);
        return result == null ? null : new EntityQueryPath(result, entity);
    }

    @Override
    public Path createPath(BlockPos pos, int accuracy, int range) { return createPath(pos, accuracy); }

    @Override
    public Path createPath(Set<BlockPos> targets, int accuracy) { return createPath(targets.stream(), accuracy); }

    @Override
    public Path createPath(Stream<BlockPos> targets, int accuracy) {
        if (!serverThread()) return null;
        BlockPos feet = currentFeetPos();
        return targets.filter(terrain::loaded).min(java.util.Comparator.comparingDouble(feet::distSqr))
            .map(pos -> createPath(pos, accuracy)).orElse(null);
    }

    @Override
    protected Path createPath(Set<BlockPos> targets, int range, boolean offsetUp, int accuracy) {
        return createPath(targets, accuracy);
    }

    @Override
    protected Path createPath(Set<BlockPos> targets, int range, boolean offsetUp, int accuracy, float distance) {
        return createPath(targets, accuracy);
    }

    @Override
    public boolean moveTo(double x, double y, double z, double speed) {
        if (!serverThread() || !Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) return false;
        if (TacticsRuntime.redirects(npc)) return true;
        chaseEntity = null;
        return requestMove(PathNavigationRules.waypointBlock(x, y, z), speed);
    }

    @Override
    public boolean moveTo(Entity entity, double speed) {
        if (!serverThread() || entity == null || entity.isRemoved()) return false;
        if (TacticsRuntime.redirects(npc)) return true;
        chaseEntity = entity;
        return requestMove(predictTarget(entity), speed);
    }

    @Override
    public boolean moveTo(Path supplied, double speed) {
        if (!serverThread()) return false;
        if (TacticsRuntime.redirects(npc)) return true;
        if (supplied == null) { stop(); return false; }
        // Replan externally supplied paths too, so all custom routes use the same thread boundary.
        chaseEntity = supplied instanceof EntityQueryPath query ? query.entity : null;
        return requestMove(supplied.getTarget(), speed);
    }

    @Override
    public void setSpeedModifier(double speed) { speedModifier = normalizeSpeed(speed); }

    private double normalizeSpeed(double speed) {
        double normalized = Double.isFinite(speed) ? Mth.clamp(speed, 0.05, 4.0) : 1.0;
        boolean walkingOnly = (mode == 3 || mode >= 5) && !((IDataAIPathfinding) npc.ais).npcpathfindinglegacy$getAllowSprint();
        return walkingOnly ? Math.min(1.0, normalized) : normalized;
    }

    private boolean requestMove(BlockPos target, double speed) {
        if (!serverThread() || target == null || !terrain.loaded(target)) return false;
        BlockPos goal = terrain.resolveTarget(target, wallMode);
        boolean changed = requestedTarget == null || requestedTarget.distSqr(goal) > 4;
        requestedTarget = goal;
        speedModifier = normalizeSpeed(speed);
        if ((combatMode() || wallMode) && holdFiringPosition()) return true;
        if (changed) { failedSearches = 0; retryTicks = 0; }
        if (hasArrived()) { finishNavigation(); return true; }
        if (controlledMode() && legacyMovement.busy()) return true;
        goal = planningTarget();
        if (activeRoute != null && path != null && !path.isDone()
            && (mode == 7 ? sameGoal(activeFinalTarget, goal) : activeRoute.target().distanceSquared(grid(goal)) <= 4)
            && tacticsCompatible(activeTactics, combatTactics())) { prefetchSegment(); return true; }
        if (readyRoute != null && (mode == 7 ? sameGoal(readyFinalTarget, goal) : readyRoute.target().equals(grid(goal))) && readyIsUsable()) {
            install(readyRoute); readyRoute = null; return true;
        }
        prepare(goal, 0);
        return true;
    }

    private RoutePlanner.Settings settings() {
        IDataAIPathfinding data = (IDataAIPathfinding) npc.ais;
        return new RoutePlanner.Settings(trafficFallback && mode >= 5 ? 3 : mode, data.npcpathfindinglegacy$getWalkTendency(),
            data.npcpathfindinglegacy$getJumpTendency(), data.npcpathfindinglegacy$getParkourMaxDist(),
            NpcPathfindingConfig.maxDropHeight, NpcPathfindingConfig.maxSearchNodes, data.npcpathfindinglegacy$getWallPreference());
    }

    private void prepare(BlockPos target, int accuracy) {
        prepareFrom(currentFeetPos(), target, accuracy, false);
    }

    private static boolean sameGoal(BlockPos previous, BlockPos current) {
        return previous != null && previous.distSqr(current) <= 4;
    }

    private void prefetchSegment() {
        if (mode != 7 || trafficFallback || activeRoute == null || requestedTarget == null || readyRoute != null
            || !sameGoal(activeFinalTarget, requestedTarget)) return;
        GridPos end = activeRoute.steps().get(activeRoute.steps().size() - 1).position();
        if (!end.equals(grid(requestedTarget))) prepareFrom(block(end), requestedTarget, 0, true);
    }

    private void prepareFrom(BlockPos start, BlockPos target, int accuracy, boolean prefetch) {
        if (!serverThread() || retryTicks > 0 || waitingForLanding) return;
        refreshBodyDimensions();
        RoutePlanner.Settings current = settings();
        CombatTactics currentTactics = combatTactics();
        // Tactical decisions update frequently. Finish one frozen generation before sampling the next.
        if (pendingTarget != null && !pendingPrefetch && !prefetch && TacticsRuntime.active(npc)
            && current.equals(pendingSettings) && tacticsCompatible(pendingTactics,currentTactics)) return;
        if (pendingTarget != null && sameGoal(pendingFinalTarget, target) && current.equals(pendingSettings)
            && (pendingPrefetch == prefetch || pendingStart.equals(grid(start)))
            && (!prefetch || pendingStart.equals(grid(start)))
            && tacticsCompatible(pendingTactics, currentTactics)) return;
        cancelWork();
        readyRoute = null;
        if (!PathComputationBudget.tryAcquire(level) || !AsyncPathService.beginSnapshot()) { retryTicks = 2; return; }
        try {
            pendingTarget = mode == 7 && !trafficFallback ? terrain.resolveTarget(block(SegmentedPlanning.nextGoal(
                grid(start), grid(target))), false) : target.immutable();
            pendingFinalTarget = target.immutable(); pendingPrefetch = prefetch;
            pendingStart = grid(start);
            pendingAccuracy = Math.max(0, Math.min(4, accuracy));
            // Vary only equal-cost choices during combat/chase. Coordinate patrols keep their stable route semantics.
            pendingTieSeed = chaseEntity != null || TacticsRuntime.active(npc) ? npc.getRandom().nextInt() : 0;
            pendingSettings = current;
            pendingTactics = currentTactics;
            failedEdges.entrySet().removeIf(entry -> entry.getValue() <= level.getGameTime());
            pendingFailures = Set.copyOf(failedEdges.keySet());
            snapshot = terrain.begin(start, pendingTarget);
            workStartedTick = level.getGameTime();
        } catch (RuntimeException error) {
            AsyncPathService.endSnapshot(); pendingTarget = null; retryTicks = 20;
            NpcPathfindingLegacy.LOG.warn("Cannot capture NPC terrain", error);
        }
    }

    private void pollWork() {
        if (pendingTarget == null) return;
        if (!settings().equals(pendingSettings) || !tacticsCompatible(pendingTactics, combatTactics())
            || (mode == 7 && requestedTarget != null && !sameGoal(pendingFinalTarget, requestedTarget)
                && (!TacticsRuntime.active(npc) || pendingPrefetch))
            || level.getGameTime() - workStartedTick > (snapshot != null ? 800 : 200)) {
            cancelWork(); retryTicks = 2; return;
        }
        if (snapshot != null) {
            int count = PathComputationBudget.acquireSnapshotBlocks(level);
            if (count == 0) return;
            try {
                if (!snapshot.capture(count)) return;
                TerrainSnapshot input = snapshot.freeze();
                snapshot = null;
                AsyncPathService.endSnapshot();
                calculation = AsyncPathService.submit(input, pendingSettings, pendingStart,
                    grid(pendingTarget), pendingAccuracy, pendingFailures, pendingTactics,pendingTieSeed);
                if (wallMode) workStartedTick = level.getGameTime();
                if (calculation == null) { cancelWork(); retryTicks = 4; }
            } catch (RuntimeException error) {
                cancelWork(); retryTicks = 20;
                NpcPathfindingLegacy.LOG.warn("Cannot sample NPC terrain", error);
            }
            return;
        }
        if (calculation == null || !calculation.isDone()) return;
        try {
            PlannedRoute result = calculation.get();
            if (PathNavigationRules.usableSearchResult(result) && routeEndpointInRange(result)) {
                readyRoute = result; readyTactics = pendingTactics; readyTick = level.getGameTime();
                readyFinalTarget = pendingFinalTarget; readyPrefetch = pendingPrefetch;
            } else if (!PathNavigationRules.usableSearchResult(result)) {
                failedSearches++; retryTicks = Math.min(60, 6 + failedSearches * 4);
            } else retryTicks = 2;
        } catch (CancellationException ignored) {
            retryTicks = 2;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt(); retryTicks = 20;
        } catch (ExecutionException error) {
            failedSearches++; retryTicks = 20;
            NpcPathfindingLegacy.LOG.warn("NPC route calculation failed", error.getCause());
        } finally { calculation = null; pendingTarget = null; pendingFinalTarget = null; pendingFailures = null; }
    }

    private boolean readyIsUsable() {
        return readyRoute != null && level.getGameTime() - readyTick <= (readyPrefetch ? 200 : 40)
            && readyRoute.steps().get(0).position().equals(grid(currentFeetPos()))
            && (readyRoute.steps().get(0).support() == null || readyRoute.steps().get(0).support() == AttachmentState.of(npc).up())
            && tacticsCompatible(readyTactics, combatTactics())
            && routeEndpointInRange(readyRoute)
            && routeIsValid(readyRoute);
    }

    private boolean routeIsValid(PlannedRoute route) {
        if (route.steps().get(0).support() != null) {
            AttachmentState state = AttachmentState.of(npc);
            PlannedRoute.Step previous = null;
            for (var step : route.steps()) {
                if (step.action() == Action.STEP || step.action() == Action.DROP || step.action() == Action.LADDER) {
                    if (!terrain.standable(block(step.position()), true)) return false;
                } else if (!state.valid(vector(step.foot()), step.support())) return false;
                if (previous != null && previous.support() != step.support()
                    && !state.canTurn(vector(previous.foot()), previous.support(), vector(step.foot()), step.support())) return false;
                previous = step;
            }
            return true;
        }
        for (PlannedRoute.Step step : route.steps()) {
            BlockPos pos = block(step.position());
            boolean valid = step.action() == Action.WALL
                ? terrain.bodyClear(pos) && (terrain.wallDirection(pos) != null || terrain.standable(pos, false))
                : terrain.standable(pos, true);
            if (!valid) return false;
        }
        return true;
    }

    private void install(PlannedRoute route) {
        path = toPath(route); activeRoute = route; failedSearches = 0; trafficFallback = false;
        activeTactics = readyTactics;
        activeFinalTarget = readyFinalTarget;
    }

    private BlockPos planningTarget() {
        return block(parkourRecovery.target(grid(requestedTarget)));
    }

    private void finishReturn() {
        parkourRecovery.returned();
        path = null; activeRoute = null; readyRoute = null;
        cancelWork(); legacyMovement.reset();
        retryTicks = 0; failedSearches = 0;
        haltMovement();
    }

    @Override
    public void tick() {
        if (!serverThread()) return;
        refreshBodyDimensions();
        if (!npc.isAlive() || npc.isRemoved()) { stop(); return; }
        if (TacticsRuntime.holdsPosition(npc)) { stop(); holdWallPosition(); return; }
        tick++;
        if (retryTicks > 0) retryTicks--;
        if (wallMode && AttachmentState.of(npc).attached() && AttachmentState.of(npc).knockbackPending()) {
            cancelWork(); readyRoute = null; path = null; activeRoute = null;
            retryTicks = 0;
            haltMovement(); holdWallPosition();
            return;
        }
        pollWork();
        if (requestedTarget == null) { holdWallPosition(); return; }
        if (chaseEntity != null) {
            if (chaseEntity.isRemoved() || !chaseEntity.isAlive()) { stop(); return; }
            requestedTarget = terrain.resolveTarget(predictTarget(chaseEntity), wallMode);
        }
        if (activeRoute != null && (!tacticsCompatible(activeTactics, combatTactics())
            || !routeEndpointInRange(activeRoute))) {
            cancelWork(); readyRoute = null; path = null; activeRoute = null;
            retryTicks = 0; haltMovement();
        }
        if ((combatMode() || wallMode) && holdFiringPosition()) return;
        if (hasArrived()) { finishNavigation(); return; }
        if (TrafficController.holdNavigation(npc)) { haltMovement(); return; }
        if (controlledMode() && legacyMovement.tick()) return;
        if (waitingForLanding) {
            if (!npc.onGround()) { haltMovement(); return; }
            waitingForLanding = false;
        }
        if (parkourRecovery.returning() && arrivedAt(planningTarget(), 0.1)) finishReturn();
        if (recoveryTicks > 0) { applyRecovery(); return; }
        if (readyRoute != null) {
            boolean targetMatches = mode == 7 && !trafficFallback ? sameGoal(readyFinalTarget, planningTarget())
                : readyRoute.target().distanceSquared(grid(planningTarget())) <= 4;
            if ((targetMatches || TacticsRuntime.active(npc) && !readyPrefetch) && readyIsUsable() && (!readyPrefetch || path == null || path.isDone())) {
                install(readyRoute); readyRoute = null;
            } else if (!targetMatches || level.getGameTime() - readyTick > (readyPrefetch ? 200 : 40)
                || !readyPrefetch) readyRoute = null;
        }
        if (path == null || path.isDone()) {
            if (failedSearches >= 8 && retryTicks == 0) { finishNavigation(); return; }
            activeRoute = null; prepare(planningTarget(), 0); haltMovement(); holdWallPosition(); return;
        }
        if (!nextStepValid()) { recoverJump(null, null); return; }
        prefetchSegment();
        followRoute();
        if (path == null || path.isDone()) return;
        if (wallMode) {
            var step = activeRoute.steps().get(path.getNextNodeIndex());
            if (step.support() != null && (step.action() == Action.WALK || step.action() == Action.WALL)) {
                if (step.support() == SupportDirection.UP && !AttachmentState.of(npc).attached() && !npc.onGround()) {
                    if (!groundMovement.followLadder()) groundMovement.follow();
                    return;
                }
                groundMovement.reset(); wallMovement.reset();
                if (!AttachmentState.of(npc).drive(nextPosition(), step.support(), speedModifier)) recoverJump(null, null);
            }
            else if (nextAction() == Action.WALL) { groundMovement.reset(); wallMovement.follow(); }
            else {
                AttachmentState.of(npc).releaseGround();
                wallMovement.reset(); if (!groundMovement.followLadder()) groundMovement.follow();
            }
        }
        else if (groundMovement.followLadder()) return;
        else if (mode == 3 || mode >= 5) groundMovement.follow();
        else if (combatMode() && nextAction() != Action.PARKOUR && nextAction() != Action.STEP) groundMovement.follow();
        else {
            if (combatMode()) groundMovement.reset();
            Vec3 next = nextPosition();
            npc.getMoveControl().setWantedPosition(next.x, next.y, next.z, speedModifier);
            legacyMovement.applyEnhancedMovement();
        }
    }

    private boolean nextStepValid() {
        BlockPos pos = path.getNextNodePos();
        if (wallMode && activeRoute != null) {
            var step = activeRoute.steps().get(path.getNextNodeIndex());
            if (step.support() != null) {
                if (step.action() == Action.STEP || step.action() == Action.DROP || step.action() == Action.LADDER)
                    return terrain.standable(pos, true);
                AttachmentState state = AttachmentState.of(npc);
                if (step.support() == SupportDirection.UP && !state.attached() && !npc.onGround())
                    return terrain.standable(pos, true);
                if (state.up() != step.support()) return state.valid(vector(step.foot()), step.support());
                return state.line(npc.position(), vector(step.foot()), step.support());
            }
        }
        if (wallMode && activeRoute != null && nextAction() == Action.WALL && AttachmentState.of(npc).attached()) {
            Direction wall = terrain.wallDirection(pos);
            if (wall == null) wall = terrain.wallDirection(pos.below());
            if (wall == null) return false;
            SupportDirection normal = SupportDirection.from(wall.getOpposite());
            AttachmentState state = AttachmentState.of(npc);
            Vec3 target = nextPosition();
            return state.up() == normal ? state.line(npc.position(), target, normal) : state.valid(target, normal);
        }
        if (wallMode && activeRoute != null && path.getNextNodeIndex() > 0) {
            var previous = activeRoute.steps().get(path.getNextNodeIndex() - 1);
            if (previous.action() == nextAction() && pos.distSqr(block(previous.position())) > 2) {
                if (nextAction() == Action.WALK && npc.onGround()
                    && !terrain.groundLineClear(npc.position(), nextPosition())) return false;
                if ((nextAction() == Action.WALL || nextAction() == Action.LADDER)
                    && !terrain.climbLineClear(block(previous.position()), pos, nextAction() == Action.LADDER)) return false;
            }
        }
        if (mode == 5 && npc.onGround() && nextAction() == Action.WALK && pos.distSqr(currentFeetPos()) > 2
            && !terrain.groundLineClear(npc.position(), nextPosition())) return false;
        return nextAction() == Action.WALL ? terrain.bodyClear(pos)
            && (terrain.wallDirection(pos) != null || terrain.standable(pos, false)) : terrain.standable(pos, true);
    }

    private void followRoute() {
        while (path != null && !path.isDone()) {
            Vec3 next = nextPosition();
            var step = activeRoute.steps().get(path.getNextNodeIndex());
            if (wallMode && step.support() != null && (step.action() == Action.WALK || step.action() == Action.WALL)) {
                AttachmentState state = AttachmentState.of(npc);
                if (state.up() != step.support()) {
                    if (!state.canTurn(npc.position(), state.up(), next, step.support()) || !state.attach(step.support(), next)) {
                        recoverJump(null, null); return;
                    }
                }
                if (npc.position().distanceTo(next) > 0.025) return;
                if (path.getNextNodeIndex() == path.getNodeCount() - 1 && activeRoute.reached() && customCombatChase()) {
                    if (!routeEndpointInRange(activeRoute)) recomputePath();
                    return;
                }
                path.advance();
                continue;
            }
            if (wallMode && AttachmentState.of(npc).attached() && nextAction() != Action.WALL)
                AttachmentState.of(npc).releaseGround();
            boolean returningToTakeoff = parkourRecovery.returning() && path.getNextNodePos().equals(planningTarget());
            boolean strictFinal = activeRoute != null && activeRoute.reached()
                && path.getNextNodeIndex() == path.getNodeCount() - 1 && (mode == 1 || mode == 4);
            double radiusSquared = returningToTakeoff || strictFinal ? 0.01 : 0.09;
            double heightTolerance = strictFinal ? 0.1 : 0.35;
            if (!PathNavigationRules.nodeReached(npc.getX(), npc.getBoundingBox().minY, npc.getZ(), next.x, next.y, next.z,
                radiusSquared, heightTolerance)) return;
            if (!wallMode && nextAction() == Action.PARKOUR && !npc.onGround()) return;
            path.advance();
        }
        wallMovement.reset();
        if (activeRoute != null && activeRoute.reached()
            && activeRoute.target().equals(grid(planningTarget()))) {
            if (parkourRecovery.returning()) finishReturn();
            else if (combatChaseTarget()) {
                cancelWork(); readyRoute = null; activeRoute = null; path = null;
                retryTicks = 0; haltMovement();
            } else finishNavigation();
        }
    }

    Vec3 nextPosition() {
        if (wallMode && activeRoute != null) {
            var step = activeRoute.steps().get(path.getNextNodeIndex());
            if (step.foot() != null) return vector(step.foot());
        }
        return terrain.nodePosition(path.getNextNodePos());
    }

    BlockPos nextNodePos() { return path == null ? null : path.getNextNodePos(); }

    Action nextAction() {
        int index = path == null ? -1 : path.getNextNodeIndex();
        return activeRoute != null && index >= 0 && index < activeRoute.steps().size()
            ? activeRoute.steps().get(index).action() : Action.WALK;
    }

    @Override
    public BlockPos getTargetPos() { return requestedTarget != null ? planningTarget() : pendingTarget; }

    @Override
    public void recomputePath() {
        if (!serverThread() || requestedTarget == null) return;
        cancelWork(); readyRoute = null;
        if (!legacyMovement.busy()) { path = null; activeRoute = null; }
        retryTicks = 0; prepare(planningTarget(), 0);
    }

    /** Only the traffic escalation calls this; ordinary waits retain their existing route. */
    public void trafficReplan() {
        if (!serverThread() || requestedTarget == null) return;
        trafficFallback = true;
        recomputePath();
    }

    public void externalKnockback() {
        if (!serverThread() || !AttachmentState.of(npc).attached() || requestedTarget == null) return;
        cancelWork(); readyRoute = null; path = null; activeRoute = null;
        retryTicks = 2;
        haltMovement();
    }

    public void attachmentKnockbackDetached() {
        if (!serverThread()) return;
        wallMovement.reset(); groundMovement.reset();
        waitingForLanding = PathNavigationRules.waitAfterKnockbackDetach(true, npc.onGround(), npc.isInWater());
        cancelWork(); readyRoute = null; path = null; activeRoute = null;
        retryTicks = 0;
        haltMovement();
    }

    @Override
    public boolean isDone() { return PathNavigationRules.done(requestedTarget != null, path == null || path.isDone()); }

    private boolean hasArrived() {
        if (waitingForLanding || requestedTarget == null || (controlledMode() && legacyMovement.busy())
            || (!npc.onGround() && !npc.isInWater() && !wallMode)
            || ((combatMode() || wallMode) && customCombatChase())) return false;
        // Landing/centering must finish before an arrival can release the movement lock.
        return arrivedAt(requestedTarget, controlledMode() ? 0.1 : wallMode ? 0.3 : 0.8);
    }

    private boolean arrivedAt(BlockPos target, double radius) {
        if (wallMode && AttachmentState.of(npc).attached()) {
            AttachmentState state = AttachmentState.of(npc);
            Vec3 point = terrain.surfaceFoot(target, state.up());
            return state.valid(npc.position(), state.up()) && npc.position().distanceTo(point) <= radius;
        }
        if (!npc.onGround() && !npc.isInWater() && !(wallMode && terrain.bodyClear(currentFeetPos())
            && (terrain.wallDirection(currentFeetPos()) != null || terrain.ladder(currentFeetPos())))) return false;
        Vec3 point = terrain.nodePosition(target);
        double dx = npc.getX() - point.x, dz = npc.getZ() - point.z;
        return dx * dx + dz * dz <= radius * radius && Math.abs(npc.getBoundingBox().minY - point.y) < 0.35;
    }

    private void finishNavigation() { stop(); holdWallPosition(); }

    @Override
    public void stop() {
        trafficFallback = false;
        super.stop(); requestedTarget = null; chaseEntity = null; activeRoute = null; readyRoute = null;
        pendingFinalTarget = null; readyFinalTarget = null; activeFinalTarget = null;
        activeTactics = null; readyTactics = null;
        cancelWork(); retryTicks = 0; failedSearches = 0; recoveryTicks = 0; failedEdges.clear();
        waitingForLanding = false;
        parkourRecovery.reset();
        if (legacyMovement != null) legacyMovement.reset();
        if (wallMovement != null) wallMovement.reset();
        if (groundMovement != null) groundMovement.reset();
        if (npc != null && !level.isClientSide) haltMovement();
    }

    private void cancelWork() {
        if (snapshot != null) { snapshot = null; AsyncPathService.endSnapshot(); }
        AsyncPathService.cancel(calculation); calculation = null; pendingTarget = null; pendingFinalTarget = null; pendingFailures = null;
    }

    void recoverJump(BlockPos takeoff, BlockPos landing) {
        if (takeoff != null && landing != null) {
            parkourRecovery.failed(grid(takeoff));
            if (failedEdges.size() >= 32) failedEdges.clear();
            failedEdges.put(new Edge(grid(takeoff), grid(landing)), level.getGameTime() + 80);
        }
        cancelWork(); readyRoute = null; path = null; activeRoute = null;
        legacyMovement.reset(); wallMovement.reset(); groundMovement.reset(); retryTicks = 2;
        haltMovement();
        npc.setDeltaMovement(0, npc.getDeltaMovement().y, 0);
        // Recovery never pushes an airborne NPC into a column; retries use its actual landing position.
        waitingForLanding = !npc.onGround() && !(wallMode && (AttachmentState.of(npc).attached() || terrain.ladder(currentFeetPos())));
        if (wallMode && !waitingForLanding && !npc.onGround()) { holdWallPosition(); return; }
        if (waitingForLanding || parkourRecovery.returning()) return;
        for (int[] d : TerrainSnapshot.HORIZONTAL) {
            BlockPos side = currentFeetPos().offset(d[0], 0, d[1]);
            if (!terrain.standable(side, false)) continue;
            recoveryMotion = new Vec3(d[0] * 0.12, 0, d[1] * 0.12); recoveryTicks = 5; break;
        }
    }

    private void applyRecovery() {
        recoveryTicks--; haltMovement();
        npc.setDeltaMovement(recoveryMotion.x, npc.getDeltaMovement().y, recoveryMotion.z); npc.hasImpulse = true;
        if (recoveryTicks == 0) retryTicks = 0;
    }

    void haltMovement() {
        if (wallMode) AttachmentState.of(npc).setMotion(Vec3.ZERO);
        npc.getMoveControl().setWantedPosition(npc.getX(), npc.getY(), npc.getZ(), 0);
        npc.setZza(0); npc.setXxa(0);
        npc.setJumping(false);
        npc.setSprinting(false);
    }

    public void applyPostAiMovementLock() {
        if (!serverThread()) return;
        if (surfaceControlled()) {
            npc.setSprinting(maySprint() && AttachmentState.of(npc).motion().lengthSqr() > 1.0E-6);
            npc.setJumping(false);
            return;
        }
        if (TrafficController.overridesMovement(npc)) return;
        if (wallMode) {
            if (groundMovement.directMovement()) groundMovement.applyPostAiMovement();
            else wallMovement.applyPostAiMovement();
        }
        else if (groundMovement.directMovement() || mode == 3 || mode >= 5
            || (combatMode() && !legacyMovement.busy())) groundMovement.applyPostAiMovement();
        else if (recoveryTicks > 0) {
            haltMovement(); npc.setDeltaMovement(recoveryMotion.x, npc.getDeltaMovement().y, recoveryMotion.z);
            npc.hasImpulse = true;
        } else legacyMovement.applyPostAiMovementLock();
        if (!maySprint()) npc.setSprinting(false);
    }

    private BlockPos predictTarget(Entity entity) {
        BlockPos feet = terrain.feetPosition(entity);
        Vec3 lead = entity.getDeltaMovement().scale(4);
        double horizontal = Math.sqrt(lead.x * lead.x + lead.z * lead.z);
        double scale = horizontal > 4 ? 4 / horizontal : 1;
        BlockPos predicted = BlockPos.containing(entity.getX() + lead.x * scale, feet.getY(),
            entity.getZ() + lead.z * scale);
        // A grounded target stays on its actual platform when prediction runs beyond the edge.
        return entity.onGround() && (!terrain.standable(predicted, !wallMode)
            || Math.abs(standY(predicted) - entity.getBoundingBox().minY) > 0.35) ? feet : predicted;
    }

    private CombatTactics combatTactics() {
        if (wallMode && !parkourRecovery.returning() && chaseEntity != null && chaseEntity == npc.getTarget() && npc.ais.onAttack == 0) {
            boolean ranged = wallRangedAttack();
            return attackTactics(chaseEntity, ranged, 0,
                ranged
                    ? npc.stats.ranged.getRange() * 0.95
                    : Math.sqrt(MeleeAttackReach.maximumDistanceSquared(npc.stats.melee.getRange(),
                        npc.getBbWidth(), chaseEntity.getBbWidth())));
        }
        if (!combatMode() || parkourRecovery.returning() || TacticsRuntime.active(npc) || TacticsRuntime.noTactic(npc)) return null;
        Entity threat = npc.getTarget();
        if (threat == null || !threat.isAlive() || threat.isRemoved()) return null;
        boolean retreat = npc.ais.onAttack == 1 || npc.ais.onAttack == 2
            ;
        if (retreat) return new CombatTactics(grid(terrain.feetPosition(threat)), true, 0, 0);
        if (npc.ais.onAttack != 0 || chaseEntity != threat) return null;
        boolean ranged = npc.inventory.getProjectile() != null && (npc.stats.ranged.getMeleeRange() <= 0
            || !npc.isInRange(threat, npc.stats.ranged.getMeleeRange()));
        if (!ranged) return attackTactics(threat, false, 0,
            Math.sqrt(MeleeAttackReach.maximumDistanceSquared(npc.stats.melee.getRange(), npc.getBbWidth(), threat.getBbWidth())));
        double maxRange = Math.min(32, npc.stats.ranged.getRange()) * 0.9;
        double minRange = Math.min(maxRange * 0.6, Math.max(2, npc.stats.ranged.getMeleeRange() + 1));
        return maxRange <= 1 ? null : attackTactics(threat, true, minRange, maxRange);
    }

    private CombatTactics attackTactics(Entity target, boolean ranged, double minimum, double maximum) {
        return new CombatTactics(grid(terrain.feetPosition(target)), false, minimum, maximum,
            !ranged || npc.stats.ranged.getFireType() != 2,
            new TerrainSnapshot.Point(target.getX(), target.getBoundingBox().minY, target.getZ()),
            new TerrainSnapshot.Point(target.getEyePosition().x, target.getEyePosition().y, target.getEyePosition().z),
            npc.getEyeHeight(), target.getEyeHeight(), ranged ? 0 : Math.sqrt(
                MeleeAttackReach.noSightDistanceSquared(npc.getBbWidth(), target.getBbWidth())));
    }

    private boolean routeEndpointInRange(PlannedRoute route) {
        if (!route.reached() || !customCombatChase()) return true;
        CombatTactics tactics = combatTactics();
        if (tactics == null || tactics.exactThreat() == null) return true;
        Vec3 point = routePosition(route);
        double distance = point.distanceTo(new Vec3(tactics.exactThreat().x(), tactics.exactThreat().y(), tactics.exactThreat().z()));
        boolean hasSight = !tactics.requiresSight() || distance < tactics.noSightRange()
            || terrain.lineOfSight(routeEyePosition(route, point), chaseEntity.getEyePosition());
        return tactics.acceptsDistance(distance, hasSight);
    }

    private Vec3 routeEyePosition(PlannedRoute route, Vec3 point) {
        var step = route.steps().get(route.steps().size() - 1);
        SupportDirection normal = step.support();
        if (!wallMode || normal == null || normal == SupportDirection.UP) return point.add(0, npc.getEyeHeight(), 0);
        double height = top.npcpathfindinglegacy.api.AttachmentApi.getLocalDimensions(npc, npc.getPose()).height();
        return point.add(normal.x * height * 0.85, normal.y * height * 0.85, normal.z * height * 0.85);
    }

    private Vec3 routePosition(PlannedRoute route) {
        var step = route.steps().get(route.steps().size() - 1);
        return step.foot() != null ? vector(step.foot()) : terrain.nodePosition(block(step.position()));
    }

    private static boolean tacticsCompatible(CombatTactics previous, CombatTactics current) {
        if (previous == null || current == null) return previous == current;
        return previous.retreat() == current.retreat() && previous.minimumRange() == current.minimumRange()
            && previous.requiresSight() == current.requiresSight()
            && previous.eyeHeight() == current.eyeHeight() && previous.targetEyeHeight() == current.targetEyeHeight()
            && previous.noSightRange() == current.noSightRange()
            && previous.maximumRange() == current.maximumRange()
            && previous.threat().distanceSquared(current.threat()) <= 4;
    }

    private boolean holdFiringPosition() {
        if ((!npc.onGround() && !wallMode) || legacyMovement.busy() || parkourRecovery.returning()) return false;
        if (wallMode && !npc.onGround() && !AttachmentState.of(npc).attached() && !terrain.ladder(currentFeetPos())) return false;
        if (customCombatChase() && meleeGoalCanContinue(chaseEntity) && canMeleeAttack(chaseEntity)) {
            holdCombatPosition();
            return true;
        }
        CombatTactics tactics = combatTactics();
        if (tactics == null || !tactics.ranged()) return false;
        double distance = Math.sqrt(MeleeAttackReach.distanceSquared(npc.getX(), npc.getY(), npc.getZ(),
            chaseEntity.getX(), chaseEntity.getBoundingBox().minY, chaseEntity.getZ()));
        if (distance < tactics.minimumRange() || distance > tactics.maximumRange()
            || tactics.requiresSight() && !npc.getSensing().hasLineOfSight(chaseEntity)) return false;
        holdCombatPosition();
        return true;
    }

    private void holdCombatPosition() {
        cancelWork(); readyRoute = null; path = null; activeRoute = null;
        haltMovement(); npc.setDeltaMovement(0, npc.getDeltaMovement().y, 0);
        holdWallPosition();
    }

    private boolean combatChaseTarget() {
        return chaseEntity != null && chaseEntity == npc.getTarget() && chaseEntity.isAlive()
            && !chaseEntity.isRemoved() && npc.ais.onAttack == 0;
    }

    private boolean customCombatChase() {
        return PathNavigationRules.customCombatChase(combatChaseTarget(), wallMode, combatMode(),
            TacticsRuntime.active(npc), TacticsRuntime.noTactic(npc));
    }

    private boolean canMeleeAttack(Entity target) {
        double distance = MeleeAttackReach.distanceSquared(npc.getX(), npc.getY(), npc.getZ(),
            target.getX(), target.getBoundingBox().minY, target.getZ());
        return distance <= MeleeAttackReach.maximumDistanceSquared(npc.stats.melee.getRange(),
            npc.getBbWidth(), target.getBbWidth())
            && (distance < MeleeAttackReach.noSightDistanceSquared(npc.getBbWidth(), target.getBbWidth())
                || npc.canNpcSee(target));
    }

    private boolean meleeGoalCanContinue(Entity target) {
        int range = npc.stats.ranged.getMeleeRange();
        if (npc.inventory.getProjectile() != null && range <= 0) return false;
        return range <= 0 || npc.isInRange(target, npc.stats.aggroRange) && npc.isInRange(target, range);
    }

    private boolean wallRangedAttack() {
        return npc.inventory.getProjectile() != null && (npc.stats.ranged.getMeleeRange() <= 0
            || !npc.isInRange(chaseEntity, npc.stats.ranged.getMeleeRange()));
    }

    private void holdWallPosition() {
        if (!wallMode) return;
        if (AttachmentState.of(npc).attached()) { wallMovement.hold(); return; }
        wallMovement.reset(); groundMovement.reset();
        if (waitingForLanding) return;
        if (!npc.onGround() && terrain.bodyClear(currentFeetPos())
            && (terrain.wallDirection(currentFeetPos()) != null || terrain.ladder(currentFeetPos()))) wallMovement.hold();
    }

    private static GridPos grid(BlockPos pos) { return new GridPos(pos.getX(), pos.getY(), pos.getZ()); }
    private static BlockPos block(GridPos pos) { return new BlockPos(pos.x(), pos.y(), pos.z()); }
    private static Vec3 vector(TerrainSnapshot.Point point) { return new Vec3(point.x(), point.y(), point.z()); }

    private static Path toPath(PlannedRoute route) {
        ArrayList<Node> nodes = new ArrayList<>();
        for (PlannedRoute.Step step : route.steps()) {
            GridPos pos = step.position(); nodes.add(new Node(pos.x(), pos.y(), pos.z()));
        }
        return new Path(nodes, block(route.target()), route.reached());
    }

    private static final class DeferredPath extends Path {
        DeferredPath(BlockPos target, BlockPos start) {
            super(java.util.List.of(new Node(start.getX(), start.getY(), start.getZ())), target, false);
        }
    }

    private static final class EntityQueryPath extends Path {
        final Entity entity;
        EntityQueryPath(Path query, Entity entity) {
            super(copyNodes(query), query.getTarget(), query.canReach());
            this.entity = entity;
        }

        private static ArrayList<Node> copyNodes(Path query) {
            ArrayList<Node> nodes = new ArrayList<>(query.getNodeCount());
            for (int i = 0; i < query.getNodeCount(); i++) nodes.add(query.getNode(i));
            return nodes;
        }
    }
}
