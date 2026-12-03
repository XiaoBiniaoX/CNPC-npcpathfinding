package top.npcpathfindinglegacy.attachment.mixin.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import noppes.npcs.client.renderer.RenderNPCInterface;
import noppes.npcs.entity.EntityNPCInterface;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import top.npcpathfindinglegacy.api.Quaternionf;
import top.npcpathfindinglegacy.attachment.AttachmentState;

@Mixin(value=RenderNPCInterface.class,remap=false)
public abstract class MixinAttachmentNameTag {
    @Redirect(method="renderName(Lnoppes/npcs/entity/EntityNPCInterface;DDD)V",at=@At(value="FIELD",target="Lnoppes/npcs/entity/EntityNPCInterface;field_70131_O:F"),remap=false)
    private float npcpathfindinglegacy$localLabelHeight(EntityNPCInterface npc) {
        return AttachmentState.of(npc).sideways()?(float)AttachmentState.of(npc).localBox().maxY:npc.height;
    }
    @Inject(method="renderLivingLabel",at=@At(value="INVOKE",target="Lnet/minecraft/client/renderer/GlStateManager;func_179109_b(FFF)V",ordinal=0,shift=At.Shift.AFTER),remap=false)
    private void npcpathfindinglegacy$faceCamera(EntityNPCInterface npc,float x,float y,float z,int range,String name,String title,CallbackInfo ci) {
        Quaternionf q=AttachmentState.of(npc).renderRotation(Minecraft.getMinecraft().getRenderPartialTicks());
        if (Math.abs(q.w())<0.999999F) GlStateManager.rotate((float)(-Math.acos(q.w())*360/Math.PI),q.x(),q.y(),q.z());
    }
}
