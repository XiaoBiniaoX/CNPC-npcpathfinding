package top.npcpathfindinglegacy.attachment.mixin;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.item.ItemStack;
import net.minecraft.util.Mth;
import noppes.npcs.entity.EntityNPCInterface;
import noppes.npcs.entity.EntityProjectile;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import top.npcpathfindinglegacy.attachment.AttachmentState;

@Mixin(value = EntityNPCInterface.class, priority = 800, remap = false)
public abstract class MixinNpcAttachment implements AttachmentState.Host {
    @Unique private AttachmentState npcpathfindinglegacy$surface;
    @Override public AttachmentState npcpathfindinglegacy$attachment() {
        if (npcpathfindinglegacy$surface == null) npcpathfindinglegacy$surface = new AttachmentState((EntityNPCInterface)(Object)this);
        return npcpathfindinglegacy$surface;
    }
    @Inject(method = "m_8097_", at = @At("TAIL"), remap = false)
    private void npcpathfindinglegacy$defineSurface(CallbackInfo ci) {
        ((EntityNPCInterface)(Object)this).getEntityData().define(AttachmentState.FRAME, (byte)0);
    }
    @Inject(method = "m_7350_", at = @At("TAIL"), remap = false)
    private void npcpathfindinglegacy$surfaceUpdated(EntityDataAccessor<?> key, CallbackInfo ci) {
        if (key.equals(AttachmentState.FRAME)) npcpathfindinglegacy$attachment().readTracked();
    }
    @Inject(method = "m_7378_", at = @At("TAIL"), remap = false)
    private void npcpathfindinglegacy$loadSurface(CompoundTag tag, CallbackInfo ci) { npcpathfindinglegacy$attachment().load(tag); }
    @Inject(method = "m_7380_", at = @At("TAIL"), remap = false)
    private void npcpathfindinglegacy$saveSurface(CompoundTag tag, CallbackInfo ci) { npcpathfindinglegacy$attachment().save(tag); }
    @Inject(method = "m_8107_", at = @At("HEAD"), remap = false)
    private void npcpathfindinglegacy$tickSurface(CallbackInfo ci) { npcpathfindinglegacy$attachment().beforeTick(); }
    @Inject(method = "m_7023_", at = @At("HEAD"), cancellable = true, remap = false)
    private void npcpathfindinglegacy$surfaceTravel(Vec3 input, CallbackInfo ci) {
        if (npcpathfindinglegacy$attachment().travel(input)) ci.cancel();
    }
    @Inject(method = "isInRange(Lnet/minecraft/world/entity/Entity;D)Z", at = @At("HEAD"), cancellable = true, remap = false)
    private void npcpathfindinglegacy$surfaceRange(Entity target, double range, CallbackInfoReturnable<Boolean> cir) {
        AttachmentState state = npcpathfindinglegacy$attachment();
        if (state.sideways()) cir.setReturnValue(state.inRange(target, range));
    }
    @Inject(method = "shoot(DDDILnet/minecraft/world/item/ItemStack;Z)Lnoppes/npcs/entity/EntityProjectile;", at = @At("HEAD"), cancellable = true, remap = false)
    private void npcpathfindinglegacy$surfaceShot(double x, double y, double z, int accuracy, ItemStack item, boolean indirect,
                                                  CallbackInfoReturnable<EntityProjectile> cir) {
        AttachmentState state = npcpathfindinglegacy$attachment();
        if (!state.sideways()) return;
        EntityNPCInterface npc = (EntityNPCInterface)(Object)this;
        EntityProjectile shot = new EntityProjectile(npc.level(), npc, item.copy(), true);
        Vec3 eye = state.eyePosition();
        shot.setPos(eye.x, eye.y, eye.z);
        double dx = x - eye.x, dy = y - eye.y, dz = z - eye.z;
        float flat = shot.hasGravity() ? (float)Math.hypot(dx, dz) : 0;
        shot.m_6686_(dx, dy, dz, shot.getAngleForXYZ(dx, dy, dz, flat, indirect), 20.0f - Mth.floor(accuracy / 5.0f));
        npc.level().addFreshEntity(shot);
        cir.setReturnValue(shot);
    }
}
