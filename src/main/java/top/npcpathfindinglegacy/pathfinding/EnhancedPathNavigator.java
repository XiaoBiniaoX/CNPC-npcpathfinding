package top.npcpathfindinglegacy.pathfinding;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.stream.Stream;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.entity.Entity;
import net.minecraft.pathfinding.PathNavigateGround;
import net.minecraft.world.World;
import net.minecraft.pathfinding.PathPoint;
import net.minecraft.pathfinding.Path;
import net.minecraft.util.math.Vec3d;
import noppes.npcs.entity.EntityNPCInterface;
import top.npcpathfindinglegacy.NpcPathfindingConfig;
import top.npcpathfindinglegacy.NpcPathfindingLegacy;
import top.npcpathfindinglegacy.pathfinding.PlannedRoute.Action;
import top.npcpathfindinglegacy.pathfinding.PlannedRoute.Edge;
import top.npcpathfindinglegacy.tactics.TacticsRuntime;
import top.npcpathfindinglegacy.traffic.TrafficController;
import top.npcpathfindinglegacy.attachment.AttachmentState;
import top.npcpathfindinglegacy.attachment.SupportDirection;
import bin.cnpcplus.api.hitbox.NpcHitboxApi;
import bin.cnpcplus.api.hitbox.NpcHitboxSize;
import bin.cnpcplus.ai.ReturnHomeState;

/** Server-thread coordinator: requests, snapshots, result validation and route following. */
public final class EnhancedPathNavigator extends PathNavigateGround {
    private final EntityNPCInterface npc;
    private final World level;
    private Path path;
    private double speedModifier;
    private int tick;
    private final TerrainSampler terrain;
    private final LegacyMovementController legacyMovement;
    private final WallMovementController wallMovement;
    private final GroundMovementController groundMovement;
    private final ParkourRecovery parkourRecovery = new ParkourRecovery();
    private final Map<Edge, Long> failedEdges = new HashMap<>();
    private boolean wallMode;
    private int mode = 1;
    private boolean waitingForLanding, trafficFallback, trafficDirectMotion;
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
    private int retryTicks, failedSearches, stuckTicks, recoveryTicks;
    private Vec3d lastProgressPosition;
    private Vec3d recoveryMotion = new Vec3d(0,0,0);
    private double bodyWidth, bodyHeight, bodyDepth;

    public EnhancedPathNavigator(EntityNPCInterface npc, World level) {
        super(npc, level);
        this.npc = npc; this.level=level;
        terrain = new TerrainSampler(npc, level);
        legacyMovement = new LegacyMovementController(this, npc);
        wallMovement = new WallMovementController(this, npc, terrain);
        groundMovement = new GroundMovementController(this, npc);
        lastProgressPosition = npc.getPositionVector();
        refreshCapabilities();
    }

    public void refreshCapabilities() {
        int newMode = npc.ais instanceof IDataAIPathfinding ? ((IDataAIPathfinding)(npc.ais)).npcpathfindinglegacy$getMode() : 1;
        if (mode != newMode) { clearPath(); mode = newMode; }
        wallMode = mode == 2;
        setCanSwim(npc.ais != null && npc.ais.canSwim);
        setEnterDoors(npc.ais != null && (npc.ais.doorInteract == 0 || npc.ais.doorInteract == 1));
        refreshBodyDimensions();
    }

    private void refreshBodyDimensions() {
        NpcHitboxSize size = NpcHitboxApi.getEffectiveHitboxSize(npc);
        double width = size.x(), height = size.y(), depth = size.z();
        if (Math.abs(bodyWidth - width) < 1.0E-5 && Math.abs(bodyHeight - height) < 1.0E-5
            && Math.abs(bodyDepth - depth) < 1.0E-5) return;
        bodyWidth = width; bodyHeight = height; bodyDepth = depth;
        // Model/pose/hitbox changes invalidate sampled clearance and controller state.
        BlockPos target = requestedTarget;
        Entity chase = chaseEntity;
        clearPath();
        TrafficController.cancel(npc);
        requestedTarget = target; chaseEntity = chase;
    }

    public boolean wallMode() { return wallMode; }
    public boolean legacyMode() { return mode == 1; }
    public boolean combatMode() { return mode == 4; }
    public boolean controlledMode() { return legacyMode() || combatMode(); }
    public boolean trafficDirectMotion() { return surfaceControlled() || trafficDirectMotion; }
    public boolean surfaceControlled() { return wallMode && AttachmentState.of(npc).attached(); }
    public boolean controlsJump() { return waitingForLanding || (wallMode && nextAction() != Action.STEP) || (controlledMode() && legacyMovement.busy()); }
    public boolean maySprint() {
        boolean sprintSetting = ((IDataAIPathfinding)npc.ais).npcpathfindinglegacy$getAllowSprint();
        boolean allowed = wallMode ? sprintSetting : (mode != 3 && mode < 5) || sprintSetting;
        return allowed && requestedTarget != null && path != null && !path.isFinished() && !waitingForLanding;
    }
    double moveSpeed() { return speedModifier; }
    Entity chaseEntity() { return chaseEntity; }
    BlockPos currentFeetPos() { return terrain.feetPosition(); }
    double standY(BlockPos pos) { return terrain.standY(pos); }
    boolean canStand(BlockPos pos) { return terrain.standable(pos, true); }
    boolean isClimbable(BlockPos pos) { return terrain.ladder(pos); }

    private boolean serverThread() {
        return !level.isRemote && level.getMinecraftServer() != null && level.getMinecraftServer().isCallingFromMinecraftThread();
    }

    public Path createPath(BlockPos target, int accuracy) {
        if (!serverThread() || target == null || !terrain.loaded(target)) return null;
        BlockPos goal = terrain.resolveTarget(target, wallMode && !returningHome());
        if (TacticsRuntime.redirects(npc)) return new DeferredPath(goal, currentFeetPos());
        if (mode == 7 && !trafficFallback && activeRoute != null && path != null && !path.isFinished() && sameGoal(activeFinalTarget, goal))
            return new DeferredPath(goal, currentFeetPos());
        BlockPos planningGoal = parkourRecovery.returning() ? planningTarget() : goal;
        if (!parkourRecovery.returning() && readyRoute != null
            && readyRoute.target().equals(grid(goal)) && readyIsUsable()) return toPath(readyRoute);
        prepare(planningGoal, accuracy);
        // CNPC goals expect a non-null query result. This token is never installed or followed.
        return new DeferredPath(goal, currentFeetPos());
    }

    public Path createPath(Entity entity, int accuracy) {
        if (!serverThread() || entity == null || entity.isDead) return null;
        Path result = createPath(predictTarget(entity), accuracy);
        return result == null ? null : new EntityQueryPath(result, entity);
    }

    public Path createPath(BlockPos pos, int accuracy, int range) { return createPath(pos, accuracy); }

    public Path createPath(Set<BlockPos> targets, int accuracy) { return createPath(targets.stream(), accuracy); }

    public Path createPath(Stream<BlockPos> targets, int accuracy) {
        if (!serverThread()) return null;
        BlockPos feet = currentFeetPos();
        return targets.filter(terrain::loaded).min(java.util.Comparator.comparingDouble(feet::distanceSq))
            .map(pos -> createPath(pos, accuracy)).orElse(null);
    }

    protected Path createPath(Set<BlockPos> targets, int range, boolean offsetUp, int accuracy) {
        return createPath(targets, accuracy);
    }

    protected Path createPath(Set<BlockPos> targets, int range, boolean offsetUp, int accuracy, float distance) {
        return createPath(targets, accuracy);
    }

    @Override public boolean tryMoveToXYZ(double x, double y, double z, double speed) {
        if (!serverThread() || !Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) return false;
        if (TacticsRuntime.redirects(npc)) return true;
        chaseEntity = null;
        return requestMove(new BlockPos(x, y, z), speed);
    }

    @Override public boolean tryMoveToEntityLiving(Entity entity, double speed) {
        if (!serverThread() || entity == null || entity.isDead) return false;
        if (TacticsRuntime.redirects(npc)) return true;
        chaseEntity = entity;
        return requestMove(predictTarget(entity), speed);
    }

    @Override public boolean setPath(Path supplied, double speed) {
        if (!serverThread()) return false;
        if (TacticsRuntime.redirects(npc)) return true;
        if (supplied == null) { clearPath(); return false; }
        // Replan externally supplied paths too, so all custom routes use the same thread boundary.
        chaseEntity = supplied instanceof EntityQueryPath ? ((EntityQueryPath)(supplied)).entity : null;
        return requestMove(pathTarget(supplied), speed);
    }

    public void setSpeed(double speed) { speedModifier = normalizeSpeed(speed); }

    private double normalizeSpeed(double speed) {
        double normalized = Double.isFinite(speed) ? MathHelper.clamp(speed, 0.05, 4.0) : 1.0;
        boolean walkingOnly = (wallMode || mode == 3 || mode >= 5) && !((IDataAIPathfinding) npc.ais).npcpathfindinglegacy$getAllowSprint();
        return walkingOnly ? Math.min(1.0, normalized) : normalized;
    }

    private boolean requestMove(BlockPos target, double speed) {
        if (!serverThread() || target == null || !terrain.loaded(target)) return false;
        BlockPos goal = terrain.resolveTarget(target, wallMode && !returningHome());
        boolean changed = requestedTarget == null || requestedTarget.distanceSq(goal) > 4;
        requestedTarget = goal;
        speedModifier = normalizeSpeed(speed);
        if (returningHome() && AttachmentState.of(npc).attached() && arrivedAt(goal, 0.8))
            AttachmentState.of(npc).detach();
        if ((combatMode() || wallMode) && holdFiringPosition()) return true;
        if (changed) { failedSearches = 0; retryTicks = 0; }
        if (hasArrived()) { finishNavigation(); return true; }
        if (controlledMode() && legacyMovement.busy()) return true;
        goal = planningTarget();
        if (activeRoute != null && path != null && !path.isFinished()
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
            ((IDataAIPathfinding)(npc.ais)).npcpathfindinglegacy$getJumpTendency(), ((IDataAIPathfinding)(npc.ais)).npcpathfindinglegacy$getParkourMaxDist(),
            NpcPathfindingConfig.maxDropHeight, NpcPathfindingConfig.maxSearchNodes, data.npcpathfindinglegacy$getWallPreference());
    }

    private void prepare(BlockPos target, int accuracy) {
        prepareFrom(currentFeetPos(), target, accuracy, false);
    }

    private static boolean sameGoal(BlockPos previous, BlockPos current) {
        return previous != null && previous.distanceSq(current) <= 4;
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
                grid(start), grid(target))), false) : target.toImmutable();
            pendingFinalTarget = target.toImmutable(); pendingPrefetch = prefetch;
            pendingStart = grid(start);
            pendingAccuracy = Math.max(0, Math.min(4, accuracy));
            // Vary only equal-cost choices during combat/chase. Coordinate patrols keep their stable route semantics.
            pendingTieSeed = chaseEntity != null || TacticsRuntime.active(npc) ? npc.getRNG().nextInt() : 0;
            pendingSettings = current;
            pendingTactics = currentTactics;
            failedEdges.entrySet().removeIf(entry -> entry.getValue() <= level.getTotalWorldTime());
            pendingFailures = top.npcpathfindinglegacy.compat.Immutable.copySet(failedEdges.keySet());
            snapshot = terrain.begin(start, pendingTarget);
            workStartedTick = level.getTotalWorldTime();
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
            || level.getTotalWorldTime() - workStartedTick > (snapshot != null ? 800 : 200)) {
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
                if (wallMode) workStartedTick = level.getTotalWorldTime();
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
            if (result != null && !result.steps().isEmpty() && (result.reached() || result.steps().size() >= 2)) {
                readyRoute = result; readyTactics = pendingTactics; readyTick = level.getTotalWorldTime();
                readyFinalTarget = pendingFinalTarget; readyPrefetch = pendingPrefetch;
            } else { failedSearches++; retryTicks = Math.min(60, 6 + failedSearches * 4); }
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
        return readyRoute != null && level.getTotalWorldTime() - readyTick <= (readyPrefetch ? 200 : 40)
            && readyRoute.steps().get(0).position().equals(grid(currentFeetPos()))
            && (readyRoute.steps().get(0).support() == null || readyRoute.steps().get(0).support() == AttachmentState.of(npc).up())
            && tacticsCompatible(readyTactics, combatTactics())
            && routeIsValid(readyRoute);
    }

    private boolean routeIsValid(PlannedRoute route) {
        if (route.steps().get(0).support() != null) {
            AttachmentState state = AttachmentState.of(npc);
            PlannedRoute.Step previous = null;
            for (PlannedRoute.Step step : route.steps()) {
                if (step.action() == Action.STEP || step.action() == Action.DROP || step.action() == Action.LADDER) {
                    if (!terrain.standable(block(step.position()),true)) return false;
                } else if (!state.valid(vector(step.foot()),step.support())) return false;
                if (previous != null && previous.support() != step.support()
                    && !state.canTurn(vector(previous.foot()),previous.support(),vector(step.foot()),step.support())) return false;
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
        path = toPath(route); activeRoute = route; failedSearches = 0; stuckTicks = 0; trafficFallback = false;
        activeTactics = readyTactics;
        activeFinalTarget = readyFinalTarget;
        lastProgressPosition = npc.getPositionVector();
    }

    private BlockPos planningTarget() {
        return block(parkourRecovery.target(grid(requestedTarget)));
    }

    private void finishReturn() {
        parkourRecovery.returned();
        path = null; activeRoute = null; readyRoute = null;
        cancelWork(); legacyMovement.reset();
        retryTicks = 0; failedSearches = 0; stuckTicks = 0;
        haltMovement();
    }

    @Override public void onUpdateNavigation() {
        if (!serverThread()) return;
        refreshBodyDimensions();
        trafficDirectMotion = false;
        if (!npc.isEntityAlive() || npc.isDead) { clearPath(); return; }
        if (TacticsRuntime.holdsPosition(npc)) { clearPath(); holdWallPosition(); return; }
        tick++;
        if (retryTicks > 0) retryTicks--;
        reconcileReturnTarget();
        Entity target=npc.getAttackTarget();
        if (chaseEntity!=null && target!=null && target!=chaseEntity) {
            chaseEntity=target;
            cancelWork(); readyRoute=null; path=null; activeRoute=null;
            readyTactics=null; activeTactics=null; readyFinalTarget=null; activeFinalTarget=null;
            failedEdges.clear(); retryTicks=0; failedSearches=0;
            haltMovement();
        }
        if (requestedTarget == null) { holdWallPosition(); return; }
        if (chaseEntity != null) {
            if (chaseEntity.isDead || !chaseEntity.isEntityAlive()) { clearPath(); return; }
            requestedTarget = terrain.resolveTarget(predictTarget(chaseEntity), wallMode);
        }
        if (waitingForLanding) {
            if (!npc.onGround && !(wallMode && AttachmentState.of(npc).attached())) { haltMovement(); return; }
            waitingForLanding=false; retryTicks=0;
        }
        pollWork();
        if ((combatMode() || wallMode) && holdFiringPosition()) return;
        if (hasArrived()) { finishNavigation(); return; }
        if (controlledMode() && legacyMovement.tick()) { trafficDirectMotion = true; return; }
        if (parkourRecovery.returning() && arrivedAt(planningTarget(), 0.1)) finishReturn();
        if (recoveryTicks > 0) { applyRecovery(); trafficDirectMotion = true; return; }
        if (readyRoute != null) {
            boolean targetMatches = mode == 7 ? sameGoal(readyFinalTarget, planningTarget())
                : readyRoute.target().distanceSquared(grid(planningTarget())) <= 4;
            if ((targetMatches || TacticsRuntime.active(npc) && !readyPrefetch) && readyIsUsable() && (!readyPrefetch || path == null || path.isFinished())) {
                install(readyRoute); readyRoute = null;
            } else if (!targetMatches || level.getTotalWorldTime() - readyTick > (readyPrefetch ? 200 : 40)
                || !readyPrefetch) readyRoute = null;
        }
        if (path == null || path.isFinished()) {
            if (failedSearches >= 8 && retryTicks == 0) { finishNavigation(); return; }
            activeRoute = null; prepare(planningTarget(), 0); haltMovement(); holdWallPosition(); return;
        }
        if (TrafficController.holdNavigation(npc)) { haltMovement(); return; }
        if (!nextStepValid()) { recoverJump(null, null); return; }
        prefetchSegment();
        followRoute();
        if (path == null || path.isFinished()) return;
        if (wallMode) {
            PlannedRoute.Step step = activeRoute.steps().get(path.getCurrentPathIndex());
            if (step.support() != null && (step.action() == Action.WALK || step.action() == Action.WALL)) {
                if (step.support() == SupportDirection.UP && !AttachmentState.of(npc).attached() && !npc.onGround) {
                    if (!groundMovement.followLadder()) groundMovement.follow();
                    return;
                }
                groundMovement.reset(); wallMovement.reset();
                if (!AttachmentState.of(npc).drive(nextPosition(),step.support(),speedModifier)) { recoverJump(null,null); return; }
            } else if (nextAction() == Action.WALL) { groundMovement.reset(); wallMovement.follow(); }
            else {
                AttachmentState.of(npc).releaseGround();
                wallMovement.reset(); if (!groundMovement.followLadder()) groundMovement.follow();
            }
        }
        else if (groundMovement.followLadder()) trafficDirectMotion = true;
        else if (mode == 3 || mode >= 5) groundMovement.follow();
        else if (combatMode() && nextAction() != Action.PARKOUR && nextAction() != Action.STEP) groundMovement.follow();
        else {
            if (combatMode()) groundMovement.reset();
            Vec3d next = nextPosition();
            npc.getMoveHelper().setMoveTo(next.x, next.y, next.z, speedModifier);
            legacyMovement.applyEnhancedMovement();
        }
        trafficDirectMotion = surfaceControlled() || legacyMovement.busy() || wallMovement.directMotion() || groundMovement.directMotion()
            || (controlledMode() && npc.getMoveHelper().getSpeed() == 0 && npc.isOnLadder())
            || (controlledMode() && npc.motionY > 0.25);
        trackProgress();
    }

    private boolean nextStepValid() {
        BlockPos pos = nextBlock(path);
        if (wallMode && activeRoute != null) {
            PlannedRoute.Step step = activeRoute.steps().get(path.getCurrentPathIndex());
            if (step.support() != null) {
                if (step.action() == Action.STEP || step.action() == Action.DROP || step.action() == Action.LADDER) return terrain.standable(pos,true);
                AttachmentState state = AttachmentState.of(npc);
                if (step.support() == SupportDirection.UP && !state.attached() && !npc.onGround) return terrain.standable(pos,true);
                if (state.up() != step.support()) return state.valid(vector(step.foot()),step.support());
                return state.line(npc.getPositionVector(),vector(step.foot()),step.support());
            }
        }
        if (wallMode && activeRoute != null && path.getCurrentPathIndex() > 0) {
            PlannedRoute.Step previous = activeRoute.steps().get(path.getCurrentPathIndex() - 1);
            if (previous.action() == nextAction() && pos.distanceSq(block(previous.position())) > 2) {
                if (nextAction() == Action.WALK && npc.onGround
                    && !terrain.groundLineClear(npc.getPositionVector(), nextPosition())) return false;
                if ((nextAction() == Action.WALL || nextAction() == Action.LADDER)
                    && !terrain.climbLineClear(block(previous.position()), pos, nextAction() == Action.LADDER)) return false;
            }
        }
        if (mode == 5 && npc.onGround && nextAction() == Action.WALK && pos.distanceSq(currentFeetPos()) > 2
            && !terrain.groundLineClear(npc.getPositionVector(), nextPosition())) return false;
        return nextAction() == Action.WALL ? terrain.bodyClear(pos)
            && (terrain.wallDirection(pos) != null || terrain.standable(pos, false)) : terrain.standable(pos, true);
    }

    private void followRoute() {
        while (path != null && !path.isFinished()) {
            Vec3d next = nextPosition();
            PlannedRoute.Step step = activeRoute.steps().get(path.getCurrentPathIndex());
            if (wallMode && step.support() != null && (step.action() == Action.WALK || step.action() == Action.WALL)) {
                AttachmentState state = AttachmentState.of(npc);
                if (state.up() != step.support()) {
                    if (!state.canTurn(npc.getPositionVector(),state.up(),next,step.support()) || !state.attach(step.support(),next)) {
                        recoverJump(null,null); return;
                    }
                }
                if (npc.getPositionVector().distanceTo(next) > 0.025) return;
                if (path.getCurrentPathIndex()==activeRoute.steps().size()-1 && activeRoute.reached()
                    && chaseEntity!=null && chaseEntity==npc.getAttackTarget()) {
                    CombatTactics tactics=combatTactics();
                    if (tactics!=null) {
                        Vec3d offset=next.subtract(npc.getPositionVector());
                        double distance=tactics.distanceFrom(npc.getEntityBoundingBox().offset(offset.x,offset.y,offset.z),
                            new TerrainSnapshot.Point(next.x,next.y,next.z));
                        if (distance<tactics.minimumRange() || distance>tactics.maximumRange()) updatePath();
                        return;
                    }
                }
                path.incrementPathIndex(); continue;
            }
            double dx = npc.posX - next.x, dz = npc.posZ - next.z;
            boolean returningToTakeoff = parkourRecovery.returning() && nextBlock(path).equals(planningTarget());
            boolean finalCoordinate=controlledMode() && chaseEntity==null && activeRoute.reached()
                && path.getCurrentPathIndex()==activeRoute.steps().size()-1;
            double radiusSquared = returningToTakeoff || finalCoordinate ? 0.01 : 0.09;
            if (dx * dx + dz * dz > radiusSquared || Math.abs(npc.getEntityBoundingBox().minY - next.y) > 0.35) return;
            if (!wallMode && nextAction() == Action.PARKOUR && !npc.onGround) return;
            path.incrementPathIndex();
        }
        wallMovement.reset();
        if (activeRoute != null && activeRoute.reached()
            && activeRoute.target().equals(grid(planningTarget()))
            && !(wallMode && chaseEntity!=null && chaseEntity==npc.getAttackTarget() && combatTactics()!=null)) {
            if (parkourRecovery.returning()) finishReturn();
            else finishNavigation();
        }
    }

    Vec3d nextPosition() {
        if (wallMode && activeRoute != null) {
            PlannedRoute.Step step = activeRoute.steps().get(path.getCurrentPathIndex());
            if (step.foot() != null) return vector(step.foot());
        }
        BlockPos pos = nextBlock(path);
        Vec3d target = terrain.nodePosition(pos);
        return target;
    }

    Action nextAction() {
        int index = path == null ? -1 : path.getCurrentPathIndex();
        return activeRoute != null && index >= 0 && index < activeRoute.steps().size()
            ? activeRoute.steps().get(index).action() : Action.WALK;
    }

    public BlockPos getTargetPos() { return requestedTarget != null ? planningTarget() : pendingTarget; }

    @Override public void updatePath() {
        if (!serverThread() || requestedTarget == null) return;
        cancelWork(); readyRoute = null;
        if (!legacyMovement.busy()) { path = null; activeRoute = null; }
        retryTicks = 0; prepare(planningTarget(), 0);
    }

    public void trafficReplan() {
        if (!serverThread() || requestedTarget == null) return;
        trafficFallback = true;
        updatePath();
    }

    /** Invalidate pre-hit work without losing the destination or overwriting native velocity. */
    public void onExternalKnockback() {
        if (!serverThread()) return;
        Entity target=npc.getAttackTarget();
        if (target!=null && target.isEntityAlive() && !target.isDead && (chaseEntity!=null || requestedTarget==null)) chaseEntity=target;
        if (chaseEntity!=null && chaseEntity.isEntityAlive() && !chaseEntity.isDead)
            requestedTarget=terrain.resolveTarget(predictTarget(chaseEntity),wallMode);
        cancelWork(); path=null; activeRoute=null; readyRoute=null;
        pendingTactics=null; readyTactics=null; activeTactics=null;
        readyFinalTarget=null; activeFinalTarget=null;
        retryTicks=0; failedSearches=0; stuckTicks=0; recoveryTicks=0; failedEdges.clear();
        parkourRecovery.reset(); legacyMovement.reset(); wallMovement.reset(); groundMovement.reset();
        waitingForLanding=!npc.onGround && !(wallMode && (AttachmentState.of(npc).attached() || terrain.ladder(currentFeetPos())));
        haltMovement();
    }

    public boolean noPath() { return requestedTarget == null && (path == null || path.isFinished()); }

    private boolean hasArrived() {
        if (requestedTarget == null || (controlledMode() && legacyMovement.busy())
            || (!npc.onGround && !npc.isInWater() && !wallMode)) return false;
        if (returningHome() && AttachmentState.of(npc).attached()) return false;
        if (wallMode && chaseEntity != null && chaseEntity == npc.getAttackTarget() && combatTactics() != null) return false;
        // Landing/centering must finish before an arrival can release the movement lock.
        return arrivedAt(requestedTarget, controlledMode() ? 0.1 : wallMode ? 0.3 : 0.8);
    }

    private boolean arrivedAt(BlockPos target, double radius) {
        if (wallMode && AttachmentState.of(npc).attached()) {
            AttachmentState state = AttachmentState.of(npc);
            Vec3d point = terrain.surfaceFoot(target,state.up());
            return state.valid(npc.getPositionVector(),state.up()) && npc.getPositionVector().distanceTo(point) <= radius;
        }
        if (!npc.onGround && !npc.isInWater() && !(wallMode && terrain.bodyClear(currentFeetPos())
            && (terrain.wallDirection(currentFeetPos()) != null || terrain.ladder(currentFeetPos())))) return false;
        Vec3d point = terrain.nodePosition(target);
        double dx = npc.posX - point.x, dz = npc.posZ - point.z;
        return dx * dx + dz * dz <= radius * radius && Math.abs(npc.getEntityBoundingBox().minY - point.y) < 0.35;
    }

    private boolean returningHome() { return ReturnHomeState.target(npc) != null; }

    private void reconcileReturnTarget() {
        Vec3d home = ReturnHomeState.target(npc);
        if (home == null || requestedTarget == null || chaseEntity != null) return;
        BlockPos groundGoal = terrain.resolveTarget(new BlockPos(home.x,home.y,home.z),false);
        if (groundGoal.equals(requestedTarget)) return;
        requestedTarget = groundGoal;
        cancelWork(); readyRoute = null; path = null; activeRoute = null;
        readyTactics = null; activeTactics = null; readyFinalTarget = null; activeFinalTarget = null;
        failedSearches = 0; retryTicks = 0;
    }

    private void finishNavigation() {
        if (returningHome() && AttachmentState.of(npc).attached()) AttachmentState.of(npc).detach();
        clearPath(); holdWallPosition();
    }

    @Override public void clearPath() {
        super.clearPath(); path = null; requestedTarget = null; chaseEntity = null; activeRoute = null; readyRoute = null;
        pendingFinalTarget = null; readyFinalTarget = null; activeFinalTarget = null;
        activeTactics = null; readyTactics = null;
        cancelWork(); retryTicks = 0; failedSearches = 0; stuckTicks = 0; recoveryTicks = 0; failedEdges.clear();
        waitingForLanding = false; trafficFallback = false; trafficDirectMotion = false;
        parkourRecovery.reset();
        if (legacyMovement != null) legacyMovement.reset();
        if (wallMovement != null) wallMovement.reset();
        if (groundMovement != null) groundMovement.reset();
        if (npc != null && !level.isRemote) haltMovement();
    }

    private void cancelWork() {
        if (snapshot != null) { snapshot = null; AsyncPathService.endSnapshot(); }
        AsyncPathService.cancel(calculation); calculation = null; pendingTarget = null; pendingFinalTarget = null; pendingFailures = null;
    }

    void recoverJump(BlockPos takeoff, BlockPos landing) {
        if (takeoff != null && landing != null) {
            parkourRecovery.failed(grid(takeoff));
            if (failedEdges.size() >= 32) failedEdges.clear();
            failedEdges.put(new Edge(grid(takeoff), grid(landing)), level.getTotalWorldTime() + 80);
        }
        cancelWork(); readyRoute = null; path = null; activeRoute = null;
        legacyMovement.reset(); wallMovement.reset(); groundMovement.reset(); stuckTicks = 0; retryTicks = 2;
        haltMovement();
        top.npcpathfindinglegacy.compat.LegacyMath.motion(npc,0, top.npcpathfindinglegacy.compat.LegacyMath.motion(npc).y, 0);
        // Recovery never pushes an airborne NPC into a column; retries use its actual landing position.
        waitingForLanding = !npc.onGround && !(wallMode && (AttachmentState.of(npc).attached() || terrain.ladder(currentFeetPos())));
        if (wallMode && !waitingForLanding && !npc.onGround) { holdWallPosition(); return; }
        if (waitingForLanding || parkourRecovery.returning()) return;
        for (int[] d : TerrainSnapshot.HORIZONTAL) {
            BlockPos side = currentFeetPos().add(d[0], 0, d[1]);
            if (!terrain.standable(side, false)) continue;
            recoveryMotion = new Vec3d(d[0] * 0.12, 0, d[1] * 0.12); recoveryTicks = 5; break;
        }
    }

    private void applyRecovery() {
        recoveryTicks--; haltMovement();
        top.npcpathfindinglegacy.compat.LegacyMath.motion(npc,recoveryMotion.x, top.npcpathfindinglegacy.compat.LegacyMath.motion(npc).y, recoveryMotion.z); npc.velocityChanged = true;
        if (recoveryTicks == 0) { retryTicks = 0; lastProgressPosition = npc.getPositionVector(); }
    }

    private void trackProgress() {
        if (controlledMode() && legacyMovement.busy()) return;
        if (!trafficDirectMotion && npc.onGround && TrafficController.tracksProgress(npc)) return;
        if (path != null && !path.isFinished() && terrain.interactableDoor(nextBlock(path))) return;
        if (npc.getPositionVector().squareDistanceTo(lastProgressPosition) >= 0.0036) {
            lastProgressPosition = npc.getPositionVector(); stuckTicks = 0; return;
        }
        if (++stuckTicks >= NpcPathfindingConfig.stuckTicks) recoverJump(null, null);
    }

    void haltMovement() {
        if (wallMode) AttachmentState.of(npc).setMotion(Vec3d.ZERO);
        npc.getMoveHelper().setMoveTo(npc.posX, npc.posY, npc.posZ, 0);
        npc.setMoveForward(0); npc.setMoveStrafing(0);
        npc.setJumping(false);
        npc.setSprinting(false);
    }

    public void applyPostAiMovementLock() {
        if (!serverThread()) return;
        if (surfaceControlled()) {
            npc.setSprinting(maySprint() && AttachmentState.of(npc).motion().lengthSquared() > 1.0E-6);
            npc.setJumping(false); return;
        }
        if (TrafficController.overridesMovement(npc)) return;
        if (wallMode) {
            if (groundMovement.directMotion()) groundMovement.applyPostAiMovement();
            else wallMovement.applyPostAiMovement();
        }
        else if (groundMovement.directMotion() || mode == 3 || mode >= 5
            || (combatMode() && !legacyMovement.busy())) groundMovement.applyPostAiMovement();
        else if (recoveryTicks > 0) {
            haltMovement(); top.npcpathfindinglegacy.compat.LegacyMath.motion(npc,recoveryMotion.x, top.npcpathfindinglegacy.compat.LegacyMath.motion(npc).y, recoveryMotion.z);
            npc.velocityChanged = true;
        } else legacyMovement.applyPostAiMovementLock();
        if (!maySprint()) npc.setSprinting(false);
    }

    private BlockPos predictTarget(Entity entity) {
        BlockPos feet = terrain.feetPosition(entity);
        Vec3d lead = top.npcpathfindinglegacy.compat.LegacyMath.motion(entity).scale(4);
        double horizontal = Math.sqrt(lead.x * lead.x + lead.z * lead.z);
        double scale = horizontal > 4 ? 4 / horizontal : 1;
        BlockPos predicted = new BlockPos(entity.posX + lead.x * scale, feet.getY(),
            entity.posZ + lead.z * scale);
        // A grounded target stays on its actual platform when prediction runs beyond the edge.
        return entity.onGround && (!terrain.standable(predicted, !wallMode)
            || Math.abs(standY(predicted) - entity.getEntityBoundingBox().minY) > 0.35) ? feet : predicted;
    }

    private CombatTactics combatTactics() {
        if (wallMode && !parkourRecovery.returning() && chaseEntity != null && chaseEntity == npc.getAttackTarget() && npc.ais.onAttack == 0) {
            boolean ranged = npc.inventory.getProjectile() != null && (npc.stats.ranged.getMeleeRange() <= 0
                || !npc.isInRange(chaseEntity, npc.stats.ranged.getMeleeRange()));
            double range = ranged ? npc.stats.ranged.getRange() * 0.95 : npc.stats.melee.getRange();
            return new CombatTactics(grid(terrain.feetPosition(chaseEntity)), false, 0, range,
                !ranged || npc.stats.ranged.getFireType() != 2,
                new TerrainSnapshot.Point(chaseEntity.posX, chaseEntity.getEntityBoundingBox().minY, chaseEntity.posZ),
                AttachmentState.of(npc).localBox().maxY * 0.85, chaseEntity.getEyeHeight(),
                ranged ? null : chaseEntity.getEntityBoundingBox());
        }
        if (!combatMode() || parkourRecovery.returning() || TacticsRuntime.active(npc) || TacticsRuntime.noTactic(npc)) return null;
        Entity threat = npc.getAttackTarget();
        if (threat == null || !threat.isEntityAlive() || threat.isDead) return null;
        boolean retreat = npc.ais.onAttack == 1 || npc.ais.onAttack == 2
            || (npc.ais.onAttack == 0 && npc.ais.tacticalVariant == 3 && chaseEntity == null);
        if (retreat) return new CombatTactics(grid(terrain.feetPosition(threat)), true, 0, 0);
        if (npc.ais.onAttack != 0 || chaseEntity != threat || npc.inventory.getProjectile() == null) return null;
        double maxRange = Math.min(32, npc.stats.ranged.getRange()) * 0.9;
        double minRange = Math.min(maxRange * 0.6, Math.max(2, npc.stats.ranged.getMeleeRange() + 1));
        return maxRange <= 1 ? null : new CombatTactics(grid(terrain.feetPosition(threat)), false, minRange, maxRange);
    }

    private static boolean tacticsCompatible(CombatTactics previous, CombatTactics current) {
        if (previous == null || current == null) return previous == current;
        return previous.retreat() == current.retreat() && previous.minimumRange() == current.minimumRange()
            && previous.requiresSight() == current.requiresSight()
            && previous.eyeHeight() == current.eyeHeight() && previous.targetEyeHeight() == current.targetEyeHeight()
            && previous.maximumRange() == current.maximumRange()
            && previous.threat().distanceSquared(current.threat()) <= 4;
    }

    private boolean holdFiringPosition() {
        if ((!npc.onGround && !wallMode) || legacyMovement.busy() || parkourRecovery.returning()) return false;
        if (wallMode && !npc.onGround && !AttachmentState.of(npc).attached() && !terrain.ladder(currentFeetPos())) return false;
        CombatTactics tactics = combatTactics();
        if (tactics == null || !tactics.ranged()) return false;
        double distance = tactics.exactThreatBox()!=null ? CombatTactics.distance(npc.getEntityBoundingBox(),chaseEntity.getEntityBoundingBox())
            : Math.sqrt(npc.getDistanceSq(chaseEntity));
        if (distance < tactics.minimumRange() || distance > tactics.maximumRange()
            || tactics.requiresSight() && !npc.getEntitySenses().canSee(chaseEntity)) return false;
        cancelWork(); readyRoute = null; path = null; activeRoute = null;
        haltMovement(); top.npcpathfindinglegacy.compat.LegacyMath.motion(npc,0, top.npcpathfindinglegacy.compat.LegacyMath.motion(npc).y, 0);
        holdWallPosition();
        return true;
    }

    private void holdWallPosition() {
        if (!wallMode) return;
        if (AttachmentState.of(npc).attached()) { AttachmentState.of(npc).setMotion(Vec3d.ZERO); trafficDirectMotion = true; return; }
        wallMovement.reset(); groundMovement.reset();
        if (!npc.onGround && terrain.ladder(currentFeetPos())) {
            wallMovement.hold(); trafficDirectMotion = true;
        }
    }

    private static GridPos grid(BlockPos pos) { return new GridPos(pos.getX(), pos.getY(), pos.getZ()); }
    private static Vec3d vector(TerrainSnapshot.Point point) { return new Vec3d(point.x(),point.y(),point.z()); }
    private static BlockPos block(GridPos pos) { return new BlockPos(pos.x(), pos.y(), pos.z()); }

    private static Path toPath(PlannedRoute route) {
        ArrayList<PathPoint> nodes = new ArrayList<>();
        for (PlannedRoute.Step step : route.steps()) {
            GridPos pos = step.position(); nodes.add(new PathPoint(pos.x(), pos.y(), pos.z()));
        }
        return new RoutePath(nodes, block(route.target()), route.reached());
    }


    @Override public Path getPathToPos(BlockPos pos) { return createPath(pos,0); }
    @Override public Path getPathToEntityLiving(Entity entity) { return createPath(entity,0); }
    @Override public Path getPath() { return path; }
    private static BlockPos nextBlock(Path path) {
        PathPoint node=path.getPathPointFromIndex(path.getCurrentPathIndex());return new BlockPos(node.x,node.y,node.z);
    }
    private static BlockPos pathTarget(Path path) {
        if (path instanceof RoutePath) return ((RoutePath)path).target;
        PathPoint end=path.getFinalPathPoint();return end==null ? null : new BlockPos(end.x,end.y,end.z);
    }
    private static class RoutePath extends Path {
        final BlockPos target;final boolean reached;
        RoutePath(java.util.List<PathPoint> nodes,BlockPos target,boolean reached) {
            super(nodes.toArray(new PathPoint[0]));this.target=target;this.reached=reached;
        }
    }

    private static final class DeferredPath extends RoutePath {
        DeferredPath(BlockPos target, BlockPos start) {
            super(top.npcpathfindinglegacy.compat.Immutable.list(new PathPoint(start.getX(), start.getY(), start.getZ())), target, false);
        }
    }

    private static final class EntityQueryPath extends RoutePath {
        final Entity entity;
        EntityQueryPath(Path query, Entity entity) {
            super(copyNodes(query), pathTarget(query), query instanceof RoutePath && ((RoutePath)query).reached);
            this.entity = entity;
        }

        private static ArrayList<PathPoint> copyNodes(Path query) {
            ArrayList<PathPoint> nodes = new ArrayList<>(query.getCurrentPathLength());
            for (int i = 0; i < query.getCurrentPathLength(); i++) nodes.add(query.getPathPointFromIndex(i));
            return nodes;
        }
    }
}
