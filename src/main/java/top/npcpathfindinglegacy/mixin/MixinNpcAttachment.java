package top.npcpathfindinglegacy.mixin;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.phys.Vec3;
import noppes.npcs.entity.EntityNPCInterface;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import top.npcpathfindinglegacy.attachment.AttachmentState;

@Mixin(value = EntityNPCInterface.class, remap = false)
public abstract class MixinNpcAttachment implements AttachmentState.Host {
    // Merged into the NPC's <clinit>, before any subclass allocates its metadata Builder.
    @Unique private static final EntityDataAccessor<Byte> npcpathfindinglegacy$frame =
        SynchedEntityData.defineId(EntityNPCInterface.class, EntityDataSerializers.BYTE);
    @Unique private AttachmentState npcpathfindinglegacy$attachment;
    @Unique private Vec3 npcpathfindinglegacy$knockbackBefore;

    @Override
    public AttachmentState npcpathfindinglegacy$attachment() {
        if (npcpathfindinglegacy$attachment == null)
            npcpathfindinglegacy$attachment = new AttachmentState((EntityNPCInterface)(Object)this, npcpathfindinglegacy$frame);
        return npcpathfindinglegacy$attachment;
    }

    @Inject(method = "defineSynchedData", at = @At("TAIL"), remap = false)
    private void npcpathfindinglegacy$defineFrame(SynchedEntityData.Builder builder, CallbackInfo ci) {
        builder.define(npcpathfindinglegacy$frame, (byte)0);
    }

    @Inject(method = "onSyncedDataUpdated", at = @At("TAIL"), remap = false)
    private void npcpathfindinglegacy$readFrame(EntityDataAccessor<?> key, CallbackInfo ci) {
        if (npcpathfindinglegacy$frame.equals(key)) npcpathfindinglegacy$attachment().readTracked();
    }

    @Inject(method = "readAdditionalSaveData", at = @At("TAIL"), remap = false)
    private void npcpathfindinglegacy$loadFrame(CompoundTag tag, CallbackInfo ci) {
        npcpathfindinglegacy$attachment().load(tag);
    }

    @Inject(method = "addAdditionalSaveData", at = @At("TAIL"), remap = false)
    private void npcpathfindinglegacy$saveFrame(CompoundTag tag, CallbackInfo ci) {
        npcpathfindinglegacy$attachment().save(tag);
    }

    @Inject(method = "aiStep", at = @At("HEAD"), remap = false)
    private void npcpathfindinglegacy$validateAttachment(CallbackInfo ci) {
        npcpathfindinglegacy$attachment().beforeTick();
    }

    @Inject(method = "travel", at = @At("HEAD"), cancellable = true, remap = false)
    private void npcpathfindinglegacy$attachedTravel(Vec3 input, CallbackInfo ci) {
        if (npcpathfindinglegacy$attachment().travel(input)) ci.cancel();
    }

    @Inject(method = "knockback", at = @At("HEAD"), remap = false)
    private void npcpathfindinglegacy$captureKnockbackStart(double strength, double ratioX, double ratioZ, CallbackInfo ci) {
        AttachmentState state = npcpathfindinglegacy$attachment();
        npcpathfindinglegacy$knockbackBefore = state.attached() ? ((EntityNPCInterface)(Object)this).getDeltaMovement() : null;
    }

    @Inject(method = "knockback", at = @At("RETURN"), remap = false)
    private void npcpathfindinglegacy$preserveAttachedKnockback(double strength, double ratioX, double ratioZ, CallbackInfo ci) {
        Vec3 before = npcpathfindinglegacy$knockbackBefore;
        npcpathfindinglegacy$knockbackBefore = null;
        if (before == null) return;
        EntityNPCInterface npc = (EntityNPCInterface)(Object)this;
        if (!AttachmentState.of(npc).captureKnockback(before, npc.getDeltaMovement())) return;
        if (npc.getNavigation() instanceof top.npcpathfindinglegacy.pathfinding.EnhancedPathNavigator navigation)
            navigation.externalKnockback();
    }

    @Inject(method = "reset", at = @At("HEAD"), remap = false)
    private void npcpathfindinglegacy$resetAttachment(CallbackInfo ci) {
        EntityNPCInterface npc = (EntityNPCInterface)(Object)this;
        if (!npc.level().isClientSide) npcpathfindinglegacy$attachment().detach();
    }
}
