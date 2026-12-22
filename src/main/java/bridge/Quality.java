package bridge;

import java.util.BitSet;

/** Heuristics on six-connected occupied blocks. No world access or structural simulation. */
final class Quality {
    private static final int MAX_VOLUME=1<<24;
    private static final int MAX_CELLS=1<<21;
    private static final int DENSE=128;

    static String audit(Plan.Spec spec,Plan plan) {
        if(plan.cells().isEmpty()) return "EMPTY: no occupied cells. Check rule bounds and sample grid.";
        int w=spec.sx(),h=spec.sy(),d=spec.sz();
        // Division before multiplication avoids overflow on a project-scale input.
        if(w<1||h<1||d<1||(long)w*d>MAX_VOLUME/h||plan.cells().size()>MAX_CELLS)
            return "SKIPPED: audit one partition at a time (max "+MAX_VOLUME+" bounds, "+MAX_CELLS+" occupied cells).";
        int layer=w*d,volume=layer*h;
        BitSet todo=new BitSet(volume);
        int base=0,boundary=0,dense=0,peak=0,peakAt=-1,invalid=0;
        for(var c:plan.cells()) {
            long x=(long)c.x()-spec.ox(),y=(long)c.y()-spec.oy(),z=(long)c.z()-spec.oz();
            if(x<0||x>=w||y<0||y>=h||z<0||z>=d) { invalid++; continue; }
            int i=Plan.index(spec,c);
            if(todo.get(i)) { invalid++; continue; }
            todo.set(i);
            if(y==0) base++;
            if(x==0||y==0||z==0||x==w-1||y==h-1||z==d-1) boundary++;
            if(c.boxes()>=DENSE) dense++;
            if(c.boxes()>peak) { peak=c.boxes(); peakAt=i; }
        }
        if(invalid!=0) return "INVALID: "+invalid+" duplicate or out-of-bounds cells.";
        int exposed=0,exposedAt=-1;
        for(int i=todo.nextSetBit(layer);i>=0;i=todo.nextSetBit(i+1)) {
            if(!todo.get(i-layer)) {
                if(exposed++==0) exposedAt=i;
            }
        }
        // The lowest remaining index starts each component. Its Y is the component minimum.
        // Mark on enqueue so the queue never exceeds the occupied count (~8 MiB max).
        int[] queue=new int[plan.cells().size()];
        int components=0,islands=0,floating=0,largest=0,islandAt=-1;
        for(int seed=todo.nextSetBit(0);seed>=0;seed=todo.nextSetBit(seed+1)) {
            components++;
            int end=push(todo,queue,0,seed);
            for(int head=0;head<end;head++) {
                int i=queue[head],x=i%w,z=i%layer/w;
                if(x>0) end=push(todo,queue,end,i-1);
                if(x+1<w) end=push(todo,queue,end,i+1);
                if(z>0) end=push(todo,queue,end,i-w);
                if(z+1<d) end=push(todo,queue,end,i+w);
                if(i>=layer) end=push(todo,queue,end,i-layer);
                if(i+layer<volume) end=push(todo,queue,end,i+layer);
            }
            if(seed>=layer) {
                islands++;
                floating+=end;
                if(end>largest) { largest=end; islandAt=seed; }
            }
        }
        StringBuilder summary=new StringBuilder("Block estimate: cells=").append(queue.length)
            .append(" boundary=").append(boundary).append(" base=").append(base).append('/').append(layer)
            .append(" components=").append(components).append(" floating=").append(islands)
            .append(" (").append(floating).append(" cells)");
        if(islands>0) summary.append(" largest=").append(largest).append(at(spec,islandAt));
        summary.append(" openBelow=").append(exposed);
        if(exposed>0) summary.append(at(spec,exposedAt));
        summary.append(" dense(>=").append(DENSE).append(" boxes)=").append(dense);
        if(dense>0) summary.append(" peak=").append(peak).append(at(spec,peakAt)).append(". Simplify local detail.");
        if(base==0) summary.append(" No contact with draft base.");
        if(islands>0) summary.append(" Check floating parts or add supports.");
        else if(exposed>0) summary.append(" Review spans and overhangs.");
        return summary.toString();
    }

    private static int push(BitSet todo,int[] queue,int end,int i) {
        if(todo.get(i)) { todo.clear(i); queue[end++]=i; }
        return end;
    }
    private static String at(Plan.Spec s,int i) {
        return "@("+ (s.ox()+i%s.sx()) +","+ (s.oy()+i/s.sx()/s.sz()) +","+ (s.oz()+i/s.sx()%s.sz()) +")";
    }
}
