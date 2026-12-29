package bridge;

import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.level.chunk.ChunkStatus;
import bridge.CameraTerrain.Section;

final class TerrainLayer implements AutoCloseable {
    static final ChunkStatus FULL=ChunkStatus.FULL;
    final BufferBuilder vertices;
    final RenderType type;
    BufferBuilder.RenderedBuffer mesh;
    final Section section;
    TerrainLayer(RenderType t,Section s) {
        type=t;section=s;
        vertices=new BufferBuilder(16384);
        vertices.begin(t.mode(),t.format());
    }
    boolean sorted() { return type==RenderType.translucent() || type==RenderType.tripwire(); }
    void finish(CameraSpec s) {
        if(sorted()) vertices.setQuadSorting(VertexSorting.byDistance(
            (float)(s.x()-section.x()),(float)(s.y()-section.y()),(float)(s.z()-section.z())));
        mesh=vertices.endOrDiscardIfEmpty();
    }
    void upload() {
        var ready=mesh;
        mesh=null;
        BufferUploader.drawWithShader(ready);
    }
    public void close() {
        if(mesh!=null)mesh.release();
    }
}
