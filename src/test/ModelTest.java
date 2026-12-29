package bridge;

import java.nio.file.*;
import java.util.*;
import com.google.gson.*;

final class ModelTest {
    static final String SIMPLE="""
        {"schema":1,"materials":{"metal":"gold_block#ffbb44","stone":"smooth_quartz"},
         "nodes":{"gate":{"move":[2,0,-1],"rotate":[0,90,0],"children":{
            "column":{"type":"box","material":"stone","size":[1,3,1],"move":[0,1.5,0],"array":{"count":2,"step":[2,0,0]}},
            "cap":{"type":"sphere","material":"metal","radius":1,"scale":[-1,0.75,1],"move":[0,3,0]}
         }}}}
        """;
    static ModelGeometry build(String json) {
        return ModelGeometry.build(ModelSource.parse(json,Limits.DEFAULT),Limits.DEFAULT,()->false);
    }
    public static void main(String[] args) throws Exception {run();}
    private static Plan voxel(ModelConversion.Input input) throws Exception {
        var s=input.spec();
        return new Workers.Batch(s,s,Limits.DEFAULT,input.rules()).future.get(40,java.util.concurrent.TimeUnit.SECONDS);
    }
    private static void conversion() throws Exception {
        var g=build(SIMPLE);
        String id="m-0123456789abcdef0123456789abcdef";
        var grids=List.of(1,2,4,8,16);
        var auto=ModelConversion.compile(g,id,-10,64,200,0,grids,Limits.DEFAULT,()->false);
        assert auto.coarse()==2 && auto.spec().grid()==16;
        var plan=voxel(auto);
        var exact=auto.rules().stream().map(r->new Plan.Rule(r.material(),16,r.predicate())).toList();
        assert plan.equals(voxel(new ModelConversion.Input(auto.spec(),exact,0)));
        var names=new HashSet<String>();
        for(var cell:plan.cells()) names.addAll(cell.parts().keySet());
        assert names.equals(Set.of("minecraft:smooth_quartz","minecraft:gold_block#ffbb44"));
        assert plan.cells().stream().anyMatch(c->c.x()==-8 && c.z()==197);
        var small=ProjectTest.settings("maxSamples","512");
        var solid=build("""
            {"nodes":{"base":{"type":"box","size":[2,2,2],"material":"quartz_block"}}}
            """);
        var capped=ModelConversion.compile(solid,id,0,0,0,0,grids,small,()->false);
        assert capped.spec().grid()==4 && voxel(capped).voxels()==512;
        BridgeTest.rejects(()->ModelConversion.compile(solid,id,0,0,0,16,grids,small,()->false));
        var patch=build("""
            {"nodes":{"canopy":{"type":"patch","material":"stone","steps":8,
            "points":[[0,0,0],[1,0,0],[2,0,0],[3,0,0],[0,0,1],[1,0,1],[2,0,1],[3,0,1],
            [0,0,2],[1,0,2],[2,0,2],[3,0,2],[0,0,3],[1,0,3],[2,0,3],[3,0,3]]}}}
            """);
        var sheet=voxel(ModelConversion.compile(patch,id,0,0,0,8,grids,Limits.DEFAULT,()->false));
        assert sheet.cells().size()==9 && sheet.voxels()==9*64:sheet.voxels();
        System.out.println("Adaptive grids, shared negative origins, tinted solids and patch masks OK");
    }
    static void run() throws Exception {
        conversion();
        var base=Files.createTempDirectory(Path.of("build"),"models-");
        UUID owner=UUID.randomUUID(),bot=UUID.randomUUID();
        var studio=new Studio(base,owner,bot,"overworld");
        var doc=ModelSource.parse(SIMPLE,studio.limits);
        var one=ModelSource.save(studio,doc);
        var reloaded=ModelSource.load(new Studio(base,owner,bot,"overworld"),one.id());
        assert one.source().equals(reloaded.source());
        assert ModelSource.list(studio).equals(one.id());
        assert ModelSource.save(studio,doc).id().equals(one.id());
        var g=build(SIMPLE);
        assert g.parts().size()==3 && g.parts().get(1).path().equals("gate.column.i1");
        assert Math.abs(g.parts().get(1).bounds().lo().z()+3.5)<1e-6;
        assert g.parts().get(2).material().equals("minecraft:gold_block#ffbb44");
        assert g.parts().get(2).field().distance(new RawMesh.V(2,3,-1))<0;
        var changes=ModelSource.parse("{\"nodes\":{\"gate\":{\"children\":{\"cap\":null}}}}",studio.limits);
        var two=ModelSource.save(studio,ModelSource.merge(doc,changes));
        assert !two.id().equals(one.id()) && build(two.source().toString()).parts().size()==2;
        assert ModelSource.load(studio,one.id()).source().equals(doc);
        Files.copy(one.dir().resolve("scene.json"),studio.root.resolve("imports/copy.json"));
        assert ModelSource.imported(studio,"copy.json").equals(doc);
        BridgeTest.rejects(()->build(SIMPLE.replace("1,3,1","0,3,1")));
        BridgeTest.rejects(()->build(SIMPLE.replace("sphere","undefined")));
        BridgeTest.rejects(()->build(SIMPLE.replace("\"radius\":1","\"radius\":1,\"radius\":2")));
        BridgeTest.rejects(()->build(SIMPLE.replace("\"radius\":1","\"radius\":1e500")));
        BridgeTest.rejects(()->build(SIMPLE.replace("-1,0.75","0,0.75")));
        Files.writeString(one.dir().resolve("scene.json"),"{}");
        try {ModelSource.load(studio,one.id());throw new AssertionError("tampered revision");}
        catch(IllegalArgumentException expected) {}
        System.out.println("Parameter scene reload, merge, mirrored geometry and integrity OK");
    }
}
