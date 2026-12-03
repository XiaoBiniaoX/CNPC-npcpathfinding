package top.npcpathfindinglegacy.attachment.mixin;

import net.minecraft.world.entity.LivingEntity;
import noppes.npcs.ai.EntityAIAttackTarget;
import noppes.npcs.entity.EntityNPCInterface;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import top.npcpathfindinglegacy.attachment.AttachmentState;
import top.npcpathfindinglegacy.pathfinding.CombatTactics;

@Mixin(value = EntityAIAttackTarget.class, remap = false)
public abstract class MixinMeleeAttackTarget {
    @Shadow private LivingEntity entityTarget;

    @Redirect(method = "m_8037_", at = @At(value = "INVOKE",
        target = "Lnoppes/npcs/entity/EntityNPCInterface;m_20275_(DDD)D"), remap = false)
    private double npcpathfindinglegacy$surfaceAttackDistance(EntityNPCInterface npc, double x, double y, double z) {
        if (AttachmentState.of(npc).sideways() && entityTarget != null)
            return Math.pow(CombatTactics.distance(npc.getBoundingBox(), entityTarget.getBoundingBox()), 2);
        return npc.distanceToSqr(x, y, z);
    }

    @Redirect(method = "m_8037_", at = @At(value = "INVOKE",
        target = "Lnoppes/npcs/entity/EntityNPCInterface;m_20205_()F"), remap = false)
    private float npcpathfindinglegacy$surfaceBodyWidth(EntityNPCInterface npc) {
        if (AttachmentState.of(npc).sideways()) return (float)Math.max(
            AttachmentState.of(npc).localBox().getXsize(), AttachmentState.of(npc).localBox().getZsize());
        return npc.getBbWidth();
    }
}
