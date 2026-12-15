package bridge;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

final class RepairTest {
    static void run() throws Exception {
        assert Expression.compile("0 && (1/0)").at(0,0,0)==0;
        assert Expression.compile("1 || sqrt(-1)").at(0,0,0)==1;
        assert Expression.compile("atan2(1,0)").at(0,0,0)==Math.PI/2;
        assert Expression.compile("atan2(x,z)").at(-1,0,-1)==Math.atan2(-1,-1);
        BridgeTest.rejects(()->Expression.compile("1 && (1/0)").at(0,0,0));
        BridgeTest.rejects(()->Expression.compile("0 || sqrt(-1)").at(0,0,0));
        var spec=new Plan.Spec(0,80,0,1,1,1,8,"stone=1;glass=1/0");
        Plan plan=Plan.sample(0,80,0,1,1,1,8,spec.rules(),id->{});
        assert plan.voxels()==512;
        var studio=new Studio(Files.createTempDirectory(Path.of("build"),"repair-"),
            UUID.randomUUID(),UUID.randomUUID(),"test");
        var d=studio.save(spec,plan).get(30,TimeUnit.SECONDS);
        Path front=d.dir().resolve("front.png"),back=d.dir().resolve("back.png");
        Path blueprint=d.dir().resolve("blueprint.snbt");
        byte[] image=Files.readAllBytes(front),snbt=Files.readAllBytes(blueprint);
        var modified=Files.getLastModifiedTime(back);
        Files.write(front,new byte[0]);
        Files.delete(blueprint);
        assert d.equals(studio.save(spec,plan).get(30,TimeUnit.SECONDS));
        assert Arrays.equals(image,Files.readAllBytes(front));
        assert Arrays.equals(snbt,Files.readAllBytes(blueprint));
        assert modified.equals(Files.getLastModifiedTime(back));
        Files.writeString(blueprint,"not valid");
        Files.delete(front);
        assert d.equals(studio.load(d.id()));
        assert Arrays.equals(image,Files.readAllBytes(front));
        assert Arrays.equals(snbt,Files.readAllBytes(blueprint));
        Files.delete(d.dir().resolve("previews.sha256"));
        assert d.equals(studio.load(d.id()));
        assert Files.isRegularFile(d.dir().resolve("previews.sha256"));
        var projects=new ProjectFiles(studio);
        var p=projects.new Builder().stage(spec).get(30,TimeUnit.SECONDS);
        Path top=p.dir().resolve("top.png");
        byte[] topData=Files.readAllBytes(top);
        Files.writeString(top,"broken");
        projects.open(p.id());
        assert Arrays.equals(topData,Files.readAllBytes(top));
        Files.writeString(d.dir().resolve("model.bin"),"broken");
        Files.delete(front);
        try { studio.load(d.id()); throw new AssertionError("Corrupt model accepted"); }
        catch(IOException expected) { assert !Files.exists(front); }
        System.out.println("Formula short-circuit, atan2 and derived asset repair OK");
    }
}
