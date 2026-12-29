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
            cfg.interpolation=PathSampler.interpolation(mode);
            var reference=new LittleShapeCurve().build(PathSampler.selection(a,-1),cfg);
            var d=Workers.async(()->draft(a)).get(15,TimeUnit.SECONDS);
            var p=pixels(a,d);
            assert p.equals(nativePixels(reference)):mode;
            assert p.contains(new Pixel(-17,0,0)) && p.contains(new Pixel(36,12,6));
            var saved=studio.save(d.spec(),d.plan()).get(30,TimeUnit.SECONDS);
            assert studio.load(saved.id()).plan().equals(d.plan());
            System.out.println("Native "+mode+" curve: "+p.size()+" microcells, "+d.plan().boxes()+" boxes");
        }
        assert docs.contains("field curve_wall fun"):docs;
        for(var axis:team.creative.creativecore.common.util.math.base.Axis.values()) {
            for(var mode:LittleShapeCurve.ShapeInterpolation.values()) {
                for(int thickness:new int[]{1,2,3}) {
                    var a=new Design.CurveWall(20,-11,57,8,"oak_planks",path,axis.name(),mode.name(),thickness);
                    var cfg=new InterpolationAxisThicknessConfig();
                    cfg.axis=axis;
                    cfg.interpolation=mode;
                    cfg.thickness=thickness;
                    var nativeWall=new LittleShapeCurveWall().build(PathSampler.selection(a,-1),cfg);
                    var d=draft(a);
                    assert pixels(a,d).equals(nativePixels(nativeWall)):a;
                    var server=PathSampler.wall(a,Limits.DEFAULT,()->false,true);
                    assert d.equals(server):"Server wall mismatch "+a;
                }
            }
        }
        var wall=new Design.CurveWall(0,80,0,16,"stone",List.of(0,0,0,32,0,20,64,47,0),"y","cubic",1);
        var d=draft(wall);
        assert d.spec().oy()==80 && d.spec().sy()==3 && d.plan().voxels()%48==0;
        BridgeTest.rejects(()->draft(new Design.CurveWall(0,0,0,16,"stone",List.of(0,0,0,0,24,0),"y","linear",1)));
        BridgeTest.rejects(()->draft(new Design.CurveWall(0,0,0,16,"stone",path,"w","linear",1)));
        System.out.println("Native walls: all axes, interpolation and thickness cases agree with the headless path");
        assert docs.contains("field catenary fun"):docs;
        for(var mode:CatenaryConfig.Mode.values()) {
            for(int drop:List.of(0,12,32,128)) {
                var a=new Design.Catenary(-3,50,1,16,"iron_block",List.of(-16,0,-8,96,16,32),drop,mode.name(),2);
                var cfg=new CatenaryConfig();
                cfg.mode=mode; cfg.drop=drop; cfg.thickness=2;
                var reference=new LittleShapeCatenary().build(PathSampler.selection(a,-1),cfg);
                assert pixels(a,draft(a)).equals(nativePixels(reference)):a;
            }
        }
        var cable=new Design.Catenary(0,80,0,16,"iron_block",List.of(0,32,0,128,32,0),24,"between",1);
        var cablePixels=pixels(cable,draft(cable));
        assert cablePixels.contains(new Pixel(0,32,0)) && cablePixels.contains(new Pixel(128,32,0));
        assert cablePixels.stream().mapToInt(Pixel::y).min().orElseThrow()==8;
        var vertical=new Design.Catenary(0,0,0,8,"iron_block",List.of(1,13,-2,1,-5,-2),5,"between",1);
        assert draft(vertical).plan().voxels()==19;
        BridgeTest.rejects(()->draft(new Design.Catenary(0,0,0,16,"stone",path,10,"between",1)));
        BridgeTest.rejects(()->draft(new Design.Catenary(0,0,0,16,"stone",cable.points(),129,"between",1)));
        BridgeTest.rejects(()->draft(new Design.Catenary(0,0,0,16,"stone",cable.points(),2,"outside",1)));
        System.out.println("Catenaries: native between/beyond, zero and maximum drop, vertical column OK");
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
