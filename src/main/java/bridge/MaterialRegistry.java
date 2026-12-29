package bridge;

import java.util.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import team.creative.littletiles.common.action.LittleAction;

/** Only registry and default-state lookups run on the server. Split them across ticks. */
final class MaterialRegistry {
    private static Iterator<Block> iterator;
    private static final List<Textures.Entry> found=new ArrayList<>();

    static void start() {
        found.clear();
        iterator=BuiltInRegistries.BLOCK.iterator();
    }
    static void stop() {
        found.clear();iterator=null;
        Textures.registry(List.of());
    }
    static void tick(net.minecraft.server.MinecraftServer server) {
        if(iterator==null)return;
        var level=server.overworld();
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
