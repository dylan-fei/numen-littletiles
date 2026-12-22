package bridge;

import java.util.List;

final class CurvesTest {
    static void run() {
        List<String> formulas=List.of(
            "bezier(.12,-1,0,0,-1,1,0,1,1,0,1,0,0)",
            "sweep(.12,-1,0,0,0,0,0,0,1,0)",
            "loft(-1,1,.5,0,.5,1,1,1,.5)",
            "rings(3,1,.5,-1,1,.15)",
            "radial(4,1,box(.6,.3,.2))",
            "path(4,-1,0,0,0,0,0,0,2,0,sphere(.12))",
            "gradient(3,.5,0,0,.5,1.5,sphere(.2))",
            "bspline(.2,-2,1,0,-1,0,0,0,1,0,1,0,0,2,1,0)",
            "hyperboloid(.5,1,3)",
            "surface(16,1,sphere(.2))",
            "scatter(12,42,3,0,3,box(.2,1,.2))"
        );
        var nodes=formulas.stream().map(Expression::compile).toList();
        assert nodes.get(0).at(0,.75,0)==1 && nodes.get(0).at(0,0,0)==0;
        assert nodes.get(1).at(0,.4,0)==1 && nodes.get(1).at(-.5,.5,0)==0;
        assert nodes.get(2).at(.74,.5,0)==1 && nodes.get(2).at(.76,.5,0)==0;
        assert nodes.get(3).at(.75,0,0)==1 && nodes.get(3).at(.75,.5,0)==0;
        assert nodes.get(4).at(0,0,1.25)==1 && nodes.get(4).at(.25,0,1)==0;
        assert nodes.get(5).at(0,1,0)==1 && nodes.get(5).at(0,.5,0)==0;
        assert nodes.get(6).at(1,.25,0)==1 && nodes.get(6).at(0,.25,0)==0;
        for(int i=0;i<formulas.size();i++) {
            var plan=Plan.sample(-1,0,0,4,4,4,8,"stone="+formulas.get(i),m->{});
            long exact=0;
            for(int x=0;x<32;x++) for(int y=0;y<32;y++) for(int z=0;z<32;z++)
                if(nodes.get(i).at((x+.5)/8-2,(y+.5)/8-2,(z+.5)/8-2)!=0) exact++;
            assert exact>0 && plan.voxels()==exact:formulas.get(i);
        }
        assert Expression.compile("path(1,1,1,1,1,1,1,sphere(.1))").at(1,1,1)==1;
        for(String bad:List.of("bezier(1,2,3)","sweep(0,0,0,0,1,1,1)","loft(1,1,1,0,1,1)",
            "rings(0,1,2,0,1,.1)","radial(129,1,sphere(1))","path(2,0,1,0,sphere(1))",
            "gradient(3,1,0,0,1,0,box(1,1,1))","radial(2,1,radial(2,1,sphere(.1)))")) {
            try { Expression.compile(bad); throw new AssertionError(bad); }
            catch(IllegalArgumentException expected) {}
        }
        System.out.println("Curve, sweep, loft, ring and array rules match direct voxel sampling");
    }
}
