package top.npcpathfindinglegacy.api;

import net.minecraft.core.Direction;
import net.minecraft.world.entity.Pose;
import noppes.npcs.entity.EntityNPCInterface;
import org.joml.Quaternionf;
import top.cnpcplus.data.NpcHitboxStore;
import top.npcpathfindinglegacy.attachment.AttachmentState;

/** Stable, read-only queries for NPC surface attachment. */
public final class AttachmentApi {
    private AttachmentApi() {}

    /** False for null, unsupported, disabled, or currently detached NPCs. */
    public static boolean isAttached(EntityNPCInterface npc) {
        AttachmentState state = state(npc);
        return state != null && state.attached() && AttachmentState.enabled(npc);
    }

    /** Outward support normal, or null when the NPC is not actively attached. */
    public static Direction getSupportNormal(EntityNPCInterface npc) {
        AttachmentState state = state(npc);
        return state == null || !state.attached() || !AttachmentState.enabled(npc) ? null : state.up().direction();
    }

    /** Client-side interpolated model rotation. The returned quaternion is always independent. */
    public static Quaternionf getRenderRotation(EntityNPCInterface npc, float partialTick) {
        AttachmentState state = state(npc);
        return state == null ? new Quaternionf() : new Quaternionf(state.renderRotation(partialTick));
    }

    /** Effective collision dimensions before this mod rotates the model and world AABB. */
    public static LocalDimensions getLocalDimensions(EntityNPCInterface npc, Pose pose) {
        if (npc == null) return new LocalDimensions(0, 0, 0);
        var dimensions = npc.getDimensions(pose);
        var box = NpcHitboxStore.box(npc, dimensions.makeBoundingBox(0, 0, 0));
        return new LocalDimensions(box.getXsize(), box.getYsize(), box.getZsize());
    }

    private static AttachmentState state(EntityNPCInterface npc) {
        return npc instanceof AttachmentState.Host host ? host.npcpathfindinglegacy$attachment() : null;
    }
}
