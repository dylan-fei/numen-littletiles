package bridge;

import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import bridge.CameraTerrain.Section;

final class TerrainLayer implements AutoCloseable {
    static final ChunkStatus FULL=ChunkStatus.FULL;
    final ByteBufferBuilder bytes=new ByteBufferBuilder(16384);
    final BufferBuilder vertices;
    final RenderType type;
    MeshData mesh;
    final Section section;
    TerrainLayer(RenderType t,Section s) {
        type=t;section=s;
        vertices=new BufferBuilder(bytes,t.mode(),t.format());
    }
    boolean sorted() { return type.sortOnUpload(); }
    void finish(CameraSpec s) {
        mesh=vertices.build();
        if(mesh!=null && sorted()) mesh.sortQuads(bytes,VertexSorting.byDistance(
            (float)(s.x()-section.x()),(float)(s.y()-section.y()),(float)(s.z()-section.z())));
    }
    void upload() {
        var ready=mesh;
        mesh=null;
        BufferUploader.drawWithShader(ready);
    }
    public void close() {
        try{if(mesh!=null)mesh.close();}finally{bytes.close();}
    }
}
