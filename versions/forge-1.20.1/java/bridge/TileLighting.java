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
import net.minecraftforge.client.model.data.ModelData;
import team.creative.creativecore.common.level.LevelAccesorFake;

final class TileLighting implements AutoCloseable {
    final LevelAccesorFake access=new LevelAccesorFake();
    ModelData data(BlockPos pos) { return ClientPlatform.EMPTY; }
    static BETiles neighbor(BETiles be,Facing facing) {
        return be.getLevel().getBlockEntity(be.getBlockPos().relative(facing.toVanilla())) instanceof BETiles next?next:null;
    }
    void draw(VertexConsumer vertices,PoseStack pose,ClientLevel level,BETiles be,LittleRenderBox cube,BakedQuad quad) {
        var mc=Minecraft.getInstance();
        var pos=be.getBlockPos();
        var state=cube.state;
        // Forge 47 does not expose the computed AO arrays. Preserve tile
        // tint and emissive surfaces with the face's packed world light.
        var adjacent=pos.relative(quad.getDirection());
        int combined=cube.emissive?LightTexture.FULL_BRIGHT:
            net.minecraft.client.renderer.LevelRenderer.getLightColor(level,adjacent);
        float shade=level.getShade(quad.getDirection(),quad.isShade());
        int color=cube.color;
        if (color==-1 && quad.isTinted())
            color=mc.getBlockColors().getColor(state,level,pos,quad.getTintIndex());
        vertices.putBulkData(pose.last(),quad,shade*(color>>16&255)/255f,
            shade*(color>>8&255)/255f,shade*(color&255)/255f,combined,OverlayTexture.NO_OVERLAY);
    }
    public void close() {
        access.set(null,null,null);
    }
}
