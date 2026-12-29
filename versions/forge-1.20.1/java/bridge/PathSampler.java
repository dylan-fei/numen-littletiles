package bridge;

import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import net.minecraft.core.BlockPos;
import team.creative.creativecore.common.util.math.base.Axis;
import team.creative.creativecore.common.util.math.interpolation.*;
import team.creative.creativecore.common.util.math.vec.Vec3d;
import team.creative.littletiles.common.grid.LittleGrid;
import team.creative.littletiles.common.math.box.LittleBox;
import team.creative.littletiles.common.math.box.collection.LittleBoxesSimple;
import team.creative.littletiles.common.math.vec.LittleVec;
import static bridge.NativePaths.*;

/** pre161 ties its selection to a live tool stack. Sample with CreativeCore without a client or item. */
final class PathSampler {
    static Models.Design generate(Input a,Limits limits,BooleanSupplier stop) {
        int flat=-1;
        if(a instanceof Design.CurveWall wall) {
            try { flat=Axis.valueOf(wall.axis().toUpperCase(Locale.ROOT)).ordinal(); }
            catch(IllegalArgumentException e) { throw new IllegalArgumentException("Wall axis must be x, y or z"); }
        }
        validate(a,limits,flat,stop);
        var boxes=new LittleBoxesSimple(BlockPos.ZERO,LittleGrid.get(a.grid()));
        var sampler=new PathSampler(boxes,a.thickness(),limits,stop);
        if(a instanceof Design.Catenary cable) sampler.cable(cable);
        else sampler.curve(a,flat,a instanceof Design.Curve c?c.interpolation():((Design.CurveWall)a).interpolation());
        return raster(a,limits,stop,boxes);
    }

    private final LittleBoxesSimple output;
    private final int grow;
    private final long budget;
    private final BooleanSupplier stop;
    private PathSampler(LittleBoxesSimple boxes,int thickness,Limits limits,BooleanSupplier stop) {
        output=boxes;
        grow=thickness-1;
        budget=limits.memory/96;
        this.stop=stop;
    }
    private void emit(LittleBox box) {
        if(stop.getAsBoolean()) throw new CancellationException();
        if(output.size()>=budget) throw new Limits.PartitionFull("Path exceeds plan memory budget");
        box.growCentered(grow);
        output.add(box);
    }
    private void curve(Input a,int flat,String mode) {
        var p=a.points();
        var points=new Vec3d[p.size()/3];
        int min=Integer.MAX_VALUE,max=Integer.MIN_VALUE;
        for(int i=0;i<points.length;i++) {
            if(flat>=0) {
                int coord=p.get(3*i+flat);
                min=Math.min(min,coord);
                max=Math.max(max,coord);
            }
            points[i]=new Vec3d(((flat==0?0:p.get(3*i))+.5)/a.grid(),
                ((flat==1?0:p.get(3*i+1))+.5)/a.grid(),((flat==2?0:p.get(3*i+2))+.5)/a.grid());
        }
        Interpolation<Vec3d> curve=switch(mode.toLowerCase(Locale.ROOT)) {
            case "hermite" -> new HermiteInterpolation<>(points);
            case "cubic" -> new CubicInterpolation<>(points);
            case "linear" -> new LinearInterpolation<>(points);
            default -> throw new IllegalArgumentException("Use linear, cubic or hermite");
        };
        double dt=1.0/(points.length-1);
        for(int i=0;i<points.length-1;i++) {
            var center=curve.valueAt(dt*(i+.5));
            double length=points[i].distance(center)+center.distance(points[i+1]);
            int count=Math.max(2,(int)Math.ceil(2*a.grid()*length));
            for(int j=0;j<count;j++) {
                var pos=curve.valueAt(Math.min(1,dt*i+dt/(count-1)*j));
                var box=new LittleBox(new LittleVec(output.grid,pos));
                if(flat>=0) {
                    var axis=Axis.values()[flat];
                    box.setMin(axis,min);
                    box.setMax(axis,max+1);
                }
                emit(box);
            }
        }
    }

    // Invert h=a*(cosh(x/a)-1) for the horizontal distance from the vertex.
    private static double run(double a,double h) {
        return a*Math.log1p((h+Math.sqrt(h*(h+2*a)))/a);
    }
    private void cable(Design.Catenary c) {
        var p=c.points();
        if(p.size()!=6) throw new IllegalArgumentException("Catenary requires exactly two XYZ triples");
        if(c.drop()<0||c.drop()>128) throw new IllegalArgumentException("Catenary drop must be 0..128 microcells");
        boolean beyond=switch(c.mode().toLowerCase(Locale.ROOT)) {
            case "between" -> false;
            case "beyond" -> true;
            default -> throw new IllegalArgumentException("Use between or beyond");
        };
        int first=p.get(1)<=p.get(4)?0:3, last=3-first;
        double x=p.get(first),y=p.get(first+1),z=p.get(first+2);
        double dx=p.get(last)-x,dz=p.get(last+2)-z,rise=p.get(last+1)-y;
        double width=Math.hypot(dx,dz),low=c.drop(),high=low+rise;
        if(width==0) {
            emit(new LittleBox((int)x,(int)y,(int)z,(int)x+1,(int)(y+rise)+1,(int)z+1));
            return;
        }
        // Equal-height anchors have no non-flat solution with the vertex outside the span.
        if(high==0 || beyond && rise==0) {
            curve(c,-1,"linear");
            return;
        }
        double lo=0,hi=1;
        int sign=beyond?-1:1;
        while(run(hi,high)+sign*run(hi,low)<width && hi<1e22) hi*=2;
        for(int i=0;i<90;i++) {
            double mid=(lo+hi)/2;
            if(run(mid,high)+sign*run(mid,low)<width) lo=mid;
            else hi=mid;
        }
        // Equal arc-length spacing keeps even very steep end segments connected.
        double start=-sign*Math.sqrt(low*(low+2*hi)),end=Math.sqrt(high*(high+2*hi));
        double vertex=sign*run(hi,low);
        int count=Math.max(6,(int)Math.ceil((end-start)/.35));
        if(count>=budget) throw new Limits.PartitionFull("Cable exceeds plan memory budget");
        for(int j=0;j<=count;j++) {
            double arc=start+(end-start)*j/count;
            double h=arc*arc/(Math.hypot(arc,hi)+hi);
            double fraction=(vertex+Math.copySign(run(hi,h),arc))/width;
            if(j==0 || j==count) { fraction=j==0?0:1; h=j==0?low:high; }
            emit(new LittleBox(new LittleVec((int)Math.round(x+dx*fraction),
                (int)Math.round(y-low+h),(int)Math.round(z+dz*fraction))));
        }
    }
}
