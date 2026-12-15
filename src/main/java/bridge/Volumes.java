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
    static Plan.Cell resolve(Plan.Cell desired,Snapshot current,String mode,Limits limits) {
        if(current==Snapshot.AIR) return desired;
        int g=Math.max(desired.grid(),current.grid);
        if(g>limits.grid || Integer.bitCount(g)!=1) throw new IllegalArgumentException("Unsupported existing grid");
        String[] wanted=new String[g*g*g];
        desired.parts().forEach((id,boxes)->boxes.forEach(b->paint(wanted,g,desired.grid(),b,id)));
        if(mode.equals("resume")) {
            String[] existing=new String[wanted.length];
            for(var entry:current.tiles) {
                if(entry.color!=-1) throw new IllegalArgumentException("Tinted cell differs");
                paint(existing,g,current.grid,entry.box,entry.material);
            }
            if(!Arrays.equals(wanted,existing)) throw new IllegalArgumentException("Existing cell differs at "+desired.x()+","+desired.y()+","+desired.z());
            return null;
        }
        for(var entry:current.tiles) paint(wanted,g,current.grid,entry.box,null);
        var out=Plan.cell(desired.x(),desired.y(),desired.z(),g,Plan.merge(wanted,g,limits));
        if(mode.equals("append")) {
            int d=g/desired.grid();
            if(out==null || out.voxels()!=desired.voxels()*d*d*d)
                throw new IllegalArgumentException("Microtile overlap at "+desired.x()+","+desired.y()+","+desired.z());
            return desired;
        }
        return out;
    }
}
