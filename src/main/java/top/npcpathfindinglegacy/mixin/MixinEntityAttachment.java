package top.npcpathfindinglegacy.mixin;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import noppes.npcs.entity.EntityNPCInterface;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import top.npcpathfindinglegacy.api.AttachmentApi;
import top.npcpathfindinglegacy.attachment.AttachmentState;
import top.npcpathfindinglegacy.attachment.SupportDirection;
import top.npcpathfindinglegacy.attachment.SupportGeometry;

@Mixin(value = Entity.class, priority = 800)
public abstract class MixinEntityAttachment {
    @Unique private Vec3 npcpathfindinglegacy$refreshFoot;

    @Inject(method = "refreshDimensions", at = @At("HEAD"))
    private void npcpathfindinglegacy$rememberFoot(CallbackInfo ci) {
        if ((Object)this instanceof EntityNPCInterface npc && AttachmentState.of(npc).sideways())
            npcpathfindinglegacy$refreshFoot = npc.position();
    }

    @Inject(method = "refreshDimensions", at = @At("RETURN"))
    private void npcpathfindinglegacy$restoreFoot(CallbackInfo ci) {
        if ((Object)this instanceof EntityNPCInterface npc && AttachmentState.of(npc).sideways()
            && npcpathfindinglegacy$refreshFoot != null) {
            Vec3 foot = npcpathfindinglegacy$refreshFoot;
            npc.setPos(foot.x, foot.y, foot.z);
        }
        npcpathfindinglegacy$refreshFoot = null;
    }

    @Inject(method = "getBoundingBoxForPose", at = @At("RETURN"), cancellable = true)
    private void npcpathfindinglegacy$rotateCollisionBox(Pose pose, CallbackInfoReturnable<AABB> cir) {
        if (!((Object)this instanceof EntityNPCInterface npc)) return;
        AttachmentState state = AttachmentState.of(npc);
        if (!state.sideways()) return;
        var size = AttachmentApi.getLocalDimensions(npc, pose);
        cir.setReturnValue(SupportGeometry.box(npc.position(), state.up(), size.width(), size.height(), size.depth()));
    }

    @Inject(method = "getEyePosition()Lnet/minecraft/world/phys/Vec3;", at = @At("HEAD"), cancellable = true)
    private void npcpathfindinglegacy$attachedEye(CallbackInfoReturnable<Vec3> cir) {
        if ((Object)this instanceof EntityNPCInterface npc && AttachmentState.of(npc).sideways())
            cir.setReturnValue(AttachmentState.of(npc).eyePosition());
    }

    @Inject(method = "getEyePosition(F)Lnet/minecraft/world/phys/Vec3;", at = @At("HEAD"), cancellable = true)
    private void npcpathfindinglegacy$attachedInterpolatedEye(float partial, CallbackInfoReturnable<Vec3> cir) {
        if ((Object)this instanceof EntityNPCInterface npc && AttachmentState.of(npc).sideways()) {
            var state = AttachmentState.of(npc);
            Vec3 offset = state.eyePosition().subtract(npc.position());
            cir.setReturnValue(npc.getPosition(partial).add(offset));
        }
    }

    @Inject(method = "getEyeY", at = @At("HEAD"), cancellable = true)
    private void npcpathfindinglegacy$attachedEyeY(CallbackInfoReturnable<Double> cir) {
        if ((Object)this instanceof EntityNPCInterface npc && AttachmentState.of(npc).sideways())
            cir.setReturnValue(AttachmentState.of(npc).eyePosition().y);
    }

    @Inject(method = "getViewVector", at = @At("RETURN"), cancellable = true)
    private void npcpathfindinglegacy$attachedLook(float partial, CallbackInfoReturnable<Vec3> cir) {
        if ((Object)this instanceof EntityNPCInterface npc && AttachmentState.of(npc).sideways()) {
            Vec3 look = cir.getReturnValue();
            var world = AttachmentState.of(npc).up().toWorld(look.x, look.y, look.z);
            cir.setReturnValue(new Vec3(world.x(), world.y(), world.z()));
        }
    }
}
