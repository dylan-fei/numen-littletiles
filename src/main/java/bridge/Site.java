package bridge;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.mc.Echo;
import com.dwinovo.numen.api.permission.Action;
import com.dwinovo.numen.plugins.minecraft.tools.command.CommandApi;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import team.creative.creativecore.common.util.math.base.Facing;
import team.creative.littletiles.common.action.*;
import team.creative.littletiles.common.action.source.LittleActionSource;
import team.creative.littletiles.common.block.entity.BETiles;
import team.creative.littletiles.common.block.little.tile.LittleTile;
import team.creative.littletiles.common.block.little.tile.group.LittleGroup;
import team.creative.littletiles.common.grid.LittleGrid;
import team.creative.littletiles.common.math.box.LittleBox;
import team.creative.littletiles.common.math.box.collection.LittleBoxesSimple;
import team.creative.littletiles.common.math.vec.LittleVecGrid;
import team.creative.littletiles.common.placement.*;
import team.creative.littletiles.common.placement.mode.PlacementMode;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Server-thread boundary. The worker pool never receives a Level or a player. */
final class Site {
    private static final Map<Block,String> BLOCK_IDS=new ConcurrentHashMap<>();
    record Change(Plan.Cell cell,Volumes.Snapshot before,boolean command) {
        BlockPos pos() { return new BlockPos(cell.x(),cell.y(),cell.z()); }
    }
    static BlockState material(String id) {
        var state=BuiltInRegistries.BLOCK.getOptional(ResourceLocation.parse(Tint.base(id)))
            .orElseThrow(()->new IllegalArgumentException("Unknown material "+id)).defaultBlockState();
        if(state.isAir() || !LittleAction.isBlockValid(state)) throw new IllegalArgumentException("Invalid LittleTiles material "+id);
        return state;
    }

    static Volumes.Snapshot read(ServerLevel level,BlockPos pos,Limits limits) {
        if(level.isOutsideBuildHeight(pos) || !level.getWorldBorder().isWithinBounds(pos) ||
            level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4)==null) return null;
        if(level.isEmptyBlock(pos)) return Volumes.Snapshot.AIR;
        if(!(level.getBlockEntity(pos) instanceof BETiles be)) return null;
        int g=be.getGrid().count;
        if(g<1||g>limits.grid||Integer.bitCount(g)!=1) return null;
        List<Volumes.Occupied> tiles=new ArrayList<>();
        for(var parent:be.groups()) {
            if(parent.isStructure()) return null;
            for(var tile:parent) {
                var state=tile.getState();
                var block=state.getBlock();
                if(!state.equals(block.defaultBlockState())) return null;
                String id=BLOCK_IDS.computeIfAbsent(block,b->BuiltInRegistries.BLOCK.getKey(b).toString());
                for(var box:tile) {
                    if(box instanceof team.creative.littletiles.common.math.box.LittleTransformableBox slope) {
                        if(tiles.size()>=limits.existing) return null;
                        try { tiles.add(new Volumes.Occupied(Roof.decode(slope.getArray(),g),id,tile.color)); }
                        catch(IllegalArgumentException invalid) { return null; }
                        continue;
                    }
                    if(box.getClass()!=LittleBox.class || tiles.size()>=limits.existing ||
                        box.minX<0||box.minY<0||box.minZ<0||box.maxX>g||box.maxY>g||box.maxZ>g) return null;
                    tiles.add(new Volumes.Occupied(new Plan.Box(box.minX,box.minY,box.minZ,box.maxX,box.maxY,box.maxZ),id,tile.color));
                }
            }
        }
        return new Volumes.Snapshot(g,List.copyOf(tiles));
    }

    private static String command(Change c,boolean undo) {
        if(!undo) return c.cell.preparedCommand();
        return "setblock "+c.cell.x()+" "+c.cell.y()+" "+c.cell.z()+" minecraft:air";
    }
    static List<Action> actions(NumenPlayer player,Change change,boolean undo) {
        if(change.command) {
            if(!undo) for(String id:change.cell.parts().keySet()) material(id);
            if(!undo && change.cell.commandLength()>30000) throw new IllegalArgumentException("Long command. Use native append.");
            String probe=undo ? command(change,true)
                : "setblock "+change.cell.x()+" "+change.cell.y()+" "+change.cell.z()+" littletiles:tiles keep";
            var dispatcher=player.serverLevel().getServer().getCommands().getDispatcher();
            String reason=CommandApi.problem(dispatcher,probe,player.createCommandSourceStack());
            if(reason!=null) throw new IllegalArgumentException(reason);
            return List.of(Action.command(command(change,undo),dispatcher.getRoot()));
        }
        BlockPos pos=change.pos();
        var current=player.serverLevel().getBlockState(pos);
        if(undo) return List.of(Action.breakBlock(pos,current));
        List<Action> actions=new ArrayList<>();
        for(var id:change.cell.parts().keySet()) actions.add(Action.place(pos,current,material(id).getBlock().asItem()));
        return actions;
    }
    private static LittleBox box(Plan.Box b) {
        if(b.roof()!=null) return b.roof().nativeBox(b.u());
        return new LittleBox(b.x(),b.y(),b.z(),b.u(),b.v(),b.w());
    }
    static void apply(NumenPlayer player,Change change,boolean undo) throws Exception {
        if(change.command) {
            var result=Echo.asHer(player,command(change,undo));
            if(!result.succeeded()||result.result()!=1) throw new IllegalStateException(result.lines().toString());
            return;
        }
        if(player.isSpectator()||!player.mayBuild()) throw new IllegalStateException("Building unavailable");
        var source=(LittleActionSource)(Object)player;
        var grid=LittleGrid.get(change.cell.grid());
        if(undo) {
            var boxes=new LittleBoxesSimple(change.pos(),grid);
            change.cell.parts().values().forEach(list->list.forEach(b->boxes.add(box(b))));
            if(!new LittleActionDestroyBoxes(player.serverLevel(),boxes).action(source))
                throw new IllegalStateException("LittleTiles rejected undo at "+change.pos());
            return;
        }
        var group=new LittleGroup();
        change.cell.parts().forEach((id,part)->{
            List<LittleBox> boxes=new ArrayList<>(part.size());
            part.forEach(b->boxes.add(box(b)));
            group.addTileFast(grid,new LittleTile(material(id),Tint.color(id),boxes));
        });
        var origin=new PlacementPosition(change.pos(),new LittleVecGrid(),Facing.UP);
        var preview=PlacementPreview.create(player.serverLevel(),group,PlacementMode.ALL,origin);
        var action=new LittleActionPlace(LittleActionPlace.PlaceAction.ABSOLUTE,preview);
        action.toVanilla=false;
        if(!action.action(source)) throw new IllegalStateException("LittleTiles rejected placement at "+change.pos());
    }
}
