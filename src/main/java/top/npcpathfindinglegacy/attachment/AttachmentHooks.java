package top.npcpathfindinglegacy.attachment;

import net.minecraft.network.datasync.DataParameter;
import net.minecraft.util.math.Vec3d;
import top.npcpathfindinglegacy.api.Quaternionf;
import top.npcpathfindinglegacy.pathfinding.INpcPathfindingEntity;

/** Object boundary: vanilla classes load before CNPC. Resolve CNPC only for an actual late-mixed NPC. */
public final class AttachmentHooks {
    private AttachmentHooks() {}
    public static void tracked(Object entity,DataParameter<?> key) {
        if (entity instanceof INpcPathfindingEntity) NpcHooks.tracked(entity,key);
    }
    public static Vec3d eye(Object entity,float partial) {
        return entity instanceof INpcPathfindingEntity?NpcHooks.eye(entity,partial):null;
    }
    public static Vec3d look(Object entity,Vec3d look) {
        return entity instanceof INpcPathfindingEntity?NpcHooks.look(entity,look):look;
    }
    public static Float body(Object entity) { return entity instanceof INpcPathfindingEntity?NpcHooks.body(entity):null; }
    public static Quaternionf rotation(Object entity,float partial) {
        return entity instanceof INpcPathfindingEntity?NpcHooks.state(entity).renderRotation(partial):null;
    }
    private static final class NpcHooks {
        static AttachmentState state(Object entity) { return AttachmentState.of((noppes.npcs.entity.EntityNPCInterface)entity); }
        static void tracked(Object entity,DataParameter<?> key) {
            if (key.equals(AttachmentState.FRAME)) state(entity).readTracked();
        }
        static Vec3d eye(Object entity,float partial) {
            AttachmentState state=state(entity); if (!state.sideways()) return null;
            noppes.npcs.entity.EntityNPCInterface npc=(noppes.npcs.entity.EntityNPCInterface)entity;
            Vec3d offset=state.eyePosition().subtract(npc.getPositionVector());
            return new Vec3d(npc.prevPosX+(npc.posX-npc.prevPosX)*partial+offset.x,
                npc.prevPosY+(npc.posY-npc.prevPosY)*partial+offset.y,npc.prevPosZ+(npc.posZ-npc.prevPosZ)*partial+offset.z);
        }
        static Vec3d look(Object entity,Vec3d look) {
            AttachmentState state=state(entity); if (!state.sideways()) return look;
            top.npcpathfindinglegacy.pathfinding.TerrainSnapshot.Point v=state.up().toWorld(look.x,look.y,look.z);
            return new Vec3d(v.x(),v.y(),v.z());
        }
        static Float body(Object entity) { return state(entity).sideways()?state(entity).turnBody():null; }
    }
}
