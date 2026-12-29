package bridge;

import java.nio.file.Path;
import com.dwinovo.numen.api.entity.NumenPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.*;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.*;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import team.creative.creativecore.common.util.math.base.Facing;
import team.creative.littletiles.common.action.source.LittleActionSource;
import team.creative.littletiles.common.block.little.tile.group.LittleGroup;
import team.creative.littletiles.common.math.vec.LittleVecGrid;
import team.creative.littletiles.common.placement.*;
import team.creative.littletiles.common.placement.mode.PlacementMode;

@Mod("numen_littletiles")
public final class Platform {
    public Platform(IEventBus bus) {
        var events=NeoForge.EVENT_BUS;
        events.addListener((ServerStartedEvent e)->MaterialRegistry.start());
        events.addListener((ServerStoppedEvent e)->{ MaterialRegistry.stop(); Projection.stop(); });
        events.addListener((ServerTickEvent.Post e)->tick(e.getServer()));
        Network.register(bus);
        if(FMLEnvironment.dist==Dist.CLIENT) ClientPlatform.register(bus);
        Bridge.register(com.dwinovo.numen.api.platform.Services.platform().modResource("numen_littletiles","numen"));
    }
    private static void tick(MinecraftServer server) {
        MaterialRegistry.tick(server);
        Projection.tick(server);
    }
    static Path game() { return FMLPaths.GAMEDIR.get(); }
    static Path config() { return FMLPaths.CONFIGDIR.get(); }
    static double tickMillis(MinecraftServer server) { return server.getAverageTickTimeNanos()/1_000_000.0; }
    static LittleActionSource source(NumenPlayer player) { return (LittleActionSource)(Object)player; }
    static PlacementPreview preview(NumenPlayer player,LittleGroup group,BlockPos pos) {
        var origin=new PlacementPosition(pos,new LittleVecGrid(),Facing.UP);
        return PlacementPreview.create(player.serverLevel(),group,PlacementMode.ALL,origin);
    }
}
