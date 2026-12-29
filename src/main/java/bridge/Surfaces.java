package bridge;

import bridge.RawMesh.*;
import java.util.List;
import static java.lang.Math.*;
import static bridge.ModelSource.require;

/** Analytic surfaces are evaluated in block units, independently of LittleTiles grids. */
final class Surfaces {
    interface Surface { V at(double u,double v); }

    static void sheet(int cols,int rows,Surface surface,Face emit) {
        V[] previous=null;
        for(int j=0;j<=rows;j++) {
            V[] line=new V[cols+1];
            for(int i=0;i<=cols;i++) {
                line[i]=surface.at((double)i/cols,(double)j/rows);
                if(i>0 && previous!=null) {
                    emit.triangle(previous[i-1],line[i-1],line[i]);
                    emit.triangle(previous[i-1],line[i],previous[i]);
                }
            }
            previous=line;
        }
    }
    private static V ring(double t,double y,double radius) {
        double a=t*2*PI;
        return new V(radius*cos(a),y,radius*sin(a));
    }
    static void sphere(double r,int n,Face emit) {
        sheet(n,n/2,(u,v)->ring(u,r*sin((v-.5)*PI),r*cos((v-.5)*PI)),emit);
    }
    static void cylinder(double bottom,double top,double h,int n,Face emit) {
        sheet(n,1,(u,v)->ring(u,h*(v-.5),bottom*(1-v)+top*v),emit);
        for(int i=0;i<n;i++) {
            double s=(double)i/n,t=(double)(i+1)/n;
            emit.triangle(new V(0,-h/2,0),ring(s,-h/2,bottom),ring(t,-h/2,bottom));
            if(top>0) emit.triangle(new V(0,h/2,0),ring(t,h/2,top),ring(s,h/2,top));
        }
    }
    static void torus(double r,double minor,int n,Face emit) {
        sheet(n,n/2,(u,v)->ring(u,minor*sin(2*PI*v),r+minor*cos(2*PI*v)),emit);
    }

    private static V cubic(V a,V b,V c,V d,double t) {
        V ab=a.mix(b,t),bc=b.mix(c,t),cd=c.mix(d,t);
        return ab.mix(bc,t).mix(bc.mix(cd,t),t);
    }
    private static V curve(List<V> p,int i,double t) {
        return cubic(p.get(i),p.get(i+1),p.get(i+2),p.get(i+3),t);
    }
    static void patch(List<V> p,int n,Face emit) {
        require(p.size()==16,"patch needs 4 rows of 4 XYZ points");
        sheet(n,n,(u,v)->cubic(curve(p,0,u),curve(p,4,u),curve(p,8,u),curve(p,12,u),v),emit);
    }
    // Parallel transport of the section avoids a world-up singularity on vertical spans.
    static void tube(List<V> p,double radius,int steps,Face emit) {
        require(p.size()>=4 && p.size()%3==1,"tube needs 4, 7, 10, ... control points");
        int sides=Math.max(8,steps/2);
        V[] prev=null;
        V u=null;
        for(int i=0;i<p.size()-1;i+=3) for(int j=i==0?0:1;j<=steps;j++) {
            double t=(double)j/steps;
            V c=curve(p,i,t);
            V tangent=curve(p,i,min(1,t+1e-4)).sub(curve(p,i,max(0,t-1e-4))).unit();
            if(u==null || abs(u.dot(tangent))>.9999)
                u=abs(tangent.y())>.85?new V(1,0,0):new V(0,1,0);
            u=u.sub(tangent.mul(u.dot(tangent))).unit();
            V v=tangent.cross(u);
            V[] row=new V[sides];
            for(int k=0;k<sides;k++) {
                double a=2*PI*k/sides;
                row[k]=c.add(u.mul(radius*cos(a))).add(v.mul(radius*sin(a)));
            }
            for(int k=0;k<sides;k++) {
                int l=(k+1)%sides;
                if(prev==null) emit.triangle(c,row[l],row[k]);
                else {
                    emit.triangle(prev[k],prev[l],row[l]);
                    emit.triangle(prev[k],row[l],row[k]);
                    if(i+4==p.size() && j==steps) emit.triangle(c,row[k],row[l]);
                }
            }
            prev=row;
        }
    }
}
