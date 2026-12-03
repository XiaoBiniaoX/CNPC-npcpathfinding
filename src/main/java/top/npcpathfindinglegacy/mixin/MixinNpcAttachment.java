package top.npcpathfindinglegacy.mixin;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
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
    @Unique private AttachmentState npcpathfindinglegacy$attachment;

    @Override
    public AttachmentState npcpathfindinglegacy$attachment() {
        if (npcpathfindinglegacy$attachment == null)
            npcpathfindinglegacy$attachment = new AttachmentState((EntityNPCInterface)(Object)this);
        return npcpathfindinglegacy$attachment;
    }

    @Inject(method = "defineSynchedData", at = @At("TAIL"), remap = false)
    private void npcpathfindinglegacy$defineFrame(SynchedEntityData.Builder builder, CallbackInfo ci) {
        builder.define(AttachmentState.FRAME, (byte)0);
    }

    @Inject(method = "onSyncedDataUpdated", at = @At("TAIL"), remap = false)
    private void npcpathfindinglegacy$readFrame(EntityDataAccessor<?> key, CallbackInfo ci) {
        if (AttachmentState.FRAME.equals(key)) npcpathfindinglegacy$attachment().readTracked();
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

    @Inject(method = "reset", at = @At("HEAD"), remap = false)
    private void npcpathfindinglegacy$resetAttachment(CallbackInfo ci) {
        EntityNPCInterface npc = (EntityNPCInterface)(Object)this;
        if (!npc.level().isClientSide) npcpathfindinglegacy$attachment().detach();
    }
}
