package bridge;

import java.util.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;

/** Sample a replacement in the original coordinate system. Never regenerate unaffected rules. */
final class Region {
    private static boolean inside(Plan.Spec r,Plan.Cell c) {
        return c.x()>=r.ox() && c.x()<r.ox()+r.sx() && c.y()>=r.oy() && c.y()<r.oy()+r.sy() &&
            c.z()>=r.oz() && c.z()<r.oz()+r.sz();
    }
    static Plan.Spec bounds(Plan.Spec s, Scene.Patch a,Limits limits) {
        var r=new Plan.Spec(a.x(),a.y(),a.z(),a.width(),a.height(),a.depth(),s.grid(),a.rules());
        r.check(limits);
        if(a.x()<s.ox() || a.y()<s.oy() || a.z()<s.oz() ||
            a.x()+a.width()>s.ox()+s.sx() || a.y()+a.height()>s.oy()+s.sy() || a.z()+a.depth()>s.oz()+s.sz())
            throw new IllegalArgumentException("Patch must lie inside the original bounds");
        return r;
    }
    static Plan merge(Plan.Spec s,Plan.Spec r,Plan before,Plan changed,Limits limits,BooleanSupplier cancelled) {
        var old=before.cells(); var fresh=changed.cells();
        var result=new ArrayList<Plan.Cell>(Math.max(old.size(),fresh.size()));
        Set<String> ids=new HashSet<>();
        int i=0,j=0,boxes=0;
        long voxels=0,cost=0;
        while(i<old.size()||j<fresh.size()) {
            if(cancelled.getAsBoolean()) throw new CancellationException();
            if(i<old.size() && inside(r,old.get(i))) { i++; continue; }
            var cell=(i==old.size()||j<fresh.size()&&Plan.index(s,fresh.get(j))<Plan.index(s,old.get(i)))?
                fresh.get(j++):old.get(i++);
            ids.addAll(cell.parts().keySet());
            if(ids.size()>limits.materials) throw new IllegalArgumentException("Patch exceeds maxMaterials");
            limits.checkCounts(boxes+=cell.boxes(),cost+=Limits.cost(cell));
            result.add(cell); voxels+=cell.voxels();
        }
        return new Plan(Collections.unmodifiableList(result),voxels,boxes);
    }
    static CompletableFuture<Studio.Draft> patch(Studio studio,Scene.Patch a,BooleanSupplier cancelled) {
        return Workers.async(()->Studio.io(()->studio.load(Design.resolve(studio,a.id())))).thenCompose(old->{
            var s=old.spec();
            var r=bounds(s,a,studio.limits);
            var batch=new Workers.Batch(r,s,studio.limits);
            return batch.future.thenCompose(plan->Workers.async(()->merge(s,r,old.plan(),plan,studio.limits,cancelled)))
                .thenCompose(plan->{
                    if(cancelled.getAsBoolean()) throw new CancellationException();
                    var spec=new Plan.Spec(s.ox(),s.oy(),s.oz(),s.sx(),s.sy(),s.sz(),s.grid(),
                        "patch "+old.id()+" "+r.ox()+" "+r.oy()+" "+r.oz()+" "+r.sx()+" "+r.sy()+" "+r.sz()+" "+r.rules());
                    return studio.save(spec,plan,old.dir(),r);
                });
        });
    }
}
