package bridge;

import com.dwinovo.numen.api.sdk.ApiSearch;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import team.creative.littletiles.common.math.box.collection.LittleBoxes;

final class NativePathsTest {
    private record Pixel(int x,int y,int z) {}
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
        team.creative.littletiles.common.grid.LittleGrid.configure(64);
        var docs=ApiSearch.search("select:littletiles.design",5,null);
        assert docs.contains("field curve fun"):docs;
        var path=List.of(-17,0,0,0,23,4,17,3,-7,36,12,6);
        for(String mode:List.of("linear","cubic","hermite")) {
            var a=new Design.Curve(-3,50,1,16,"stone",path,mode,2);
            var occupied=pixels(a,draft(a));
            assert occupied.size()>100;
            for(String axis:List.of("x","y","z")) {
                var w=new Design.CurveWall(-3,50,1,16,"stone",path,axis,mode,1);
                int k="xyz".indexOf(axis);
                int min=Integer.MAX_VALUE,max=Integer.MIN_VALUE;
                for(int i=k;i<path.size();i+=3) { min=Math.min(path.get(i),min);max=Math.max(path.get(i),max); }
                assert pixels(w,draft(w)).size()%(max-min+1)==0;
            }
        }
        var wall=new Design.CurveWall(0,80,0,16,"stone",List.of(0,0,0,32,0,20,64,47,0),"y","cubic",1);
        var d=draft(wall);
        assert d.spec().oy()==80 && d.spec().sy()==3 && d.plan().voxels()%48==0;
        BridgeTest.rejects(()->draft(new Design.CurveWall(0,0,0,16,"stone",List.of(0,0,0,0,24,0),"y","linear",1)));
        BridgeTest.rejects(()->draft(new Design.CurveWall(0,0,0,16,"stone",path,"w","linear",1)));
        System.out.println("Forge walls: all axes and interpolation modes OK");
        assert docs.contains("field catenary fun"):docs;
        for(var mode:List.of("between","beyond")) for(int drop:List.of(0,12,32,128)) {
            var a=new Design.Catenary(-3,50,1,16,"iron_block",List.of(-16,0,-8,96,16,32),drop,mode,1);
            var points=pixels(a,draft(a));
            assert points.contains(new Pixel(-16,0,-8)) && points.contains(new Pixel(96,16,32));
            assert points.stream().mapToInt(Pixel::y).min().orElseThrow()==(mode.equals("between")?-drop:0);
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
        System.out.println("Forge catenaries: between/beyond, zero and maximum drop, vertical column OK");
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
