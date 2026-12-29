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
    static void run() throws Exception {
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
