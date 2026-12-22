package bridge;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Pattern;

/** Content-addressed project index. Only one partition needs to be resident while rendering. */
final class ProjectFiles {
    private static final Pattern HEX32 = Pattern.compile("[a-f0-9]{32}");
    record Index(String id,Path dir,Plan.Spec bounds,List<String> ids,long blocks,long voxels,long boxes) {
        Bridge.Report report(Studio studio,long placed) {
            return new Bridge.Report(blocks,voxels,boxes,-1,placed,id,studio.relative(dir),
                "parts="+ids.size()+" origin="+bounds.ox()+","+bounds.oy()+","+bounds.oz()+
                " size="+bounds.sx()+"x"+bounds.sy()+"x"+bounds.sz()+" maxGrid="+bounds.grid()+
                " writeMode="+(studio.limits.options.single()?"single":"batched"));
        }
    }
    final Studio studio,parts;
    final Path root;
    private final Limits limits;
    ProjectFiles(Studio studio) {
        this.studio=studio; parts=new Studio(studio);
        root=studio.root.resolve("projects"); limits=studio.limits;
    }
    private void checkParts(int n) {
        if(limits.parts>0 && n>limits.parts) throw new IllegalArgumentException("maxProjectParts="+limits.parts+" exceeded");
    }
    private static boolean valid(String id) { return HEX32.matcher(id).matches(); }
    String list() throws IOException {
        if(!Files.isDirectory(root)) return "";
        try(var files=Files.list(root)) {
            return String.join("\n",files.filter(f->valid(f.getFileName().toString()))
                .sorted(Comparator.comparingLong((Path p)->p.toFile().lastModified()).reversed())
                .limit(30).map(p->p.getFileName().toString()).toList());
        }
    }
    Index open(String id) throws IOException {
        if(!valid(id)) throw new IllegalArgumentException("Expected a 32-character project ID");
        Path dir=root.resolve(id);
        String text=Files.readString(dir.resolve("manifest.txt"));
        if(!Studio.hash(text).startsWith(id)) throw new IOException("Project manifest changed");
        String[] lines=text.split("\n");
        if(lines.length<2 || !lines[0].equals("LT-PROJECT-1")) throw new IOException("Bad manifest");
        long[] m=Arrays.stream(lines[1].split(" ")).mapToLong(Long::parseLong).toArray();
        if(m.length!=10 || m[7]<0 || m[8]<0 || m[9]<0) throw new IOException("Bad counts");
        var s=new Plan.Spec(Math.toIntExact(m[0]),Math.toIntExact(m[1]),Math.toIntExact(m[2]),
            Math.toIntExact(m[3]),Math.toIntExact(m[4]),Math.toIntExact(m[5]),Math.toIntExact(m[6]),"project");
        var ids=List.copyOf(Arrays.asList(lines).subList(2,lines.length));
        if(ids.stream().anyMatch(v->!valid(v))) throw new IOException("Invalid part ID");
        Studio.repairProject(dir,s,ids,parts,m[7],m[9]);
        return new Index(id,dir,s,ids,m[7],m[8],m[9]);
    }

    /** Shared immutable part IDs cannot contribute to the difference. */
    List<Plan.Cell> exclusive(Index index,Index other) throws IOException {
        checkParts(index.ids.size());
        var reused=new HashSet<>(other.ids);
        var selected=new ArrayList<Plan.Cell>();
        long bytes=0;
        for(var id:index.ids) if(!reused.contains(id)) {
            var d=parts.load(id);
            for(var cell:d.plan().cells()) {
                if((bytes+=Limits.cost(cell))>limits.memory)
                    throw new IllegalArgumentException("Changed partitions exceed revision memory. Apply smaller edits.");
                selected.add(cell);
            }
        }
        selected.sort(Comparator.comparingInt(Plan.Cell::y).thenComparingInt(Plan.Cell::z).thenComparingInt(Plan.Cell::x));
        return selected;
    }

    /** Validate on the worker before allowing world changes. Only single mode retains all geometry. */
    Studio.Draft preflight(Index index) throws IOException {
        checkParts(index.ids.size());
        if(index.blocks==0) throw new IllegalArgumentException("Empty project");
        boolean single=limits.options.single();
        if(single && index.blocks>limits.options.singleLimit())
            throw new IllegalArgumentException("singleMaxBlocks="+limits.options.singleLimit()+" exceeded. Select batched.");
        long count=0,boxes=0,voxels=0,bytes=0;
        var cells=single?new ArrayList<Plan.Cell>():null;
        Studio.Draft first=null;
        for(int i=0;i<index.ids.size();i++) {
            String id=index.ids.get(i);
            if(single || i==0) {
                var d=parts.load(id);
                if(i==0) first=d;
                count+=d.plan().cells().size(); boxes+=d.plan().boxes(); voxels+=d.plan().voxels();
                if(single) for(var c:d.plan().cells()) {
                    if((bytes+=Limits.cost(c))>limits.memory) throw new IllegalArgumentException("Single-write memory budget exceeded. Select batched.");
                    cells.add(c);
                }
            } else {
                var pc=parts.validatePart(id);
                count+=pc.blocks(); boxes+=pc.boxes(); voxels+=pc.voxels();
            }
        }
        if(count!=index.blocks||boxes!=index.boxes||voxels!=index.voxels) throw new IOException("Project count mismatch");
        if(!single) return first;
        return new Studio.Draft(index.id,index.bounds,new Plan(List.copyOf(cells),voxels,Math.toIntExact(boxes)),index.dir,"");
    }

    static Plan.Spec[] bisect(Plan.Spec s) {
        int x=s.sx(),y=s.sy(),z=s.sz();
        if(x==1 && y==1 && z==1) throw new IllegalArgumentException("One cell exceeds the configured budget");
        int dx=0,dy=0,dz=0;
        if(x>=y && x>=z) dx=x/2; else if(y>=z) dy=y/2; else dz=z/2;
        return new Plan.Spec[]{
            new Plan.Spec(s.ox(),s.oy(),s.oz(),dx==0?x:dx,dy==0?y:dy,dz==0?z:dz,s.grid(),s.rules()),
            new Plan.Spec(s.ox()+dx,s.oy()+dy,s.oz()+dz,x-dx,y-dy,z-dz,s.grid(),s.rules())};
    }
    private static boolean overlaps(Plan.Spec a,Plan.Spec b) {
        return a.ox()<b.ox()+b.sx() && b.ox()<a.ox()+a.sx() &&
            a.oy()<b.oy()+b.sy() && b.oy()<a.oy()+a.sy() &&
            a.oz()<b.oz()+b.sz() && b.oz()<a.oz()+a.sz();
    }
    private static Plan.Spec union(Plan.Spec a,Plan.Spec b) {
        if(a==null) return b;
        int x=Math.min(a.ox(),b.ox()),y=Math.min(a.oy(),b.oy()),z=Math.min(a.oz(),b.oz());
        return new Plan.Spec(x,y,z,Math.max(a.ox()+a.sx(),b.ox()+b.sx())-x,
            Math.max(a.oy()+a.sy(),b.oy()+b.sy())-y,Math.max(a.oz()+a.sz(),b.oz()+b.sz())-z,
            Math.max(a.grid(),b.grid()),"project");
    }

    final class Builder {
        private record Slot(Plan.Spec spec, CompletableFuture<Studio.Draft> work) {}
        private final Deque<Slot> pending=new ArrayDeque<>();
        private final Set<Workers.Batch> active=ConcurrentHashMap.newKeySet();
        private final int width;
        private int occupied;
        Builder() { this(limits.concurrentParts); }
        Builder(int width) { this.width=width; }
        private final List<String> ids=new ArrayList<>();
        final Set<String> materials=new LinkedHashSet<>();
        private final CompletableFuture<Index> result=new CompletableFuture<>();
        private Plan.Spec whole;

        volatile boolean paused,cancelled;
        volatile int finished;
        private long blocks,voxels,boxes;
        private Preview[] frames;
        private List<Plan.Rule> compiled;

        void cancel() {
            cancelled=true;
            active.forEach(Workers.Batch::cancel);
        }
        void pause(boolean value) {
            paused=value;
            active.forEach(b->b.paused=value);
        }
        private void check() { if(cancelled) throw new CancellationException(); }
        private void init() {
            frames=new Preview[4];
            for(int i=0;i<4;i++) frames[i]=new Preview(whole,i);
        }
        CompletableFuture<Index> stage(Plan.Spec spec) {
            whole=spec; pending.push(new Slot(spec,null));
            result.whenComplete((v,e)->{if(e!=null) cancel();});
            next();
            return result;
        }
        private CompletableFuture<Studio.Draft> launch(Plan.Spec s) {
            if(compiled==null) compiled=Plan.compile(s,limits);
            var batch=new Workers.Batch(s,whole,limits,compiled);
            active.add(batch);
            batch.paused=paused;
            if(cancelled) batch.cancel();
            return batch.future.whenComplete((v,e)->active.remove(batch)).thenCompose(plan->{
                check();
                if(plan.cells().isEmpty()) return CompletableFuture.completedFuture(null);
                return parts.save(s,plan);
            });
        }

        // Only this producer advances the deque. A failed oversized head is replaced by
        // its children ahead of already-running siblings. Rendering stays in manifest order.
        private Slot prepareHead() {
            check();
            if(frames==null) { whole.bounds(limits); init(); }
            int capacity=Math.min(width,Workers.pipelineWidth(limits));
            var staged=new ArrayList<Slot>();
            while(!pending.isEmpty() && (staged.isEmpty() || occupied<capacity)) {
                check();
                var item=pending.pop();
                if(item.work!=null) { staged.add(item); continue; }
                try {
                    item.spec.check(limits);
                    // Avoid filling the budget and then throwing away a large dense partition.
                    if(item.spec.volume()>Math.max(4096,limits.memory/1024))
                        throw new Limits.PartitionFull("Split dense work early");
                }
                catch(Limits.PartitionFull full) { split(item.spec,full); continue; }
                staged.add(new Slot(item.spec,launch(item.spec)));
                occupied++;
            }
            for(int i=staged.size()-1;i>0;i--) pending.push(staged.get(i));
            return staged.isEmpty()?null:staged.getFirst();
        }

        private void next() {
            if(paused&&!cancelled) {
                CompletableFuture.delayedExecutor(100,TimeUnit.MILLISECONDS).execute(this::next);
                return;
            }
            Workers.async(this::prepareHead).whenComplete((head,error)->{
                if(error!=null) { result.completeExceptionally(error); return; }
                if(head==null) { finish(); return; }
                head.work.thenCompose(this::include).whenComplete((unused,err)->{
                    try {
                        occupied--;
                        check();
                        if(err!=null) {
                            Throwable why=err;
                            while(why instanceof CompletionException) why=why.getCause();
                            if(why instanceof Limits.PartitionFull full) split(head.spec,full);
                            else { result.completeExceptionally(why); return; }
                        }
                        next();
                    } catch(Exception failure) { result.completeExceptionally(failure); }
                });
            });
        }
        private void split(Plan.Spec s,Limits.PartitionFull reason) {
            if(s.sx()==1&&s.sy()==1&&s.sz()==1) throw reason;
            var children=bisect(s);
            pending.push(new Slot(children[1],null)); pending.push(new Slot(children[0],null));
        }

        // Reuse immutable partitions outside the edit, even when their bounding boxes overlap.
        // Only occupied cells in the replacement volume are dropped from the parent.
        CompletableFuture<Index> patch(Scene.Patch patch) {
            return Workers.async(()->Studio.io(()->{
                var source=open(patch.id().substring(2));
                whole=source.bounds();
                var region=Region.bounds(whole,patch,limits);
                init();
                pending.push(new Slot(region,null));
                return source;
            })).thenCompose(source->{
                CompletableFuture<Void> chain=CompletableFuture.completedFuture(null);
                for(String id:source.ids()) {
                    chain=chain.thenCompose(v->Workers.async(()->Studio.io(()->{
                        check();
                        return parts.load(id);
                    }))).thenCompose(d->{
                        var r=pending.getFirst().spec();
                        if(!overlaps(d.spec(),r)) return CompletableFuture.completedFuture(d);
                        var kept=new ArrayList<Plan.Cell>();
                        int count=0; long volume=0;
                        for(var c:d.plan().cells()) if(!Region.inside(r,c)) {
                            kept.add(c); count+=c.boxes(); volume+=c.voxels();
                        }
                        if(kept.size()==d.plan().cells().size()) return CompletableFuture.completedFuture(d);
                        if(kept.isEmpty()) return CompletableFuture.completedFuture(null);
                        return parts.save(d.spec(),new Plan(List.copyOf(kept),volume,count));
                    }).thenCompose(this::include);
                }
                return chain.thenCompose(v->{ next(); return result; });
            });
        }

        CompletableFuture<Index> assemble(String input) {
            return Workers.async(()->Studio.io(()->{
                String[] refs=input.strip().split("[,\\s]+");
                checkParts(refs.length);
                var bounds=new ArrayList<Plan.Spec>();
                for(String id:refs) {
                    check();
                    var d=studio.load(id);
                    if(d.plan().cells().isEmpty()) throw new IllegalArgumentException("Empty draft");
                    for(var other:bounds) if(overlaps(d.spec(),other))
                        throw new IllegalArgumentException("Draft bounds overlap. Combine overlapping drafts first.");
                    whole=union(whole,d.spec()); bounds.add(d.spec());
                }
                init();
                return refs;
            })).thenCompose(refs->{
                CompletableFuture<Void> chain=CompletableFuture.completedFuture(null);
                for(String id:refs) chain=chain.thenCompose(v->Workers.async(()->Studio.io(()->{
                    check(); return studio.load(id);
                }))).thenCompose(d->parts.save(d.spec(),d.plan())).thenCompose(this::include);
                return chain.thenCompose(v->publish());
            });
        }
        private CompletableFuture<Void> include(Studio.Draft d) {
            check();
            if(d==null) return CompletableFuture.completedFuture(null);
            checkParts(ids.size()+1);
            ids.add(d.id());
            for(var cell:d.plan().cells()) materials.addAll(cell.parts().keySet());
            blocks+=d.plan().cells().size(); voxels=Math.addExact(voxels,d.plan().voxels()); boxes+=d.plan().boxes();
            var work=new CompletableFuture<?>[4];
            for(int i=0;i<4;i++) {
                var frame=frames[i];
                work[i]=Workers.async(()->{check();frame.include(d.plan());return true;});
            }
            return CompletableFuture.allOf(work).thenRun(()->finished++);
        }
        private void finish() {
            publish().whenComplete((index,error)->{
                if(error==null) result.complete(index); else result.completeExceptionally(error);
            });
        }
        private CompletableFuture<Index> publish() {
            return Workers.async(()->Studio.io(()->{
                check();
                String text="LT-PROJECT-1\n"+whole.ox()+" "+whole.oy()+" "+whole.oz()+" "+
                    whole.sx()+" "+whole.sy()+" "+whole.sz()+" "+whole.grid()+" "+blocks+" "+voxels+" "+boxes+"\n"+String.join("\n",ids);
                String id=Studio.hash(text).substring(0,32);
                Files.createDirectories(root);
                var target=root.resolve(id);
                if(!Files.exists(target)) {
                    var dir=Files.createTempDirectory(root,".render-");
                    Files.writeString(dir.resolve("manifest.txt"),text);
                    for(int i=0;i<4;i++) {
                        check();
                        frames[i].finish(whole,dir.resolve(Preview.ListHolder.VIEWS[i]+".png"),i,blocks,boxes);
                    }
                    Studio.sealPreviews(dir,true);
                    Files.move(dir,target,StandardCopyOption.ATOMIC_MOVE);
                }
                frames=null;
                return open(id);
            }));
        }
    }
}
