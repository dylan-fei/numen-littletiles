package bridge;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.permission.GatedAct;
import com.dwinovo.numen.api.sdk.ServerCall;
import com.dwinovo.numen.api.task.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.fml.loading.FMLPaths;

import java.util.*;
import java.util.concurrent.*;

final class Construction implements Task {
    static final class Order extends TaskRecord<Bridge.Report> {
        final String mode,id;
        final Plan.Spec spec;
        final Object edit;
        Order(ServerCall call,String mode,Plan.Spec spec,String id) {
            this(call,mode,spec,id,null);
        }
        Order(ServerCall call,Object edit) {
            this(call,"stage",null,"",edit);
        }
        private Order(ServerCall call,String mode,Plan.Spec spec,String id,Object edit) {
            super(call,NO_DEADLINE);
            Bridge.skill.deliver(call);
            this.edit=edit;
            this.mode=mode; this.id=id; this.spec=spec;
        }
        public String describe() { return "LittleTiles "+mode+" "+id; }
    }

    private static final Map<NumenPlayer,Construction> ACTIVE=new WeakHashMap<>();
    private static final Map<NumenPlayer,History> HISTORY=new WeakHashMap<>();
    private record History(String id,UUID owner,String dimension,Deque<Site.Change> changes) {}
    private record Prepared(Studio.Draft draft,Studio.Options options,String listing,List<String> materials,List<Preview.Marker> markers) {}
    private final Order order;
    private final ServerLevel level;
    private final UUID owner;
    private final Studio studio;
    private final GatedAct gate;
    private final boolean undo,preview;
    private final List<Site.Change> changes=new ArrayList<>();
    private Workers.Batch batch;
    private CompletableFuture<Prepared> loading;
    private final Deque<CompletableFuture<Site.Change>> clipping=new ArrayDeque<>();
    private Studio.Draft draft;
    private Studio.Options options;
    private History history;
    private int scanned,authorized,placed,blocked,stored;
    private String phase="queued";
    private boolean paused;
    private volatile boolean cancelled;
    private TaskResult result;

    Construction(NumenPlayer player,Order order) {
        this.order=order;
        owner=player.getOwnerUuid();
        level=player.serverLevel();
        String dimension=Studio.hash(level.getServer().getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize().toString())+
            "|"+level.dimension().location();
        studio=new Studio(FMLPaths.GAMEDIR.get(),owner,player.getUUID(),dimension);
        gate=new GatedAct(player,()->order);
        undo=order.mode.equals("undo"); preview=order.mode.equals("preview");
    }

    static String control(NumenPlayer p,String operation) {
        var job=ACTIVE.get(p);
        if(job==null) return "idle";
        switch(operation) {
            case "status" -> {}
            case "pause" -> job.paused=true;
            case "resume" -> job.paused=false;
            case "cancel" -> { job.cancelled=true; job.paused=false; if(job.batch!=null) job.batch.cancel(); }
            default -> throw Bridge.invalid("Expected status, pause, resume or cancel");
        }
        if(job.batch!=null) job.batch.paused=job.paused;
        return (job.paused?"paused ":"")+job.phase+" sampled="+(job.batch==null?0:job.batch.completed.get())+
            " scanned="+job.scanned+" authorized="+job.authorized+" placed="+job.placed+
            " workers="+Workers.parallelism()+" id="+(job.draft==null?job.order.id:job.draft.id());
    }

    private void begin() {
        phase="loading";
        if(order.mode.equals("list")) {
            loading=Workers.async(()->Studio.io(()->new Prepared(null,null,studio.list(),List.of(),List.of())));
            return;
        }
        CompletableFuture<Studio.Draft> ready;
        if(order.edit!=null) {
            phase="editing";
            ready=Workers.async(()->Studio.io(()->switch(order.edit) {
                case Workspace.Edit e -> Models.combine(studio.load(e.first()),studio.load(e.second()),e.operation(),()->cancelled);
                case Workspace.Transform t -> Models.move(studio.load(t.id()),t.x(),t.y(),t.z(),t.operation(),()->cancelled);
                case Workspace.Import b -> Blueprint.read(studio.root.resolve("imports"),b.file(),b.x(),b.y(),b.z(),()->cancelled);
                default -> throw new IllegalArgumentException("Unknown operation");
            })).thenCompose(design->studio.save(design.spec(),design.plan()));
        } else if(preview||order.mode.equals("stage")) {
            phase="sampling";
            batch=new Workers.Batch(order.spec);
            ready=batch.future.thenCompose(plan->{
                if(batch.cancelled.get()) throw new CancellationException();
                return studio.save(order.spec,plan);
            });
        } else {
            ready=Workers.async(()->Studio.io(()->order.spec==null?studio.load(order.id):studio.lookup(order.spec)));
        }
        loading=ready.thenCompose(d->Workers.async(()->Studio.io(()->{
            var names=new LinkedHashSet<String>();
            for(var cell:d.plan().cells()) names.addAll(cell.parts().keySet());
            return new Prepared(d,Studio.Options.load(studio.config),"",List.copyOf(names),
                order.mode.equals("project")?Preview.markers(d.plan()):List.of());
        })));
    }

    @Override public TaskState tick(NumenPlayer player) {
        try {
            if(cancelled) { result=TaskResult.cancelled("Stopped after "+placed+" changes"); return finish(player,TaskState.CANCELLED); }
            if(level!=player.serverLevel()||!owner.equals(player.getOwnerUuid())||!player.isAlive())
                throw new IllegalStateException("Owner, body or dimension changed");
            if(paused) return TaskState.RUNNING;
            double ms=level.getServer().getAverageTickTimeNanos()/1_000_000.0;
            Workers.tickTime(ms);
            if(loading==null) { ACTIVE.put(player,this); begin(); }
            if(!loading.isDone()) return TaskState.RUNNING;
            var prepared=loading.getNow(null);
            if(prepared.draft==null) {
                result=TaskResult.ok("Workspace index",new Bridge.Report(0,0,0,-1,0,"",studio.relative(studio.root),prepared.listing));
                return finish(player,TaskState.SUCCESS);
            }
            if(draft==null) {
                draft=prepared.draft;
                options=prepared.options;
                if(!Bridge.availableGrids().contains(draft.spec().grid())) throw new IllegalArgumentException("Grid unavailable");
                for(var id:prepared.materials) Site.material(id);
                if(order.mode.equals("stage")||order.mode.equals("inspect")) return success(player,-1);
                if(!preview && draft.plan().cells().isEmpty()) throw new IllegalArgumentException("Empty design");
                if(undo) {
                    history=HISTORY.get(player);
                    if(history==null || !history.id.equals(draft.id())||!owner.equals(history.owner)||
                        !studio.dimension.equals(history.dimension)||history.changes.isEmpty())
                        throw new IllegalArgumentException("No matching undo history");
                    changes.addAll(history.changes);
                    scanned=draft.plan().cells().size();
                } else if(!preview) history=new History(draft.id(),owner,studio.dimension,new ArrayDeque<>());
                phase="checking";
            }
            if(order.mode.equals("project")) {
                var viewer=player.resolveOwnerPlayer();
                if(viewer==null||viewer.serverLevel()!=level) throw new IllegalStateException("Owner not in this dimension");
                int end=Math.min(scanned+32,prepared.markers.size());
                while(scanned<end) {
                    var point=prepared.markers.get(scanned++);
                    level.sendParticles(viewer,net.minecraft.core.particles.ParticleTypes.END_ROD,false,
                        point.x(),point.y(),point.z(),1,0,0,0,0);
                }
                return scanned==prepared.markers.size()?success(player,-1):TaskState.RUNNING;
            }
            long deadline=System.nanoTime()+options.micros()*1000L;
            var cells=draft.plan().cells();
            for(int steps=0;scanned<cells.size()||!clipping.isEmpty();steps++) {
                if(steps>0 && (steps>=64 || System.nanoTime()>=deadline)) return TaskState.RUNNING;
                if(!clipping.isEmpty() && (clipping.peek().isDone()||scanned>=cells.size()||clipping.size()>=16)) {
                    if(!clipping.peek().isDone()) return TaskState.RUNNING;
                    var clipped=clipping.removeFirst().getNow(null);
                    if(clipped!=null) changes.add(clipped);
                    continue;
                }
                var cell=cells.get(scanned++);
                BlockPos pos=new BlockPos(cell.x(),cell.y(),cell.z());
                var before=Site.read(level,pos);
                if(preview) { if(before!=Volumes.Snapshot.AIR) blocked++; continue; }
                if(before==null || (order.mode.equals("keep") && before!=Volumes.Snapshot.AIR))
                    throw new IllegalStateException("Unavailable "+pos);
                boolean command=order.mode.equals("keep")||order.mode.equals("resume");
                if(before==Volumes.Snapshot.AIR) {
                    var change=new Site.Change(cell,before,command);
                    if(clipping.isEmpty()) changes.add(change);
                    else clipping.addLast(CompletableFuture.completedFuture(change));
                }
                else {
                    if((stored+=before.tiles().size())>262144) throw new IllegalArgumentException("Too many existing tiles");
                    String mode=order.mode;
                    clipping.addLast(Workers.async(()->{
                        var out=Volumes.resolve(cell,before,mode);
                        return out==null?null:new Site.Change(out,before,false);
                    }));
                }
            }
            if(preview) return success(player,blocked);
            int budget=options.allowance(changes.size(),ms);
            phase="permissions";
            for(int n=0;authorized<changes.size();n++) {
                if(n>0&&(n>=16||System.nanoTime()>=deadline)) return TaskState.RUNNING;
                var change=changes.get(authorized);
                verify(change);
                for(var permit:gate.permitAll(Site.actions(player,change,undo))) {
                    switch(permit.state()) {
                        case REFUSED -> throw new IllegalStateException(permit.refusal());
                        case WAITING -> { return TaskState.RUNNING; }
                        case ALLOWED -> {}
                    }
                }
                authorized++;
            }
            phase="placing";
            if(options.single()) for(var change:changes) verify(change);
            for(int n=0;placed<changes.size()&&n<budget;n++) {
                if(!options.single()&&n>0&&System.nanoTime()>=deadline) break;
                var c=changes.get(placed);
                verify(c);
                Site.apply(player,c,undo);
                placed++;
                if(undo) history.changes.removeFirst();
                else {
                    var after=Site.read(level,c.pos());
                    if(after==null||after==Volumes.Snapshot.AIR) throw new IllegalStateException("Readback failed at "+c.pos());
                    history.changes.addFirst(new Site.Change(c.cell(),after,c.command()));
                    HISTORY.put(player,history);
                }
            }
            return placed==changes.size()?success(player,0):TaskState.RUNNING;
        } catch(Exception ex) {
            Throwable why=ex;
            while(why instanceof CompletionException && why.getCause()!=null) why=why.getCause();
            String message=why instanceof java.io.IOException ? "Workspace I/O failed. Check draft ID, permissions and configuration."
                : why instanceof IllegalArgumentException || why instanceof IllegalStateException ? why.getMessage() : why.getClass().getSimpleName();
            result=TaskResult.fail("LittleTiles "+phase+" after "+placed+" changes: "+message);
            return finish(player,TaskState.FAILED);
        }
    }
    private void verify(Site.Change c) {
        if(!c.before().equals(Site.read(level,c.pos()))) throw new IllegalStateException("World changed at "+c.pos());
    }
    private TaskState success(NumenPlayer p,int blocked) {
        var model=draft.plan();
        var s=draft.spec();
        var report=new Bridge.Report(model.cells().size(),model.voxels(),model.boxes(),blocked,placed,draft.id(),
            studio.relative(draft.dir()),"origin="+s.ox()+","+s.oy()+","+s.oz()+" size="+s.sx()+"x"+s.sy()+"x"+s.sz()+
            " grid="+s.grid()+" mode="+(options.single()?"single":"batched")+"\n"+draft.summary());
        result=TaskResult.ok("LittleTiles "+order.mode+" "+draft.id()+" changed="+placed,report);
        return finish(p,TaskState.SUCCESS);
    }
    private TaskState finish(NumenPlayer player,TaskState state) {
        ACTIVE.remove(player,this);
        if(batch!=null) batch.cancel();
        return state;
    }
    public void stop(NumenPlayer p,StopReason why) {
        if(why!=StopReason.PREEMPTED) { cancelled=true; finish(p,TaskState.CANCELLED); }
    }
    public TaskResult result(TaskState terminal) { return result; }
    public String name() { return "LittleTiles "+order.mode; }
}
