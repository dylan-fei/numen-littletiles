package bridge;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import team.creative.creativecore.common.util.math.base.Facing;
import team.creative.littletiles.client.render.tile.LittleRenderBox;
import team.creative.littletiles.common.block.entity.BETiles;
import net.neoforged.neoforge.client.model.data.ModelData;
import team.creative.creativecore.common.level.LevelAccessorFake;
import java.util.Arrays;
import net.neoforged.neoforge.client.model.lighting.*;
import team.creative.littletiles.common.math.face.LittleServerFace;

final class TileLighting implements AutoCloseable {
    final LevelAccessorFake access=new LevelAccessorFake();
    private QuadLighter smooth,flat;
    ModelData data(BlockPos pos) { return access.getModelData(pos); }
    static BETiles neighbor(BETiles be,Facing facing) {
        return LittleServerFace.checkforBE(be.getLevel(),facing.toVanilla(),be.getBlockPos());
    }
    void draw(VertexConsumer vertices,PoseStack pose,ClientLevel level,BETiles be,LittleRenderBox cube,BakedQuad quad) {
        var mc=Minecraft.getInstance();
        var pos=be.getBlockPos();
        var state=cube.state;
        QuadLighter light;
        if (Minecraft.useAmbientOcclusion() && quad.hasAmbientOcclusion()
                && state.getLightEmission(level,pos)==0) {
            if (smooth==null) smooth=new SmoothQuadLighter(mc.getBlockColors());
            light=smooth;
        } else {
            if (flat==null) flat=new FlatQuadLighter(mc.getBlockColors());
            light=flat;
        }
        // These lighters are local, so camera lighting never replaces the renderer's state.
        light.setup(level,pos,be.getBlockState());
        light.computeLightingForQuad(quad);
        if (cube.emissive) Arrays.fill(light.getComputedLightmap(),LightTexture.FULL_BRIGHT);
        int color=cube.color;
        if (color==-1 && quad.isTinted())
            color=mc.getBlockColors().getColor(state,level,pos,quad.getTintIndex());
        vertices.putBulkData(pose.last(),quad,light.getComputedBrightness(),
            (color>>16&255)/255f,(color>>8&255)/255f,(color&255)/255f,1f,
            light.getComputedLightmap(),OverlayTexture.NO_OVERLAY,true);
    }
    public void close() {
        if(smooth!=null) smooth.reset();
        if(flat!=null) flat.reset();
        access.set(null,null,null);
    }
}
