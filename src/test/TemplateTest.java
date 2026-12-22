package bridge;

import com.dwinovo.lua.LuaSandbox;
import com.dwinovo.numen.api.script.BuiltinModules;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.*;

/** Execute the bundled module in Numen Lua; stub only the two world-facing actions. */
final class TemplateTest {
    static void run() throws Exception {
        String name="littletiles.builder";
        var module=Objects.requireNonNull(BuiltinModules.get(name),"Missing bundled builder module");
        var staged=new ArrayList<List<Object>>();
        var slopes=new ArrayList<List<Object>>();
        var sandbox=LuaSandbox.builder(new LuaSandbox.Limits(1_000_000,10_000_000,16<<20,Duration.ofSeconds(20)))
            .modules(new LuaSandbox.ModuleSource() {
                public String code(String requested) { return name.equals(requested)?module.code():null; }
                public List<String> names() { return List.of(name); }
            })
            .function("littletiles.workspace","stage",args->{
                staged.add(List.copyOf(args));
                return Map.of("id","draft","folder","renders","blocks",1L,"boxes",1L);
            })
            .function("littletiles.design","slope",args->{ slopes.add(List.copyOf(args)); return Map.of("id","slope"); })
            .build();
        var example=Files.readString(Path.of("examples/builder.lua"));
        var result=sandbox.start("templates",example+"\n"+"""
            local stage=littletiles.workspace.stage
            stage(x,y,z,9,4,1,grid,b.array(b.window(2,3,0.25),3,0,0))
            stage(x,y,z,9,5,9,grid,b.array(b.column(0.375,5),3,0,3))
            stage(x,y,z,7,2,5,grid,b.roof(7,2,5))
            stage(x,y,z,6,6,6,grid,b.dome(3,0.25))
            stage(x,y,z,12,3,8,grid,b.wave(1,6,0.25))
            stage(x,y,z,1,3,1,grid,b.column(0.3,3,"minecraft:stone@8"))
            stage(x,y,z,9,3,7,grid,b.chinese_roof(9,3,7,0.75))
            stage(x,y,z,3,2,3,grid,b.dougong(3,2))
            stage(x,y,z,3,6,3,grid,b.roman_column(0.75,6,12))
            stage(x,y,z,4,6,1,grid,b.gothic_arch(4,6,1,0.375))
            stage(x,y,z,5,3,2,grid,b.stairs(5,3,2,10))
            stage(x,y,z,7,1,1,grid,b.railing(7,1,6,0.125))
            stage(x,y,z,3,1,2,grid,b.table(3,1,2,0.125))
            stage(x,y,z,8,2,1,grid,b.truss(8,2,3,0.1875))
            stage(x,y,z,9,3,3,grid,b.bridge(9,3,3,0.25))
            assert(not pcall(b.stairs,5,3,2,1.5))
            assert(not pcall(b.gothic_arch,4,2,1,0.375))
            assert(not pcall(b.roman_column,0.75,6,2))
            assert(not pcall(b.chinese_roof,9,3,7,2))
            assert(not pcall(b.truss,8,2,3,0))
            assert(b.slope(x,y,z,grid,"stone","east").id=="slope")
            assert(not pcall(b.dome,1,2))
            assert(not pcall(b.column,1,3,"bad;stone=1"))
            assert(not pcall(b.array,"stone=1",3,nil,0))
            """,List.of(),outcome->{}).await();
        assert result.finished():result;
        assert staged.size()==16;
        assert slopes.size()==1 && slopes.getFirst().size()==6 && slopes.getFirst().get(5).equals("east");
        for(var args:staged) {
            int[] p=args.stream().limit(7).mapToInt(v->((Number)v).intValue()).toArray();
            String rules=(String)args.get(7);
            Plan plan=Plan.sample(p[0],p[1],p[2],p[3],p[4],p[5],p[6],rules,id->{});
            assert plan.voxels()>0 && plan.voxels()<(long)p[3]*p[4]*p[5]*p[6]*p[6]*p[6]:rules;
            var materials=new HashSet<String>();
            plan.cells().forEach(cell->materials.addAll(cell.parts().keySet()));
            assert materials.size()==rules.split(";").length:rules;
        }
        System.out.println("Numen Lua builder examples, geometry and slope delegation OK");
    }
}
