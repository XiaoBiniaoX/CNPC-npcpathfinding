package top.npcpathfindinglegacy.attachment.mixin;

import net.minecraft.entity.Entity;
import net.minecraft.network.datasync.DataParameter;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import top.npcpathfindinglegacy.attachment.AttachmentHooks;

@Mixin(value=Entity.class,remap=false)
public abstract class MixinEntityAttachment {
    @Inject(method="func_184206_a",at=@At("TAIL"),remap=false)
    private void npcpathfindinglegacy$surfaceTracked(DataParameter<?> key,CallbackInfo ci) { AttachmentHooks.tracked(this,key); }
    @Inject(method="func_174824_e",at=@At("HEAD"),cancellable=true,remap=false)
    private void npcpathfindinglegacy$surfaceEye(float partial,CallbackInfoReturnable<Vec3d> cir) {
        Vec3d eye=AttachmentHooks.eye(this,partial); if (eye!=null) cir.setReturnValue(eye);
    }
}
