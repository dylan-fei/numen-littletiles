package bridge;

import java.util.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.*;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import team.creative.littletiles.common.action.LittleAction;

/** Only registry and default-state lookups run on the server. Split them across ticks. */
final class MaterialRegistry {
    private static Iterator<Block> iterator;
    private static final List<Textures.Entry> found=new ArrayList<>();

    static void register(IEventBus bus) {
        NeoForge.EVENT_BUS.addListener(MaterialRegistry::start);
        NeoForge.EVENT_BUS.addListener(MaterialRegistry::tick);
        NeoForge.EVENT_BUS.addListener(MaterialRegistry::stop);
        if(FMLEnvironment.dist==Dist.CLIENT) TextureClient.register(bus);
    }
    private static void start(ServerStartedEvent event) {
        found.clear();
        iterator=BuiltInRegistries.BLOCK.iterator();
    }
    private static void stop(ServerStoppedEvent event) {
        found.clear();iterator=null;
        Textures.registry(List.of());
    }
    private static void tick(ServerTickEvent.Post event) {
        if(iterator==null)return;
        var level=event.getServer().overworld();
        var here=level.getSharedSpawnPos();
        long end=System.nanoTime()+750_000L;
        do {
            if(!iterator.hasNext()) {
                iterator=null;
                Textures.registry(List.copyOf(found));
                found.clear();
                return;
            }
            Block block=iterator.next();
            try {
                var state=block.defaultBlockState();
                if(state.isAir()||!LittleAction.isBlockValid(state)) continue;
                String id=BuiltInRegistries.BLOCK.getKey(block).toString();
                var sound=state.getSoundType(level,here,null);
                int light=state.getLightEmission(level,here);
                String tags=sound==SoundType.GLASS?"glass":sound==SoundType.WOOD?"wood":
                    sound==SoundType.METAL||sound==SoundType.COPPER?"metal":sound==SoundType.STONE?"stone":"";
                if(light>0)tags+=" light";
                found.add(new Textures.Entry(id,tags.strip(),light));
            } catch(RuntimeException unsupported) {
                // Some modded states require a block entity even for property queries.
            }
        } while(System.nanoTime()<end);
    }
}
