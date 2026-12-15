package bridge;

import com.dwinovo.numen.api.sdk.*;
import java.util.List;

/** One task per project, including all partitions. */
public final class Projects {
    public record Inputs(@Doc("Comma-separated disjoint workspace draft IDs in world coordinates") String ids) {}

    @Fn("Automatically split a large formula into persistent parts and render four unified previews. Does not place blocks.")
    @Example("littletiles.project.stage(0,80,0,100,8,100,8,\"stone=y < -3\")")
    public static Job<Bridge.Report> stage(ServerCall call,Bridge.Request args) {
        return Job.of(new Construction.Order(call,"project_stage",Bridge.spec(args),""));
    }

    @Fn("Group disjoint saved drafts in world coordinates, without merging into a single draft.")
    public static Job<Bridge.Report> assemble(ServerCall call,Inputs args) {
        return Job.of(new Construction.Order(call,"project_assemble",null,args.ids));
    }

    @Fn("Inspect the project manifest, bounds, counts and render folder.")
    public static Pending<Bridge.Report> inspect(ServerCall call,Workspace.Id args) {
        return call.sync(new Construction.Order(call,"project_inspect",null,args.id()));
    }

    @Fn("List recent projects for this companion and world.")
    public static Pending<Bridge.Report> list(ServerCall call) {
        return call.sync(new Construction.Order(call,"project_list",null,""));
    }

    @Fn("Commit a reviewed project in one task. Batched mode streams parts. Use resume to skip identical cells.")
    public static Job<Bridge.Report> commit(ServerCall call,Workspace.Commit args) {
        if(!List.of("keep","resume","append","fill").contains(args.mode())) throw Bridge.invalid("Unknown project mode");
        return Job.of(new Construction.Order(call,"project_"+args.mode(),null,args.id()));
    }
}
