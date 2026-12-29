package bridge;

import bridge.RawMesh.*;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import static bridge.ModelSource.require;
import static java.lang.Math.*;

/** Compile solids to the existing octree sampler and control surfaces to conservative SAT masks. */
final class ModelConversion {
    record Input(Plan.Spec spec,List<Plan.Rule> rules,int coarse) {}
    static int lower(double x) {return (int)floor(x+1e-9);}
    static int size(double hi,double lo) {return max(1,(int)ceil(hi-1e-9)-lower(lo));}

    static Input compile(ModelGeometry model,String id,int x,int y,int z,int grid,List<Integer> installed,
                         Limits limits,BooleanSupplier stop) {
        require(model.parts().size()<=limits.rules,"Expanded objects exceed maxRules="+limits.rules);
        var bounds=model.parts().getFirst().bounds();
        for(var part:model.parts()) bounds=bounds.union(part.bounds());
        V lo=bounds.lo(),hi=bounds.hi(),origin=new V(lower(lo.x()),lower(lo.y()),lower(lo.z()));
        int w=size(hi.x(),lo.x()),h=size(hi.y(),lo.y()),d=size(hi.z(),lo.z());
        require(max(w,max(h,d))<=limits.axis,"Source exceeds maxAxis="+limits.axis);
        var allowed=limits.grids(installed);
        if(grid==0) grid=allowed.stream().filter(g->(long)w*h<=limits.capacity(g)/d)
            .mapToInt(Integer::intValue).max().orElseThrow(()->new IllegalArgumentException("Reduce scene size or raise plan limits"));
        require(allowed.contains(grid),"Grid unavailable. Check formula.grids()");
        require(abs((long)x)<=30000000 && abs((long)y)<=30000000 && abs((long)z)<=30000000,"Invalid anchor");
        var spec=new Plan.Spec(x+(int)origin.x(),y+(int)origin.y(),z+(int)origin.z(),w,h,d,grid,
            "model "+id+" "+x+" "+y+" "+z);
        spec.check(limits);
        V center=origin.add(new V(w*.5,h*.5,d*.5));
        var raster=new MeshIO.SurfaceBatch(spec,limits,stop);
        var rules=new ArrayList<Plan.Rule>();
        int coarse=0;
        for(var part:model.parts()) {
            if(stop.getAsBoolean()) throw new CancellationException();
            var faces=model.mesh().faces().subList(part.start(),part.end());
            if(part.field()==null) {
                var mask=raster.add(faces,origin);
                rules.add(new Plan.Rule(part.material(),grid,new Sheet(mask,spec)));
            } else {
                int precision=grid;
                if(part.axisBox()) {
                    V a=part.bounds().lo(),b=part.bounds().hi();
                    for(int p=1;p<grid;p*=2) if(aligned(a,p)&&aligned(b,p)) {precision=p;break;}
                }
                if(precision<grid) coarse++;
                rules.add(new Plan.Rule(part.material(),precision,new Solid(part,center)));
            }
        }
        return new Input(spec,List.copyOf(rules),coarse);
    }
    private static boolean aligned(V v,int grid) {
        return aligned(v.x()*grid)&&aligned(v.y()*grid)&&aligned(v.z()*grid);
    }
    private static boolean aligned(double v) {return abs(v-rint(v))<1e-8;}

    private record Solid(ModelGeometry.Part part,V center) implements Expression.Node {
        public boolean canClassify(){return true;}
        public double at(double x,double y,double z) {
            return part.field().distance(new V(x,y,z).add(center))<=0?1:0;
        }
        public int classify(double x,double y,double z,double size) {
            x+=center.x();y+=center.y();z+=center.z();
            var lo=part.bounds().lo();var hi=part.bounds().hi();
            if(x>=hi.x()||y>=hi.y()||z>=hi.z()||x+size<=lo.x()||y+size<=lo.y()||z+size<=lo.z()) return -1;
            if(part.axisBox() && x>=lo.x()&&y>=lo.y()&&z>=lo.z()&&x+size<=hi.x()&&y+size<=hi.y()&&z+size<=hi.z())
                return 1;
            double r=size*.5;
            double distance=part.field().distance(new V(x+r,y+r,z+r));
            // The field is 1-Lipschitz, so only a boundary cube needs further subdivision.
            return distance>r*sqrt(3)?-1:distance< -r*sqrt(3)?1:0;
        }
    }
    private record Sheet(Map<Integer,BitSet> mask,Plan.Spec spec) implements Expression.Node {
        private int cell(int x,int y,int z){return (y*spec.sz()+z)*spec.sx()+x;}
        public int classify(double x,double y,double z,double size) {
            return mask.containsKey(cell((int)(x+spec.sx()*.5),(int)(y+spec.sy()*.5),(int)(z+spec.sz()*.5)))?0:-1;
        }
        public double at(double x,double y,double z) {
            int g=spec.grid(),i=(int)((x+spec.sx()*.5)*g),j=(int)((y+spec.sy()*.5)*g),k=(int)((z+spec.sz()*.5)*g);
            var bits=mask.get(cell(i/g,j/g,k/g));
            return bits!=null && bits.get((j%g*g+k%g)*g+i%g)?1:0;
        }
    }
}
