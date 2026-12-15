package bridge;

import com.dwinovo.numen.api.NumenPlugins;
import com.dwinovo.numen.api.sdk.*;
import com.dwinovo.numen.plugins.minecraft.tools.command.CommandApi;
import com.dwinovo.numen.script.ApiError;
import com.dwinovo.numen.script.ErrorKind;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.common.Mod;
import team.creative.littletiles.common.action.LittleAction;
import team.creative.littletiles.common.grid.LittleGrid;
import java.util.*;

@Mod("numen_littletiles")
public final class Bridge {
    static final String GUIDE = """
        Call littletiles.formula.grids() first. preview and build take the same 8 positional arguments.
        Origin is the minimum world block corner. Width, height, depth are whole blocks.
        In each formula x,y,z are microcell centers in blocks relative to the volume center, y up.
        r=sqrt(x^2+y^2+z^2). Use pi, + - * / % ^, comparisons, && || !, abs sin cos sqrt
        floor ceil exp min max atan2. Angles in radians. Separate material=condition rules with ;
        First nonzero match wins. No match leaves air. Use default block IDs, no states.
        Limit 64 blocks and 262144 samples per call. Preview before building in empty space.
        Each placement uses Numen command permissions and setblock keep. Interruptions may leave partial work.
        """;
    public Bridge() {
        NumenPlugins.register("littletiles", api -> {
            api.guide(GUIDE);
            api.api("formula", "Build multi-material LittleTiles solids from math expressions.", Bridge.class);
        });
    }

    public record Request(@Doc("Minimum world X") int x, @Doc("Minimum world Y") int y,
                          @Doc("Minimum world Z") int z, @Doc("Blocks along X") int width,
                          @Doc("Blocks along Y") int height, @Doc("Blocks along Z") int depth,
                          @Doc("Microcells per block edge") int grid,
                          @Doc("Ordered material=condition rules, e.g. gold_block=r<0.2;glass=r<0.48") String rules) {}

    public record Report(@Doc("Nonempty blocks") int blocks, @Doc("Filled samples") int voxels,
                         @Doc("Merged cuboids") int boxes, @Doc("Unavailable targets") int blocked,
                         @Doc("Number placed") int placed) {}

    @Fn("List grid resolutions enabled by LittleTiles and supported by the bridge.")
    public static List<Integer> grids(ServerCall call) {
        List<Integer> values = new ArrayList<>();
        for (LittleGrid g : LittleGrid.grids()) if (g.count > 0 && g.count <= 64) values.add(g.count);
        return values;
    }

    private static ApiError invalid(String message) {
        return new ApiError(ErrorKind.BAD_ARGUMENT, message, "Check littletiles.formula.grids(), rules and preview.");
    }

    private static Plan prepare(ServerCall call, Request a) {
        if (!grids(call).contains(a.grid)) throw invalid("Unsupported grid: " + a.grid);
        try {
            return Plan.sample(a.x,a.y,a.z,a.width,a.height,a.depth,a.grid,a.rules,id -> {
                var key = ResourceLocation.parse(id);
                var block = BuiltInRegistries.BLOCK.getOptional(key)
                    .orElseThrow(() -> invalid("Unknown block: " + id));
                if (!LittleAction.isBlockValid(block.defaultBlockState())) throw invalid("Invalid LittleTiles material: " + id);
            });
        } catch (IllegalArgumentException ex) {
            throw invalid(ex.getMessage());
        }
    }

    private static Report inspect(ServerCall call, Plan plan) {
        var level = call.her().serverLevel();
        int blocked = 0;
        for (var c : plan.cells()) {
            var pos = new BlockPos(c.x(),c.y(),c.z());
            if (level.isOutsideBuildHeight(pos) || !level.getWorldBorder().isWithinBounds(pos) ||
                level.getChunkSource().getChunkNow(c.x() >> 4,c.z() >> 4) == null || !level.isEmptyBlock(pos)) blocked++;
        }
        return new Report(plan.cells().size(),plan.voxels(),plan.boxes(),blocked,0);
    }

    @Fn("Count voxels, merged boxes and unavailable targets without changing the world.")
    @Example("littletiles.formula.preview(0,80,0,1,1,1,16,\"gold_block=r<0.2;glass=r<0.48\")")
    public static Report preview(ServerCall call, Request args) {
        return inspect(call,prepare(call,args));
    }

    @Fn("Place a formula in air using Numen command permissions. Preview first.")
    @Example("littletiles.formula.build(0,80,0,1,1,1,16,\"gold_block=r<0.2;glass=r<0.48\")")
    public static Pending<Report> build(ServerCall call, Request args) {
        var plan = prepare(call,args);
        var report = inspect(call,plan);
        if (report.blocked > 0) throw invalid("Occupied, unloaded or out-of-world blocks: " + report.blocked);
        var level = call.her().serverLevel();
        Pending<Integer> chain = Pending.of(0);
        for (var cell : plan.cells()) {
            chain = chain.thenWait(done -> {
                if (call.her().serverLevel() != level) throw invalid("Dimension changed");
                return CommandApi.run(call,new CommandApi.Run(cell.command())).then(result -> {
                    if (result.result() != 1) throw invalid("Placement failed after " + done + " blocks");
                    return done + 1;
                });
            });
        }
        return chain.then(n -> new Report(report.blocks,report.voxels,report.boxes,0,n));
    }
}
