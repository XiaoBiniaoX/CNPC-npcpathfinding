package top.npcpathfindinglegacy.api;

import net.minecraft.util.EnumFacing;
import noppes.npcs.entity.EntityNPCInterface;
import bin.cnpcplus.api.hitbox.NpcHitboxApi;
import bin.cnpcplus.api.hitbox.NpcHitboxSize;
import top.npcpathfindinglegacy.attachment.AttachmentState;

/** Stable read-only attachment queries. Call on the entity's logical thread. Since 2.0.8. */
public final class AttachmentApi {
    private AttachmentApi() {}
    /** False for null/unsupported NPCs, detached NPCs, or a disabled feature. */
    public static boolean isAttached(EntityNPCInterface npc) {
        AttachmentState state = state(npc);
        return state != null && state.attached() && AttachmentState.enabled(npc);
    }
    /** Outward support normal (model local +Y), or null when not attached. */
    public static EnumFacing getSupportNormal(EntityNPCInterface npc) {
        return isAttached(npc) ? EnumFacing.values()[state(npc).up().ordinal()] : null;
    }
    /** Client rendering query; fresh interpolated value, including the transition back to upright.
     * Null/unsupported NPCs return identity. Server calls return the current tick pose; partialTick is ignored.
     * Detached/disabled NPCs finish their five-tick transition to identity. No client classes are loaded here. */
    public static Quaternionf getRenderRotation(EntityNPCInterface npc, float partialTick) {
        AttachmentState state = state(npc);
        return state == null ? new Quaternionf(0,0,0,1) : state.renderRotation(npc.world.isRemote ? partialTick : 0);
    }
    /** Current effective native/model/CNPCplus size, before attachment rotation.
     * 1.12.2 has no Pose argument. Null returns zero dimensions. Available on both logical sides. */
    public static LocalDimensions getLocalDimensions(EntityNPCInterface npc) {
        if (npc == null) return new LocalDimensions(0,0,0);
        NpcHitboxSize size = NpcHitboxApi.getEffectiveHitboxSize(npc);
        return new LocalDimensions(size.x(),size.y(),size.z());
    }
    private static AttachmentState state(EntityNPCInterface npc) {
        return npc instanceof AttachmentState.Host ? ((AttachmentState.Host)npc).npcpathfindinglegacy$attachment() : null;
    }
}
