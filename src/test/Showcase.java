package bridge;
import java.util.*;
import java.nio.file.*;
import com.dwinovo.lua.LuaSandbox;
import java.time.Duration;

/** Optional end-to-end example, with only the game placement boundary replaced. */
public class Showcase {
    public static void main(String[] args) throws Exception {
        var limits=Limits.read(Path.of(args[0]));
        var base=Files.createTempDirectory(Path.of("build"),"showcase-");
        var studio=new Studio(base,UUID.randomUUID(),UUID.randomUUID(),"demo",limits);
        var calls=new ArrayList<List<Object>>();
        var lua=LuaSandbox.builder(new LuaSandbox.Limits(1_000_000,10_000_000,16<<20,Duration.ofSeconds(30)))
            .function("littletiles.workspace","stage",values->{
                calls.add(List.copyOf(values)); return Map.of("id","test","folder","preview","blocks",0L,"boxes",0L);
            }).build();
        var r=lua.start("demo",Files.readString(Path.of("examples/observatory.lua")),List.of(),outcome->{}).await();
        if(!r.finished()||calls.size()!=1) throw new IllegalStateException(r.toString());
        var values=calls.get(0);
        int[] v=values.stream().limit(7).mapToInt(n->((Number)n).intValue()).toArray();
        var spec=new Plan.Spec(v[0],v[1],v[2],v[3],v[4],v[5],v[6],(String)values.get(values.size()-1));
        Workers.configure(limits.workers);
        long start=System.nanoTime();
        var model=new Workers.Batch(spec,spec,limits).future.get();
        var d=studio.save(spec,model).get();
        long saved=System.nanoTime();
        System.out.printf("128-cube: %d occupied cells, %d boxes. Compute + 4 PNGs + save %.2f s%n",
            model.cells().size(),model.boxes(),(saved-start)/1e9);
        Path obj=base.resolve(Export.obj(studio,d.id()));
        for(String file:List.of("model.obj","model.mtl","front.png","blueprint.snbt"))
            Files.copy(obj.getParent().resolve(file),base.resolve(file));
        System.out.println("Example folder "+base);
    }
}
