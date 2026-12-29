package bridge;

import java.util.*;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import static bridge.ProjectionData.*;

/** Loaded only on the physical client. Re-resolve atlas sprites each frame to survive resource reloads. */
final class ProjectionClient {
    private static final List<Piece> pieces=new ArrayList<>();
    private static long token,expires;
    private static ClientLevel world;
    private static final int[][] FACES={{0,1,2,3},{4,7,6,5},{0,4,5,1},{3,2,6,7},{0,3,7,4},{1,5,6,2}};
    private static final int[][] NORMALS={{0,-1,0},{0,1,0},{0,0,-1},{0,0,1},{-1,0,0},{1,0,0}};
    private static final Direction[] DIRECTIONS={Direction.DOWN,Direction.UP,Direction.NORTH,Direction.SOUTH,Direction.WEST,Direction.EAST};
    static void clear() {
        pieces.clear();
        world=null;
    }
    static void receive(Projection.Frame frame) {
        var level=Minecraft.getInstance().level;
        if(level==null || !level.dimension().location().equals(frame.dimension())) return;
        if(frame.offset()==0) {
            pieces.clear(); world=level; token=frame.token();
        }
        if(level!=world||token!=frame.token()||frame.offset()!=pieces.size()||pieces.size()+frame.pieces().size()>MAX) return;
        pieces.addAll(frame.pieces());
        expires=world.getGameTime()+DURATION;
    }
    static void render(PoseStack.Pose pose,Vec3 cam,net.minecraft.client.renderer.culling.Frustum frustum) {
        if(world==null) return;
        var mc=Minecraft.getInstance();
        if(mc.level!=world || world.getGameTime()>=expires) { clear(); return; }
        if(pieces.isEmpty()||mc.options.hideGui) return;
        var type=Sheets.translucentCullBlockSheet();
        var source=mc.renderBuffers().bufferSource();
        var sprites=new HashMap<String,TextureAtlasSprite[]>();
        var consumer=source.getBuffer(type);
        var random=RandomSource.create(0L);
        int lastX=Integer.MIN_VALUE,lastY=0,lastZ=0;
        boolean visible=false;
        for(var p:pieces) {
            if(p.x()!=lastX || p.y()!=lastY || p.z()!=lastZ) {
                lastX=p.x(); lastY=p.y(); lastZ=p.z();
                visible=p.distance(cam.x,cam.y,cam.z)<=RANGE*RANGE && frustum.isVisible(
                    new AABB(lastX,lastY,lastZ,lastX+1.,lastY+1.,lastZ+1.));
            }
            if(!visible) continue;
            var textures=sprites.computeIfAbsent(p.id(),id->{
                var state=BuiltInRegistries.BLOCK.get(ResourceLocation.parse(id)).defaultBlockState();
                var model=mc.getBlockRenderer().getBlockModel(state);
                var faces=new TextureAtlasSprite[6];
                for(int i=0;i<faces.length;i++) {
                    random.setSeed(0L);
                    var quads=model.getQuads(state,DIRECTIONS[i],random,ClientPlatform.EMPTY,null);
                    faces[i]=quads.isEmpty()?model.getParticleIcon(ClientPlatform.EMPTY):quads.get(0).getSprite();
                }
                return faces;
            });
            draw(consumer,pose,cam,p,textures);
        }
        source.endBatch(type);
    }
    private static void draw(VertexConsumer out,PoseStack.Pose pose,Vec3 cam,Piece p,TextureAtlasSprite[] textures) {
        int rgb=p.color();
        float d=1f/p.grid(),x=(float)(p.x()-cam.x),y=(float)(p.y()-cam.y),z=(float)(p.z()-cam.z);
        byte[] v=p.coords();
        for(int f=0;f<FACES.length;f++) {
            var sprite=textures[f];
            int[] n=NORMALS[f];
            for(int index:FACES[f]) {
                int i=index*3;
                float u=(f<4?v[i]:v[i+2])*d;
                float t=f<2?v[i+2]*d:1-v[i+1]*d;
                ClientPlatform.vertex(out,pose,x+v[i]*d,y+v[i+1]*d,z+v[i+2]*d,rgb,sprite,u,t,n);
            }
        }
    }
}
