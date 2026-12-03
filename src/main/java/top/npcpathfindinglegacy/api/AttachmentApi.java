package top.npcpathfindinglegacy.api;

import net.minecraft.core.Direction;
import net.minecraft.world.entity.Pose;
import noppes.npcs.entity.EntityNPCInterface;
import org.joml.Quaternionf;
import top.npcpathfindinglegacy.attachment.AttachmentState;
import top.npcpathfindinglegacy.attachment.AttachedDimensions;

/** Stable, read-only queries for NPC surface attachment. */
public final class AttachmentApi {
    private AttachmentApi() {}

    /** Returns whether the NPC is currently attached while this feature is active. */
    public static boolean isAttached(EntityNPCInterface npc) {
        AttachmentState state = state(npc);
        return state != null && state.attached() && AttachmentState.enabled(npc);
    }

    /** Returns the outward support normal, or {@code null} when the NPC is not attached. */
    public static Direction getSupportNormal(EntityNPCInterface npc) {
        AttachmentState state = state(npc);
        if (state == null || !state.attached() || !AttachmentState.enabled(npc)) return null;
        return switch (state.up()) {
            case DOWN -> Direction.DOWN;
            case UP -> Direction.UP;
            case NORTH -> Direction.NORTH;
            case SOUTH -> Direction.SOUTH;
            case WEST -> Direction.WEST;
            case EAST -> Direction.EAST;
        };
    }

    /** Returns a fresh client-side interpolated rotation, including a transition away from a surface. */
    public static Quaternionf getRenderRotation(EntityNPCInterface npc, float partialTick) {
        AttachmentState state = state(npc);
        return state == null ? new Quaternionf() : new Quaternionf(state.renderRotation(partialTick));
    }

    /** Returns the final effective collision dimensions before this mod's attachment rotation. */
    public static LocalDimensions getLocalDimensions(EntityNPCInterface npc, Pose pose) {
        if (npc == null) return new LocalDimensions(0, 0, 0);
        var box = AttachedDimensions.unwrap(npc.getDimensions(pose)).makeBoundingBox(0, 0, 0);
        return new LocalDimensions(box.getXsize(), box.getYsize(), box.getZsize());
    }

    private static AttachmentState state(EntityNPCInterface npc) {
        return npc instanceof AttachmentState.Host host ? host.npcpathfindinglegacy$attachment() : null;
    }
}
