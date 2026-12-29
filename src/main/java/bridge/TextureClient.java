package bridge;

import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.common.NeoForge;

/** Snapshots the active baked atlas on the client, never sharing game objects with workers. */
final class TextureClient {
    private static final long BUDGET_NS=1_500_000;
    private static final int MAX_EDGE=32, MAX_PIXELS=8*1024*1024, MAX_TILES=32768;
    private static final Direction[] FACES=Direction.values();
    private static ClientLevel world;
    private static List<String> seen;
    private static TextureClient batch;

    static void register(IEventBus bus) {
        bus.addListener(TextureClient::registerReload);
        NeoForge.EVENT_BUS.addListener(TextureClient::tick);
    }

    private static void registerReload(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener)manager->reset());
    }
    private static void reset() {
        batch=null;
        world=null;
        seen=null;
        if(!Textures.registered().isEmpty()) Textures.invalidate();
    }
    private static void tick(ClientTickEvent.Post event) {
        var mc=Minecraft.getInstance();
        var ids=Textures.registered();
        if(mc.level!=world || ids!=seen) {
            reset();
            world=mc.level;
            seen=ids;
            if(world!=null && !ids.isEmpty()) batch=new TextureClient();
        }
        if(batch==null || mc.player==null || mc.getOverlay()!=null) return;
        if(batch.origin==null) batch.origin=mc.player.blockPosition();
        long end=System.nanoTime()+BUDGET_NS;
        do {
            String id=ids.get(batch.index++);
            try { batch.capture(mc,id); }
            catch(RuntimeException ignored) {
                // A dynamic model may require an actual block entity or render context.
            }
            if(batch.index==ids.size()) {
                var complete=batch.captured;
                batch=null; // discard all sprite references before handing off the CPU data
                Textures.publish(ids,complete);
                return;
            }
        } while(System.nanoTime()-end<0);
    }

    private final Map<String,Textures.Tile[]> captured=new HashMap<>();
    private final Map<List<Layer>,Textures.Tile> copies=new HashMap<>();
    private final RandomSource random=RandomSource.create(0L);
    private BlockPos origin;
    private int index,pixels;

    private void capture(Minecraft mc,String id) {
        var block=BuiltInRegistries.BLOCK.getOptional(ResourceLocation.parse(id));
        if(block.isEmpty()) return;
        BlockState state=block.get().defaultBlockState();
        var model=mc.getBlockRenderer().getBlockModel(state);
        var faces=new EnumMap<Direction,List<Layer>>(Direction.class);
        // The null direction requests non-culled quads (for example, a tinted overlay).
        for(int i=0;i<=6;i++) {
            random.setSeed(42L);
            var quads=model.getQuads(state,i==6?null:FACES[i],random,ModelData.EMPTY,null);
            if(quads.size()>64) return;
            for(var quad:quads) {
                var sprite=quad.getSprite();
                if(sprite==null || MissingTextureAtlasSprite.getLocation().equals(sprite.contents().name())) continue;
                var dir=quad.getDirection();
                var layers=faces.computeIfAbsent(dir,k->new ArrayList<>());
                if(layers.size()>=8) return;
                int tint=quad.isTinted()?mc.getBlockColors().getColor(state,world,origin,quad.getTintIndex()):0xffffff;
                var layer=Layer.of(quad,tint&0xffffff);
                if(layer!=null && !layers.contains(layer)) layers.add(layer);
            }
        }
        var result=new Textures.Tile[6];
        boolean any=false;
        for(var e:faces.entrySet()) if(!e.getValue().isEmpty()) {
            var tile=copies.computeIfAbsent(e.getValue(),this::bake);
            result[e.getKey().ordinal()]=tile;
            any|=tile!=null;
        }
        if(any) captured.put(id,result);
    }

    private record Corner(double x,double y,double u,double v) {
        static Corner read(BakedQuad q,int i) {
            var a=q.getVertices();
            int offset=i*(a.length/4);
            float x=Float.intBitsToFloat(a[offset]),y=Float.intBitsToFloat(a[offset+1]),z=Float.intBitsToFloat(a[offset+2]);
            var sprite=q.getSprite();
            float u=sprite.getUOffset(Float.intBitsToFloat(a[offset+4]));
            float v=sprite.getVOffset(Float.intBitsToFloat(a[offset+5]));
            return switch(q.getDirection()) {
                case DOWN -> new Corner(x,1-z,u,v);
                case UP -> new Corner(x,z,u,v);
                case NORTH -> new Corner(1-x,1-y,u,v);
                case SOUTH -> new Corner(x,1-y,u,v);
                case WEST -> new Corner(z,1-y,u,v);
                case EAST -> new Corner(1-z,1-y,u,v);
            };
        }
    }

    // Affine UV mapping of a rectangular baked face, including mirrored/rotated variants.
    private record Layer(TextureAtlasSprite sprite,int tint,double x0,double y0,double x1,double y1,
                         double u,double ux,double uy,double v,double vx,double vy) {
        static Layer of(BakedQuad q,int tint) {
            if(q.getVertices().length<24 || q.getVertices().length%4!=0) return null;
            Corner a=Corner.read(q,0),b=Corner.read(q,1),c=Corner.read(q,2),d=Corner.read(q,3);
            double i=b.x-a.x,j=b.y-a.y,k=d.x-a.x,l=d.y-a.y,det=i*l-j*k;
            if(!Double.isFinite(det) || Math.abs(det)<1e-8 || Math.abs(i*j)+Math.abs(k*l)>1e-5 ||
                Math.abs(a.x+i+k-c.x)+Math.abs(a.y+j+l-c.y)>1e-5) return null;
            double ux=((b.u-a.u)*l-(d.u-a.u)*j)/det,uy=((d.u-a.u)*i-(b.u-a.u)*k)/det;
            double vx=((b.v-a.v)*l-(d.v-a.v)*j)/det,vy=((d.v-a.v)*i-(b.v-a.v)*k)/det;
            if(!Double.isFinite(ux+uy+vx+vy) || Math.abs(b.u+d.u-a.u-c.u)+Math.abs(b.v+d.v-a.v-c.v)>1e-4)
                return null;
            return new Layer(q.getSprite(),tint,Math.min(a.x,c.x),Math.min(a.y,c.y),Math.max(a.x,c.x),Math.max(a.y,c.y),
                a.u-ux*a.x-uy*a.y,ux,uy,a.v-vx*a.x-vy*a.y,vx,vy);
        }
        int pixel(int frame,double x,double y) {
            if(x<x0 || x>=x1 || y<y0 || y>=y1) return 0;
            var data=sprite.contents();
            int i=Numbers.clamp((int)((u+x*ux+y*uy)*data.width()),0,data.width()-1);
            int j=Numbers.clamp((int)((v+x*vx+y*vy)*data.height()),0,data.height()-1);
            int abgr=sprite.getPixelRGBA(frame,i,j);
            return abgr&0xff00ff00 | (abgr&255)<<16 | (abgr>>>16)&255;
        }
    }

    private Textures.Tile bake(List<Layer> layers) {
        int w=1,h=1,tint=layers.get(0).tint;
        for(var layer:layers) {
            var s=layer.sprite.contents();
            // A rotated rectangular sprite swaps its two sampling rates.
            w=Math.max(w,Math.min(MAX_EDGE,(int)Math.round(Math.hypot(layer.ux*s.width(),layer.vx*s.height()))));
            h=Math.max(h,Math.min(MAX_EDGE,(int)Math.round(Math.hypot(layer.uy*s.width(),layer.vy*s.height()))));
            if(layer.tint!=tint) tint=0xffffff;
        }
        if(copies.size()>=MAX_TILES || pixels+w*h>MAX_PIXELS) return null;
        int[] argb=new int[w*h];
        boolean animated=false;
        for(var layer:layers) {
            int[] frames=layer.sprite.contents().getUniqueFrames().limit(2).toArray();
            animated|=frames.length>1;
            int frame=frames.length==0?0:frames[0];
            for(int j=0;j<h;j++) for(int i=0;i<w;i++) {
                int color=layer.pixel(frame,(i+.5)/w,(j+.5)/h);
                if(layer.tint!=tint) color=Textures.multiply(color,layer.tint);
                int p=j*w+i;
                argb[p]=over(color,argb[p]);
            }
        }
        pixels+=w*h;
        return new Textures.Tile(w,h,argb,tint,animated);
    }

    private static int over(int src,int dst) {
        int a=src>>>24;
        if(a==0) return dst;
        if(a==255 || dst>>>24==0) return src;
        int s=a*255,d=(dst>>>24)*(255-a),sum=s+d;
        int out=((sum+127)/255)<<24;
        for(int shift=0;shift<=16;shift+=8)
            out|=(((src>>shift&255)*s+(dst>>shift&255)*d+sum/2)/sum)<<shift;
        return out;
    }
}
