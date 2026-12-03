package top.npcpathfindinglegacy.attachment.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import noppes.npcs.client.renderer.RenderNPCInterface;
import noppes.npcs.entity.EntityNPCInterface;
import org.joml.Quaternionf;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import top.npcpathfindinglegacy.attachment.AttachmentState;

/** Keep CNPC name plates above the local head axis while leaving their text camera-facing. */
@Mixin(RenderNPCInterface.class)
public abstract class MixinAttachmentNameTag {
    @Redirect(method = "renderLivingLabel", at = @At(value = "INVOKE",
        target = "Lnoppes/npcs/entity/EntityNPCInterface;m_20206_()F", remap = false), remap = false)
    private float npcpathfindinglegacy$useLocalHeadHeight(EntityNPCInterface npc) {
        return (float)AttachmentState.of(npc).localBox().getYsize();
    }

    @Inject(method = "renderLivingLabel", at = @At(value = "INVOKE",
        target = "Lcom/mojang/blaze3d/vertex/PoseStack;m_252781_(Lorg/joml/Quaternionf;)V", remap = false), remap = false)
    private void npcpathfindinglegacy$removeSurfaceRotation(EntityNPCInterface npc, PoseStack pose,
            MultiBufferSource buffers, int light, CallbackInfo ci) {
        AttachmentState state = AttachmentState.of(npc);
        Quaternionf inverse = state.renderRotation(Minecraft.getInstance().getFrameTime()).invert();
        pose.mulPose(inverse);
    }
}
