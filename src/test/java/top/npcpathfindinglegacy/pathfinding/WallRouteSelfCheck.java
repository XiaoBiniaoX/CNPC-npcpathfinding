package top.npcpathfindinglegacy.pathfinding;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import top.npcpathfindinglegacy.pathfinding.PlannedRoute.Action;
import top.npcpathfindinglegacy.pathfinding.PlannedRoute.Step;

/** Mode 2 behavior checks, including independent candidates and post-smoothing costs. */
final class WallRouteSelfCheck {
    private static final int SOLID = TerrainSnapshot.SUPPORT | TerrainSnapshot.WALL_NORTH
        | TerrainSnapshot.WALL_SOUTH | TerrainSnapshot.WALL_WEST | TerrainSnapshot.WALL_EAST;
    static void run() {
        settingsPersistence();
        Fixture lane = new Fixture(35, 8, 3);
        lane.floor();
        for (int x = 0; x < 35; x++) for (int y = 1; y < 5; y++) lane.set(x, y, 0, SOLID);
        GridPos start = new GridPos(1, 1, 1), goal = new GridPos(33, 1, 1);
        for (int preference = 1; preference <= 4; preference++) {
            PlannedRoute route = plan(lane, preference, start, goal, null);
            require(route != null && route.reached(), "Preference " + preference + " must reach the destination");
            require(wall(route) == (preference >= 3), "Preference " + preference + " must choose the expected route: " + route);
            require(new HashSet<>(route.steps().stream().map(Step::position).toList()).size() == route.steps().size(),
                "No repeated coordinates to qualify as a climbing route");
        }
        PlannedRoute shortWall = plan(lane, 4, start, start.offset(4, 0, 0), null);
        require(shortWall.reached() && wall(shortWall), "Strict wall preference must override a cheaper complete ground route");
        Fixture flat = new Fixture(10, 5, 3); flat.floor();
        PlannedRoute fallback = plan(flat, 4, new GridPos(1, 1, 1), new GridPos(8, 1, 1), null);
        require(fallback.reached() && !wall(fallback), "No walls: preference 4 must fall back to ground");

        Fixture ledge = new Fixture(7, 10, 3); ledge.floor();
        for (int x = 2; x < 7; x++) for (int y = 1; y <= 3; y++) for (int z = 0; z < 3; z++) ledge.set(x, y, z, SOLID);
        GridPos base = new GridPos(1, 1, 1), top = new GridPos(4, 4, 1);
        PlannedRoute climbOnly = plan(ledge, 1, base, top, null);
        require(climbOnly.reached() && wall(climbOnly), "Preference 1 must fall back when pure ground cannot reach");
        for (int y = 1; y <= 3; y++) ledge.set(1, y, 1, TerrainSnapshot.BODY | TerrainSnapshot.LADDER);
        PlannedRoute ladder = plan(ledge, 2, base, top, null);
        require(ladder.reached() && ladder.steps().stream().anyMatch(s -> s.action() == Action.LADDER),
            "Wall mode must compare and execute the cheaper ladder candidate");

        Fixture detour = new Fixture(9, 6, 8); detour.floor();
        for (int z = 0; z <= 5; z++) detour.set(4, 1, z, 0);
        PlannedRoute around = plan(detour, 2, new GridPos(1, 1, 3), new GridPos(7, 1, 3), null);
        require(around.reached() && around.cost() > 8, "Cost must include the actual detour, not the six-block target distance");
        double measured = 0;
        for (int i = 1; i < around.steps().size(); i++) measured += Math.sqrt(around.steps().get(i - 1).position().distanceSquared(around.steps().get(i).position()));
        close(around.cost(), measured, "Ground cost must be recomputed after smoothing");

        Fixture wall = new Fixture(8, 15, 7);
        for (int y = 0; y < 12; y++) for (int z = 0; z < 7; z++) wall.set(0, y, z, SOLID);
        GridPos a = new GridPos(1, 2, 1), b = new GridPos(1, 6, 5);
        PlannedRoute diagonal = plan(wall, 3, a, b, null);
        require(diagonal.reached() && diagonal.steps().size() == 2 && diagonal.steps().stream().allMatch(s -> s.action() == Action.WALL),
            "Pure wall candidate must smooth diagonally in Y and Z");
        close(diagonal.cost(), Math.sqrt(32), "Pure wall cost must use actual 3D segment length");
        wall.set(0, 4, 3, 0); wall.set(0, 5, 3, 0);
        require(!wall.freeze().climbLineClear(a, b, false), "A shortcut must not cross a missing attachment");
        wall.set(0, 4, 3, SOLID); wall.set(0, 5, 3, SOLID); wall.set(1, 5, 3, 0);
        require(!wall.freeze().climbLineClear(a, b, false), "A shortcut must sweep the whole body");
        wall.set(1, 5, 3, TerrainSnapshot.BODY);

        GridPos threat = new GridPos(5, 7, 3);
        CombatTactics ranged = new CombatTactics(threat, false, 0, 5, true,
            new TerrainSnapshot.Point(5.8, 7, 3.5), 1.6, 1.6);
        PlannedRoute attack = plan(wall, 3, new GridPos(1, 2, 3), threat, ranged);
        require(attack != null && attack.reached() && wall(attack), "Reach a firing position on an otherwise unsupported wall");
        require(ranged.accepts(wall.freeze(), attack.steps().get(attack.steps().size() - 1).position()), "Firing endpoint must satisfy exact range and sight");
        CombatTactics melee = new CombatTactics(new GridPos(2, 7, 3), false, 0, 1.8);
        PlannedRoute meleeRoute = plan(wall, 3, new GridPos(1, 2, 3), melee.threat(), melee);
        require(meleeRoute != null && meleeRoute.reached() && wall(meleeRoute), "Melee attack range must also accept a wall endpoint");
        for (int y = 0; y < 15; y++) for (int z = 0; z < 7; z++) wall.set(3, y, z, SOLID);
        PlannedRoute occluded = plan(wall, 3, new GridPos(1, 2, 3), threat, ranged);
        require(occluded == null || !occluded.reached(), "In-range position behind an opaque wall must not count as attack-ready");
        CombatTactics indirect = new CombatTactics(threat, false, 0, 5, false, ranged.exactThreat(), 1.6, 1.6);
        require(plan(wall, 3, new GridPos(1, 2, 3), threat, indirect).reached(), "Indirect fire preserves the native visibility exception");

        GridPos attachedNode = new GridPos(1, 2, 3);
        TerrainSnapshot.Point attachedFoot = new TerrainSnapshot.Point(1.001, 2.9, 3.5);
        TerrainSnapshot.Point attachedEyes = new TerrainSnapshot.Point(2.531, 2.9, 3.5);
        TerrainSnapshot attachedTerrain = new TerrainSnapshot(new GridPos(0, 0, 0), wall.x, wall.y, wall.z,
            false, wall.blocks, 0.6, 1.8, 0.6, null, null, java.util.Map.of(),
            java.util.Map.of(attachedNode, attachedFoot));
        require(attachedTerrain.point(attachedNode, true).equals(attachedFoot)
            && attachedTerrain.eyePoint(attachedNode, true, 1.6).distance(attachedEyes) < 1.0E-6,
            "Frozen wall combat geometry must use the same transformed foot and support-normal eye point as attachment");
        CombatTactics attachedRange = new CombatTactics(threat, false, 0, 0.6, false,
            new TerrainSnapshot.Point(0.5, 2.9, 3.5), new TerrainSnapshot.Point(0.5, 2.9, 3.5),
            1.6, 1.6, 0);
        PlannedRoute attachedEndpoint = new WallRoutePlanner(attachedTerrain, settings(3), Set.of(), attachedRange, 0)
            .search(attachedNode, attachedNode, 0);
        require(attachedEndpoint != null && attachedEndpoint.reached() && attachedEndpoint.steps().size() == 1,
            "Wall route search must evaluate a combat endpoint using the attached foot point, not the upright grid center");
        CombatTactics occludedWallAttack = new CombatTactics(threat, false, 0, 5, true,
            new TerrainSnapshot.Point(0.5, 2.9, 3.5), new TerrainSnapshot.Point(0.5, 2.9, 3.5),
            1.6, 1.6, 0);
        require(!occludedWallAttack.accepts(attachedTerrain, attachedNode, true)
            && occludedWallAttack.acceptsDistance(2.0, true)
            && !occludedWallAttack.acceptsDistance(2.0, false),
            "Wall endpoints must use exact support-normal sight and revalidate sight outside the native no-sight distance");

        Fixture cost = new Fixture(4, 9, 3); cost.floor();
        for (int y = 1; y <= 3; y++) cost.set(2, y, 1, SOLID);
        PlannedRoute raw = new PlannedRoute(List.of(new Step(base, Action.WALK),
            new Step(base.above(), Action.WALL), new Step(base.offset(0, 2, 0), Action.WALL),
            new Step(new GridPos(2, 4, 1), Action.WALL)), new GridPos(2, 4, 1), true, 0);
        PlannedRoute priced = new WallRoutePlanner(cost.freeze(), settings(3), Set.of(), null, 0).smooth(raw);
        close(priced.cost(), 2 + Math.sqrt(2) + 4, "Entry and final landing must each pay the transition penalty");
        Thread.currentThread().interrupt();
        require(plan(lane, 3, start, goal, null) == null, "Canceled multimodal search must terminate");
        Thread.interrupted();
        System.out.println("Wall checks passed: four preferences/fallbacks, independent ground/ladder/wall/mixed routes, 3D lengths, final-exit penalty, smoothing/attachment, melee/ranged/LOS and cancellation");
    }
    private static RoutePlanner.Settings settings(int preference) { return new RoutePlanner.Settings(2, 50, 50, 0, 0, 10000, preference); }
    private static void settingsPersistence() {
        var data = new top.npcpathfindinglegacy.mixin.MixinDataAI() {};
        require(data.npcpathfindinglegacy$getWallPreference() == 3, "New NPCs default to preference 3");
        try {
            var read = top.npcpathfindinglegacy.mixin.MixinDataAI.class.getDeclaredMethod("npcpathfindinglegacy$readSettings",
                net.minecraft.nbt.CompoundTag.class, org.spongepowered.asm.mixin.injection.callback.CallbackInfo.class);
            var write = top.npcpathfindinglegacy.mixin.MixinDataAI.class.getDeclaredMethod("npcpathfindinglegacy$writeSettings",
                net.minecraft.nbt.CompoundTag.class, org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable.class);
            read.setAccessible(true); write.setAccessible(true);
            for (int value = 1; value <= 4; value++) {
                data.npcpathfindinglegacy$setWallPreference(value);
                var tag = new net.minecraft.nbt.CompoundTag();
                write.invoke(data, tag, new org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<>("save", false, tag));
                data.npcpathfindinglegacy$setWallPreference(3);
                read.invoke(data, tag, null);
                require(data.npcpathfindinglegacy$getWallPreference() == value, "NBT save/reload must preserve preference " + value);
            }
            read.invoke(data, new net.minecraft.nbt.CompoundTag(), null);
            require(data.npcpathfindinglegacy$getWallPreference() == 3, "Old NBT defaults to preference 3");
            var tag = new net.minecraft.nbt.CompoundTag(); tag.putInt("NPC_WallPreference", 99); read.invoke(data, tag, null);
            require(data.npcpathfindinglegacy$getWallPreference() == 4, "Clamp the NBT boundary once");
            data.npcpathfindinglegacy$setWallPreference(-5);
            require(data.npcpathfindinglegacy$getWallPreference() == 1, "Clamp edited preference at the input boundary");
        } catch (ReflectiveOperationException error) { throw new AssertionError("Production settings persistence", error); }
    }
    private static PlannedRoute plan(Fixture fixture, int preference, GridPos start, GridPos goal, CombatTactics combat) {
        return new RoutePlanner(fixture.freeze(), settings(preference), Set.of(), combat).search(start, goal, 0);
    }
    private static boolean wall(PlannedRoute route) { return route.steps().stream().anyMatch(s -> s.action() == Action.WALL); }
    private static void close(double actual, double expected, String message) { require(Math.abs(actual - expected) < 1.0E-6, message + ": " + actual + " != " + expected); }
    private static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }
    private static final class Fixture {
        final int x, y, z; final byte[] blocks;
        Fixture(int x, int y, int z) { this.x = x; this.y = y; this.z = z; blocks = new byte[x * y * z]; Arrays.fill(blocks, (byte)TerrainSnapshot.BODY); }
        void set(int px, int py, int pz, int flags) { blocks[(py * z + pz) * x + px] = (byte)flags; }
        void floor() { for (int px = 0; px < x; px++) for (int pz = 0; pz < z; pz++) set(px, 0, pz, SOLID); }
        TerrainSnapshot freeze() { return new TerrainSnapshot(new GridPos(0, 0, 0), x, y, z, 2, 0, false, blocks); }
    }
}
