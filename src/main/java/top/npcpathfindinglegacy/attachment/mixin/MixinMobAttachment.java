package top.npcpathfindinglegacy.attachment.mixin;

import net.minecraft.entity.EntityLiving;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import top.npcpathfindinglegacy.attachment.AttachmentHooks;

@Mixin(value=EntityLiving.class,remap=false)
public abstract class MixinMobAttachment {
    @Inject(method="func_110146_f",at=@At("HEAD"),cancellable=true,remap=false)
    private void npcpathfindinglegacy$surfaceBody(float yaw,float distance,CallbackInfoReturnable<Float> cir) {
        Float local=AttachmentHooks.body(this); if (local!=null) cir.setReturnValue(local);
    }
}
