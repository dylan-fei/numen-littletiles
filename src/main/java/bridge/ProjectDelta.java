package bridge;

import java.io.*;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

/** Ordered merge of immutable partition streams. Check every changed file before
 * making a single write available to the server. No geometry from equal cells is retained. */
final class ProjectDelta {
    private record Head(Plan.Cell cell,Studio.CellReader reader) {}
    private static final class Side implements Closeable {
        final PriorityQueue<Head> queue=new PriorityQueue<>((a,b)->Delta.compare(a.cell,b.cell));
        final ArrayList<Studio.CellReader> readers=new ArrayList<>();
        long bytes;
        void open(Studio parts,Set<String> ids,BooleanSupplier cancelled) throws IOException {
            boolean many=ids.size()>32;
            for(String id:ids) {
                if(cancelled.getAsBoolean()) throw new CancellationException();
                var r=parts.new CellReader(id,many);
                readers.add(r);
                bytes+=(many?4096:16384)+512;
                advance(r);
                checkBudget(parts,0);
            }
        }
        private void advance(Studio.CellReader reader) throws IOException {
            var c=reader.next();
            if(c!=null) {
                bytes+=Limits.cost(c);
                queue.add(new Head(c,reader));
            }
        }
        void checkBudget(Studio parts,long retained) {
            if(bytes+retained>parts.limits.memory)
                throw new IllegalArgumentException("Revision stream and changed cells exceed memory. Apply smaller edits.");
        }
        Plan.Cell take() throws IOException {
            if(queue.isEmpty()) return null;
            var head=queue.remove();
            bytes-=Limits.cost(head.cell);
            advance(head.reader);
            if(!queue.isEmpty() && Delta.compare(head.cell,queue.peek().cell)==0)
                throw new IOException("Overlapping project parts");
            return head.cell;
        }
        @Override public void close() throws IOException {
            IOException error=null;
            for(var r:readers) try { r.close(); } catch(IOException failure) { error=failure; }
            if(error!=null) throw error;
        }
    }

    record Result(List<Delta.Edit> edits,long added,long removed,long modified) {
        long count() { return added+removed+modified; }
        String summary() { return "changed="+count()+" added="+added+" removed="+removed+" modified="+modified; }
    }
    static Result compare(Studio parts,ProjectFiles.Index before,ProjectFiles.Index after,
                          boolean summaryOnly,BooleanSupplier cancelled) throws IOException {
        var old=new LinkedHashSet<>(before.ids());
        var next=new LinkedHashSet<>(after.ids());
        if(old.size()!=before.ids().size()||next.size()!=after.ids().size())
            throw new IOException("Repeated project part");
        var shared=new HashSet<>(old);
        shared.retainAll(next);
        old.removeAll(shared); next.removeAll(shared);
        long added=0,removed=0,modified=0,oldBytes=0,newBytes=0;
        var edits=new ArrayList<Delta.Edit>();
        try(var left=new Side();var right=new Side()) {
            left.open(parts,old,cancelled);
            right.open(parts,next,cancelled);
            Plan.Cell a=left.take(),b=right.take();
            while(a!=null||b!=null) {
                if(cancelled.getAsBoolean()) throw new CancellationException();
                int order=a==null?1:b==null?-1:Delta.compare(a,b);
                if(order!=0 || !a.equals(b)) {
                    if(order<0) removed++;
                    else if(order>0) added++;
                    else modified++;
                    if(!summaryOnly) {
                        if(order<=0) oldBytes+=Limits.cost(a);
                        if(order>=0) newBytes+=Limits.cost(b);
                        edits.add(new Delta.Edit(order>0?null:a,order<0?null:b));
                    }
                }
                left.checkBudget(parts,oldBytes);
                right.checkBudget(parts,newBytes);
                if(order<=0) a=left.take();
                if(order>=0) b=right.take();
            }
        }
        return new Result(Collections.unmodifiableList(edits),added,removed,modified);
    }
}
