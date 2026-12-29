package bridge;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.*;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.client.event.*;
import net.minecraftforge.client.model.data.ModelData;
import net.minecraftforge.common.MinecraftForge;
import org.joml.Matrix4f;
import net.minecraftforge.event.TickEvent;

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
        var events=MinecraftForge.EVENT_BUS;
        events.addListener((ClientPlayerNetworkEvent.LoggingOut e)->{
            ProjectionClient.clear();
            CameraClient.abort("Disconnected during screenshot");
        });
        events.addListener((RenderLevelStageEvent e)->{
            if(e.getStage()==RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES)
                ProjectionClient.render(e.getPoseStack().last(),e.getCamera().getPosition(),e.getFrustum());
        });
        events.addListener((TickEvent.ClientTickEvent e)->{ if(e.phase==TickEvent.Phase.END) TextureClient.tick(); });
        events.addListener((TickEvent.RenderTickEvent e)->{ if(e.phase==TickEvent.Phase.START) CameraClient.frame(); });
    }
    static void vertex(VertexConsumer out,PoseStack.Pose pose,float x,float y,float z,int rgb,
                       TextureAtlasSprite sprite,float u,float v,int[] n) {
        out.vertex(pose.pose(),x,y,z).color(rgb>>16,(rgb>>8)&255,rgb&255,145)
            .uv(sprite.getU(u*16),sprite.getV(v*16))
            .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(LightTexture.FULL_BRIGHT)
            .normal(pose.normal(),n[0],n[1],n[2]).endVertex();
    }
    static ModelData data(net.minecraft.client.multiplayer.ClientLevel level,net.minecraft.core.BlockPos pos) {
        return level.getModelDataManager().getAt(pos);
    }
    static void push() { RenderSystem.getModelViewStack().pushPose(); }
    static void pop() { RenderSystem.getModelViewStack().popPose(); }
    static void set(Matrix4f model) { RenderSystem.getModelViewStack().last().pose().set(model); }
    static void invalidate() { BufferUploader.reset(); }
}
