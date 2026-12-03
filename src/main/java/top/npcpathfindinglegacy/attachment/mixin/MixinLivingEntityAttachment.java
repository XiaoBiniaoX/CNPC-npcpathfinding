package top.npcpathfindinglegacy.attachment.mixin;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import noppes.npcs.entity.EntityNPCInterface;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import top.npcpathfindinglegacy.attachment.AttachmentState;
import top.npcpathfindinglegacy.pathfinding.EnhancedPathNavigator;

@Mixin(LivingEntity.class)
public abstract class MixinLivingEntityAttachment {
    @Unique private Vec3 npcpathfindinglegacy$beforeKnockback;
    @Unique private boolean npcpathfindinglegacy$wasGrounded;

    @Inject(method = "knockback(DDD)V", at = @At("HEAD"))
    private void npcpathfindinglegacy$rememberKnockback(double strength, double x, double z, CallbackInfo ci) {
        if ((Object)this instanceof EntityNPCInterface npc && AttachmentState.of(npc).attached() && !npc.level().isClientSide) {
            npcpathfindinglegacy$beforeKnockback = npc.getDeltaMovement();
            npcpathfindinglegacy$wasGrounded = npc.onGround();
        }
    }

    @Inject(method = "knockback(DDD)V", at = @At("RETURN"))
    private void npcpathfindinglegacy$applyKnockback(double strength, double x, double z, CallbackInfo ci) {
        if ((Object)this instanceof EntityNPCInterface npc && npcpathfindinglegacy$beforeKnockback != null) {
            Vec3 after = npc.getDeltaMovement(), before = npcpathfindinglegacy$beforeKnockback;
            if (!after.equals(before)) {
                AttachmentState.of(npc).addKnockback(new Vec3(
                    after.x - before.x * 0.5, npcpathfindinglegacy$wasGrounded ? after.y - before.y * 0.5 : 0,
                    after.z - before.z * 0.5));
                if (npc.getNavigation() instanceof EnhancedPathNavigator navigation) navigation.onExternalKnockback();
            }
            npcpathfindinglegacy$beforeKnockback = null;
        }
    }
}
