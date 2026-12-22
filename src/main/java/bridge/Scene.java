package bridge;

import com.dwinovo.numen.api.sdk.*;

/** Small tool calls reference saved geometry by ID, never raw game commands. */
public final class Scene {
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
