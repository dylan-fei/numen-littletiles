package bridge;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.mc.Echo;
import com.dwinovo.numen.api.permission.Action;
import com.dwinovo.numen.api.permission.GatedAct;
import com.dwinovo.numen.plugins.minecraft.tools.command.CommandApi;
import java.util.*;
import java.util.concurrent.*;

/** Only explicit revision operations reach this path. Every actual write has a fresh permission check. */
final class RevisionRun {
    private record Batch(List<Delta.Edit> edits,List<String> commands) {}
    private record Page(List<Delta.Edit> edits,List<String> remaining,long total) {}
    private final Studio studio;
    private final Journal journal;
    private final ProjectFiles projects;
    private final String op;
    private final boolean undo;
    private final java.util.function.BooleanSupplier cancelled;
    private Journal.Entry entry;
    private CompletableFuture<Page> loading;
    private Page page;
    private CompletableFuture<Batch> pending;
    private Batch batch;
    private CompletableFuture<Boolean> flushing;
    private int cursor,offset;
    private int[] liveGrids;
    private long nextCheckpoint=256;
    long changed;
    String details;
    RevisionRun(Studio s,Scene.Change request,java.util.function.BooleanSupplier cancelled) {
        this.cancelled=cancelled;
        studio=s;
        op=request.operation();
        undo=op.equals("undo");
        journal=new Journal(s);
        projects=new ProjectFiles(s);
        loading=Workers.async(()->Studio.io(()->open(request)));
    }
    private Page open(Scene.Change request) throws Exception {
        if(op.equals("update")||op.equals("diff")) {
            boolean project=request.from().startsWith("p-");
            if(project!=request.to().startsWith("p-")) throw new IllegalArgumentException("Use two drafts or two project handles");
            entry=project?new Journal.Entry(request.from().substring(2),request.to().substring(2),true)
                :new Journal.Entry(Design.resolve(studio,request.from()),Design.resolve(studio,request.to()),false);
        } else {
            entry=journal.peek(!undo);
            if(!entry.to().equals(request.to())) throw new IllegalArgumentException("Wrong history ID. Check scene.history()");
        }
        if(entry.project() && entry.from().isEmpty()) {
            var index=projects.open(entry.to());
            var first=projects.preflight(index);
            var rest=studio.limits.options.single()?List.<String>of():index.ids().subList(1,index.ids().size());
            return projectPage(first,rest,index.blocks());
        }
        List<Delta.Edit> diff;
        if(entry.project()) {
            var a=projects.open(entry.from());
            var b=projects.open(entry.to());
            var result=projects.diff(undo?b:a,undo?a:b,op.equals("diff"),cancelled);
            if(op.equals("diff")) details=result.summary();
            diff=result.edits();
        } else {
            List<Plan.Cell> old=entry.from().isEmpty()?List.of():studio.load(entry.from()).plan().cells();
            var current=studio.load(entry.to()).plan().cells();
            diff=undo?Delta.between(current,old):Delta.between(old,current);
            if(op.equals("diff")) details=Delta.summary(diff);
        }
        if(!op.equals("diff")) for(var e:diff) if(e.before()!=null&&e.after()!=null&&e.before().grid()!=e.after().grid())
            throw new IllegalArgumentException("Use matching grids in the source and replacement");
        return new Page(diff,List.of(),diff.size());
    }
    private Page projectPage(Studio.Draft d,List<String> rest,long total) {
        var cells=d.plan().cells();
        return new Page(undo?Delta.between(cells,List.of()):Delta.between(List.of(),cells),rest,total);
    }
    private Batch prepare(List<Delta.Edit> edits) {
        List<String> commands=new ArrayList<>(edits.size());
        for(var e:edits) {
            String cmd=e.command(liveGrids[commands.size()]);
            if(e.after()!=null) e.after().discardCommand();
            if(cmd.length()>30000) throw new IllegalArgumentException("Command exceeds supported length");
            commands.add(cmd);
        }
        return new Batch(edits,commands);
    }
    private void verify(NumenPlayer p,Delta.Edit edit,int slot) {
        var actual=Site.read(p.serverLevel(),edit.position(),studio.limits);
        if(!Delta.matches(edit.before(),actual) || liveGrids[slot]!=0 && actual.grid()!=liveGrids[slot])
            throw new IllegalStateException("World changed at "+edit.position()+". No further writes.");
    }
    private Action authorize(NumenPlayer p,Delta.Edit e,String command,int slot) {
        verify(p,e,slot);
        if(e.after()!=null) {
            if(!Bridge.availableGrids().contains(e.after().grid())) throw new IllegalArgumentException("Grid unavailable");
            for(var material:e.after().parts().keySet()) Site.material(material);
        }
        var dispatcher=p.serverLevel().getServer().getCommands().getDispatcher();
        var error=CommandApi.problem(dispatcher,command,p.createCommandSourceStack());
        if(error!=null) throw new IllegalStateException(error);
        return Action.command(command,dispatcher.getRoot());
    }
    private static boolean allowed(GatedAct gate,List<Action> actions) {
        boolean waiting=false;
        for(var permit:gate.permitAll(actions)) switch(permit.state()) {
            case REFUSED -> throw new IllegalStateException(permit.refusal());
            case WAITING -> waiting=true;
            case ALLOWED -> {}
        }
        return !waiting;
    }
    private void execute(NumenPlayer p,Delta.Edit e,String command) {
        verify(p,e,offset);
        var response=Echo.asHer(p,command);
        if(!response.succeeded() || !Delta.matches(e.after(),Site.read(p.serverLevel(),e.position(),studio.limits)))
            throw new IllegalStateException("Write or readback failed at "+e.position());
        changed++;
    }
    boolean tick(NumenPlayer p,GatedAct gate,double ms) {
        if(flushing!=null) {
            if(!flushing.isDone()) return false;
            boolean finished=flushing.getNow(false);
            flushing=null;
            if(finished) return true;
        }
        if(page==null) {
            if(!loading.isDone()) return false;
            page=loading.getNow(null);
            if(op.equals("diff")) return true;
            cursor=0;
        }
        var options=studio.limits.options;
        if(cursor<page.edits.size()) {
            int budget=options.allowance(page.edits.size(),ms);
            if(pending==null) {
                int end=Math.min(page.edits.size(),cursor+(options.single()?budget:studio.limits.commandWindow));
                var chunk=page.edits.subList(cursor,end);
                liveGrids=new int[chunk.size()];
                for(int i=0;i<chunk.size();i++) {
                    var e=chunk.get(i);
                    if(e.before()==null||e.after()==null) continue;
                    var current=Site.read(p.serverLevel(),e.position(),studio.limits);
                    if(!Delta.matches(e.before(),current)) throw new IllegalStateException("World changed at "+e.position());
                    liveGrids[i]=current.grid();
                }
                pending=Workers.async(()->prepare(chunk));
                offset=0;
            }
            if(!pending.isDone()) return false;
            batch=pending.getNow(null);
            if(options.single()) {
                var actions=new ArrayList<Action>();
                for(int i=0;i<batch.edits.size();i++) actions.add(authorize(p,batch.edits.get(i),batch.commands.get(i),i));
                if(!allowed(gate,actions)) return false;
            }
            long deadline=System.nanoTime()+options.micros()*1000L;
            for(int n=0;offset<batch.edits.size()&&n<budget;n++) {
                if(n>0&&!options.single()&&System.nanoTime()>=deadline) break;
                var e=batch.edits.get(offset);
                String cmd=batch.commands.get(offset);
                if(!options.single()&&!allowed(gate,List.of(authorize(p,e,cmd,offset)))) return false;
                execute(p,e,cmd);
                offset++; cursor++;
            }
            if(offset==batch.edits.size()) { pending=null; batch=null; }
            if(cursor<page.edits.size()) {
                if(changed>=nextCheckpoint) {
                    long completed=changed,total=page.total;
                    nextCheckpoint=completed+256;
                    flushing=Workers.async(()->Studio.io(()->{ journal.checkpoint(entry.to(),op,completed,total); return false; }));
                }
                return false;
            }
        }
        if(!page.remaining.isEmpty()) {
            var ids=page.remaining;
            long total=page.total;
            page=null;
            loading=Workers.async(()->Studio.io(()->projectPage(projects.parts.load(ids.getFirst()),ids.subList(1,ids.size()),total)));
            return false;
        }
        details=op+" "+entry.to()+" changed="+changed;
        flushing=Workers.async(()->Studio.io(()->{
            if(op.equals("update")) { if(changed>0) journal.push(entry); }
            else journal.advance(!undo,entry);
            journal.checkpoint(entry.to(),op,changed,page.total);
            return true;
        }));
        return false;
    }
}
