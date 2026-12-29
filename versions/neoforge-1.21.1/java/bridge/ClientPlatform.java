package bridge;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.*;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.common.NeoForge;
import org.joml.Matrix4f;

/** Physical client only. Keep all loader events out of the shared renderers. */
final class ClientPlatform {
    static final ModelData EMPTY=ModelData.EMPTY;
    static void register(IEventBus bus) {
        CameraClient.register();
        bus.addListener((RegisterClientReloadListenersEvent e)->e.registerReloadListener(
            (ResourceManagerReloadListener)manager->{
                TextureClient.reset();
                CameraClient.abort("Resource reload during screenshot");
            }));
        var events=NeoForge.EVENT_BUS;
        events.addListener((ClientPlayerNetworkEvent.LoggingOut e)->{
            ProjectionClient.clear();
            CameraClient.abort("Disconnected during screenshot");
        });
        events.addListener((RenderLevelStageEvent e)->{
            if(e.getStage()==RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES)
                ProjectionClient.render(e.getPoseStack().last(),e.getCamera().getPosition(),e.getFrustum());
        });
        events.addListener((ClientTickEvent.Post e)->TextureClient.tick());
        events.addListener((RenderFrameEvent.Pre e)->CameraClient.frame());
    }
    static void vertex(VertexConsumer out,PoseStack.Pose pose,float x,float y,float z,int rgb,
                       TextureAtlasSprite sprite,float u,float v,int[] n) {
        out.addVertex(pose,x,y,z).setColor(rgb>>16,(rgb>>8)&255,rgb&255,145)
            .setUv(sprite.getU(u),sprite.getV(v))
            .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT)
            .setNormal(pose,n[0],n[1],n[2]);
    }
    static ModelData data(net.minecraft.client.multiplayer.ClientLevel level,net.minecraft.core.BlockPos pos) {
        return level.getModelData(pos);
    }
    static void push() { RenderSystem.getModelViewStack().pushMatrix(); }
    static void pop() { RenderSystem.getModelViewStack().popMatrix(); }
    static void set(Matrix4f model) { RenderSystem.getModelViewStack().set(model); }
    static void invalidate() { BufferUploader.invalidate(); }
}
