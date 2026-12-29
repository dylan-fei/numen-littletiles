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
        MaterialRegistry.register(bus);
        CameraAccess.register(bus);
        register(com.dwinovo.numen.api.platform.Services.platform().modResource("numen_littletiles", "numen"));
    }

    static BuildingSkill register(java.nio.file.Path root) {
        NumenPlugins.register("littletiles", api -> {
            skill = new BuildingSkill(api, root);
            api.taskRunner(Construction.Order.class, Construction::new);
            api.api("model","Editable 3D before conversion.",Model.class);
            api.api("material","Find blocks and tints.",Material.class);
            api.api("scene","Review and edit. Only update, undo and redo write blocks.",Scene.class);
            api.api("design","Native shapes and components.",Design.class);
            api.api("project","Partition large models.",Projects.class);
            api.api("workspace","Save drafts and commit by ID.",Workspace.class);
            api.api("formula","Multi-material solids and limits.",Bridge.class);
        });
        return skill;
    }

    public record Request(@Doc("Minimum world X") int x, @Doc("Minimum world Y") int y,
                          @Doc("Minimum world Z") int z, @Doc("Blocks along X") int width,
                          @Doc("Blocks along Y") int height, @Doc("Blocks along Z") int depth,
                          @Doc("Microcells per block edge") int grid,
                          @Doc("Ordered material=condition rules, e.g. gold_block=r<0.2;glass=r<0.48") String rules) {}

    // Numen includes this type in every function lookup that returns a report.
    public record Report(@Doc("Nonempty") long blocks, @Doc("Filled microcells") long voxels,
                         @Doc("Merged cuboids") long boxes, @Doc("-1 if unchecked") int blocked,
                         long placed, @Doc("Draft or project ID") String id,
                         @Doc("PNG previews") String folder, @Doc("Summary, status or path") String details) {}

    static String summary(String mode,Studio.Draft draft) {
        return mode.equals("inspect") ? "\n"+draft.summary() : "";
    }

    @Fn("List grid resolutions enabled by LittleTiles and supported by the bridge.")
    public static Pending<List<Integer>> grids(ServerCall call) {
        return query(call,false,l->l.grids(availableGrids()));
    }

    @Fn("Read current configuration, effective block caps by grid, per-part limits and commit settings.")
    public static Pending<String> limits(ServerCall call) {
        return query(call,true,l->l.describe(availableGrids()));
    }

    private static <T> Pending<T> query(ServerCall call,boolean returnsLimits,java.util.function.Function<Limits,T> fn) {
        Pending<T> response=Pending.create();
        var server=call.her().serverLevel().getServer();
        skill.deliver(call,returnsLimits).whenCompleteAsync((l,error)->{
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
        return new ApiError(ErrorKind.BAD_ARGUMENT, message, "Check the draft and use ApiSearch with select:<full function name>.");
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
    @Note("First render and inspect images in a separate call. Get approval before writing.")
    public static Job<Report> build(ServerCall call, Request args) {
        return Job.of(new Construction.Order(call,"keep",spec(args),""));
    }
}
