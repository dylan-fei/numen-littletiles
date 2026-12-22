package bridge;

import com.dwinovo.numen.api.sdk.ApiSearch;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import team.creative.littletiles.common.placement.shape.config.*;
import team.creative.littletiles.common.placement.shape.type.*;
import team.creative.littletiles.common.math.box.collection.LittleBoxes;

final class NativePathsTest {
    private record Pixel(int x,int y,int z) {}
    static Set<Pixel> nativePixels(LittleBoxes output) {
        var pixels=new HashSet<Pixel>();
        for(var b:output.all())
            for(int x=b.minX;x<b.maxX;x++) for(int y=b.minY;y<b.maxY;y++) for(int z=b.minZ;z<b.maxZ;z++)
                pixels.add(new Pixel(x,y,z));
        return pixels;
    }
    static Set<Pixel> pixels(NativePaths.Input a,Models.Design design) {
        var actual=new HashSet<Pixel>();
        int g=a.grid();
        int prev=-1;
        for(var cell:design.plan().cells()) {
            int index=Plan.index(design.spec(),cell);
            assert index>prev && index<design.spec().volume();
            prev=index;
            assert cell.parts().size()==1 && cell.parts().containsKey(NativePaths.material(a));
            for(var box:cell.parts().values().iterator().next()) {
                assert box.x()>=0&&box.y()>=0&&box.z()>=0&&box.u()<=g&&box.v()<=g&&box.w()<=g;
                for(int x=box.x();x<box.u();x++) for(int y=box.y();y<box.v();y++) for(int z=box.z();z<box.w();z++)
                    assert actual.add(new Pixel((cell.x()-a.x())*g+x,(cell.y()-a.y())*g+y,(cell.z()-a.z())*g+z));
            }
        }
        assert !actual.isEmpty() && actual.size()==design.plan().voxels();
        return actual;
    }
    static Models.Design draft(NativePaths.Input a) {
        return NativePaths.generate(a,Limits.DEFAULT,()->false);
    }
    static void run() throws Exception {
        var docs=ApiSearch.search("select:littletiles.design",5,null);
        assert docs.contains("field curve fun"):docs;
        var path=List.of(-17,0,0,0,23,4,17,3,-7,36,12,6);
        var studio=new Studio(Files.createTempDirectory(Path.of("build"),"native-"),UUID.randomUUID(),UUID.randomUUID(),"test");
        for(String mode:List.of("hermite","cubic","linear")) {
            var a=new Design.Curve(-8,67,4,16,"stone#1188cc",path,mode,2);
            var cfg=new InterpolationThicknessConfig();
            cfg.thickness=2;
            cfg.interpolation=NativePaths.interpolation(mode);
            var reference=new LittleShapeCurve().build(NativePaths.selection(a,-1),cfg);
            var d=Workers.async(()->draft(a)).get(15,TimeUnit.SECONDS);
            var p=pixels(a,d);
            assert p.equals(nativePixels(reference)):mode;
            assert p.contains(new Pixel(-17,0,0)) && p.contains(new Pixel(36,12,6));
            var saved=studio.save(d.spec(),d.plan()).get(30,TimeUnit.SECONDS);
            assert studio.load(saved.id()).plan().equals(d.plan());
            System.out.println("Native "+mode+" curve: "+p.size()+" microcells, "+d.plan().boxes()+" boxes");
        }
        var line=new Design.Curve(0,0,0,16,"stone",List.of(0,0,0,31,0,0),"linear",1);
        assert draft(line).plan().voxels()==32;
        BridgeTest.rejects(()->draft(new Design.Curve(0,0,0,8,"stone",List.of(1,2,3),"linear",1)));
        BridgeTest.rejects(()->draft(new Design.Curve(0,0,0,8,"stone",List.of(0,1,1,0,1,1),"cubic",1)));
        BridgeTest.rejects(()->draft(new Design.Curve(0,0,0,8,"stone",path,"other",1)));
        BridgeTest.rejects(()->draft(new Design.Curve(0,0,0,8,"stone",path,"hermite",9)));
        try { NativePaths.generate(line,Limits.DEFAULT,()->true); throw new AssertionError(); }
        catch(CancellationException expected) {}
    }
}
