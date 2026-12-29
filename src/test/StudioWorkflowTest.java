package bridge;

import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import javax.imageio.ImageIO;
import static bridge.ModelSource.*;

final class StudioWorkflowTest {
    private static Bridge.Report run(Studio s,Model.Op op) throws Exception {
        var report=ModelJobs.run(s,op,List.of(1,2,4,8,16),()->false,b->{}).get(80,TimeUnit.SECONDS).report();
        assert report.placed()==0;
        return report;
    }
    private static void copy(Studio s,Bridge.Report r,String asset,Path dest) throws Exception {
        Files.copy(s.base.resolve(r.folder()).resolve(asset),dest,StandardCopyOption.REPLACE_EXISTING);
    }
    private static void verifyImport(Studio s,Path path,String file) throws Exception {
        Files.copy(path.resolve(file),s.root.resolve("imports").resolve(file));
        if(file.endsWith(".obj"))Files.copy(path.resolve("original.mtl"),s.root.resolve("imports/original.mtl"));
        var imported=run(s,new Model.Import(file,10));
        var revision=load(s,imported.id());
        assert revision.source().getAsJsonObject("materials").size()==5:imported.details();
        assert run(s,new Model.Open(imported.id())).id().equals(imported.id());
        var geom=ModelGeometry.build(revision.source(),s.limits,()->false);
        assert Math.abs(geom.mesh().bounds().hi().sub(geom.mesh().bounds().lo()).maxAbs()-10)<.0001;
        var replacement=run(s,new Model.Revise(imported.id(),"{\"materials\":{\"m0\":\"copper_block#be6651\",\"m1\":\"quartz_block#ecd598\"}}"));
        var draft=run(s,new Model.Convert(replacement.id(),-3,70,5,8));
        var materials=new HashSet<String>();
        for(var c:s.load(draft.id()).plan().cells())materials.addAll(c.parts().keySet());
        assert materials.contains("minecraft:copper_block#be6651")&&materials.contains("minecraft:quartz_block#ecd598"):materials;
        System.out.println(file+" -> "+draft.blocks()+" cells "+draft.boxes()+" boxes "+materials.size()+" materials");
    }
    private static void luaExamples() throws Exception {
        var samples=new ArrayList<String>();
        var engine=com.dwinovo.lua.LuaSandbox.builder(new com.dwinovo.lua.LuaSandbox.Limits(1_000_000,10_000_000,
            16<<20,java.time.Duration.ofSeconds(20)))
            .function("littletiles.model","create",args->{
                samples.add((String)args.getFirst());
                return Map.of("id","m-test","folder","preview","details","views.png");
            }).build();
        var guide=Files.readString(Path.of("src/main/resources/numen/skills/littletiles/littletiles-building/model.md"));
        for(String example:List.of(Files.readString(Path.of("examples/model.lua")),guide.split("```")[1].substring(3))){
            var result=engine.start("model",example,List.of(),outcome->{}).await();
            assert result.finished():result;
        }
        assert samples.size()==2 && ModelTest.build(samples.get(0)).parts().size()==3;
        assert ModelTest.build(samples.get(1)).parts().size()==1;
    }
    static void run() throws Exception {
        luaExamples();
        var output=Path.of("build","sail-demo");
        Files.createDirectories(output);
        var root=Files.createTempDirectory(Path.of("build"),"sail-test-");
        var u=UUID.randomUUID();var bot=UUID.randomUUID();
        var s=new Studio(root,u,bot,"test");
        var initial=run(s,new Model.Create(Files.readString(Path.of("examples/sail.json"))));
        copy(s,initial,"views.png",output.resolve("initial.png"));
        s=new Studio(root,u,bot,"test");
        var reopened=run(s,new Model.Open(initial.id()));
        assert reopened.id().equals(initial.id());
        assert run(s,new Model.ListModels()).details().contains(initial.id());
        assert run(s,new Model.Read(initial.id(),"nodes.crown.children.sail.points",1)).details().contains("-5.0");
        var revised=run(s,new Model.Revise(initial.id(),"""
            {"nodes":{"dial":{"rotate":[0,32,15],"move":[0,2.5,0]}},"materials":{"jade":"dark_prismarine#167b87"}}
            """));
        assert !revised.id().equals(initial.id());
        var view=run(s,new Model.Render(revised.id(),24,18,960));
        copy(s,revised,"views.png",output.resolve("views.png"));
        copy(s,revised,"scene.json",output.resolve("scene.json"));
        copy(s,view,"raw-24-18-960.png",output.resolve("raw.png"));
        run(s,new Model.Output(revised.id()));
        for(String f:List.of("original.obj","original.mtl","original.glb"))copy(s,revised,f,output.resolve(f));
        assert !Files.exists(s.root.resolve("history"));
        var draft=run(s,new Model.Convert(revised.id(),-6,72,10,0));
        assert !draft.id().startsWith("m-") && draft.details().contains("missingMaterials=0"):draft;
        var compare=run(s,new Model.Compare(revised.id(),draft.id(),24,18,800));
        Path comparison=s.base.resolve(compare.details().split("\n")[0]);
        Files.copy(comparison,output.resolve("compare.png"),StandardCopyOption.REPLACE_EXISTING);
        assert ImageIO.read(comparison.toFile()).getWidth()==1602;
        copy(s,draft,"blueprint.snbt",output.resolve("blueprint.snbt"));
        copy(s,draft,"front.png",output.resolve("tiles.png"));
        System.out.println("Sail studio "+revised.details()+" -> "+draft.blocks()+" cells "+draft.boxes()+" boxes "+draft.details());
        try {run(s,new Model.Compare(initial.id(),draft.id(),24,18,320));throw new AssertionError("Wrong source accepted");}
        catch(ExecutionException expected) {assert expected.getCause() instanceof IllegalArgumentException;}
        try {
            var names=List.of("gold_block","smooth_quartz","prismarine_bricks","sea_lantern","deepslate_tiles");
            Textures.registry(names.stream().map(n->new Textures.Entry("minecraft:"+n,"stone",0)).toList());
            for(int i=0;i<500&&Textures.registered().isEmpty();i++)Thread.sleep(10);
            assert !Textures.registered().isEmpty();
            assert run(s,new Material.Search("stone",1)).details().contains("gold_block");
            assert run(s,new Material.Match("#886644","stone",1)).details().contains("~#");
            assert run(s,new Material.Detail("gold_block")).details().contains("fallback");
            assert run(s,new Material.Sample("gold_block")).details().contains(".png");
            var auto=run(s,new Model.Revise(initial.id(),"""
                {"materials":{"trim":{"color":"#88744f","filter":"quartz"}}}
                """));
            assert run(s,new Model.Read(auto.id(),"materials.trim",1)).details().contains("smooth_quartz#");
            verifyImport(s,output,"original.glb");
            verifyImport(s,output,"original.obj");
        } finally {Textures.registry(List.of());}
        assert !Files.exists(s.root.resolve("history"));
    }
    public static void main(String[] args) throws Exception {run();}
}
