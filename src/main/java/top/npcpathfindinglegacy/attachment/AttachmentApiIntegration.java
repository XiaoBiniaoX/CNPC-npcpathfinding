package top.npcpathfindinglegacy.attachment;

import bin.cnpcplus.api.hitbox.NpcHitboxApi;
import net.minecraft.util.ResourceLocation;
import top.npcpathfindinglegacy.NpcPathfindingLegacy;

/** Register after native/model/CNPCplus size calculation; no dependency on its implementation classes. */
public final class AttachmentApiIntegration {
    private static NpcHitboxApi.Registration registration;
    private AttachmentApiIntegration() {}
    public static void register() {
        if (registration != null) return;
        registration=NpcHitboxApi.registerFinalDimensionsModifier(new ResourceLocation(NpcPathfindingLegacy.MOD_ID,"surface_dimensions"),1000,
            (npc,size,resolved) -> AttachmentState.of(npc).sideways()
                ? new AttachedDimensions(AttachmentState.of(npc).up(),size) : resolved);
    }
}
