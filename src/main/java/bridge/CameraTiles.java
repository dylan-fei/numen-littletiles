package bridge;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.function.Function;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.util.RandomSource;
import team.creative.creativecore.client.render.box.QuadGeneratorContext;
import team.creative.creativecore.client.render.face.RenderBoxFace;
import team.creative.creativecore.client.render.face.RenderBoxFaceSpecial;
import team.creative.creativecore.common.util.math.base.Facing;
import team.creative.littletiles.client.render.tile.LittleRenderBox;
import team.creative.littletiles.common.block.entity.BETiles;
import team.creative.littletiles.common.block.little.tile.LittleTile;
import team.creative.littletiles.common.block.little.tile.parent.IParentCollection;
import team.creative.littletiles.common.math.box.LittleBox;
import team.creative.littletiles.common.math.face.LittleFaceState;
import team.creative.littletiles.common.math.face.LittleServerFace;

/** Offscreen terrain pass for static loaded LittleTiles. The caller has already translated to the block. */
final class CameraTiles {
    private CameraTiles() {}

    static int draw(ClientLevel level, BETiles be, PoseStack pose, Function<RenderType,VertexConsumer> buffers) {
        if (be.getLevel()!=level || be.isRemoved() || !be.hasLoaded())
            throw new IllegalStateException("LittleTiles data unavailable at "+be.getBlockPos());
        var mc=Minecraft.getInstance();
        var pos=be.getBlockPos();
        var context=new QuadGeneratorContext();
        var lighting=new TileLighting();
        var access=lighting.access;
        var random=RandomSource.create(0);
        int count=0;
        try {
            synchronized (be) {
                for (var parent:be.groups()) for (var tile:parent) {
                    var mask=new LittleServerFace(be);
                    for (var layer:RenderType.chunkBufferLayers()) {
                        if (!tile.canRenderInLayer(layer)) continue;
                        VertexConsumer vertices=null;
                        for (var box:tile) {
                            // LT supplies the correct subtype, including its tilted fans for transformable boxes.
                            var cube=parent.getRenderingBox(tile,box.copy(),layer);
                            if (cube==null) continue;
                            var state=cube.state;
                            access.set(level,pos,state);
                            var model=mc.getBlockRenderer().getBlockModel(state);
                            var data=model.getModelData(access,pos,state,lighting.data(pos));
                            random.setSeed(state.getSeed(pos));
                            for (var facing:Facing.VALUES) {
                                setFace(be,parent,tile,box,cube,mask,facing);
                                // A hidden axial face can still contribute a tilted strip.
                                if (!cube.shouldRenderFace(facing)) continue;
                                var quads=cube.getBakedQuad(context,access,pos,cube.getOffset(),state,model,data,
                                    facing,layer,random,true,-1);
                                if (quads==null || quads.isEmpty()) continue;
                                if (vertices==null) vertices=buffers.apply(layer);
                                for (var quad:quads) {
                                    lighting.draw(vertices,pose,level,be,cube,quad);
                                    count++;
                                }
                            }
                        }
                    }
                }
            }
            return count;
        } finally {
            context.clear();
            lighting.close();
        }
    }

    private static void setFace(BETiles be,IParentCollection parent,LittleTile tile,LittleBox box,
                                LittleRenderBox cube,LittleServerFace mask,Facing facing) {
        // Face tests need the *original* box identity to exclude itself. Never populate its face cache.
        var state=box.getFaceState(facing);
        if (state==LittleFaceState.UNLOADED || state.outside())
            state=mask.set(parent,tile,box,facing).calculate();
        var faceType=state.coveredFully()?RenderBoxFace.NOT_RENDER:RenderBoxFace.RENDER;
        if (state.partially() && tile.isTranslucent()) {
            var face=box.generateFace(be.getGrid(),facing);
            BETiles other=be;
            if (face!=null && state.outside()) {
                face.move(facing);
                other=TileLighting.neighbor(be,facing);
            }
            faceType=face!=null && other!=null && other.shouldFaceBeRendered(face,tile)
                ? new RenderBoxFaceSpecial(face.generateFans(),(float)face.grid.pixelLength) : RenderBoxFace.NOT_RENDER;
        }
        cube.setFace(facing,faceType);
    }
}
