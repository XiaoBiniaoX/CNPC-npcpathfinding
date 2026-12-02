package top.npcpathfindinglegacy.mixin;

import net.minecraft.nbt.CompoundTag;
import noppes.npcs.entity.EntityCustomNpc;
import noppes.npcs.ModelData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import top.npcpathfindinglegacy.pathfinding.EnhancedPathNavigator;
import top.npcpathfindinglegacy.pathfinding.INpcPathfindingEntity;

/** Model editor packets load registry-selected entity data after the display packet. */
@Mixin(value = ModelData.class, remap = false)
public abstract class MixinModelData {
    @Shadow public EntityCustomNpc npc;

    @Inject(method = "load", at = @At("TAIL"), remap = false)
    private void npcpathfindinglegacy$refreshRegistryModelDimensions(CompoundTag data, CallbackInfo ci) {
        if (npc == null) return;
        npc.refreshDimensions();
        if (!npc.level().isClientSide && npc instanceof INpcPathfindingEntity pathing
            && pathing.npcpathfindinglegacy$getEnhancedNavigation() instanceof EnhancedPathNavigator navigation) {
            navigation.recomputePath();
        }
    }
}
