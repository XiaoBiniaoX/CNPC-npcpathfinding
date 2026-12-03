package top.npcpathfindinglegacy.attachment.mixin.client;

import net.minecraft.entity.Entity;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.entity.RenderManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import top.npcpathfindinglegacy.attachment.AttachmentHooks;
import top.npcpathfindinglegacy.api.Quaternionf;

/** Rotate around the render-space foot anchor before invoking CNPC's delegated model renderer. */
@Mixin(value=RenderManager.class,remap=false)
public abstract class MixinAttachmentRenderer {
    @Inject(method="func_188391_a",at=@At(value="INVOKE",target="Lnet/minecraft/client/renderer/entity/Render;func_76986_a(Lnet/minecraft/entity/Entity;DDDFF)V",shift=At.Shift.BEFORE),remap=false)
    private void npcpathfindinglegacy$rotateModel(Entity entity,double x,double y,double z,float yaw,float partial,boolean debug,CallbackInfo ci) {
        GlStateManager.pushMatrix();
        Quaternionf q=AttachmentHooks.rotation(entity,partial);
        if (q==null || Math.abs(q.w())>=0.999999F) return;
        GlStateManager.translate(x,y,z);
        GlStateManager.rotate((float)(Math.acos(q.w())*360/Math.PI),q.x(),q.y(),q.z());
        GlStateManager.translate(-x,-y,-z);
    }
    @Inject(method="func_188391_a",at=@At(value="INVOKE",target="Lnet/minecraft/client/renderer/entity/Render;func_76986_a(Lnet/minecraft/entity/Entity;DDDFF)V",shift=At.Shift.AFTER),remap=false)
    private void npcpathfindinglegacy$restoreModel(Entity entity,double x,double y,double z,float yaw,float partial,boolean debug,CallbackInfo ci) { GlStateManager.popMatrix(); }
}
