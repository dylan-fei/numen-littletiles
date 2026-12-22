package bridge;

import java.util.*;

/** Immutable copies of ordinary axis-aligned tiles. No live block entities in worker code. */
final class Volumes {
    record Occupied(Plan.Box box,String material,int color) {}
    record Snapshot(int grid,List<Occupied> tiles) {
        static final Snapshot AIR=new Snapshot(1,List.of());
    }
    static void paint(String[] field,int g,int source,Plan.Box b,String id) {
        int d=g/source;
        for(int y=b.y()*d;y<b.v()*d;y++) for(int z=b.z()*d;z<b.w()*d;z++)
            Arrays.fill(field,(y*g+z)*g+b.x()*d,(y*g+z)*g+b.u()*d,id);
    }
    static void paint(short[] field,int g,int source,Plan.Box b,short id) {
        if(b.roof()!=null) { Fragments.paint(field,g,source,b,id); return; }
        int d=g/source;
        for(int y=b.y()*d;y<b.v()*d;y++) for(int z=b.z()*d;z<b.w()*d;z++)
            Arrays.fill(field,(y*g+z)*g+b.x()*d,(y*g+z)*g+b.u()*d,id);
    }
    static Plan.Cell resolve(Plan.Cell desired,Snapshot current,String mode,Limits limits) {
        if(current==Snapshot.AIR) return desired;
        int g=Math.max(desired.grid(),current.grid);
        if(g>limits.grid || Integer.bitCount(g)!=1) throw new IllegalArgumentException("Unsupported existing grid");
        if(desired.inclined() || current.tiles.stream().anyMatch(t->t.box.roof()!=null)) {
            if(mode.equals("resume")) {
                if(Fragments.same(desired,current,g)) return null;
                throw new IllegalArgumentException("Existing shape differs");
            }
            if(!Fragments.intersects(desired,current,g)) return desired;
            if(mode.equals("append")) throw new IllegalArgumentException("Microtile overlap");
            if(Fragments.same(desired,current,g)) return null;
        }
        var index=new HashMap<String,Short>();
        var names=new ArrayList<String>();
        names.add(null);
        short[] wanted=new short[g*g*g];
        for(var e:desired.parts().entrySet()) {
            short id=index.computeIfAbsent(e.getKey(),k->{ names.add(k); return (short)(names.size()-1); });
            for(var b:e.getValue()) paint(wanted,g,desired.grid(),b,id);
        }
        if(mode.equals("resume")) {
            short[] existing=new short[wanted.length];
            for(var entry:current.tiles) {
                if(entry.color!=-1) throw new IllegalArgumentException("Tinted cell differs");
                Short id=index.get(entry.material);
                if(id==null) throw new IllegalArgumentException("Existing cell differs at "+desired.x()+","+desired.y()+","+desired.z());
                paint(existing,g,current.grid,entry.box,id);
            }
            if(!Arrays.equals(wanted,existing)) throw new IllegalArgumentException("Existing cell differs at "+desired.x()+","+desired.y()+","+desired.z());
            return null;
        }
        for(var entry:current.tiles) paint(wanted,g,current.grid,entry.box,(short)0);
        var out=Plan.cell(desired.x(),desired.y(),desired.z(),g,Plan.merge(wanted,names.toArray(String[]::new),g,limits));
        if(mode.equals("append")) {
            int d=g/desired.grid();
            if(out==null || out.voxels()!=desired.voxels()*d*d*d)
                throw new IllegalArgumentException("Microtile overlap at "+desired.x()+","+desired.y()+","+desired.z());
            return desired;
        }
        return out;
    }
}
