package top.npcpathfindinglegacy;

import org.slf4j.Logger;

import com.mojang.logging.LogUtils;

import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.event.config.ModConfigEvent;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import top.npcpathfindinglegacy.pathfinding.AsyncPathService;
import top.npcpathfindinglegacy.attachment.AttachmentApiIntegration;

@Mod(NpcPathfindingLegacy.MOD_ID)
public final class NpcPathfindingLegacy {
    public static final String MOD_ID = "npcpathfindinglegacy";
    public static final String NAME = "NPC Pathfinding Legacy";
    public static final String VERSION = "2.0.8";
    public static final Logger LOG = LogUtils.getLogger();

    public NpcPathfindingLegacy() {
        IEventBus modEventBus = FMLJavaModLoadingContext.get().getModEventBus();
        ModLoadingContext.get().registerConfig(ModConfig.Type.COMMON, NpcPathfindingConfig.SPEC);
        modEventBus.addListener(this::commonSetup);
        modEventBus.addListener(this::onConfigLoad);
        modEventBus.addListener(this::onConfigReload);
        MinecraftForge.EVENT_BUS.register(AsyncPathService.class);
        MinecraftForge.EVENT_BUS.register(top.npcpathfindinglegacy.tactics.flow.FlowFieldService.class);
        MinecraftForge.EVENT_BUS.register(top.npcpathfindinglegacy.tactics.group.SquadService.class);
        MinecraftForge.EVENT_BUS.register(top.npcpathfindinglegacy.tactics.TacticalPositions.class);
        MinecraftForge.EVENT_BUS.register(top.npcpathfindinglegacy.traffic.TrafficController.class);
    }

    private void commonSetup(FMLCommonSetupEvent event) {
        AttachmentApiIntegration.register();
        NpcPathfindingConfig.refresh();
        LOG.info(
            "[NPC Pathfinding Legacy] Loaded {}. Enhanced mode defaults to off; max {} A* searches/tick and {} nodes/search.",
            VERSION,
            NpcPathfindingConfig.maxEnhancedSearchesPerTick,
            NpcPathfindingConfig.maxSearchNodes
        );
    }

    private void onConfigLoad(ModConfigEvent.Loading event) {
        if (event.getConfig().getSpec() == NpcPathfindingConfig.SPEC) {
            NpcPathfindingConfig.refresh();
        }
    }

    private void onConfigReload(ModConfigEvent.Reloading event) {
        if (event.getConfig().getSpec() == NpcPathfindingConfig.SPEC) {
            NpcPathfindingConfig.refresh();
        }
    }
}
