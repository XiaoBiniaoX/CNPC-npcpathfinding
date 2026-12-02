package top.npcpathfindinglegacy.attachment.mixin;

import net.minecraft.world.entity.Mob;
import noppes.npcs.entity.EntityNPCInterface;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import top.npcpathfindinglegacy.attachment.AttachmentState;

@Mixin(Mob.class)
public abstract class MixinMobAttachment {
    @Inject(method = "tickHeadTurn", at = @At("HEAD"), cancellable = true)
    private void npcpathfindinglegacy$localBody(float yaw, float distance, CallbackInfoReturnable<Float> cir) {
        if ((Object)this instanceof EntityNPCInterface npc && AttachmentState.of(npc).sideways())
            cir.setReturnValue(AttachmentState.of(npc).turnBody());
    }
}
