package bridge;

import net.minecraft.nbt.TagParser;
import team.creative.littletiles.common.math.box.*;
import java.nio.file.*;
import java.util.*;

final class SlopeTest {
    static void run() throws Exception {
        var studio=new Studio(Files.createTempDirectory(Path.of("build"),"slopes-"),UUID.randomUUID(),UUID.randomUUID(),"test");
        for(Roof r:List.of(new Roof(0,16,16,0),new Roof(16,0,0,16),new Roof(0,0,16,16),new Roof(16,16,0,0),new Roof(1,5,12,8))) {
            var spec=new Plan.Spec(0,80,0,1,1,1,16,"slope");
            var c=Plan.cell(0,80,0,16,Map.of("minecraft:stone",List.of(r.box(16))));
            assert c.commandLength()==c.command().length();
            String text=c.command();
            var data=TagParser.parseTag(text.substring(text.indexOf('{'),text.lastIndexOf('}')+1))
                .getCompound("content").getCompound("tiles").getList("minecraft:stone",11).getIntArray(1);
            var nativeShape=LittleBox.createExtended(data);
            assert nativeShape instanceof LittleTransformableBox;
            assert !((LittleTransformableBox)nativeShape).requestCache().isInvalid();
            assert Roof.decode(nativeShape.getArray(),16).equals(r.box(16));
            var snapshot=new Volumes.Snapshot(16,List.of(new Volumes.Occupied(r.box(16),"minecraft:stone",-1)));
            assert Volumes.resolve(c,snapshot,"resume",studio.limits)==null;
            assert Volumes.resolve(c,snapshot,"fill",studio.limits)==null;
            BridgeTest.rejects(()->Volumes.resolve(c,snapshot,"append",studio.limits));
            var plan=new Plan(List.of(c),c.voxels(),1);
            var d=studio.save(spec,plan).get();
            assert studio.load(d.id()).equals(d);
            var bp=TagParser.parseTag(Files.readString(d.dir().resolve("blueprint.snbt")));
            assert Blueprint.decode(bp,0,80,0,()->false,studio.limits).plan().equals(plan);
            assert Models.move(d,0,80,0,"right",()->false,studio.limits).plan().cells().getFirst()
                .parts().get("minecraft:stone").getFirst().roof().equals(r.rotate("right"));
            if(r.nw()==16 && r.ne()==0) Files.copy(d.dir().resolve("front.png"),Path.of("build","slope.png"),StandardCopyOption.REPLACE_EXISTING);
        }
        var east=Design.slope(new Design.Ramp(0,0,0,16,"stone","east"),studio.limits).plan().cells().getFirst();
        var cap=Plan.cell(0,0,0,16,Map.of("minecraft:glass",List.of(new Plan.Box(0,12,0,4,16,4))));
        var mixed=Fragments.join(east,cap,16,studio.limits);
        assert mixed.inclined() && mixed.boxes()==2;
        var together=new Plan(List.of(mixed),mixed.voxels(),2);
        var both=studio.save(new Plan.Spec(0,0,0,1,1,1,16,"both"),together).get();
        assert studio.load(both.id()).plan().equals(together);
        assert Blueprint.decode(Blueprint.export(both.spec(),together),0,0,0,()->false,studio.limits).plan().equals(together);
        var airCap=new Volumes.Snapshot(16,List.of(new Volumes.Occupied(cap.parts().get("minecraft:glass").getFirst(),"minecraft:glass",-1)));
        assert Volumes.resolve(east,airCap,"append",studio.limits)==east;
        var pts=List.of(0,0,0, 16,0,0, 16,0,16, 0,0,16, 4,16,4, 12,16,4, 12,12,12, 4,16,12);
        var sculpt=Design.edit(studio,new Design.Vertices(1,80,1,16,"stone",pts),()->false);
        var sculpted=studio.save(sculpt.spec(),sculpt.plan()).get();
        assert studio.load(sculpted.id()).plan().equals(sculpt.plan());
        var imported=Blueprint.decode(Blueprint.export(sculpt.spec(),sculpt.plan()),1,80,1,()->false,studio.limits);
        assert imported.plan().equals(sculpt.plan());
        assert sculpt.plan().voxels()>0 && sculpt.plan().voxels()<4096;
        var api=com.dwinovo.numen.api.sdk.ApiSearch.search("select:littletiles.design",5,null);
        for(var fn:List.of("profile","slope","corners","bind","catalog","tree","compose","revise","array","focus"))
            assert api.contains("field "+fn+" fun"):api;
        var profile=Design.edit(studio,new Design.Profile(0,80,0,16,"stone",List.of(0,8,16,8,0),3),()->false);
        assert profile.plan().boxes()==12;
        Preview.render(profile.spec(),profile.plan(),Path.of("build","profile.png"),0);
        var saved=studio.save(profile.spec(),profile.plan()).get();
        assert Blueprint.decode(Blueprint.export(saved.spec(),saved.plan()),0,80,0,()->false,studio.limits).plan().equals(profile.plan());
        var part=Design.slope(new Design.Ramp(5,80,0,16,"stone","west"),studio.limits);
        var copy=studio.save(part.spec(),part.plan()).get();
        Design.information(studio,new Design.Bind("roof",saved.id()));
        Design.information(studio,new Design.Bind("cap",copy.id()));
        var projects=new ProjectFiles(studio);
        var assembled=projects.new Builder().assemble(saved.id()+","+copy.id()).get();
        assert assembled.boxes()==13;
        assert projects.preflight(assembled).plan().boxes()==12;
        var tree=Design.edit(studio,new Design.Nodes("base=roof,tip=cap"),()->false);
        var parent=studio.save(tree.spec(),tree.plan()).get();
        assert parent.plan().boxes()==13;
        var array=Design.edit(studio,new Design.Copies("cap",3,0,0,1),()->false);
        assert array.plan().boxes()==3;
        var copies=studio.save(array.spec(),array.plan()).get();
        var revised=Design.edit(studio,new Design.Revision(parent.id(),"tip",copies.id()),()->false);
        assert revised.plan().boxes()==15;
        assert studio.load(parent.id()).plan().boxes()==13;
        assert Design.information(studio,new Design.Tree(parent.id())).contains("tip="+copy.id());
        BridgeTest.rejects(()->new Roof(0,1,2,3));
        System.out.println("Native sloped faces, world NBT, blueprint and rotation OK");
    }
}
