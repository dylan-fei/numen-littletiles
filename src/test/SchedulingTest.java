package bridge;

import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

final class SchedulingTest {
    static void run() throws Exception {
        var limits=ProjectTest.settings("maxPlanMiB","8","globalMemoryMiB","64","agentMemoryMiB","64");
        UUID a=UUID.randomUUID(),b=UUID.randomUUID();
        var r=Resources.reserve(a,limits,true,1);
        assert r!=null && r.width>=1 && r.width<=3;
        assert Resources.reserve(b,limits,false,1)==null;
        r.close(); r.close();
        Workers.tickTime(49);
        try(var recovered=Resources.reserve(b,limits,true,1)) { assert recovered.width==1; }
        Workers.tickTime(0);

        var cells=Plan.sample(0,0,0,8,1,1,1,"stone=1",s->{}).cells();
        var changes=cells.stream().map(c->new Site.Change(c,Volumes.Snapshot.AIR,true)).toList();
        var window=new Resources.Commands();
        for(int i=0;i<cells.size();i++) {
            long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
            while(!window.ready(changes,i,1,3)) {
                if(System.nanoTime()>deadline) throw new AssertionError("Command preparation stalled");
                Thread.sleep(1);
            }
            var c=cells.get(i);
            assert c.preparedCommand().startsWith("setblock "+i+" ");
            c.discardCommand();
            if(i+3<cells.size()) {
                try { cells.get(i+3).preparedCommand(); throw new AssertionError("Unbounded lookahead"); }
                catch(IllegalStateException expected) {}
            }
        }
        var base=Files.createTempDirectory(Path.of("build"),"pipeline-");
        var s=new Plan.Spec(-7,0,0,24,1,1,4,"stone=x<0;glass=1");
        var one=ProjectTest.settings("maxBlocks","8","maxBoxes","3","maxConcurrentParts","1");
        var three=ProjectTest.settings("maxBlocks","8","maxBoxes","3","maxConcurrentParts","3");
        var first=new ProjectFiles(new Studio(base,a,b,"test",one));
        var next=new ProjectFiles(new Studio(base.resolve("other"),a,b,"test",three));
        var original=first.new Builder(1).stage(s).get(30,TimeUnit.SECONDS);
        var piped=next.new Builder(3).stage(s).get(30,TimeUnit.SECONDS);
        assert piped.id().equals(original.id()) && piped.blocks()==24 && piped.ids().size()==8;
        for(String view:Preview.ListHolder.VIEWS)
            assert Files.mismatch(original.dir().resolve(view+".png"),piped.dir().resolve(view+".png"))==-1;
        var cancelled=next.new Builder(3);
        cancelled.pause(true);
        var pending=cancelled.stage(s);
        cancelled.cancel();
        try { pending.get(5,TimeUnit.SECONDS); throw new AssertionError("Cancellation ignored"); }
        catch(CancellationException|ExecutionException expected) {}
        System.out.println("Admission, bounded commands, ordered split retries and cancellation OK");
    }
}
