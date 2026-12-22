package bridge;

import com.dwinovo.numen.api.NumenPlugins;
import com.dwinovo.numen.api.sdk.*;
import com.dwinovo.numen.script.ApiError;
import com.dwinovo.numen.script.ErrorKind;
import net.neoforged.fml.common.Mod;
import team.creative.littletiles.common.grid.LittleGrid;
import java.util.*;

@Mod("numen_littletiles")
public final class Bridge {
    static volatile BuildingSkill skill;

    public Bridge(net.neoforged.bus.api.IEventBus bus) {
        Projection.register(bus);
        register(com.dwinovo.numen.api.platform.Services.platform().modResource("numen_littletiles", "numen"));
    }

    static BuildingSkill register(java.nio.file.Path root) {
        NumenPlugins.register("littletiles", api -> {
            skill = new BuildingSkill(api, root);
            api.taskRunner(Construction.Order.class, Construction::new);
            api.api("scene","Drafts and previews are read-only for the world. Only update, undo and redo write blocks.",Scene.class);
            api.api("design","Native curves, curve walls, catenaries, slopes, components, arrays and close-ups.",Design.class);
            api.api("project","Automatically partition large designs. Review unified renders before committing.",Projects.class);
            api.api("workspace","Persistent, rendered LittleTiles drafts and explicit world commits.",Workspace.class);
            api.api("formula", "Build multi-material LittleTiles solids. See select:littletiles for the building skill.", Bridge.class);
        });
        return skill;
    }

    public record Request(@Doc("Minimum world X") int x, @Doc("Minimum world Y") int y,
                          @Doc("Minimum world Z") int z, @Doc("Blocks along X") int width,
                          @Doc("Blocks along Y") int height, @Doc("Blocks along Z") int depth,
                          @Doc("Microcells per block edge") int grid,
                          @Doc("Ordered material=condition rules, e.g. gold_block=r<0.2;glass=r<0.48") String rules) {}

    public record Report(@Doc("Nonempty blocks") long blocks, @Doc("Filled samples") long voxels,
                         @Doc("Merged cuboids") long boxes, @Doc("Unavailable targets, -1 if not checked") int blocked,
                         @Doc("Number placed") long placed, @Doc("Immutable draft ID") String id,
                         @Doc("Folder with front.png, back.png, top.png and elevation.png") String folder,
                         @Doc("Summary or progress. Use workspace.inspect(id) for the material breakdown and silhouette.") String details) {}

    static String summary(String mode,Studio.Draft draft) {
        return mode.equals("inspect") ? "\n"+draft.summary() : "";
    }

    @Fn("List grid resolutions enabled by LittleTiles and supported by the bridge.")
    public static Pending<List<Integer>> grids(ServerCall call) {
        return query(call,l->l.grids(availableGrids()));
    }

    @Fn("Read current configuration, effective block caps by grid, per-part limits and commit settings.")
    public static Pending<String> limits(ServerCall call) {
        return query(call,l->l.describe(availableGrids()));
    }

    private static <T> Pending<T> query(ServerCall call,java.util.function.Function<Limits,T> fn) {
        Pending<T> response=Pending.create();
        var server=call.her().serverLevel().getServer();
        skill.deliver(call).whenCompleteAsync((l,error)->{
            try {
                if(error!=null) response.fail(invalid(BuildingSkill.problem(error)));
                else response.complete(fn.apply(l));
            } catch(IllegalStateException interrupted) {
                // A stopped Numen program may already have settled this Pending.
                if(!String.valueOf(interrupted.getMessage()).contains("Pending")) throw interrupted;
            }
        },server);
        return response;
    }

    static List<Integer> availableGrids() {
        List<Integer> values = new ArrayList<>();
        for (LittleGrid g : LittleGrid.grids()) if (g.count > 0 && g.count <= 64) values.add(g.count);
        return values;
    }

    static ApiError invalid(String message) {
        return new ApiError(ErrorKind.BAD_ARGUMENT, message, "Read select:littletiles and check the draft.");
    }

    static Plan.Spec spec(Request a) {
        return new Plan.Spec(a.x,a.y,a.z,a.width,a.height,a.depth,a.grid,a.rules);
    }

    @Fn("Render and save a persistent draft. Check world availability without modifying it.")
    @Example("littletiles.formula.preview(0,80,0,1,1,1,16,\"gold_block@8=r<0.2;glass=r<0.48\")")
    public static Pending<Report> preview(ServerCall call, Request args) {
        return call.sync(new Construction.Order(call,"preview",spec(args),""));
    }

    @Fn("Commit an already previewed identical design into air only. Prefer workspace.commit with a reviewed ID.")
    @Note("Read select:littletiles. First render and inspect images in a separate call.")
    public static Job<Report> build(ServerCall call, Request args) {
        return Job.of(new Construction.Order(call,"keep",spec(args),""));
    }
}
