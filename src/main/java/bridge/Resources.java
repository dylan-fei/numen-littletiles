package bridge;

import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Nonblocking admission. Reservations estimate active geometry, not all JVM allocations. */
final class Resources implements AutoCloseable {
    private static final Map<UUID,Long> usage=new HashMap<>();
    private static long total;
    private final UUID agent;
    private long bytes;
    final int width;
    private Resources(UUID agent,long bytes,int width) {
        this.agent=agent; this.bytes=bytes; this.width=width;
    }
    static synchronized Resources reserve(UUID agent,Limits l,boolean pipeline,int plans) {
        long overhead=32L<<20; // four image and depth buffers plus working space
        long available=Math.min(l.globalMemory-total,l.agentMemory-usage.getOrDefault(agent,0L));
        if(overhead+plans*l.memory>l.agentMemory)
            throw new IllegalArgumentException("Raise agentMemoryMiB/globalMemoryMiB or reduce maxPlanMiB");
        if(available<overhead+plans*l.memory) return null;
        int n=pipeline?(int)Math.min(Workers.pipelineWidth(l),(available-overhead)/l.memory):plans;
        long amount=overhead+n*l.memory;
        total+=amount;
        usage.merge(agent,amount,Long::sum);
        return new Resources(agent,amount,n);
    }
    public void close() {
        synchronized(Resources.class) {
            if(bytes==0) return;
            total-=bytes;
            usage.compute(agent,(k,v)->v==bytes?null:v-bytes);
            bytes=0;
        }
    }

    static final class Commands {
        private int end;
        private CompletableFuture<Void> pending;
        boolean ready(List<Site.Change> changes,int placed,int count,int window) {
            if(pending!=null) {
                if(!pending.isDone()) return false;
                pending.getNow(null);
                pending=null;
            }
            if(end>=changes.size()||end>=placed+count && end-placed>window/2) return true;
            int start=end;
            end=Math.min(changes.size(),placed+Math.max(window,count));
            if(end<=start) return true;
            var cells=List.copyOf(changes.subList(start,end));
            pending=Workers.async(()->{
                for(var c:cells) c.cell().command();
                return null;
            });
            return start>=placed+count;
        }
    }
}
