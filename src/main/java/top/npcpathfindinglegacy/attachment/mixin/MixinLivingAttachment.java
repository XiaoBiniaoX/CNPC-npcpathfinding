package top.npcpathfindinglegacy.attachment.mixin;

import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import top.npcpathfindinglegacy.attachment.AttachmentHooks;

@Mixin(value=EntityLivingBase.class,remap=false)
public abstract class MixinLivingAttachment {
    @Unique private Vec3d npcpathfindinglegacy$beforeKnockback;
    @Unique private boolean npcpathfindinglegacy$wasGrounded;
    @Inject(method="func_70653_a",at=@At("HEAD"),remap=false)
    private void npcpathfindinglegacy$rememberKnockback(Entity attacker,float strength,double x,double z,CallbackInfo ci) {
        npcpathfindinglegacy$beforeKnockback=AttachmentHooks.beforeKnockback(this);
        npcpathfindinglegacy$wasGrounded=((EntityLivingBase)(Object)this).onGround;
    }
    @Inject(method="func_70653_a",at=@At("RETURN"),remap=false)
    private void npcpathfindinglegacy$applyKnockback(Entity attacker,float strength,double x,double z,CallbackInfo ci) {
        AttachmentHooks.afterKnockback(this,npcpathfindinglegacy$beforeKnockback,npcpathfindinglegacy$wasGrounded);
        npcpathfindinglegacy$beforeKnockback=null;
    }
    @Inject(method="func_70676_i",at=@At("RETURN"),cancellable=true,remap=false)
    private void npcpathfindinglegacy$surfaceLook(float partial,CallbackInfoReturnable<Vec3d> cir) {
        cir.setReturnValue(AttachmentHooks.look(this,cir.getReturnValue()));
    }
}
