package bridge;

import com.google.gson.*;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;
import static bridge.ModelSource.require;

/** Everything except registry verification runs under the shared task reservation. */
final class ModelJobs {
    record Result(Bridge.Report report,List<String> materials) {}
    private final Studio studio;
    private final BooleanSupplier stop;
    private final Textures.View textures;
    private final List<Integer> grids;
    private final Consumer<Workers.Batch> track;
    private ModelJobs(Studio s,List<Integer> grids,BooleanSupplier stop,Consumer<Workers.Batch> track) {
        studio=s; this.stop=stop; this.grids=grids; this.track=track;
        textures=Textures.current();
    }
    static CompletableFuture<Result> run(Studio s,Model.Op job,List<Integer> grids,BooleanSupplier stop,
                                          Consumer<Workers.Batch> track) {
        var task=new ModelJobs(s,grids,stop,track);
        return task.work(()->task.start(job)).thenCompose(f->f);
    }
    private <T> CompletableFuture<T> work(Callable<T> fn) {
        return Workers.async(()->{
            if(stop.getAsBoolean())throw new CancellationException();
            return Studio.io(fn);
        });
    }
    private CompletableFuture<Result> info(String details) {
        return CompletableFuture.completedFuture(new Result(new Bridge.Report(0,0,0,-1,0,"",
            studio.relative(studio.root),details),List.of()));
    }
    private Result report(ModelSource.Revision rev,String details,ModelGeometry g) {
        var names=new LinkedHashSet<String>();
        if(g!=null)for(var part:g.parts()) names.add(part.material());
        return new Result(new Bridge.Report(0,0,0,-1,0,rev.id(),studio.relative(rev.dir()),details),List.copyOf(names));
    }

    private CompletableFuture<Result> start(Model.Op job) throws Exception {
        var limits=studio.limits;
        JsonObject json;
        String notes="";
        switch(job) {
            case Material.Search a -> {return info(Palette.page(textures,a.filter(),null,a.page()));}
            case Material.Match a -> {return info(Palette.page(textures,a.filter(),Palette.parse(a.color()),a.page()));}
            case Material.Detail a -> {return info(Palette.detail(textures,material(a.material())));}
            case Material.Sample a -> {return info(Palette.sample(studio,textures,material(a.material())));}
            case Model.ListModels ignored -> {return info(ModelSource.list(studio));}
            case Model.Read a -> {
                var rev=ModelSource.load(studio,a.id());
                return CompletableFuture.completedFuture(report(rev,read(rev.source(),a.path(),a.page()),null));
            }
            case Model.Create a -> json=ModelSource.parse(a.json(),limits);
            case Model.Open a -> json=a.source().endsWith(".json")?ModelSource.imported(studio,a.source())
                :ModelSource.load(studio,a.source()).source();
            case Model.Revise a -> json=ModelSource.merge(ModelSource.load(studio,a.id()).source(),
                ModelSource.parse(a.patch(),limits));
            case Model.Import a -> {
                var imported=ModelImport.read(studio,a.file(),a.span(),textures,stop);
                json=imported.doc(); notes=imported.notes();
            }
            case Model.Output a -> {
                var rev=ModelSource.load(studio,a.id());
                var g=ModelGeometry.build(rev.source(),limits,stop);
                ModelViews.export(g.mesh(),rev.dir(),stop);
                return CompletableFuture.completedFuture(report(rev,"original.glb original.obj original.mtl",g));
            }
            case Model.Render a -> {
                var rev=ModelSource.load(studio,a.id());
                var g=ModelGeometry.build(rev.source(),limits,stop);
                var bounds=g.mesh().bounds();
                var img=RawRender.render(g.mesh().faces(),bounds.lo(),bounds.hi(),a.azimuth(),a.elevation(),a.width(),stop,textures);
                Path path=rev.dir().resolve("raw-"+Math.floorMod(a.azimuth(),360)+"-"+a.elevation()+"-"+a.width()+".png");
                ModelViews.png(img,path);
                return CompletableFuture.completedFuture(report(rev,studio.relative(path)+"\n"+textures.source(),g));
            }
            case Model.Compare a -> {
                var rev=ModelSource.load(studio,a.id());
                var g=ModelGeometry.build(rev.source(),limits,stop);
                String path=ModelViews.compare(studio,a,rev,g.mesh(),textures,stop);
                return CompletableFuture.completedFuture(report(rev,path+"\n"+textures.source(),g));
            }
            case Model.Convert a -> {
                var rev=ModelSource.load(studio,a.id());
                var g=ModelGeometry.build(rev.source(),limits,stop);
                var input=ModelConversion.compile(g,rev.id(),a.x(),a.y(),a.z(),a.grid(),grids,limits,stop);
                return convert(input);
            }
            default -> throw new IllegalArgumentException("Unknown model operation");
        }
        ModelImport.resolve(json,textures);
        var geometry=ModelGeometry.build(json,limits,stop);
        var rev=ModelSource.save(studio,json);
        return previews(rev,geometry,notes);
    }

    private CompletableFuture<Result> convert(ModelConversion.Input input) {
        var spec=input.spec();
        var batch=new Workers.Batch(spec,spec,studio.limits,input.rules());
        track.accept(batch);
        if(stop.getAsBoolean())batch.cancel();
        return batch.future.thenCompose(plan->{
            if(stop.getAsBoolean())throw new CancellationException();
            require(!plan.cells().isEmpty(),"Conversion empty. Increase grid or feature thickness.");
            return studio.save(spec,plan);
        }).thenCompose(d->work(()->{
            var plan=d.plan();
            var names=new LinkedHashSet<String>();
            for(var c:plan.cells()) names.addAll(c.parts().keySet());
            long lost=input.rules().stream().map(Plan.Rule::material).distinct().filter(m->!names.contains(m)).count();
            var report=new Bridge.Report(plan.cells().size(),plan.voxels(),plan.boxes(),-1,0,d.id(),studio.relative(d.dir()),
                "grid="+spec.grid()+" origin="+spec.ox()+","+spec.oy()+","+spec.oz()+" coarseParts="+input.coarse()+
                " materials="+names.size()+" missingMaterials="+lost+" "+Textures.current().source());
            return new Result(report,List.copyOf(names));
        }));
    }
    private CompletableFuture<Result> previews(ModelSource.Revision rev,ModelGeometry g,String notes) {
        var mesh=g.mesh();
        var bounds=mesh.bounds();
        var front=work(()->RawRender.render(mesh.faces(),bounds.lo(),bounds.hi(),28,22,560,stop,textures));
        var back=work(()->RawRender.render(mesh.faces(),bounds.lo(),bounds.hi(),-130,40,560,stop,textures));
        return CompletableFuture.allOf(front,back).thenCompose(v->work(()->{
            ModelViews.png(ModelViews.pair(front.join(),back.join(),"SOURCE   /   28°","SOURCE   /   230°"),
                rev.dir().resolve("views.png"));
            String details="views.png scene.json parts="+g.parts().size()+" triangles="+mesh.faces().size()+" "+textures.source();
            if(g.parts().stream().anyMatch(p->p.field()==null)) details+=" · patch/tube/mesh convert as surfaces";
            return report(rev,notes.isEmpty()?details:details+"\n"+notes,g);
        }));
    }
    private static String material(String key) {
        if(!key.contains(":"))key="minecraft:"+key;
        require(Plan.BLOCK_ID.matcher(key).matches(),"Expected block#rrggbb");
        return Tint.key(key,Tint.color(key));
    }
    private static String read(JsonElement node,String path,int page) {
        require(path.length()<=512 && page>=1,"Expected a short path and page >= 1");
        if(!path.isEmpty())for(String k:path.split("\\.",-1)){
            require(node.isJsonObject()&&node.getAsJsonObject().has(k),"Unknown model path");
            node=node.getAsJsonObject().get(k);
        }
        String text=node.toString();
        int pages=(text.length()+1199)/1200;
        require(page<=pages,"Page exceeds "+pages);
        return text.substring((page-1)*1200,Math.min(text.length(),page*1200))+
            (pages>1?"\npage="+page+"/"+pages:"");
    }
}
