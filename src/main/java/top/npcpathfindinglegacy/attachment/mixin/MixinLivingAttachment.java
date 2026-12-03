package top.npcpathfindinglegacy.attachment.mixin;

import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import top.npcpathfindinglegacy.attachment.AttachmentHooks;

@Mixin(value=EntityLivingBase.class,remap=false)
public abstract class MixinLivingAttachment {
    @Inject(method="func_70676_i",at=@At("RETURN"),cancellable=true,remap=false)
    private void npcpathfindinglegacy$surfaceLook(float partial,CallbackInfoReturnable<Vec3d> cir) {
        cir.setReturnValue(AttachmentHooks.look(this,cir.getReturnValue()));
    }
}
