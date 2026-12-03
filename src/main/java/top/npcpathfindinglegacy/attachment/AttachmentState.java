package top.npcpathfindinglegacy.attachment;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import noppes.npcs.entity.EntityNPCInterface;
import top.npcpathfindinglegacy.NpcPathfindingConfig;
import top.npcpathfindinglegacy.api.AttachmentApi;
import top.npcpathfindinglegacy.pathfinding.IDataAIPathfinding;

/** Server-authoritative attachment state mirrored to clients for rendering. */
public final class AttachmentState {
    private final EntityNPCInterface npc;
    private final EntityDataAccessor<Byte> frame;
    private SupportDirection up = SupportDirection.UP;
    private SupportDirection previous = SupportDirection.UP;
    private boolean attached;
    private Vec3 wanted = Vec3.ZERO;
    private Vec3 externalImpulse = Vec3.ZERO;
    private boolean knockbackPending;
    private int changedAt;

    public AttachmentState(EntityNPCInterface npc, EntityDataAccessor<Byte> frame) {
        this.npc = npc; this.frame = frame;
    }

    public interface Host { AttachmentState npcpathfindinglegacy$attachment(); }

    public static AttachmentState of(EntityNPCInterface npc) {
        return ((Host)npc).npcpathfindinglegacy$attachment();
    }

    public static boolean enabled(EntityNPCInterface npc) {
        return npc != null && NpcPathfindingConfig.enabled && npc.ais instanceof IDataAIPathfinding data
            && data.npcpathfindinglegacy$getMode() == 2 && npc.ais.movementType == 0
            && npc.isAlive() && !npc.isPassenger() && !npc.isInWater();
    }

    public SupportDirection up() { return up; }
    public boolean attached() { return attached; }
    public boolean knockbackPending() { return knockbackPending; }
    public boolean sideways() { return attached && up != SupportDirection.UP; }
    public Vec3 motion() { return wanted; }
    public void setMotion(Vec3 motion) { wanted = motion; }

    public boolean captureKnockback(Vec3 before, Vec3 after) {
        if (!attached) return false;
        Vec3 impulse = after.subtract(before);
        if (impulse.lengthSqr() <= 1.0E-8) return false;
        externalImpulse = externalImpulse.add(impulse);
        knockbackPending = true;
        return true;
    }

    public AABB localBox() {
        var size = AttachmentApi.getLocalDimensions(npc, npc.getPose());
        return AABB.ofSize(Vec3.ZERO, size.width(), size.height(), size.depth());
    }

    public boolean contact(Vec3 foot, SupportDirection normal) {
        AABB local = localBox();
        Vec3 behind = foot.subtract(normal.x * 0.065, normal.y * 0.065, normal.z * 0.065);
        AABB pad = SupportGeometry.box(behind, normal, local.getXsize() * 0.85, 0.07, local.getZsize() * 0.85);
        for (BlockPos block : BlockPos.betweenClosed(BlockPos.containing(pad.minX, pad.minY, pad.minZ),
            BlockPos.containing(pad.maxX, pad.maxY, pad.maxZ))) {
            if (!npc.level().hasChunkAt(block)) continue;
            var state = npc.level().getBlockState(block);
            if (state.isFaceSturdy(npc.level(), block, normal.direction())
                && state.getCollisionShape(npc.level(), block).toAabbs().stream()
                    .anyMatch(shape -> shape.move(block).intersects(pad))) return true;
        }
        return false;
    }

    public boolean valid(Vec3 foot, SupportDirection normal) {
        var size = AttachmentApi.getLocalDimensions(npc, npc.getPose());
        AABB body = SupportGeometry.box(foot, normal, size.width(), size.height(), size.depth());
        for (BlockPos block : BlockPos.betweenClosed(BlockPos.containing(body.minX, body.minY, body.minZ),
            BlockPos.containing(body.maxX, body.maxY, body.maxZ)))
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
        Vec3 oldCenter = from.add(old.x * h, old.y * h, old.z * h);
        Vec3 newCenter = to.add(next.x * h, next.y * h, next.z * h);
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

    /** Convert the existing upright wall-route anchor to the rotated body's support-plane anchor. */
    public Vec3 footFromWallAnchor(Vec3 anchor, SupportDirection normal, BlockPos supportBlock) {
        var size = AttachmentApi.getLocalDimensions(npc, npc.getPose());
        var state = npc.level().getBlockState(supportBlock);
        var shape = state.getCollisionShape(npc.level(), supportBlock).bounds().move(supportBlock);
        double x = anchor.x, y = anchor.y + size.height() / 2, z = anchor.z;
        if (normal.x != 0) x = (normal.x < 0 ? shape.minX : shape.maxX) + normal.x * 0.001;
        else if (normal.z != 0) z = (normal.z < 0 ? shape.minZ : shape.maxZ) + normal.z * 0.001;
        return new Vec3(x, y, z);
    }

    public boolean attachFromWallAnchor(SupportDirection normal, Vec3 anchor, BlockPos supportBlock) {
        return attach(normal, footFromWallAnchor(anchor, normal, supportBlock));
    }

    public void releaseGround() {
        if (attached || up != SupportDirection.UP) detach();
        wanted = Vec3.ZERO;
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
        wanted = length < 1.0E-6 ? Vec3.ZERO
            : delta.scale(Math.min(0.5, Math.min(maxStep, speed * 0.14 * (sprint ? 1.25 : 1.0)) / length));
        npc.setDeltaMovement(wanted);
        npc.hasImpulse = true;
        npc.getMoveControl().setWantedPosition(npc.getX(), npc.getY(), npc.getZ(), 0);
        npc.setZza(0); npc.setXxa(0); npc.setJumping(false);
        npc.setSprinting(sprinting());
        return true;
    }

    public void beforeTick() {
        if (npc.level().isClientSide) return;
        if (attached && (!enabled(npc) || !valid(npc.position(), up))) detach();
        wanted = Vec3.ZERO;
    }

    public void detach() {
        if (!attached && up == SupportDirection.UP) return;
        boolean knockedBack = knockbackPending;
        AABB box = npc.getBoundingBox();
        set(SupportDirection.UP, false);
        var local = localBox();
        Vec3 center = box.getCenter();
        npc.setPos(center.x, center.y - local.getYsize() / 2, center.z);
        wanted = Vec3.ZERO;
        externalImpulse = Vec3.ZERO;
        knockbackPending = false;
        if (knockedBack && npc.getNavigation() instanceof top.npcpathfindinglegacy.pathfinding.EnhancedPathNavigator navigation)
            navigation.attachmentKnockbackDetached();
    }

    public void readTracked() {
        int value = npc.getEntityData().get(frame);
        SupportDirection next = value > 0 && value <= 6 ? SupportDirection.values()[value - 1] : SupportDirection.UP;
        if (up == next && attached == (value != 0)) return;
        previous = up; changedAt = npc.tickCount; up = next; attached = value != 0;
        refresh();
    }

    public void save(CompoundTag tag) { tag.putByte("NPC_SurfaceFrame", (byte)(attached ? up.ordinal() + 1 : 0)); }

    public void load(CompoundTag tag) {
        int value = tag.getByte("NPC_SurfaceFrame");
        if (value >= 1 && value <= 6) set(SupportDirection.values()[value - 1], true);
        else set(SupportDirection.UP, false);
    }

    public org.joml.Quaternionf renderRotation(float partial) {
        float t = Math.min(1, (npc.tickCount - changedAt + partial) / 5.0f);
        return SupportGeometry.rotation(previous).slerp(SupportGeometry.rotation(up), t);
    }

    public Vec3 eyePosition() {
        var size = AttachmentApi.getLocalDimensions(npc, npc.getPose());
        double height = size.height() * 0.85;
        return npc.position().add(up.x * height, up.y * height, up.z * height);
    }

    public float turnBody() {
        Vec3 delta = npc.position().subtract(npc.xo, npc.yo, npc.zo);
        var local = up.toLocal(delta.x, delta.y, delta.z);
        double distance = Math.hypot(local.x(), local.z());
        if (distance > 0.01) npc.yBodyRot = (float)(Math.atan2(-local.x(), local.z()) * 180 / Math.PI);
        return (float)(distance * 3);
    }

    public boolean travel(Vec3 input) {
        if (!attached) return false;
        if (npc.level().isClientSide) { npc.calculateEntityAnimation(true); return true; }
        if (!enabled(npc) || !contact(npc.position(), up)) { detach(); return false; }
        npc.setSprinting(sprinting()); npc.setJumping(false); npc.fallDistance = 0;
        var local = up.toLocal(wanted.x, wanted.y, wanted.z);
        Vec3 impulse = externalImpulse;
        externalImpulse = Vec3.ZERO;
        var world = up.toWorld(local.x(), Math.min(0, local.y()) - 0.08, local.z());
        Vec3 before = npc.position();
        npc.setOnGround(false);
        npc.move(MoverType.SELF, new Vec3(world.x(), world.y(), world.z()).add(impulse));
        Vec3 moved = npc.position().subtract(before);
        npc.setDeltaMovement(moved.scale(0.91));
        npc.setOnGround(up == SupportDirection.UP && npc.verticalCollisionBelow);
        npc.calculateEntityAnimation(true);
        if (wanted.lengthSqr() > 1.0E-6) {
            float yaw = (float)(Math.atan2(-local.x(), local.z()) * 180 / Math.PI);
            npc.setYRot(yaw); npc.yBodyRot = yaw;
        }
        if (!contact(npc.position(), up)) detach();
        else {
            externalImpulse = impulse.scale(0.91);
            if (externalImpulse.lengthSqr() < 1.0E-4) knockbackPending = false;
        }
        return true;
    }

    private boolean sprinting() {
        return wanted.lengthSqr() > 1.0E-6
            && npc.getNavigation() instanceof top.npcpathfindinglegacy.pathfinding.EnhancedPathNavigator navigation
            && navigation.maySprint();
    }

    private void set(SupportDirection normal, boolean attached) {
        if (up == normal && this.attached == attached) return;
        previous = up; changedAt = npc.tickCount;
        up = normal; this.attached = attached;
        npc.getEntityData().set(frame, (byte)(attached ? normal.ordinal() + 1 : 0));
        refresh();
    }

    private void refresh() {
        Vec3 foot = npc.position();
        npc.refreshDimensions();
        npc.setPos(foot.x, foot.y, foot.z);
    }
}
