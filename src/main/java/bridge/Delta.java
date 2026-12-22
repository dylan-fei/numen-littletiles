package bridge;

import java.util.*;
import net.minecraft.core.BlockPos;

/** Ordered merge of two sorted cell lists. No index proportional to the total bounding volume. */
final class Delta {
    record Edit(Plan.Cell before,Plan.Cell after) {
        Plan.Cell anchor() { return before==null?after:before; }
        BlockPos position() { var c=anchor(); return new BlockPos(c.x(),c.y(),c.z()); }
        String command() { return command(anchor().grid()); }
        String command(int liveGrid) {
            var c=anchor();
            String pos=c.x()+" "+c.y()+" "+c.z();
            if(after==null) return "setblock "+pos+" minecraft:air";
            if(before==null) return after.command();
            if(before.grid()!=after.grid()) throw new IllegalArgumentException("Update requires the same grid for a changed cell");
            var parts=after.parts();
            if(after.grid()!=liveGrid) {
                parts=new LinkedHashMap<>();
                for(var p:after.parts().entrySet()) {
                    var scaled=new ArrayList<Plan.Box>(p.getValue().size());
                    for(var box:p.getValue()) scaled.add(Fragments.exact(box,after.grid(),liveGrid));
                    parts.put(p.getKey(),scaled);
                }
            }
            return "data modify block "+pos+" content.tiles set value {"+Tint.command(parts,liveGrid)+"}";
        }
    }
    private static int compare(Plan.Cell a,Plan.Cell b) {
        int v=Integer.compare(a.y(),b.y());
        if(v==0) v=Integer.compare(a.z(),b.z());
        return v!=0?v:Integer.compare(a.x(),b.x());
    }
    static boolean matches(Plan.Cell expected,Volumes.Snapshot actual) {
        if(actual==null) return false;
        if(expected==null) return actual==Volumes.Snapshot.AIR;
        if(actual==Volumes.Snapshot.AIR || expected.boxes()!=actual.tiles().size()) return false;
        if(actual.grid()<1 || actual.grid()>64 || Integer.bitCount(actual.grid())!=1) return false;
        if(expected.grid()!=actual.grid())
            return Fragments.same(expected,actual,Math.max(expected.grid(),actual.grid()));
        if(expected.full()) {
            var t=actual.tiles().getFirst();
            var id=expected.parts().keySet().iterator().next();
            return t.color()==Tint.color(id) && t.material().equals(Tint.base(id))
                && expected.parts().get(id).getFirst().equals(t.box());
        }
        return Fragments.same(expected,actual,expected.grid());
    }
    static List<Edit> between(List<Plan.Cell> from,List<Plan.Cell> to) {
        if(from.isEmpty()||to.isEmpty()) {
            var source=from.isEmpty()?to:from;
            return new AbstractList<>() {
                public int size() { return source.size(); }
                public Edit get(int i) { return from.isEmpty()?new Edit(null,source.get(i)):new Edit(source.get(i),null); }
            };
        }
        var changes=new ArrayList<Edit>();
        int i=0,j=0;
        while(i<from.size()||j<to.size()) {
            var a=i==from.size()?null:from.get(i);
            var b=j==to.size()?null:to.get(j);
            int order=a==null?1:b==null?-1:compare(a,b);
            if(order<0) { changes.add(new Edit(a,null)); i++; }
            else if(order>0) { changes.add(new Edit(null,b)); j++; }
            else {
                if(!a.equals(b)) changes.add(new Edit(a,b));
                i++; j++;
            }
        }
        return changes;
    }
    static String summary(List<Edit> edits) {
        int added=0,removed=0;
        for(var e:edits) {
            if(e.before==null) added++;
            if(e.after==null) removed++;
        }
        return "changed="+edits.size()+" added="+added+" removed="+removed+" modified="+(edits.size()-added-removed);
    }
}
