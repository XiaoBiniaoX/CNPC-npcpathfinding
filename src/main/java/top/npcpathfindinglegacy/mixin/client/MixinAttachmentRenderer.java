package top.npcpathfindinglegacy.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.entity.Entity;
import noppes.npcs.entity.EntityNPCInterface;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import top.npcpathfindinglegacy.attachment.AttachmentState;

/** Applies the same frame to CNPC's delegated vanilla/Gecko entity model. */
@Mixin(EntityRenderDispatcher.class)
public abstract class MixinAttachmentRenderer {
    @Inject(method = "render", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/entity/EntityRenderer;render(Lnet/minecraft/world/entity/Entity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
        shift = At.Shift.BEFORE))
    private void npcpathfindinglegacy$rotateModel(Entity entity, double x, double y, double z, float yaw, float partial,
                                                   PoseStack pose, MultiBufferSource buffers, int light, CallbackInfo ci) {
        pose.pushPose();
        if (entity instanceof EntityNPCInterface npc) pose.mulPose(AttachmentState.of(npc).renderRotation(partial));
    }

    @Inject(method = "render", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/entity/EntityRenderer;render(Lnet/minecraft/world/entity/Entity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
        shift = At.Shift.AFTER))
    private void npcpathfindinglegacy$restoreModel(Entity entity, double x, double y, double z, float yaw, float partial,
                                                    PoseStack pose, MultiBufferSource buffers, int light, CallbackInfo ci) {
        pose.popPose();
    }
}
