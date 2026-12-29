package bridge;

import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import java.awt.image.*;
import javax.imageio.ImageIO;
import java.io.*;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Client only. One in-flight target, with no changes to the player, camera entity or window. */
final class CameraClient {
    private static CameraClient active;
    private final UUID token=UUID.randomUUID();
    private final ClientLevel world;
    private final CameraSpec spec;
    private final AtomicBoolean cancelled;
    private final CompletableFuture<CameraTool.Shot> result;
    private CameraTerrain terrain;
    private int wanted,allowed;

    static void register(IEventBus bus) {
        CameraTool.register(CameraClient::capture);
        bus.addListener(CameraClient::resources);
        NeoForge.EVENT_BUS.addListener(CameraClient::frame);
        NeoForge.EVENT_BUS.addListener(CameraClient::logout);
    }
    private static void resources(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener)manager->abort("Resource reload during screenshot"));
    }
    private static void logout(ClientPlayerNetworkEvent.LoggingOut event){abort("Disconnected during screenshot");}
    private static void abort(String reason) {
        if(active!=null)active.fail(new IllegalStateException(reason));
    }
    private CameraClient(ClientLevel world,CameraSpec spec,AtomicBoolean cancelled,
                         CompletableFuture<CameraTool.Shot> result) {
        this.world=world;this.spec=spec;this.cancelled=cancelled;this.result=result;
    }
    private static CompletableFuture<CameraTool.Shot> capture(UUID companion,JsonObject args,AtomicBoolean cancelled) {
        CameraSpec s=CameraSpec.parse(args);
        var result=new CompletableFuture<CameraTool.Shot>();
        var mc=Minecraft.getInstance();
        mc.execute(()->{
            if(result.isDone()||cancelled.get())return;
            if(active!=null || mc.level==null || mc.player==null || mc.getConnection()==null || mc.getOverlay()!=null) {
                result.completeExceptionally(new IllegalStateException(active!=null?"A screenshot is in progress":"No ready world client"));
                return;
            }
            var camera=new CameraClient(mc.level,s,cancelled,result);
            active=camera;
            try {
                PacketDistributor.sendToServer(new CameraAccess.Request(camera.token,companion,s.x(),s.y(),s.z(),s.chunks()));
            } catch(RuntimeException ex){camera.fail(ex);}
        });
        return result.orTimeout(60,TimeUnit.SECONDS);
    }
    static void accept(CameraAccess.Reply r) {
        var camera=active;
        if(camera==null || !camera.token.equals(r.token()))return;
        if(!r.error().isEmpty()||!camera.world.dimension().location().equals(r.dimension())||r.allowed()<1||r.allowed()>32) {
            camera.fail(new IllegalStateException(r.error().isEmpty()?"Invalid world or camera authorization":r.error()));
            return;
        }
        camera.wanted=r.requested();camera.allowed=r.allowed();
    }
    private static void frame(RenderFrameEvent.Pre event) {
        var camera=active;
        if(camera==null)return;
        try {camera.step();}
        catch(RuntimeException | LinkageError ex){camera.fail(ex);}
    }
    private void step() {
        var mc=Minecraft.getInstance();
        if(result.isDone()||cancelled.get()||mc.level!=world||mc.player==null) {
            fail(new IllegalStateException("Capture cancelled or world changed"));return;
        }
        if(allowed==0||mc.getOverlay()!=null)return;
        if(terrain==null)terrain=new CameraTerrain(world,spec,allowed,mc.options.getEffectiveRenderDistance(),cancelled::get);
        int[] pixels=terrain.advance();
        if(pixels==null)return;
        String info="Minecraft terrain "+world.dimension().location()+" "+spec.width()+"x"+spec.height()+
            " camera="+spec.x()+","+spec.y()+","+spec.z()+" yaw="+spec.yaw()+" pitch="+spec.pitch()+
            " roll="+spec.roll()+" fov="+spec.fov()+" chunks="+terrain.radius()+" requested="+wanted+
            " allowed="+allowed+" "+terrain.stats()+" (static world, no HUD or entities)";
        terrain.close();terrain=null;
        allowed=0;
        Workers.async(()->Studio.io(()->encode(spec,pixels,info))).whenComplete((shot,err)->{
            if(err!=null)result.completeExceptionally(err);else result.complete(shot);
            mc.execute(()->{if(active==this)active=null;});
        });
    }
    static CameraTool.Shot encode(CameraSpec spec,int[] abgr,String info) throws IOException {
        var image=new BufferedImage(spec.width(),spec.height(),BufferedImage.TYPE_INT_RGB);
        int[] pixels=((DataBufferInt)image.getRaster().getDataBuffer()).getData();
        for(int i=0;i<pixels.length;i++){
            int v=abgr[i];pixels[i]=(v&255)<<16 | (v&0xff00) | (v>>>16&255);
        }
        var output=new ByteArrayOutputStream();
        if(!ImageIO.write(image,"jpg",output))throw new IOException("JPEG encoder unavailable");
        return new CameraTool.Shot(output.toByteArray(),info);
    }
    private void fail(Throwable t) {
        if(active==this)active=null;
        try { if(terrain!=null)terrain.close(); }
        finally { result.completeExceptionally(t); }
    }
}
