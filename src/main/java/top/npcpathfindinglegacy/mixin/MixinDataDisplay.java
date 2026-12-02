package top.npcpathfindinglegacy.mixin;

import noppes.npcs.entity.EntityNPCInterface;
import noppes.npcs.entity.data.DataDisplay;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import top.npcpathfindinglegacy.pathfinding.EnhancedPathNavigator;
import top.npcpathfindinglegacy.pathfinding.INpcPathfindingEntity;

/** Live model changes must update the server AABB before a new route is sampled. */
@Mixin(value = DataDisplay.class, remap = false)
public abstract class MixinDataDisplay {
    @Shadow EntityNPCInterface npc;

    @Inject(method = "setModel", at = @At("TAIL"), remap = false)
    private void npcpathfindinglegacy$refreshModel(String id, CallbackInfo ci) { refreshDimensions(); }

    @Inject(method = "setSize", at = @At("TAIL"), remap = false)
    private void npcpathfindinglegacy$refreshSize(int size, CallbackInfo ci) { refreshDimensions(); }

    @Inject(method = "setModelScale", at = @At("TAIL"), remap = false)
    private void npcpathfindinglegacy$refreshModelScale(int part, float x, float y, float z, CallbackInfo ci) {
        refreshDimensions();
    }

    @Inject(method = "setHitboxState", at = @At("TAIL"), remap = false)
    private void npcpathfindinglegacy$refreshHitbox(byte state, CallbackInfo ci) { refreshDimensions(); }

    private void refreshDimensions() {
        npc.refreshDimensions();
        if (!npc.level().isClientSide && npc instanceof INpcPathfindingEntity pathing
            && pathing.npcpathfindinglegacy$getEnhancedNavigation() instanceof EnhancedPathNavigator navigation) {
            navigation.recomputePath();
        }
    }
}
