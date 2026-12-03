package top.npcpathfindinglegacy.attachment.mixin;

import net.minecraft.entity.EntityLivingBase;
import noppes.npcs.ai.EntityAIAttackTarget;
import noppes.npcs.entity.EntityNPCInterface;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import top.npcpathfindinglegacy.attachment.AttachmentState;
import top.npcpathfindinglegacy.pathfinding.CombatTactics;

@Mixin(value=EntityAIAttackTarget.class,remap=false)
public abstract class MixinMeleeAttackTarget {
    @Shadow private EntityNPCInterface npc;
    @Shadow private EntityLivingBase entityTarget;
    @Redirect(method="func_75246_d",at=@At(value="INVOKE",target="Lnoppes/npcs/entity/EntityNPCInterface;func_70092_e(DDD)D"),remap=false)
    private double npcpathfindinglegacy$surfaceAttackDistance(EntityNPCInterface host,double x,double y,double z) {
        return AttachmentState.enabled(host) ? Math.pow(CombatTactics.distance(host.getEntityBoundingBox(),entityTarget.getEntityBoundingBox()),2)
            : host.getDistanceSq(x,y,z);
    }
    // In this CNPC version both the normal and close-range thresholds include width.
    // Zero only these reads so the existing gate uses the configured range squared.
    @Redirect(method="func_75246_d",at=@At(value="FIELD",target="Lnet/minecraft/entity/EntityLivingBase;field_70130_N:F"),remap=false)
    private float npcpathfindinglegacy$surfaceTargetWidth(EntityLivingBase target) {
        return AttachmentState.enabled(npc)?0:target.width;
    }
    @Redirect(method="func_75246_d",at=@At(value="FIELD",target="Lnoppes/npcs/entity/EntityNPCInterface;field_70130_N:F"),remap=false)
    private float npcpathfindinglegacy$surfaceBodyWidth(EntityNPCInterface host) {
        return AttachmentState.enabled(host)?0:host.width;
    }
}
