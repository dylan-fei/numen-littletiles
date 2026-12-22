package bridge;

import com.dwinovo.numen.api.sdk.*;

/** Small tool calls reference saved geometry by ID, never raw game commands. */
public final class Scene {
    @Fn("Show a 20 second textured overlay near the owner without writing blocks. Up to 2048 pieces within 48 blocks.")
    public static Job<Bridge.Report> project(ServerCall call,Workspace.Id a) {
        return Job.of(new Construction.Order(call,"texture",null,a.id()));
    }
    public record Audit(String id) {}
    @Fn("Check draft bounds, density, ground contact and disconnected islands. Block-level heuristic only.")
    public static Pending<Bridge.Report> audit(ServerCall call,Audit a) {
        return call.sync(new Construction.Order(call,a));
    }
    public record Patch(String id,int x,int y,int z,int width,int height,int depth,String rules) {}
    @Fn("Replace a box in a saved draft. Use world minimum corner, whole-block dimensions and rules in the original global frame. Empty matches clear the selected region. Saves a new draft.")
    public static Job<Bridge.Report> patch(ServerCall call,Patch a) {
        return Job.of(new Construction.Order(call,a));
    }
    public record Output(String id) {}
    @Fn(value="Export Y-up geometry and an MTL palette to the draft folder. Read the relative path from details.",name="export_obj")
    public static Job<Bridge.Report> exportObj(ServerCall call,Output a) {
        return Job.of(new Construction.Order(call,a));
    }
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
