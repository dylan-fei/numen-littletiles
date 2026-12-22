package bridge;
import java.nio.file.*;
import java.util.*;
final class RegionTest {
    static void run() throws Exception {
        var s=new Studio(Files.createTempDirectory(Path.of("build"),"region-"),UUID.randomUUID(),UUID.randomUUID(),"world");
        var spec=new Plan.Spec(-4,0,-4,8,8,8,8,"stone=sphere(3)");
        var plan=Plan.sample(-4,0,-4,8,8,8,8,spec.rules(),id->{});
        var start=s.save(spec,plan).get();
        var patch=new Scene.Patch(start.id(),-1,3,1,2,2,2,"gold_block=x>0");
        var edited=Region.patch(s,patch,()->false).get();
        assert edited.plan().cells().stream().anyMatch(c->c.x()==0 && c.y()==3 && c.z()==1 && c.parts().containsKey("minecraft:gold_block"));
        assert edited.plan().cells().stream().noneMatch(c->c.x()==-1 && c.y()==3 && c.z()==1);
        for(int i=0;i<4;i++) {
            Path expected=s.root.resolve("reference.png");
            Preview.render(edited.spec(),edited.plan(),expected,i);
            assert Files.mismatch(expected,edited.dir().resolve(Preview.ListHolder.VIEWS[i]+".png"))==-1:"dirty region view "+i;
        }
        assert s.load(start.id()).plan().equals(plan);
        var small=new Studio(s.base,UUID.randomUUID(),UUID.randomUUID(),"small",ProjectTest.settings("maxBlocks","32"));
        var projects=new ProjectFiles(small);
        var original=projects.new Builder().stage(spec).get();
        var p=projects.new Builder().patch(new Scene.Patch("p-"+original.id(),-1,3,1,2,2,2,patch.rules())).get();
        assert small.workspaceList().contains("p-"+p.id());
        assert p.voxels()==edited.plan().voxels() && p.boxes()==edited.plan().boxes();
        assert projects.diff(original,p,true,()->false).summary().equals(
            Delta.summary(Delta.between(plan.cells(),edited.plan().cells())));
        var directDiff=Delta.between(plan.cells(),edited.plan().cells());
        assert projects.diff(original,p,false,()->false).edits().equals(directDiff);
        assert projects.diff(p,original,false,()->false).edits().equals(Delta.between(edited.plan().cells(),plan.cells()));
        assert projects.diff(original,original,true,()->false).count()==0;
        try { projects.diff(original,p,false,()->true); throw new AssertionError("Ignored cancellation"); }
        catch(java.util.concurrent.CancellationException expected) {}
        var pieces=ProjectionData.collect(null,projects,p,0,0,0);
        var direct=ProjectionData.build(edited.plan(),0,0,0);
        assert pieces.size()==direct.size();
        for(int i=0;i<pieces.size();i++) {
            var a=pieces.get(i); var b=direct.get(i);
            assert a.x()==b.x()&&a.y()==b.y()&&a.z()==b.z()&&a.id().equals(b.id())&&Arrays.equals(a.coords(),b.coords());
        }
        var image=Preview.camera(small,new Scene.Camera("p-"+p.id(),-51,36,640));
        var directImage=Preview.camera(s,new Scene.Camera(edited.id(),309,36,640));
        assert Files.mismatch(small.base.resolve(image),s.base.resolve(directImage))==-1;
        assert javax.imageio.ImageIO.read(s.base.resolve(directImage).toFile()).getWidth()==640;
        var close=Focus.render(small,"p-"+p.id(),-1,3,1,2,2,2,"front");
        var whole=Focus.render(s,edited.id(),-1,3,1,2,2,2,"front");
        assert Files.mismatch(small.base.resolve(close),s.base.resolve(whole))==-1;
        var obj=Export.obj(small,"p-"+p.id());
        var single=Export.obj(s,edited.id());
        assert Files.readAllLines(small.base.resolve(obj)).stream().filter(line->line.startsWith("f ")).count()==
            Files.readAllLines(s.base.resolve(single)).stream().filter(line->line.startsWith("f ")).count();
        assert original.ids().stream().anyMatch(p.ids()::contains);
        for(String view:Preview.ListHolder.VIEWS)
            assert Files.mismatch(p.dir().resolve(view+".png"),edited.dir().resolve(view+".png"))==-1;
        System.out.println("Region replacement: all four incremental previews match full renders");
    }
}
