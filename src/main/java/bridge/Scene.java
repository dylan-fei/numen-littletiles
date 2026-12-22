package bridge;

import com.dwinovo.numen.api.sdk.*;

/** Small tool calls reference saved geometry by ID, never raw game commands. */
public final class Scene {
    public record Mesh(String file,int x,int y,int z,int span,int grid,String material) {}
    @Fn(value="Import a surface draft from an OBJ, STL, self-contained glTF or GLB in imports/. Span is the longest dimension in blocks.",name="import_mesh")
    public static Job<Bridge.Report> importMesh(ServerCall call,Mesh a) {
        return Job.of(new Construction.Order(call,a));
    }
    public record Find(String id,String query,int limit) {}
    public record Revise(String id,String path,String replacement) {}
    @Fn("Find nested components by path substring or ID prefix, limit 1..100. Read details.")
    public static Pending<Bridge.Report> find(ServerCall call,Find a) {
        return call.sync(new Construction.Order(call,a));
    }
    @Fn("Replace one occurrence along a dotted component path. Returns a new draft, preserving the original.")
    public static Job<Bridge.Report> revise(ServerCall call,Revise a) {
        return Job.of(new Construction.Order(call,a));
    }
}
