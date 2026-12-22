package bridge;

import java.util.*;
import java.nio.file.*;
import java.util.concurrent.TimeUnit;

/** The 128-cube test is opt-in so small CI runners can run the ordinary suite. */
public final class WorkbenchTest {
    public static void main(String[] args) throws Exception {
        int n=128;
        var limits=Limits.read(Path.of(args[0]));
        Workers.configure(limits.workers);
        var studio=new Studio(Files.createTempDirectory(Path.of("build"),"workbench-"),UUID.randomUUID(),UUID.randomUUID(),"offline",limits);
        run(studio,n,32,"stone=1");
        var large=new Plan.Spec(-64,0,-64,n,n,n,16,"gold_block=box(10,126,10);quartz_block=shell(.25,sphere(49));deepslate_tiles=y < -63");
        var projects=new ProjectFiles(studio);
        var index=projects.new Builder().stage(large).get(180,TimeUnit.SECONDS);
        assert index.ids().size()>1 && index.blocks()==78576 && index.voxels()==149417560L && index.boxes()==2985078;
        assert projects.preflight(index)!=null;
        // A 2x2x2 edit at the exact center touches all eight original octants.
        var patch=new Scene.Patch("p-"+index.id(),-1,63,-1,2,2,2,"stone#e7a15a=1");
        var edited=projects.new Builder().patch(patch).get(180,TimeUnit.SECONDS);
        var info=projects.diff(index,edited,true,()->false);
        assert info.count()==8 && info.modified()==8 && info.edits().isEmpty();
        var reverse=projects.diff(edited,index,false,()->false);
        assert reverse.edits().size()==8 && reverse.modified()==8;
        System.out.println("Center edit "+info.summary()+"; undo cells="+reverse.edits().size());
        System.out.println("Unified streamed 128-cube "+index.ids().size()+" parts, "+index.boxes()+" boxes");
        Files.copy(index.dir().resolve("front.png"),Path.of("build/large.png"),StandardCopyOption.REPLACE_EXISTING);
        run(studio,n,16,"gold_block=box(10,126,10);quartz_block=shell(.25,sphere(28));deepslate_tiles=y < -63");
    }
    static void run(Studio studio,int n,int g,String formula) throws Exception {
        var spec=new Plan.Spec(-n/2,0,-n/2,n,n,n,g,formula);
        long start=System.nanoTime();
        var plan=new Workers.Batch(spec,spec,studio.limits).future.get(180,TimeUnit.SECONDS);
        long sampled=System.nanoTime();
        var draft=studio.save(spec,plan).get(120,TimeUnit.SECONDS);
        long saved=System.nanoTime();
        var read=studio.load(draft.id());
        assert read.plan().equals(plan);
        if(formula.equals("stone=1")) {
            assert plan.cells().size()==n*n*n;
            assert plan.voxels()==(long)n*n*n*g*g*g;
            assert plan.boxes()==n*n*n;
            assert Files.size(draft.dir().resolve("model.bin"))<1024;
        } else {
            assert plan.cells().size()>0 && plan.cells().size()<n*n*n;
            Files.copy(draft.dir().resolve("front.png"),Path.of("build/workbench.png"),StandardCopyOption.REPLACE_EXISTING);
        }
        System.out.printf("%d^3 grid=%d cells=%d voxels=%d boxes=%d model=%dB sample=%.3fs save+render=%.3fs reload+compare=%.3fs%n",
            n,g,plan.cells().size(),plan.voxels(),plan.boxes(),Files.size(draft.dir().resolve("model.bin")),
            (sampled-start)/1e9,(saved-sampled)/1e9,(System.nanoTime()-saved)/1e9);
    }
}
