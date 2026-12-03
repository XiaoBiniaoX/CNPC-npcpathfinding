package top.npcpathfindinglegacy.attachment;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import noppes.npcs.entity.EntityNPCInterface;
import top.npcpathfindinglegacy.NpcPathfindingConfig;
import top.npcpathfindinglegacy.pathfinding.IDataAIPathfinding;
import top.npcpathfindinglegacy.pathfinding.TerrainSnapshot.Point;

/** Per-host server authority. Direction is tracked by vanilla entity metadata, including late trackers. */
public final class AttachmentState {
    public static final EntityDataAccessor<Byte> FRAME = SynchedEntityData.defineId(EntityNPCInterface.class, EntityDataSerializers.BYTE);
    private final EntityNPCInterface npc;
    private SupportDirection up = SupportDirection.UP;
    private boolean attached;
    private Vec3 wanted = Vec3.ZERO;
    private Vec3 impulse = Vec3.ZERO;
    private SupportDirection previous = SupportDirection.UP;
    private int changedAt;

    public AttachmentState(EntityNPCInterface npc) { this.npc = npc; }
    public static AttachmentState of(EntityNPCInterface npc) { return ((Host)npc).npcpathfindinglegacy$attachment(); }
    public interface Host { AttachmentState npcpathfindinglegacy$attachment(); }
    public SupportDirection up() { return up; }
    public boolean attached() { return attached; }
    public boolean sideways() { return attached && up != SupportDirection.UP; }
    public static boolean enabled(EntityNPCInterface npc) {
        return NpcPathfindingConfig.enabled && npc.ais instanceof IDataAIPathfinding data
            && data.npcpathfindinglegacy$getMode() == 2 && npc.ais.movementType == 0
            && npc.isAlive() && !npc.isPassenger() && !npc.isInWater();
    }
    public AABB localBox() {
        var dimensions = npc.getDimensions(npc.getPose());
        if (dimensions instanceof AttachedDimensions attached)
            return localBox(attached.localWidth, attached.localHeight, attached.localDepth);
        AABB box = dimensions.makeBoundingBox(0, 0, 0);
        return localBox(box.getXsize(), box.getYsize(), box.getZsize());
    }
    private static AABB localBox(double width, double height, double depth) {
        return new AABB(-width / 2, 0, -depth / 2, width / 2, height, depth / 2);
    }
    public boolean inRange(Entity target, double range) {
        if (!sideways()) return npc.isInRange(target, range);
        if (target.getY() < npc.level().getMinBuildHeight()) return false;
        AABB body = npc.getBoundingBox(), other = target.getBoundingBox();
        double dx = Math.max(0, Math.max(body.minX - other.maxX, other.minX - body.maxX));
        double dy = Math.max(0, Math.max(body.minY - other.maxY, other.minY - body.maxY));
        double dz = Math.max(0, Math.max(body.minZ - other.maxZ, other.minZ - body.maxZ));
        return dx <= range && dy <= range && dz <= range;
    }
    public boolean contact(Vec3 foot, SupportDirection normal) {
        AABB local = localBox();
        // Thin slab immediately behind the entire foot pad; a nearby wall alone is insufficient.
        Point behind = new Point(foot.x - normal.x * 0.065, foot.y - normal.y * 0.065, foot.z - normal.z * 0.065);
        AABB pad = SupportGeometry.box(behind, normal, local.getXsize() * 0.85, 0.07, local.getZsize() * 0.85);
        for (BlockPos block : BlockPos.betweenClosed(BlockPos.containing(pad.minX, pad.minY, pad.minZ), BlockPos.containing(pad.maxX, pad.maxY, pad.maxZ))) {
            if (!npc.level().hasChunkAt(block)) continue;
            var state = npc.level().getBlockState(block);
            if (state.isFaceSturdy(npc.level(), block, net.minecraft.core.Direction.values()[normal.ordinal()])
                && state.getCollisionShape(npc.level(), block).toAabbs().stream().anyMatch(shape -> shape.move(block).intersects(pad))) return true;
        }
        return false;
    }
    public boolean valid(Vec3 foot, SupportDirection normal) {
        AABB local = localBox();
        AABB body = SupportGeometry.box(new Point(foot.x, foot.y, foot.z), normal, local.getXsize(), local.getYsize(), local.getZsize());
        for (BlockPos block : BlockPos.betweenClosed(BlockPos.containing(body.minX, body.minY, body.minZ), BlockPos.containing(body.maxX, body.maxY, body.maxZ)))
            if (!npc.level().hasChunkAt(block)) return false;
        return contact(foot, normal) && npc.level().noCollision(npc, body.deflate(1.0E-5));
    }
    public boolean line(Vec3 from, Vec3 to, SupportDirection normal) {
        int samples = Math.max(1, (int)Math.ceil(from.distanceTo(to) * 10));
        for (int i = 0; i <= samples; i++) if (!valid(from.lerp(to, i / (double)samples), normal)) return false;
        return true;
    }
    public boolean canTurn(Vec3 from, SupportDirection old, Vec3 to, SupportDirection next) {
        if (old.dot(next) != 0 || !valid(from, old) || !valid(to, next)) return false;
        AABB local = localBox();
        double h = local.getYsize() / 2;
        Vec3 oldCenter = from.add(old.x*h, old.y*h, old.z*h), newCenter = to.add(next.x*h, next.y*h, next.z*h);
        if (oldCenter.distanceTo(newCenter) <= 0.03 || from.distanceTo(to) <= 0.03) return true;
        double fromSpan = SupportGeometry.turnClearance(old, next, local.getXsize(), local.getYsize(), local.getZsize());
        double toSpan = SupportGeometry.turnClearance(next, old, local.getXsize(), local.getYsize(), local.getZsize());
        return from.add(-next.x * fromSpan, -next.y * fromSpan, -next.z * fromSpan)
            .distanceTo(to.add(-old.x * toSpan, -old.y * toSpan, -old.z * toSpan)) <= 0.03;
    }
    public boolean attach(SupportDirection normal, Vec3 foot) {
        if (!enabled(npc) || !valid(foot, normal)) return false;
        set(normal, true);
        npc.setPos(foot.x, foot.y, foot.z);
        npc.fallDistance = 0;
        return true;
    }
    public void setMotion(Vec3 world) { wanted = world; }
    public Vec3 motion() { return wanted; }
    public void beforeTick() {
        if (npc.level().isClientSide) return;
        if (attached && (!enabled(npc) || !valid(npc.position(), up))) detach();
        wanted = Vec3.ZERO;
    }
    public void detach() {
        if (!attached && up == SupportDirection.UP) return;
        AABB box = npc.getBoundingBox();
        set(SupportDirection.UP, false);
        // Restore vanilla feet from the old body's center, without a sideways anchor jump.
        AABB local = localBox();
        Vec3 center = box.getCenter();
        npc.setPos(center.x, center.y - local.getYsize() / 2, center.z);
        wanted = Vec3.ZERO;
        impulse = Vec3.ZERO;
    }
    public void addKnockback(Vec3 motion) { impulse = impulse.add(motion); }
    private void set(SupportDirection normal, boolean attached) {
        if (up == normal && this.attached == attached) return;
        previous = up; changedAt = npc.tickCount;
        up = normal; this.attached = attached;
        npc.getEntityData().set(FRAME, (byte)(attached ? normal.ordinal() + 1 : 0));
        refresh();
    }
    public void readTracked() {
        int value = npc.getEntityData().get(FRAME);
        SupportDirection next = value > 0 && value <= 6 ? SupportDirection.values()[value - 1] : SupportDirection.UP;
        if (up == next && attached == (value != 0)) return;
        previous = up; changedAt = npc.tickCount; up = next; attached = value != 0;
        refresh();
    }
    private void refresh() {
        Vec3 foot = npc.position();
        npc.refreshDimensions();
        npc.setPos(foot.x, foot.y, foot.z);
    }
    public org.joml.Quaternionf renderRotation(float partial) {
        float t = Math.min(1, (npc.tickCount - changedAt + partial) / 5.0f);
        return SupportGeometry.rotation(previous).slerp(SupportGeometry.rotation(up), t);
    }
    public boolean travel(Vec3 input) {
        if (!attached) return false;
        if (npc.level().isClientSide) { npc.calculateEntityAnimation(true); return true; }
        if (!enabled(npc) || !contact(npc.position(), up)) { detach(); return false; }
        npc.setSprinting(sprinting()); npc.setJumping(false); npc.fallDistance = 0;
        Point local = up.toLocal(wanted.x, wanted.y, wanted.z);
        Point world = up.toWorld(local.x(), Math.min(0, local.y()) - 0.08, local.z());
        Vec3 external = impulse;
        impulse = impulse.scale(0.5);
        if (impulse.lengthSqr() < 1.0E-5) impulse = Vec3.ZERO;
        Vec3 before = npc.position();
        float step = npc.maxUpStep(); npc.setMaxUpStep(0);
        npc.setOnGround(false);
        npc.move(MoverType.SELF, new Vec3(world.x() + external.x, world.y() + external.y, world.z() + external.z));
        npc.setMaxUpStep(step);
        Vec3 moved = npc.position().subtract(before);
        npc.setDeltaMovement(moved.scale(0.91));
        npc.setOnGround(up == SupportDirection.UP && npc.verticalCollisionBelow);
        npc.calculateEntityAnimation(true);
        if (wanted.lengthSqr() > 1.0E-6) {
            float yaw = (float)(Math.atan2(-local.x(), local.z()) * 180 / Math.PI);
            npc.setYRot(yaw); npc.yBodyRot = yaw;
        }
        if (npc.getTarget() != null) {
            Vec3 delta = npc.getTarget().getEyePosition().subtract(eyePosition());
            Point aim = up.toLocal(delta.x, delta.y, delta.z);
            npc.setYHeadRot((float)(Math.atan2(-aim.x(), aim.z()) * 180 / Math.PI));
            npc.setXRot((float)(-Math.atan2(aim.y(), Math.hypot(aim.x(), aim.z())) * 180 / Math.PI));
        }
        if (!contact(npc.position(), up)) detach();
        return true;
    }
    public void releaseGround() {
        if (up == SupportDirection.UP) { set(SupportDirection.UP, false); wanted = Vec3.ZERO; }
    }
    public boolean drive(Vec3 target, SupportDirection normal, double speed) {
        if (up != normal || !valid(npc.position(), normal)) return false;
        if (!attached && !attach(normal, npc.position())) return false;
        Vec3 delta = target.subtract(npc.position());
        double length = delta.length();
        boolean sprint = npc.ais instanceof IDataAIPathfinding data && data.npcpathfindinglegacy$getAllowSprint()
            && npc.getNavigation() instanceof top.npcpathfindinglegacy.pathfinding.EnhancedPathNavigator navigation
            && navigation.maySprint();
        double maxStep = sprint ? 0.20 : 0.16;
        setMotion(length < 1.0E-6 ? Vec3.ZERO : delta.scale(Math.min(0.5, Math.min(maxStep, speed * 0.14 * (sprint ? 1.25 : 1.0)) / length)));
        npc.setDeltaMovement(wanted); npc.hasImpulse = true;
        npc.getMoveControl().setWantedPosition(npc.getX(), npc.getY(), npc.getZ(), 0);
        npc.setZza(0); npc.setXxa(0); npc.setJumping(false); npc.setSprinting(sprinting());
        return true;
    }
    private boolean sprinting() {
        return wanted.lengthSqr() > 1.0E-6 && npc.getNavigation() instanceof top.npcpathfindinglegacy.pathfinding.EnhancedPathNavigator navigation
            && navigation.maySprint();
    }
    public Vec3 eyePosition() {
        double height = localBox().getYsize() * 0.85;
        return npc.position().add(up.x * height, up.y * height, up.z * height);
    }
    public float turnBody() {
        Point local = up.toLocal(npc.getX() - npc.xo, npc.getY() - npc.yo, npc.getZ() - npc.zo);
        double distance = Math.hypot(local.x(), local.z());
        if (distance > 0.01) npc.yBodyRot = (float)(Math.atan2(-local.x(), local.z()) * 180 / Math.PI);
        return (float)(distance * 3);
    }
    public void save(CompoundTag tag) { tag.putByte("NPC_SurfaceFrame", (byte)(attached ? up.ordinal() + 1 : 0)); }
    public void load(CompoundTag tag) {
        int value = tag.getByte("NPC_SurfaceFrame");
        if (value >= 1 && value <= 6) set(SupportDirection.values()[value - 1], true);
        else set(SupportDirection.UP, false);
    }
}
