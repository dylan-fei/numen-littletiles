package bridge;

import java.nio.file.Path;
import com.dwinovo.numen.api.entity.NumenPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.*;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.server.*;
import net.minecraftforge.event.TickEvent;
import team.creative.creativecore.common.util.math.base.Facing;
import team.creative.littletiles.common.block.little.tile.group.LittleGroupAbsolute;
import team.creative.littletiles.common.block.little.tile.group.LittleGroup;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import team.creative.littletiles.common.placement.*;
import team.creative.littletiles.common.placement.mode.PlacementMode;

@Mod("numen_littletiles")
public final class Platform {
    public Platform(FMLJavaModLoadingContext context) {
        IEventBus bus=context.getModEventBus();
        var events=MinecraftForge.EVENT_BUS;
        events.addListener((ServerStartedEvent e)->MaterialRegistry.start());
        events.addListener((ServerStoppedEvent e)->{ MaterialRegistry.stop(); Projection.stop(); });
        events.addListener((TickEvent.ServerTickEvent e)->{ if(e.phase==TickEvent.Phase.END) tick(e.getServer()); });
        Network.register();
        if(FMLEnvironment.dist==Dist.CLIENT) ClientPlatform.register(bus);
        Bridge.register(com.dwinovo.numen.api.platform.Services.platform().modResource("numen_littletiles","numen"));
    }
    private static void tick(MinecraftServer server) {
        MaterialRegistry.tick(server);
        Projection.tick(server);
    }
    static Path game() { return FMLPaths.GAMEDIR.get(); }
    static Path config() { return FMLPaths.CONFIGDIR.get(); }
    static double tickMillis(MinecraftServer server) { return server.getAverageTickTime(); }
    static NumenPlayer source(NumenPlayer player) { return player; }
    static PlacementPreview preview(NumenPlayer player,LittleGroup group,BlockPos pos) {
        var absolute=new LittleGroupAbsolute(pos,group);
        return PlacementPreview.absolute(player.serverLevel(),PlacementMode.ALL,absolute,Facing.UP);
    }
}
