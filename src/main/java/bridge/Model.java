package bridge;

import com.dwinovo.numen.api.sdk.*;

/** Model handles and draft handles have different namespaces. No world operations live here. */
public final class Model {
    interface Op {}
    public record Create(String json) implements Op {}
    public record Open(String source) implements Op {}
    public record Read(String id,String path,int page) implements Op {}
    public record ListModels() implements Op {}
    public record Revise(String id,String patch) implements Op {}
    public record Render(String id,int azimuth,int elevation,int width) implements Op {}
    public record Output(String id) implements Op {}
    public record Import(String file,double span) implements Op {}
    public record Convert(String id,int x,int y,int z,int grid) implements Op {}
    public record Compare(String id,String draft,int azimuth,int elevation,int width) implements Op {}

    static Job<Bridge.Report> run(ServerCall call,Op a) {return Job.of(new Construction.Order(call,a));}

    @Fn("Create an editable Y-up JSON scene and two raw views, returning m- ID and folder. See model.md.")
    @Example("littletiles.model.create([[{\"nodes\":{\"orb\":{\"type\":\"sphere\",\"radius\":2,\"material\":\"gold_block\"}}}]])")
    public static Job<Bridge.Report> create(ServerCall c,Create a){return run(c,a);}
    @Fn("Open a saved m- ID or snapshot a scene.json filename from imports/. Re-render in current textures.")
    public static Job<Bridge.Report> open(ServerCall c,Open a){return run(c,a);}
    @Fn("Recent editable model IDs for this workspace, newest first.")
    public static Job<Bridge.Report> list(ServerCall c,ListModels a){return run(c,a);}
    @Fn("Read a JSON field such as nodes.roof.points or materials. Empty path selects the root. Pages start at 1.")
    public static Job<Bridge.Report> read(ServerCall c,Read a){return run(c,a);}
    @Fn("Save a new revision from a JSON merge patch. Arrays replace whole lists, null removes keys.")
    public static Job<Bridge.Report> revise(ServerCall c,Revise a){return run(c,a);}
    @Fn("Render original perspective PNG. Degrees from +Z, elevation 0..90, width 320..1200. Path in details.")
    public static Job<Bridge.Report> render(ServerCall c,Render a){return run(c,a);}
    @Fn("Export unvoxelized original.glb and original.obj with original.mtl in the revision folder.")
    public static Job<Bridge.Report> export(ServerCall c,Output a){return run(c,a);}
    @Fn(name="import_mesh",value="Import OBJ/MTL or self-contained GLB/glTF from imports/. Scale longest side once to span blocks. Review slots and warnings.")
    public static Job<Bridge.Report> importMesh(ServerCall c,Import a){return run(c,a);}
    @Fn("After raw preview review, convert to an ordinary draft at a world anchor. grid=0 chooses by budget. No placement.")
    public static Job<Bridge.Report> convert(ServerCall c,Convert a){return run(c,a);}
    @Fn("Show source left and its converted draft right, with the same camera. Width per view 320..1200.")
    public static Job<Bridge.Report> compare(ServerCall c,Compare a){return run(c,a);}
}
