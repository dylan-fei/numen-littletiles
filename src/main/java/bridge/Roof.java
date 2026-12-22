package bridge;

import java.util.*;
import team.creative.creativecore.common.util.math.base.*;
import team.creative.creativecore.common.util.math.box.BoxCorner;
import team.creative.creativecore.common.util.math.vec.Vec3f;
import team.creative.littletiles.common.math.box.*;

/** Legacy roof or eight vertices in NW, NE, SE, SW order, bottom then top. */
record Roof(int nw,int ne,int se,int sw,List<Integer> points,int grid) {
    private static final BoxCorner[] ORDER={BoxCorner.WDN,BoxCorner.EDN,BoxCorner.EDS,BoxCorner.WDS,
        BoxCorner.WUN,BoxCorner.EUN,BoxCorner.EUS,BoxCorner.WUS};
    Roof(int nw,int ne,int se,int sw) {
        this(nw,ne,se,sw,null,0);
        if(nw+se!=ne+sw || Math.min(Math.min(nw,ne),Math.min(se,sw))<0 || max()>64)
            throw new IllegalArgumentException("Expected coplanar corner heights: NW + SE = NE + SW");
    }
    int max() { return Math.max(Math.max(nw,ne),Math.max(se,sw)); }
    int[] vertices(int g) {
        if(points!=null) return points.stream().mapToInt(Integer::intValue).toArray();
        return new int[]{0,0,0,g,0,0,g,0,g,0,0,g,0,nw,0,g,ne,0,g,se,g,0,sw,g};
    }
    Roof scale(int d) {
        if(points==null) return new Roof(nw*d,ne*d,se*d,sw*d);
        return new Roof(0,0,0,0,points.stream().map(v->v*d).toList(),grid*d);
    }
    Roof rotate(String op) {
        if(points==null) return switch(op) {
            case "mirror_x" -> new Roof(ne,nw,sw,se);
            case "mirror_z" -> new Roof(sw,se,ne,nw);
            case "right" -> new Roof(sw,nw,ne,se);
            case "left" -> new Roof(ne,se,sw,nw);
            default -> this;
        };
        int[] raw=vertices(grid),out=new int[24];
        for(int i=0;i<8;i++){
            int x=raw[i*3],y=raw[i*3+1],z=raw[i*3+2],k=i;
            switch(op) {
                case "mirror_x" -> { k=i^1; x=grid-x; }
                case "mirror_z" -> { k=i^3; z=grid-z; }
                case "left" -> { k=(i&4)+(i+3)%4; int t=x; x=z; z=grid-t; }
                case "right" -> { k=(i&4)+(i+1)%4; int t=x; x=grid-z; z=t; }
            }
            out[3*k]=x; out[3*k+1]=y; out[3*k+2]=z;
        }
        return new Roof(0,0,0,0,Arrays.stream(out).boxed().toList(),grid);
    }
    private int[] bounds(int g) {
        int[] b={g,g,g,0,0,0},v=vertices(g);
        for(int i=0;i<24;i++) {
            int axis=i%3;
            b[axis]=Math.min(b[axis],v[i]); b[axis+3]=Math.max(b[axis+3],v[i]);
        }
        return b;
    }
    LittleTransformableBox nativeBox(int g) {
        if(points!=null) g=grid;
        int[] b=bounds(g),v=vertices(g);
        var box=new LittleTransformableBox(new LittleBox(b[0],b[1],b[2],b[3],b[4],b[5]),new int[1]);
        var cache=box.new CornerCache(false);
        for(int i=0;i<8;i++) {
            cache.setAbsolute(ORDER[i],Axis.X,v[3*i]);
            cache.setAbsolute(ORDER[i],Axis.Y,v[3*i+1]);
            cache.setAbsolute(ORDER[i],Axis.Z,v[3*i+2]);
        }
        box.setData(cache.getData());
        return box;
    }
    String suffix(int g) {
        var data=nativeBox(g).getArray();
        var text=new StringBuilder();
        for(int i=6;i<data.length;i++) text.append(',').append(data[i]);
        return text.toString();
    }
    static Plan.Box decode(int[] a,int g) {
        if(a.length<7||a[6]>=0||(a[6]&0x7f000000)!=0 || a.length!=7+(Integer.bitCount(a[6]&0xffffff)+1)/2)
            throw new IllegalArgumentException("Unsupported corner encoding");
        for(int i=0;i<3;i++) if(a[i]<0||a[i]>=a[i+3]||a[i+3]>g) throw new IllegalArgumentException("Invalid bounds");
        var corners=new LittleTransformableBox(0,a).getTiltedCorners();
        var p=new ArrayList<Integer>(24);
        for(var c:ORDER) {
            var v=corners[c.ordinal()];
            p.add((int)v.x); p.add((int)v.y); p.add((int)v.z);
        }
        var decoded=deform(p,g);
        if(decoded.roof()==null||!Arrays.equals(a,decoded.roof().nativeBox(g).getArray()))
            throw new IllegalArgumentException("Noncanonical transform");
        return decoded;
    }
    static Plan.Box deform(List<Integer> p,int g) {
        if(p.size()!=24||g<1||g>64||p.stream().anyMatch(v->v<0||v>g))
            throw new IllegalArgumentException("Supply 8 XYZ triples within the grid");
        for(int i=0;i<8;i++) {
            if((i&1)==((i>>1)&1) && p.get(i*3)>p.get((i^1)*3) ||
                (i&2)==0 && p.get(i*3+2)>p.get((i^3)*3+2) ||
                i<4 && p.get(i*3+1)>p.get(i*3+13))
                throw new IllegalArgumentException("Crossed corner order");
        }
        var r=new Roof(0,0,0,0,List.copyOf(p),g);
        int[] b=r.bounds(g);
        if(b[0]>=b[3]||b[1]>=b[4]||b[2]>=b[5]) throw new IllegalArgumentException("Degenerate box");
        var nativeBox=r.nativeBox(g);
        if((nativeBox.getIndicator()&0xffffff)==0) return new Plan.Box(b[0],b[1],b[2],b[3],b[4],b[5]);
        if(nativeBox.requestCache().isInvalid()||r.volume(g)<=0) throw new IllegalArgumentException("Invalid or empty faces");
        if(p.get(13)+p.get(19)==p.get(16)+p.get(22)) {
            var old=new Roof(p.get(13),p.get(16),p.get(19),p.get(22));
            if(Arrays.equals(old.vertices(g),r.vertices(g))) return old.box(g);
        }
        return new Plan.Box(b[0],b[1],b[2],b[3],b[4],b[5],r);
    }
    Plan.Box box(int g) {
        if(points!=null) return deform(points,g);
        if(max()<=0||max()>g) throw new IllegalArgumentException("Heights outside grid");
        return new Plan.Box(0,0,0,g,max(),g,nw==ne&&ne==se&&se==sw?null:this);
    }
    interface Triangle { void accept(Vec3f a,Vec3f b,Vec3f c); }
    void faces(int g,Triangle target) {
        var cache=nativeBox(g).requestCache();
        for(var facing:Facing.values()) {
            var face=cache.get(facing);
            if(face!=null) for(var fan:face) for(int i=2;i<fan.count();i++)
                target.accept(fan.get(0),fan.get(i-1),fan.get(i));
        }
    }
    int volume(int g) {
        if(points==null) return (int)Math.round((nw+se)*.5*g*g);
        double[] sum={0};
        faces(g,(a,b,c)->sum[0]+=a.x*(b.y*c.z-b.z*c.y)+a.y*(b.z*c.x-b.x*c.z)+a.z*(b.x*c.y-b.y*c.x));
        return (int)Math.round(Math.abs(sum[0])/6);
    }
}
