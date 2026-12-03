package top.npcpathfindinglegacy.attachment.mixin;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.*;
import noppes.npcs.entity.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import top.npcpathfindinglegacy.attachment.AttachmentState;

@Mixin(value=EntityNPCInterface.class,priority=800,remap=false)
public abstract class MixinNpcAttachment implements AttachmentState.Host {
    @Unique private AttachmentState npcpathfindinglegacy$surface;
    @Override public AttachmentState npcpathfindinglegacy$attachment() {
        if (npcpathfindinglegacy$surface==null) npcpathfindinglegacy$surface=new AttachmentState((EntityNPCInterface)(Object)this);
        return npcpathfindinglegacy$surface;
    }
    @Inject(method="func_70088_a",at=@At("TAIL"),remap=false)
    private void npcpathfindinglegacy$defineSurface(CallbackInfo ci) {
        ((EntityNPCInterface)(Object)this).getDataManager().register(AttachmentState.FRAME,(byte)0);
    }
    @Inject(method="func_70037_a",at=@At("TAIL"),remap=false)
    private void npcpathfindinglegacy$loadSurface(NBTTagCompound tag,CallbackInfo ci) { npcpathfindinglegacy$attachment().load(tag); }
    @Inject(method="func_70014_b",at=@At("TAIL"),remap=false)
    private void npcpathfindinglegacy$saveSurface(NBTTagCompound tag,CallbackInfo ci) { npcpathfindinglegacy$attachment().save(tag); }
    @Inject(method="func_191986_a",at=@At("HEAD"),cancellable=true,remap=false)
    private void npcpathfindinglegacy$surfaceTravel(float strafe,float vertical,float forward,CallbackInfo ci) {
        if (npcpathfindinglegacy$attachment().travel()) ci.cancel();
    }
    @Inject(method="reset",at=@At("HEAD"),remap=false)
    private void npcpathfindinglegacy$resetSurface(CallbackInfo ci) {
        npcpathfindinglegacy$attachment().detach();
        ((top.npcpathfindinglegacy.pathfinding.INpcPathfindingEntity)this).npcpathfindinglegacy$clearEnhancedState();
        EntityNPCInterface npc=(EntityNPCInterface)(Object)this;
        top.npcpathfindinglegacy.traffic.TrafficController.cancel(npc);
        bin.cnpcplus.ai.ReturnHomeState.end(npc);
    }
    @Inject(method="isInRange(Lnet/minecraft/entity/Entity;D)Z",at=@At("HEAD"),cancellable=true,remap=false)
    private void npcpathfindinglegacy$surfaceRange(net.minecraft.entity.Entity target,double range,CallbackInfoReturnable<Boolean> cir) {
        if (!npcpathfindinglegacy$attachment().sideways()) return;
        AxisAlignedBB a=((EntityNPCInterface)(Object)this).getEntityBoundingBox(),b=target.getEntityBoundingBox();
        cir.setReturnValue(target.posY>=0 && Math.max(0,Math.max(a.minX-b.maxX,b.minX-a.maxX))<=range
            && Math.max(0,Math.max(a.minY-b.maxY,b.minY-a.maxY))<=range
            && Math.max(0,Math.max(a.minZ-b.maxZ,b.minZ-a.maxZ))<=range);
    }
    @Inject(method="shoot(DDDILnet/minecraft/item/ItemStack;Z)Lnoppes/npcs/entity/EntityProjectile;",at=@At("HEAD"),cancellable=true,remap=false)
    private void npcpathfindinglegacy$surfaceShot(double x,double y,double z,int accuracy,ItemStack item,boolean indirect,CallbackInfoReturnable<EntityProjectile> cir) {
        AttachmentState state=npcpathfindinglegacy$attachment(); if (!state.sideways()) return;
        EntityNPCInterface npc=(EntityNPCInterface)(Object)this;
        EntityProjectile shot=new EntityProjectile(npc.world,npc,item.copy(),true); Vec3d eye=state.eyePosition();
        shot.setPosition(eye.x,eye.y,eye.z);
        double dx=x-eye.x,dy=y-eye.y,dz=z-eye.z,flat=shot.hasGravity()?Math.hypot(dx,dz):0;
        shot.shoot(dx,dy,dz,shot.getAngleForXYZ(dx,dy,dz,flat,indirect),20.0F-MathHelper.floor(accuracy/5.0F));
        npc.world.spawnEntity(shot); cir.setReturnValue(shot);
    }
}
