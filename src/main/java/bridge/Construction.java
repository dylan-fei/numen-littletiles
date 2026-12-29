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
        final boolean project,streamHandle;
        final CompletableFuture<Limits> settings;
        Order(ServerCall call,String mode,Plan.Spec spec,String id) {
            this(call,mode,spec,id,null);
        }
        Order(ServerCall call,Model.Op op) {
            this(call,"model",null,"",op);
        }
        Order(ServerCall call,Object edit) {
            this(call,"stage",null,"",edit);
        }
        private Order(ServerCall call,String mode,Plan.Spec spec,String id,Object edit) {
            super(call,NO_DEADLINE);
            settings=Bridge.skill.deliver(call);
            this.edit=edit;
            streamHandle=mode.startsWith("stream_");
            project=streamHandle||mode.startsWith("project_");
            this.mode=streamHandle?mode.substring(7):project?mode.substring(8):mode; this.id=id; this.spec=spec;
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
    private Studio studio;
    private Limits limits;
    private final String dimension;
    private final GatedAct gate;
    private final boolean undo,preview;
    private final List<Site.Change> changes=new ArrayList<>();
    private RevisionRun revision;
    private CompletableFuture<Boolean> receipt;
    private long checkpointAt=256;
    private Resources reservation;
    private Resources.Commands commands=new Resources.Commands();
    private volatile Workers.Batch batch;
    private CompletableFuture<ModelJobs.Result> modelJob;
    private ProjectFiles projects;
    private ProjectFiles.Builder builder;
    private CompletableFuture<ProjectFiles.Index> opening;
    private ProjectFiles.Index index;
    private int part;
    private long previous;
    private CompletableFuture<Prepared> loading;
    private final Deque<CompletableFuture<Site.Change>> clipping=new ArrayDeque<>();
    private Studio.Draft draft;
    private final Set<String> verifiedMaterials=new HashSet<>();
    private Studio.Options options;
    private List<Integer> gridsAtStart;
    private History history;
    private int scanned,authorized,placed,blocked,stored;
    private String phase="queued";
    private volatile boolean paused;
    private volatile boolean cancelled;
    private TaskResult result;

    Construction(NumenPlayer player,Order order) {
        this.order=order;
        owner=player.getOwnerUuid();
        level=player.serverLevel();
        dimension=Studio.hash(level.getServer().getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize().toString())+
            "|"+level.dimension().location();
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
        if(job.builder!=null) {
            if(job.cancelled) job.builder.cancel(); else job.builder.pause(job.paused);
        }
        return (job.paused?"paused ":"")+job.phase+" sampled="+(job.batch==null?0:job.batch.completed.get())+
            " parts="+(job.builder!=null?job.builder.finished:job.part)+
            " scanned="+job.scanned+" authorized="+job.authorized+" placed="+(job.previous+job.placed)+
            " workers="+Workers.parallelism()+" id="+(job.draft==null?job.order.id:job.draft.id());
    }

    private void begin() {
        if(order.edit instanceof NativePaths.Input path) {
            if(!limits.grids(Bridge.availableGrids()).contains(path.grid()))
                throw new IllegalArgumentException("Grid unavailable. Check formula.grids()");
            Site.material(NativePaths.material(path));
        }
        if(order.edit instanceof Model.Op job) {
            phase="model "+job.getClass().getSimpleName();
            modelJob=ModelJobs.run(studio,job,Bridge.availableGrids(),()->cancelled,b->{
                batch=b;b.paused=paused;
                if(cancelled)b.cancel();
            });
            return;
        }
        phase="loading";
        if(order.project) projects=new ProjectFiles(studio);
        if(order.mode.equals("list")) {
            loading=Workers.async(()->Studio.io(()->new Prepared(null,null,order.project?projects.list():studio.workspaceList(),List.of(),List.of())));
            return;
        }
        if(order.project) {
            if(order.mode.equals("stage")||order.mode.equals("assemble")) {
                builder=projects.new Builder(reservation.width);
                phase="rendering";
                opening=order.mode.equals("stage")?builder.stage(order.spec):builder.assemble(order.id);
            } else opening=Workers.async(()->Studio.io(()->projects.open(order.id)));
            return;
        }
        CompletableFuture<Studio.Draft> ready;
        if(order.edit instanceof Scene.History) {
            loading=Workers.async(()->Studio.io(()->new Prepared(null,null,new Journal(studio).report(),List.of(),List.of())));
            return;
        }
        if(order.edit instanceof Scene.Change change) {
            phase=change.operation();
            revision=new RevisionRun(studio,change,()->cancelled);
            return;
        }
        if(order.edit instanceof Scene.Camera a) {
            loading=Workers.async(()->Studio.io(()->new Prepared(null,null,Preview.camera(studio,a),List.of(),List.of())));
            return;
        }
        if(order.edit instanceof Scene.Audit a) {
            loading=Workers.async(()->Studio.io(()->{
                var d=studio.load(Design.resolve(studio,a.id()));
                return new Prepared(null,null,Quality.audit(d.spec(),d.plan()),List.of(),List.of());
            }));
            return;
        }
        if(order.edit instanceof Scene.Patch a) {
            if(a.id().startsWith("p-")) {
                projects=new ProjectFiles(studio);
                builder=projects.new Builder(1);
                opening=builder.patch(a);
            } else prepare(Region.patch(studio,a,()->cancelled));
            return;
        }
        if(order.edit instanceof Scene.Output a) {
            loading=Workers.async(()->Studio.io(()->new Prepared(null,null,Export.obj(studio,a.id().startsWith("p-")?a.id():Design.resolve(studio,a.id())),List.of(),List.of())));
            return;
        }
        if(order.edit instanceof Scene.Find a) {
            loading=Workers.async(()->Studio.io(()->new Prepared(null,null,DeepEdit.query(studio,a.id(),a.query(),a.limit()),List.of(),List.of())));
            return;
        }
        if(order.edit instanceof Scene.Revise a) {
            prepare(DeepEdit.revise(studio,a.id(),a.path(),a.replacement(),()->cancelled));
            return;
        }
        if(order.edit instanceof Design.Bind || order.edit instanceof Design.Catalog ||
            order.edit instanceof Design.Tree || order.edit instanceof Design.View) {
            loading=Workers.async(()->Studio.io(()->new Prepared(null,null,Design.information(studio,order.edit),List.of(),List.of())));
            return;
        }
        if(order.edit!=null) {
            phase="editing";
            ready=Workers.async(()->Studio.io(()->{
                if(order.edit instanceof NativePaths.Input path) return NativePaths.generate(path,limits,()->cancelled);
                if(order.edit instanceof Workspace.Edit e) return Models.combine(studio.load(e.first()),studio.load(e.second()),e.operation(),()->cancelled,limits);
                if(order.edit instanceof Workspace.Transform t) return Models.move(studio.load(t.id()),t.x(),t.y(),t.z(),t.operation(),()->cancelled,limits);
                if(order.edit instanceof Scene.Mesh m) return MeshIO.read(studio,m.file(),m.x(),m.y(),m.z(),m.span(),m.grid(),m.material(),()->cancelled);
                if(order.edit instanceof Workspace.Import b) return Blueprint.read(studio.root.resolve("imports"),b.file(),b.x(),b.y(),b.z(),()->cancelled,limits);
                return Design.edit(studio,order.edit,()->cancelled);
            })).thenCompose(design->studio.save(design.spec(),design.plan()));
        } else if(preview||order.mode.equals("stage")) {
            phase="sampling";
            batch=new Workers.Batch(order.spec,order.spec,limits);
            ready=batch.future.thenCompose(plan->{
                if(batch.cancelled.get()) throw new CancellationException();
                return studio.save(order.spec,plan);
            });
        } else {
            ready=Workers.async(()->Studio.io(()->order.spec==null?studio.load(order.id):studio.lookup(order.spec)));
        }
        prepare(ready);
    }
    private void prepare(CompletableFuture<Studio.Draft> ready) {
        loading=ready.thenCompose(d->Workers.async(()->Studio.io(()->{
            var names=new LinkedHashSet<String>();
            for(var cell:d.plan().cells()) names.addAll(cell.parts().keySet());
            return new Prepared(d,limits.options,"",List.copyOf(names),
                order.mode.equals("project")?Preview.markers(d.plan()):List.of());
        })));
    }

    @Override public TaskState tick(NumenPlayer player) {
        try {
            if(cancelled) { result=TaskResult.cancelled("Stopped after "+(placed+previous)+" changes"); return finish(player,TaskState.CANCELLED); }
            if(level!=player.serverLevel()||!owner.equals(player.getOwnerUuid())||!player.isAlive())
                throw new IllegalStateException("Owner, body or dimension changed");
            if(paused) return TaskState.RUNNING;
            double ms=level.getServer().getAverageTickTimeNanos()/1_000_000.0;
            Workers.tickTime(ms);
            if(studio==null) {
                ACTIVE.put(player,this);
                if(!order.settings.isDone()) return TaskState.RUNNING;
                limits=order.settings.getNow(null);
                if(!order.mode.equals("list")&&!(order.edit instanceof Scene.History)) {
                    int plans=order.edit instanceof Model.Convert||order.edit instanceof Model.Compare||order.edit instanceof Model.Import?2:
                        order.edit instanceof Scene.Revise||order.edit instanceof Workspace.Edit||order.edit instanceof Design.Nodes||order.edit instanceof Design.Revision?3:
                        order.edit instanceof Scene.Change||order.edit instanceof Scene.Patch||order.edit instanceof Workspace.Transform||order.edit instanceof Design.Copies?2:1;
                    reservation=Resources.reserve(player.getUUID(),limits,order.spec!=null&&order.mode.equals("stage"),plans);
                    if(reservation==null) {
                        if(order.mode.equals("inspect")||preview||order.edit instanceof Scene.Audit||order.edit instanceof Scene.Find||order.edit instanceof Design.View||order.edit instanceof Design.Bind||order.edit instanceof Design.Catalog||order.edit instanceof Design.Tree)
                            throw new IllegalStateException("Geometry budget busy. Retry after the current task.");
                        phase="waiting for memory";
                        return TaskState.RUNNING;
                    }
                }
                studio=new Studio(FMLPaths.GAMEDIR.get(),owner,player.getUUID(),dimension,limits);
                if(order.spec!=null && !limits.grids(Bridge.availableGrids()).contains(order.spec.grid()))
                    throw new IllegalArgumentException("Grid unavailable. Check formula.limits()");
                begin();
            }
            if(modelJob!=null) {
                if(!modelJob.isDone())return TaskState.RUNNING;
                var completed=modelJob.join();
                for(var id:completed.materials())Site.material(id);
                var report=completed.report();
                result=TaskResult.ok("LittleTiles model "+report.id()+" changed=0",report);
                return finish(player,TaskState.SUCCESS);
            }
            if(revision!=null) {
                boolean complete=revision.tick(player,gate,ms);
                previous=revision.changed;
                if(!complete) return TaskState.RUNNING;
                if(revision.changed>0) HISTORY.remove(player);
                var report=new Bridge.Report(0,0,0,-1,revision.changed,order.id,studio.relative(studio.root),revision.details);
                result=TaskResult.ok(revision.details,report);
                return finish(player,TaskState.SUCCESS);
            }
            if(receipt!=null) {
                if(!receipt.isDone()) return TaskState.RUNNING;
                boolean complete=receipt.getNow(false);
                receipt=null;
                if(complete) return order.project?projectSuccess(player):success(player,0);
            }
            if(opening!=null) {
                if(!opening.isDone()) return TaskState.RUNNING;
                index=opening.getNow(null);
                opening=null;
                if(order.mode.equals("texture")) {
                    var viewer=player.resolveOwnerPlayer();
                    if(viewer==null||viewer.serverLevel()!=level) throw new IllegalStateException("Owner not in this dimension");
                    var message=Projection.start(viewer,null,projects,index);
                    result=TaskResult.ok(message,index.report(studio,0));
                    return finish(player,TaskState.SUCCESS);
                }
                if(builder!=null || order.mode.equals("inspect")) {
                    if(builder!=null) for(var id:builder.materials) Site.material(id);
                    return projectSuccess(player);
                }
                phase="validating parts";
                prepare(Workers.async(()->Studio.io(()->projects.preflight(index))));
            }
            if(!loading.isDone()) return TaskState.RUNNING;
            Prepared prepared;
            try { prepared=loading.getNow(null); }
            catch(CompletionException ex) {
                Throwable root=ex;
                while(root instanceof CompletionException && root.getCause()!=null) root=root.getCause();
                if(!(root instanceof Limits.PartitionFull) || order.project || order.spec==null ||
                    !order.mode.equals("stage") || builder!=null) throw ex;
                // The caller sees a single workspace handle. The retry keeps the original model center.
                if(batch!=null) batch.cancel();
                batch=null; loading=null;
                projects=new ProjectFiles(studio);
                builder=projects.new Builder(reservation.width);
                phase="streaming oversized draft";
                opening=builder.stage(order.spec);
                return TaskState.RUNNING;
            }
            if(prepared.draft==null) {
                result=TaskResult.ok("Workspace index",new Bridge.Report(0,0,0,-1,0,"",studio.relative(studio.root),prepared.listing));
                return finish(player,TaskState.SUCCESS);
            }
            if(draft==null) {
                draft=prepared.draft;
                options=prepared.options;
                gridsAtStart=limits.grids(Bridge.availableGrids());
                if(!gridsAtStart.contains(draft.spec().grid())) throw new IllegalArgumentException("Grid unavailable");
                for(var id:prepared.materials) if(verifiedMaterials.add(id)) Site.material(id);
                if(order.mode.equals("stage")||order.mode.equals("inspect")) return success(player,-1);
                if(!preview && draft.plan().cells().isEmpty()) throw new IllegalArgumentException("Empty design");
                if(undo) {
                    history=HISTORY.get(player);
                    if(history==null || !history.id.equals(draft.id())) {
                        revision=new RevisionRun(studio,new Scene.Change("undo","",draft.id()),()->cancelled);
                        return TaskState.RUNNING;
                    }
                    if(history==null || !history.id.equals(draft.id())||!owner.equals(history.owner)||
                        !studio.dimension.equals(history.dimension)||history.changes.isEmpty())
                        throw new IllegalArgumentException("No matching undo history");
                    changes.addAll(history.changes);
                    scanned=draft.plan().cells().size();
                } else if(!preview) history=new History(draft.id(),owner,studio.dimension,new ArrayDeque<>());
                phase="checking";
            }
            if(order.mode.equals("texture")) {
                var viewer=player.resolveOwnerPlayer();
                if(viewer==null||viewer.serverLevel()!=level) throw new IllegalStateException("Owner not in this dimension");
                var model=draft.plan();
                String message=Projection.start(viewer,model,null,null);
                var report=new Bridge.Report(model.cells().size(),model.voxels(),model.boxes(),-1,0,draft.id(),
                    studio.relative(draft.dir()),message);
                result=TaskResult.ok(message,report);
                return finish(player,TaskState.SUCCESS);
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
                if(steps>0 && (steps>=256 || System.nanoTime()>=deadline)) return TaskState.RUNNING;
                if(!clipping.isEmpty() && (clipping.peek().isDone()||scanned>=cells.size()||clipping.size()>=16)) {
                    if(!clipping.peek().isDone()) return TaskState.RUNNING;
                    var clipped=clipping.removeFirst().getNow(null);
                    if(clipped!=null) changes.add(clipped);
                    continue;
                }
                var cell=cells.get(scanned++);
                BlockPos pos=new BlockPos(cell.x(),cell.y(),cell.z());
                var before=Site.read(level,pos,limits);
                if(preview) { if(before!=Volumes.Snapshot.AIR) blocked++; continue; }
                if(!gridsAtStart.contains(cell.grid())) throw new IllegalArgumentException("Cell grid unavailable");
                if(before==null || (order.mode.equals("keep") && before!=Volumes.Snapshot.AIR))
                    throw new IllegalStateException("Unavailable "+pos);
                boolean command=order.mode.equals("keep")||order.mode.equals("resume");
                if(command && cell.commandLength()>30000) throw new IllegalArgumentException("Long command. Use native append.");
                if(before==Volumes.Snapshot.AIR) {
                    var change=new Site.Change(cell,before,command);
                    if(clipping.isEmpty()) changes.add(change);
                    else clipping.addLast(CompletableFuture.completedFuture(change));
                }
                else {
                    if((stored+=before.tiles().size())>limits.boxes) throw new IllegalArgumentException("Too many existing tiles");
                    String mode=order.mode;
                    clipping.addLast(Workers.async(()->{
                        var out=Volumes.resolve(cell,before,mode,limits);
                        return out==null?null:new Site.Change(out,before,false);
                    }));
                }
            }
            if(preview) return success(player,blocked);
            int budget=options.allowance(changes.size(),ms);
            if(!options.single()) budget=Math.min(budget,limits.commandWindow);
            int count=Math.min(budget,changes.size()-placed);
            if(count>0&&!undo&&changes.get(placed).command()) {
                phase="preparing commands";
                if(!commands.ready(changes,placed,count,limits.commandWindow)) return TaskState.RUNNING;
            }
            // Keep the same consent scope and action list across a WAITING response.
            // Single mode must authorize the entire operation before the first write.
            phase="permissions";
            if(options.single() && count>0) {
                var actions=new ArrayList<com.dwinovo.numen.api.permission.Action>();
                for(var c:changes) { verify(c); actions.addAll(Site.actions(player,c,undo)); }
                if(!allowed(actions)) return TaskState.RUNNING;
                authorized=changes.size();
            }
            for(int n=0;placed<changes.size()&&n<budget;n++) {
                if(!options.single()&&n>0&&System.nanoTime()>=deadline) break;
                var c=changes.get(placed);
                verify(c);
                if(!options.single()) {
                    phase="permissions";
                    if(!allowed(Site.actions(player,c,undo))) return TaskState.RUNNING;
                    authorized=placed+1;
                }
                phase="placing";
                Site.apply(player,c,undo);
                c.cell().discardCommand();
                placed++;
                if(order.mode.equals("keep")) {
                    if(!Delta.matches(c.cell(),Site.read(level,c.pos(),limits)))
                        throw new IllegalStateException("Readback mismatch at "+c.pos());
                    HISTORY.remove(player);
                } else if(order.project) HISTORY.remove(player);
                else if(undo) history.changes.removeFirst();
                else {
                    var after=Site.read(level,c.pos(),limits);
                    if(after==null||after==Volumes.Snapshot.AIR) throw new IllegalStateException("Readback failed at "+c.pos());
                    history.changes.addFirst(new Site.Change(c.cell(),after,c.command()));
                    HISTORY.put(player,history);
                }
            }
            if(placed!=changes.size()) {
                if(order.mode.equals("keep")&&previous+placed>=checkpointAt) checkpoint(false);
                return TaskState.RUNNING;
            }
            if(!order.project) {
                if(order.mode.equals("keep")&&placed>0) { checkpoint(true); return TaskState.RUNNING; }
                return success(player,0);
            }
            previous+=placed;
            placed=0;
            if(options.single()||++part==index.ids().size()) {
                if(order.mode.equals("keep")&&previous>0) { checkpoint(true); return TaskState.RUNNING; }
                return projectSuccess(player);
            }
            changes.clear();
            commands=new Resources.Commands();
            scanned=authorized=stored=0;
            draft=null;
            String id=index.ids().get(part);
            prepare(Workers.async(()->Studio.io(()->projects.parts.load(id))));
            return TaskState.RUNNING;
        } catch(Exception ex) {
            Throwable why=ex;
            while(why instanceof CompletionException && why.getCause()!=null) why=why.getCause();
            if(revision!=null) previous=revision.changed;
            String message=why instanceof java.io.IOException ? "Workspace I/O failed. Check draft ID, permissions and configuration."
                : why instanceof IllegalArgumentException || why instanceof IllegalStateException ? why.getMessage() : why.getClass().getSimpleName();
            result=TaskResult.fail("LittleTiles "+phase+" after "+(placed+previous)+" changes: "+message);
            return finish(player,TaskState.FAILED);
        }
    }
    private void checkpoint(boolean complete) {
        long done=previous+placed;
        checkpointAt=done+256;
        long total=order.project?index.blocks():draft.plan().cells().size();
        String id=order.project?index.id():draft.id();
        receipt=Workers.async(()->Studio.io(()->{
            var journal=new Journal(studio);
            if(complete) journal.push(new Journal.Entry("",id,order.project));
            journal.checkpoint(id,"keep",done,total);
            return complete;
        }));
    }
    private TaskState projectSuccess(NumenPlayer p) {
        var report=index.report(studio,previous);
        if(!order.project||order.streamHandle) report=new Bridge.Report(report.blocks(),report.voxels(),report.boxes(),-1,previous,
            "p-"+report.id(),report.folder(),"Streamed workspace. Use workspace.inspect or workspace.commit. "+report.details());
        result=TaskResult.ok("LittleTiles project "+index.id()+" changed="+previous,report);
        return finish(p,TaskState.SUCCESS);
    }
    private boolean allowed(List<com.dwinovo.numen.api.permission.Action> actions) {
        boolean waiting=false;
        for(var permit:gate.permitAll(actions)) {
            switch(permit.state()) {
                case REFUSED -> throw new IllegalStateException(permit.refusal());
                case WAITING -> waiting=true;
                case ALLOWED -> {}
            }
        }
        return !waiting;
    }
    private void verify(Site.Change c) {
        if(!c.before().equals(Site.read(level,c.pos(),limits))) throw new IllegalStateException("World changed at "+c.pos());
    }
    private TaskState success(NumenPlayer p,int blocked) {
        var model=draft.plan();
        var s=draft.spec();
        var report=new Bridge.Report(model.cells().size(),model.voxels(),model.boxes(),blocked,placed,draft.id(),
            studio.relative(draft.dir()),"origin="+s.ox()+","+s.oy()+","+s.oz()+" size="+s.sx()+"x"+s.sy()+"x"+s.sz()+
            " grid="+s.grid()+" mode="+(options.single()?"single":"batched")+Bridge.summary(order.mode,draft));
        result=TaskResult.ok("LittleTiles "+order.mode+" "+draft.id()+" changed="+placed,report);
        return finish(p,TaskState.SUCCESS);
    }
    private TaskState finish(NumenPlayer player,TaskState state) {
        ACTIVE.remove(player,this);
        if(reservation!=null) {
            var held=reservation;
            if(modelJob!=null&&!modelJob.isDone()) modelJob.whenComplete((value,error)->held.close());
            else held.close();
        }
        if(batch!=null) batch.cancel();
        if(builder!=null) builder.cancel();
        return state;
    }
    public void stop(NumenPlayer p,StopReason why) {
        if(why!=StopReason.PREEMPTED) { cancelled=true; finish(p,TaskState.CANCELLED); }
    }
    public TaskResult result(TaskState terminal) { return result; }
    public String name() { return "LittleTiles "+order.mode; }
}
