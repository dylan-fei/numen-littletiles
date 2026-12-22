package bridge;
import com.dwinovo.numen.api.sdk.ApiSearch;
import java.nio.file.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import javax.imageio.ImageIO;

class StudioTest {
    static void run() throws Exception {
        String docs=ApiSearch.search("select:littletiles.workspace",5,null);
        for(String name:List.of("stage","inspect","list","commit","control","undo","project","blueprint","combine","transform"))
            assert docs.contains("field "+name+" fun"):docs;
        assert Workers.limit(16,.1,4096,20)==14;
        Workers.configure(1);
        assert Workers.parallelism()==1;
        Workers.configure(12);
        assert Workers.limit(16,.98,4096,20)==1;
        assert Workers.limit(16,.1,4096,49)==1;
        assert Workers.limit(16,.1,70,20)==2;
        assert Workers.async(()->Thread.currentThread().getName()).get().startsWith("LT-geometry-");
        var spec=new Plan.Spec(-100,-60,17,7,6,7,16,
            "gold_block=move(0,2.6,0,sphere(.22));"+
            "warped_planks=y>=.875 && y<2.5 && max(abs(x),abs(z))<(2.5-y)*2.1;"+
            "dark_oak_planks=move(0,.75,0,box(6.5,.25,6.5));"+
            "red_concrete@8=y> -2.5 && y<.75 && mirror(1,mirror(3,move(2,0,2,cylinder(.24,6))));"+
            "polished_andesite@4=move(0,-2.75,0,box(6,.5,6))");
        var batch=new Workers.Batch(spec);
        Plan plan=batch.future.get(30,TimeUnit.SECONDS);
        assert plan.cells().size()>64 && batch.completed.get()==294;
        assert Preview.markers(plan).size()<=480;
        for(int g:new int[]{4,8,16,32}) {
            assert BridgeTest.sample(g,"stone=sphere(.431)").equals(BridgeTest.sample(g,"stone=r<=.431"));
            assert BridgeTest.sample(g,"stone=box(.55,.4,.7)").equals(BridgeTest.sample(g,"stone=abs(x)<=.275 && abs(y)<=.2 && abs(z)<=.35"));
        }
        assert plan.equals(Plan.sample(-100,-60,17,7,6,7,16,spec.rules(),id->{}));
        var ref=BridgeTest.sample(16,"stone=sphere(.46)");
        assert ref.voxels()==BridgeTest.sample(16,"stone=r<=.46").voxels();
        assert BridgeTest.sample(16,"stone=move(-.25,0,0,box(.5,1,1))").voxels()==2048;
        assert BridgeTest.sample(16,"stone@4=x<.03").voxels()==2048;
        assert BridgeTest.sample(8,"stone=turn(1.2,box(1,1,1)) && !cylinder(.1,1)").voxels()>0;
        var stopped=new Workers.Batch(new Plan.Spec(0,0,0,16,16,16,32,"stone=sin(r)>0"));
        stopped.cancel();
        try { stopped.future.get(10,TimeUnit.SECONDS); throw new AssertionError("not cancelled"); }
        catch(CancellationException|ExecutionException expected) {}
        var occupied=new Volumes.Snapshot(32,List.of(new Volumes.Occupied(new Plan.Box(0,0,0,8,32,32),"minecraft:glass",-1)));
        var full=BridgeTest.sample(8,"stone=1").cells().getFirst();
        assert Volumes.resolve(full,occupied,"fill",Limits.DEFAULT).voxels()==24576;
        BridgeTest.rejects(()->Volumes.resolve(full,occupied,"append",Limits.DEFAULT));
        var right=BridgeTest.sample(8,"stone=x>=0").cells().getFirst();
        assert Volumes.resolve(right,occupied,"append",Limits.DEFAULT).equals(right);
        var same=new Volumes.Snapshot(16,List.of(new Volumes.Occupied(new Plan.Box(0,0,0,16,16,16),"minecraft:stone",-1)));
        assert Volumes.resolve(full,same,"resume",Limits.DEFAULT)==null;
        var base=Files.createTempDirectory(Path.of("build"),"studio-test-");
        var owner=UUID.randomUUID(); var companion=UUID.randomUUID();
        var studio=new Studio(base,owner,companion,"overworld");
        assert !Studio.Options.load(studio.config).single();
        var batched=Studio.Options.load(studio.config);
        assert batched.allowance(164,20)==4 && batched.allowance(164,41)==2 && batched.allowance(164,49)==1;
        Files.createDirectories(studio.config.getParent());
        Files.writeString(studio.config,"writeMode=single\n");
        assert Studio.Options.load(studio.config).single();
        var single=Studio.Options.load(studio.config);
        assert single.allowance(164,49)==164;
        BridgeTest.rejects(()->single.allowance(513,49));
        Files.writeString(studio.config,"writeMode=typo\n");
        try { Studio.Options.load(studio.config); throw new AssertionError(); } catch(IOException expected) {}
        Studio.Draft d=studio.save(spec,plan).get(35,TimeUnit.SECONDS);
        for(String view:Preview.ListHolder.VIEWS) {
            var img=ImageIO.read(d.dir().resolve(view+".png").toFile());
            assert img.getWidth()==960 && img.getHeight()==768;
            Files.copy(d.dir().resolve(view+".png"),Path.of("build",view+".png"),StandardCopyOption.REPLACE_EXISTING);
        }
        var reopened=new Studio(base,owner,companion,"overworld");
        assert !Path.of(studio.relative(d.dir())).isAbsolute();
        assert !studio.relative(d.dir()).contains(owner.toString());
        assert !studio.relative(d.dir()).contains(companion.toString());
        Files.copy(d.dir().resolve("blueprint.snbt"),studio.root.resolve("imports/temple.snbt"));
        var imported=Blueprint.read(studio.root.resolve("imports"),"temple.snbt",-100,-60,17,()->false,Limits.DEFAULT);
        assert imported.plan().voxels()==d.plan().voxels();
        assert Models.combine(d,d,"subtract",()->false,Limits.DEFAULT).plan().cells().isEmpty();
        assert Models.combine(d,d,"union",()->false,Limits.DEFAULT).plan().voxels()==plan.voxels();
        assert Models.move(d,11,22,33,"right",()->false,Limits.DEFAULT).plan().voxels()==plan.voxels();
        BridgeTest.rejects(()->Models.combine(d,d,"append",()->false,Limits.DEFAULT));
        var shifted=Models.move(d,spec.ox()+1,spec.oy(),spec.oz(),"move",()->false,Limits.DEFAULT);
        var otherDraft=new Studio.Draft("other",shifted.spec(),shifted.plan(),base,"");
        for(String op:List.of("union","intersect","subtract","overwrite","replace")) {
            var merged=Models.combine(d,otherDraft,op,()->false,Limits.DEFAULT);
            int prior=-1;
            for(var c:merged.plan().cells()) {
                int index=Plan.index(merged.spec(),c);
                assert index>prior;
                prior=index;
            }
        }
        assert reopened.lookup(spec).equals(d);
        assert reopened.list().equals(d.id());
        assert new Studio(base,owner,UUID.randomUUID(),"overworld").list().isEmpty();
        Files.writeString(d.dir().resolve("model.bin"),"corrupt");
        try { reopened.load(d.id()); throw new AssertionError("changed model accepted"); }
        catch(IOException expected) {}
        System.out.println("Studio OK. Cells="+plan.cells().size()+", boxes="+plan.boxes()+", threads="+Workers.parallelism());
    }
}
