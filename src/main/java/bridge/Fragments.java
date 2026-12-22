package bridge;

import java.util.*;
import team.creative.littletiles.common.math.box.LittleBox;

/** Keep native faces whenever possible; sample only the intersecting CSG cell. */
final class Fragments {
    static Plan.Box scale(Plan.Box b,int from,int to) {
        if(from==to) return b;
        int d=to/from;
        return b.roof()==null?new Plan.Box(b.x()*d,b.y()*d,b.z()*d,b.u()*d,b.v()*d,b.w()*d):b.roof().scale(d).box(to);
    }
    static void check(Map<String,List<Plan.Box>> parts, Limits l) {
        var nativeBoxes=new ArrayList<LittleBox>();
        for(var list:parts.values()) for(var b:list) {
            if(nativeBoxes.size()>=l.perCell) throw new IllegalArgumentException("maxBoxesPerBlock exceeded");
            var next=b.nativeBox();
            for(var old:nativeBoxes) if(LittleBox.intersectsWith(old,next)) throw new IllegalArgumentException("Overlapping pieces");
            nativeBoxes.add(next);
        }
    }
    static Plan.Cell join(Plan.Cell a,Plan.Cell b,int g,Limits l) {
        Map<String,List<Plan.Box>> parts=new LinkedHashMap<>();
        for(var c:List.of(a,b)) for(var entry:c.parts().entrySet()) {
            var list=parts.computeIfAbsent(entry.getKey(),unused->new ArrayList<>());
            for(var box:entry.getValue()) list.add(scale(box,c.grid(),g));
        }
        check(parts,l);
        return Plan.cell(a.x(),a.y(),a.z(),g,parts);
    }

    static void paint(short[] field,int g,int source,Plan.Box b,short mat) {
        var scaled=scale(b,source,g);
        var nativeBox=scaled.nativeBox();
        for(int y=scaled.y();y<scaled.v();y++) for(int z=scaled.z();z<scaled.w();z++) for(int x=scaled.x();x<scaled.u();x++) {
            // Existing shapes reserve any touched voxel. Planar ramps use center samples.
            boolean hit;
            if(mat==0) hit=LittleBox.intersectsWith(nativeBox,new LittleBox(x,y,z,x+1,y+1,z+1));
            else if(scaled.roof().points()==null) {
                var r=scaled.roof();
                hit=(y+.5)*g<=r.nw()*g+(x+.5)*(r.ne()-r.nw())+(z+.5)*(r.sw()-r.nw());
            } else hit=LittleBox.intersectsWith(nativeBox,new LittleBox(x,y,z,x+1,y+1,z+1));
            if(hit) field[(y*g+z)*g+x]=mat;
        }
    }
    static boolean intersects(Plan.Cell c,Volumes.Snapshot old,int g) {
        var taken=old.tiles().stream().map(t->scale(t.box(),old.grid(),g).nativeBox()).toList();
        for(var list:c.parts().values()) for(var box:list) {
            var shape=scale(box,c.grid(),g).nativeBox();
            for(var b:taken) if(LittleBox.intersectsWith(shape,b)) return true;
        }
        return false;
    }
    static boolean same(Plan.Cell c,Volumes.Snapshot old,int g) {
        if(old.tiles().size()!=c.boxes()) return false;
        var remaining=new ArrayList<Volumes.Occupied>();
        for(var e:c.parts().entrySet()) for(var b:e.getValue())
            remaining.add(new Volumes.Occupied(scale(b,c.grid(),g),Tint.base(e.getKey()),Tint.color(e.getKey())));
        for(var t:old.tiles()) if(!remaining.remove(new Volumes.Occupied(scale(t.box(),old.grid(),g),t.material(),t.color()))) return false;
        return remaining.isEmpty();
    }
}
