package bridge;

import java.util.List;

/** A Y-up triangle view of a scene. Source control points stay in the project. */
record RawMesh(List<Tri> faces) {
    record V(double x,double y,double z) {
        static final V ZERO=new V(0,0,0);
        V add(V b) {return new V(x+b.x,y+b.y,z+b.z);}
        V sub(V b) {return new V(x-b.x,y-b.y,z-b.z);}
        V mul(double f) {return new V(x*f,y*f,z*f);}
        V scale(V b) {return new V(x*b.x,y*b.y,z*b.z);}
        V min(V b) {return new V(Math.min(x,b.x),Math.min(y,b.y),Math.min(z,b.z));}
        V max(V b) {return new V(Math.max(x,b.x),Math.max(y,b.y),Math.max(z,b.z));}
        double dot(V b) {return x*b.x+y*b.y+z*b.z;}
        V cross(V b) {return new V(y*b.z-z*b.y,z*b.x-x*b.z,x*b.y-y*b.x);}
        double length(){return Math.sqrt(dot(this));}
        V unit(){double d=length();if(!(d>0))throw new IllegalArgumentException("Degenerate direction");return mul(1/d);}
        V mix(V v,double t){return mul(1-t).add(v.mul(t));}
        double maxAbs(){return Math.max(Math.abs(x),Math.max(Math.abs(y),Math.abs(z)));}
    }
    record Tri(V a,V b,V c,String material,String node) {}
    record Bounds(V lo,V hi) {
        Bounds union(Bounds b) {return new Bounds(lo.min(b.lo),hi.max(b.hi));}
    }
    Bounds bounds(){
        V lo=faces.getFirst().a(),hi=lo;
        for(Tri t:faces){
            lo=lo.min(t.a).min(t.b).min(t.c);
            hi=hi.max(t.a).max(t.b).max(t.c);
        }
        return new Bounds(lo,hi);
    }
}
