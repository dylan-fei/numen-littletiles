package bridge;

import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.*;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.joml.Matrix4f;
import team.creative.littletiles.common.block.entity.BETiles;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

/** Independent world terrain pass using the live chunk data, client block renderer and lightmap. */
final class CameraTerrain extends Camera implements AutoCloseable {
    private static final long FRAME_NS=3_000_000L;
    private record Section(int x,int y,int z,LevelChunkSection data,double distance) {}
    private static final class Layer implements AutoCloseable {
        final ByteBufferBuilder bytes=new ByteBufferBuilder(16384);
        final BufferBuilder vertices;
        final RenderType type;
        MeshData mesh;
        final Section section;
        Layer(RenderType t,Section s) {
            type=t;section=s;
            vertices=new BufferBuilder(bytes,t.mode(),t.format());
        }
        public void close(){
            try{if(mesh!=null)mesh.close();}finally{bytes.close();}
        }
    }
    private final CameraSpec spec;
    private final ClientLevel level;
    private final BooleanSupplier cancelled;
    private final int radius;
    private final Matrix4f projection,rotation;
    private final Frustum frustum;
    private final Vec3 sky;
    private final List<Section> sections=new ArrayList<>();
    private final Map<RenderType,Layer> layers=new IdentityHashMap<>();
    private final Deque<Layer> translucent=new ArrayDeque<>();
    private final RandomSource random=RandomSource.create(42);
    private final PoseStack pose=new PoseStack();
    private final BlockPos.MutableBlockPos pos=new BlockPos.MutableBlockPos();
    private TextureTarget target;
    private int index,cursor,tiles,quads;
    private long bytes;
    private boolean closed;

    CameraTerrain(ClientLevel level,CameraSpec s,int chunks,int clientDistance,BooleanSupplier cancelled) {
        this.level=level;spec=s;this.cancelled=cancelled;
        radius=s.radius(chunks,clientDistance,level::hasChunk);
        setPosition(s.x(),s.y(),s.z());
        setRotation(s.yaw(),s.pitch(),s.roll());
        projection=new Matrix4f().perspective((float)Math.toRadians(s.fov()),(float)s.width()/s.height(),.05f,radius*16f);
        rotation=new Matrix4f().rotation(rotation().conjugate(new org.joml.Quaternionf()));
        frustum=new Frustum(rotation,projection);
        frustum.prepare(s.x(),s.y(),s.z());
        sky=level.getSkyColor(getPosition(),1);
        for(int z=s.chunkZ()-radius;z<=s.chunkZ()+radius;z++) for(int x=s.chunkX()-radius;x<=s.chunkX()+radius;x++) {
            var chunk=level.getChunkSource().getChunk(x,z,ChunkStatus.FULL,false);
            if(chunk==null) throw new IllegalStateException("Client chunk unloaded");
            for(int n=0;n<level.getSectionsCount();n++) {
                var section=chunk.getSection(n);
                if(section.hasOnlyAir())continue;
                int i=x*16,j=level.getSectionYFromSectionIndex(n)*16,k=z*16;
                if(!frustum.isVisible(new AABB(i,j,k,i+16,j+16,k+16)))continue;
                sections.add(new Section(i,j,k,section,getPosition().distanceToSqr(i+8,j+8,k+8)));
            }
        }
        sections.sort(Comparator.comparingDouble(Section::distance));
    }
    int radius(){return radius;}
    String stats(){return "sections="+sections.size()+" LittleTiles="+tiles+" tileQuads="+quads;}
    private VertexConsumer buffer(RenderType t) {
        return layers.computeIfAbsent(t,key->new Layer(key,sections.get(index))).vertices;
    }
    private void block(Section part,int x,int y,int z) {
        var state=part.data.getBlockState(x,y,z);
        if(state.isAir())return;
        pos.set(part.x+x,part.y+y,part.z+z);
        var dispatcher=Minecraft.getInstance().getBlockRenderer();
        var fluid=state.getFluidState();
        if(!fluid.isEmpty()) dispatcher.renderLiquid(pos,level,buffer(ItemBlockRenderTypes.getRenderLayer(fluid)),state,fluid);
        if(state.hasBlockEntity() && level.getBlockEntity(pos) instanceof BETiles be) {
            pose.pushPose();
            try {
                pose.translate(x,y,z);
                quads+=CameraTiles.draw(level,be,pose,this::buffer);
                tiles++;
            } finally {pose.popPose();}
            return;
        }
        if(state.getRenderShape()!=RenderShape.MODEL)return;
        // Skip completely buried full cubes before dispatch. Never skip non-cube models.
        if(x>0&&x<15&&y>0&&y<15&&z>0&&z<15&&state.isSolidRender(level,pos)
            && part.data.getBlockState(x-1,y,z).isSolidRender(level,pos.west())
            && part.data.getBlockState(x+1,y,z).isSolidRender(level,pos.east())
            && part.data.getBlockState(x,y-1,z).isSolidRender(level,pos.below())
            && part.data.getBlockState(x,y+1,z).isSolidRender(level,pos.above())
            && part.data.getBlockState(x,y,z-1).isSolidRender(level,pos.north())
            && part.data.getBlockState(x,y,z+1).isSolidRender(level,pos.south()))return;
        var model=dispatcher.getBlockModel(state);
        var data=level.getModelData(pos);
        data=model.getModelData(level,pos,state,data==null?ModelData.EMPTY:data);
        random.setSeed(state.getSeed(pos));
        for(var layer:model.getRenderTypes(state,random,data)) {
            pose.pushPose();
            try {
                pose.translate(x,y,z);
                dispatcher.renderBatched(state,pos,level,pose,buffer(layer),true,random,data,layer);
            } finally {pose.popPose();}
        }
    }
    private void draw(Layer layer) {
        try(layer) {
            var mesh=layer.mesh;
            if(mesh==null)return;
            var section=layer.section;
            float x=(float)(section.x-spec.x()),y=(float)(section.y-spec.y()),z=(float)(section.z-spec.z());
            try {
                if(layer.type.sortOnUpload())mesh.sortQuads(layer.bytes,VertexSorting.byDistance(-x,-y,-z));
                layer.type.setupRenderState();
                // Some render types select their own output during setup. Always bind our target last.
                var shader=com.mojang.blaze3d.systems.RenderSystem.getShader();
                if(shader==null)throw new IllegalStateException("No active terrain shader");
                var offset=shader.CHUNK_OFFSET;
                // Vanilla computes fog distance BEFORE the view matrix. Use its chunk offset for both.
                if(offset!=null){
                    var old=offset.getFloatBuffer();
                    float a=old.get(0),b=old.get(1),c=old.get(2);
                    try{
                        offset.set(x,y,z);
                        CameraGl.position(target,rotation);
                        layer.mesh=null;
                        BufferUploader.drawWithShader(mesh);
                    } finally {offset.set(a,b,c);}
                } else {
                    CameraGl.position(target,new Matrix4f(rotation).translate(x,y,z));
                    layer.mesh=null;
                    BufferUploader.drawWithShader(mesh);
                }
            } finally {
                layer.type.clearRenderState();
            }
        }
    }
    private void flush() {
        for(var type:RenderType.chunkBufferLayers()) {
            var layer=layers.get(type);
            if(layer==null)continue;
            layer.mesh=layer.vertices.build();
            if(layer.mesh!=null && type.sortOnUpload()){
                bytes+=Math.max(16384L,layer.mesh.vertexBuffer().remaining());
                if(bytes>(96L<<20))throw new IllegalStateException("Transparent geometry budget exceeded. Reduce chunks");
                translucent.addFirst(layer);
                layers.remove(type);
            } else {
                layers.remove(type);
                draw(layer);
            }
        }
        if(!layers.isEmpty())throw new IllegalStateException("Unsupported custom terrain layer");
        if(translucent.size()>4096)throw new IllegalStateException("Too many transparent sections, reduce chunks");
    }
    /** Called at frame boundaries. Returns a detached ABGR snapshot, or null until complete. */
    int[] advance() {
        if(closed||cancelled.getAsBoolean())throw new CancellationException();
        long end=System.nanoTime()+FRAME_NS;
        try(var state=new CameraGl()) {
            state.prepare(projection,radius*16,sky);
            if(target==null) {
                target=new TextureTarget(spec.width(),spec.height(),true,Minecraft.ON_OSX);
                target.setClearColor((float)sky.x,(float)sky.y,(float)sky.z,1);
                target.clear(Minecraft.ON_OSX);
            }
            while(index<sections.size()) {
                Section part=sections.get(index);
                if(!level.hasChunk(part.x>>4,part.z>>4)) throw new IllegalStateException("Section no longer loaded");
                while(cursor<4096) {
                    int i=cursor++;
                    block(part,i&15,i>>8,i>>4&15);
                    if((cursor&31)==0 && System.nanoTime()>=end)return null;
                }
                flush();
                cursor=0;index++;
                if(System.nanoTime()>=end)return null;
            }
            while(!translucent.isEmpty()) {
                draw(translucent.removeFirst());
                if(System.nanoTime()>=end)return null;
            }
            if(tiles>0 && quads==0)throw new IllegalStateException("LittleTiles geometry not ready");
            try(NativeImage img=Screenshot.takeScreenshot(target)){
                return img.getPixelsRGBA();
            }
        }
    }
    public void close() {
        if(closed)return;
        closed=true;
        try(var state=new CameraGl()){
            layers.values().forEach(Layer::close);
            translucent.forEach(Layer::close);
            if(target!=null)target.destroyBuffers();
        }
    }
}
