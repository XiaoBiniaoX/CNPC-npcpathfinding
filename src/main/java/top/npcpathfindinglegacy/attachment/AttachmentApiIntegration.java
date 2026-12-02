package top.npcpathfindinglegacy.attachment;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.Pose;
import noppes.npcs.entity.EntityNPCInterface;
import top.cnpcplus.api.hitbox.NpcHitboxApi;
import top.cnpcplus.api.hitbox.NpcHitboxSize;
import top.npcpathfindinglegacy.NpcPathfindingLegacy;

/** CNPCplus public API bridge; no hitbox-store or dimension-producer Mixin is needed. */
public final class AttachmentApiIntegration {
    private static final ResourceLocation MODIFIER_ID =
        new ResourceLocation(NpcPathfindingLegacy.MOD_ID, "surface_dimensions");
    private static NpcHitboxApi.Registration registration;

    private AttachmentApiIntegration() {}

    public static void register() {
        if (registration != null) return;
        registration = NpcHitboxApi.registerFinalDimensionsModifier(MODIFIER_ID, 1000,
            AttachmentApiIntegration::modifyDimensions);
    }

    private static EntityDimensions modifyDimensions(EntityNPCInterface npc, Pose pose,
                                                     NpcHitboxSize effectiveSize, EntityDimensions resolvedDimensions) {
        AttachmentState state = AttachmentState.of(npc);
        return state.sideways() ? new AttachedDimensions(resolvedDimensions, state.up(), effectiveSize) : resolvedDimensions;
    }
}
