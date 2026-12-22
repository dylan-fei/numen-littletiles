package bridge;

import com.dwinovo.numen.api.sdk.*;
import java.util.List;

public final class Workspace {
    static Construction.Order reference(ServerCall call,String mode,String id) {
        boolean stream=id.startsWith("p-");
        return new Construction.Order(call,stream?"project_"+mode:mode,null,stream?id.substring(2):id);
    }
    public record Id(@Doc("Reviewed draft ID, including p- for streamed drafts") String id) {}
    public record Commit(@Doc("Reviewed draft ID, including p- for streamed drafts") String id, @Doc("keep, append, fill or resume") String mode) {}
    public record Control(@Doc("status, pause, resume or cancel") String operation) {}
    public record Edit(String first,String second,String operation) {}
    public record Transform(String id,int x,int y,int z,String operation) {}
    public record Import(String file,int x,int y,int z) {}

    @Fn("Create a new draft at the same world coordinates from two drafts using union, append, overwrite, subtract, intersect or replace.")
    public static Job<Bridge.Report> combine(ServerCall call,Edit args) {
        return Job.of(new Construction.Order(call,args));
    }

    @Fn("Copy a draft to a new minimum corner. Operation is move, right, left, mirror_x or mirror_z.")
    public static Job<Bridge.Report> transform(ServerCall call,Transform args) {
        return Job.of(new Construction.Order(call,args));
    }

    @Fn("Render a plain LittleGroup .snbt file from this workspace's imports folder into a new draft.")
    public static Job<Bridge.Report> blueprint(ServerCall call,Import args) {
        return Job.of(new Construction.Order(call,args));
    }

    @Fn("Create a draft with four PNGs. Oversized drafts automatically stream to a p- project ID.")
    @Example("littletiles.workspace.stage(0,80,0,3,3,3,16,\"quartz_block=shell(0.14,sphere(1.3))\")")
    public static Job<Bridge.Report> stage(ServerCall call, Bridge.Request args) {
        return Job.of(new Construction.Order(call,"stage",Bridge.spec(args),""));
    }

    @Fn("Show a saved draft's position, grid, materials, silhouette and image folder.")
    public static Pending<Bridge.Report> inspect(ServerCall call, Id args) {
        return call.sync(reference(call,"inspect",args.id));
    }

    @Fn("Show a temporary sparse particle outline to the nearby owner without placing blocks.")
    public static Job<Bridge.Report> project(ServerCall call, Id args) {
        return Job.of(new Construction.Order(call,"project",null,args.id));
    }

    @Fn("List up to 30 recent draft IDs for this companion in this world and dimension.")
    public static Pending<Bridge.Report> list(ServerCall call) {
        return call.sync(new Construction.Order(call,"list",null,""));
    }

    @Fn("Commit only after reviewing a draft. keep requires air, append requires free space, fill clips overlaps, resume skips identical cells.")
    public static Job<Bridge.Report> commit(ServerCall call, Commit args) {
        if(!List.of("keep","append","fill","resume").contains(args.mode)) throw Bridge.invalid("Unknown mode");
        return Job.of(reference(call,args.mode,args.id));
    }

    @Fn("Undo the most recent matching committed cells in this session if unchanged. Requires fresh permissions.")
    public static Job<Bridge.Report> undo(ServerCall call, Id args) {
        return Job.of(new Construction.Order(call,"undo",null,args.id));
    }

    @Fn("Read progress or pause, resume, cancel the current studio job.")
    public static String control(ServerCall call,Control args) {
        Bridge.skill.deliver(call);
        return Construction.control(call.her(),args.operation);
    }
}
