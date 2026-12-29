package bridge;

import com.dwinovo.numen.api.sdk.ApiSearch;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

class ProjectTest {
    static Limits settings(String... args) {
        var p=new Properties();
        for(int i=0;i<args.length;i+=2) p.setProperty(args[i],args[i+1]);
        return new Limits(p);
    }
    static void run() throws Exception {
        var template=Limits.read(Path.of("numen-littletiles.properties"));
        assert template.describe(List.of(8,16,32)).equals(Limits.DEFAULT.describe(List.of(8,16,32)));
        var live=Files.createTempFile(Path.of("build"),"configuration-",".properties");
        Files.writeString(live,"maxRules=2\nmaxBoxes=111\nmaxSamples=32768\nmaxWorkers=2\n");
        var first=Limits.read(live);
        assert first.describe(List.of(32)).contains("32=1");
        assert first.describe(List.of(32)).contains("maxRules=2 ");
        assert first.describe(List.of(32)).contains("maxBoxes=111 ");
        Files.writeString(live,"maxRules=7\nmaxBoxes=1000\n");
        assert Limits.read(live).rules==7 && first.rules==2;
        BridgeTest.rejects(()->Plan.merge(new String[]{"a","b",null,null,null,null,null,null},2,settings("maxBoxesPerBlock","1")));
        String docs=ApiSearch.search("select:littletiles.project",5,null);
        for(String name:List.of("stage","assemble","commit","list","inspect")) assert docs.contains("field "+name+" fun"):docs;
        assert ApiSearch.search("select:littletiles.formula",5,null).contains("field limits fun");
        var owner=UUID.randomUUID(); var bot=UUID.randomUUID();
        var base=Files.createTempDirectory(Path.of("build"),"projects-");
        var limits=settings("maxBlocks","12","maxSamples","4096","maxAxis","4","maxBoxes","16","maxGrid","8");
        assert limits.capacity(8)==8;
        assert limits.describe(List.of(4,8,16)).contains("{4=12, 8=8}");
        assert !limits.grids(List.of(4,8,16)).contains(16);
        assert Limits.DEFAULT.capacity(32)==16384;
        BridgeTest.rejects(()->settings("maxSamples","0"));
        BridgeTest.rejects(()->settings("maxRules","oops"));
        var dup=new Plan.Spec(0,0,0,1,1,1,4,"stone=x<0;stone=1");
        assert Plan.compile(dup,settings("maxMaterials","1")).size()==2;
        BridgeTest.rejects(()->Plan.compile(dup,settings("maxRules","1")));
        BridgeTest.rejects(()->Plan.compile(new Plan.Spec(0,0,0,1,1,1,4,"glass=x<0;stone=1"),settings("maxMaterials","1")));
        var high=settings("maxRules","140");
        assert Plan.compile(new Plan.Spec(0,0,0,1,1,1,4,"stone=0;".repeat(129)+"glass=1"),high).size()==130;
        var studio=new Studio(base,owner,bot,"test",limits);
        var projects=new ProjectFiles(studio);
        var spec=new Plan.Spec(0,80,0,9,2,5,8,"stone@4=x<0;gold_block=y<0;glass=1");
        BridgeTest.rejects(()->spec.check(limits));
        var reference=Plan.sample(0,80,0,9,2,5,8,spec.rules(),id->{});
        var index=projects.new Builder().stage(spec).get(40,TimeUnit.SECONDS);
        assert index.ids().size()>1 && projects.list().equals(index.id());
        assert index.blocks()==reference.cells().size() && index.voxels()==reference.voxels() && index.boxes()==reference.boxes();
        var actual=new HashSet<Plan.Cell>();
        for(String id:index.ids()) {
            var part=projects.parts.load(id);
            assert part.plan().boxes()<=limits.boxes;
            for(var cell:part.plan().cells()) assert actual.add(cell);
        }
        assert actual.equals(new HashSet<>(reference.cells()));
        assert projects.preflight(projects.open(index.id())).plan().cells().size()<=8;
        var single=new ProjectFiles(new Studio(base,owner,bot,"test",settings("writeMode","single")));
        assert single.preflight(single.open(index.id())).plan().cells().size()==90;
        var reduced=new ProjectFiles(new Studio(base,owner,bot,"test",settings("maxProjectParts","1")));
        try { reduced.preflight(index); throw new AssertionError(); } catch(IllegalArgumentException expected) {}
        for(int v=0;v<4;v++) {
            var file=base.resolve("whole.png");
            Preview.render(spec,reference,file,v);
            assert Files.mismatch(file,index.dir().resolve(Preview.ListHolder.VIEWS[v]+".png"))==-1;
        }
        var split=new ProjectFiles(new Studio(base,owner,bot,"test",settings("maxBoxes","2")));
        var small=new Plan.Spec(0,0,0,6,1,1,4,"stone=1");
        var pieces=split.new Builder().stage(small).get(30,TimeUnit.SECONDS);
        assert pieces.ids().size()>=3;
        var other=single.studio;
        var regular=new ProjectFiles(new Studio(base,owner,bot,"test"));
        var large=new Plan.Spec(0,0,0,257,1,256,1,"stone=1");
        BridgeTest.rejects(()->large.check(Limits.DEFAULT));
        var wide=regular.new Builder().stage(large).get(90,TimeUnit.SECONDS);
        assert wide.blocks()==65792 && wide.ids().size()>=2;
        assert regular.preflight(wide).plan().cells().size()<wide.blocks();
        var dense=new Plan.Spec(0,0,0,200,1,100,32,"stone=box(2,1,2)");
        BridgeTest.rejects(()->dense.check(Limits.DEFAULT));
        var highRes=regular.new Builder().stage(dense).get(30,TimeUnit.SECONDS);
        assert highRes.blocks()==4 && highRes.voxels()==131072 && highRes.ids().size()==2;
        System.out.println("Large projects: "+wide.blocks()+" occupied cells, "+highRes.voxels()+" filled high-resolution samples.");
        var left=other.save(small,Plan.sample(0,0,0,6,1,1,4,"stone=1",id->{})).get();
        var rightSpec=new Plan.Spec(20,0,0,1,1,1,8,"gold_block=1");
        var right=other.save(rightSpec,Plan.sample(20,0,0,1,1,1,8,"gold_block=1",id->{})).get();
        var combined=single.new Builder().assemble(left.id()+","+right.id()).get(30,TimeUnit.SECONDS);
        assert combined.bounds().sx()==21 && combined.blocks()==7 && combined.ids().size()==2;
        assert single.preflight(combined).plan().cells().size()==7;
        try { single.new Builder().assemble(left.id()+","+left.id()).get(); throw new AssertionError(); }
        catch(ExecutionException expected) { assert expected.getMessage().contains("overlap"); }
        // More than 32 partitions exercises bounded open-file reads. Include both
        // disjoint and re-partitioned equal cells and a corrupt last record.
        var tiny=new ProjectFiles(new Studio(base,owner,bot,"test",settings("maxBlocks","1")));
        var many=tiny.new Builder().stage(spec).get(45,TimeUnit.SECONDS);
        assert many.ids().size()==90;
        assert single.diff(index,many,true,()->false).count()==0;
        var empty=new ProjectFiles.Index("empty",base,spec,List.of(),0,0,0);
        assert tiny.diff(many,empty,false,()->false).removed()==90;
        var tail=tiny.parts.root.resolve(many.ids().get(many.ids().size()-1)).resolve("model.bin");
        Files.write(tail,new byte[]{7},StandardOpenOption.APPEND);
        try { tiny.diff(empty,many,true,()->false); throw new AssertionError("Unchecked part"); }
        catch(java.io.IOException expected) {}
        Files.writeString(index.dir().resolve("manifest.txt"),"tamper");
        try { projects.open(index.id()); throw new AssertionError(); } catch(java.io.IOException expected) {}
        System.out.println("Project OK: "+index.ids().size()+" partitions, all cells and four PNGs identical to reference.");
    }
}
