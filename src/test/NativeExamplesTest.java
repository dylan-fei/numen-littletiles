package bridge;

import com.dwinovo.lua.LuaSandbox;
import com.dwinovo.numen.api.sdk.ApiSearch;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.TimeUnit;

final class NativeExamplesTest {
    static int number(List<Object> values,int i) { return ((Number)values.get(i)).intValue(); }
    static NativePaths.Input decode(String name,List<Object> a) {
        int x=number(a,0),y=number(a,1),z=number(a,2),g=number(a,3);
        String id=(String)a.get(4);
        var points=((List<?>)a.get(5)).stream().map(v->((Number)v).intValue()).toList();
        return switch(name) {
            case "curve" -> new Design.Curve(x,y,z,g,id,points,(String)a.get(6),number(a,7));
            case "curve_wall" -> new Design.CurveWall(x,y,z,g,id,points,(String)a.get(6),(String)a.get(7),number(a,8));
            case "catenary" -> new Design.Catenary(x,y,z,g,id,points,number(a,6),(String)a.get(7),number(a,8));
            default -> throw new AssertionError(name);
        };
    }
    static void run() throws Exception {
        var studio=new Studio(Files.createTempDirectory(Path.of("build"),"example-"),UUID.randomUUID(),UUID.randomUUID(),"test");
        String example=Files.readString(Path.of("examples/native-curves.lua"));
        for(String name:List.of("curve","curve_wall","catenary")) {
            String signature=ApiSearch.search("select:littletiles.design."+name,5,null);
            assert signature.contains("littletiles.design."+name+"(") && signature.contains("points"):signature;
            var captured=new ArrayList<NativePaths.Input>();
            var sandbox=LuaSandbox.builder(new LuaSandbox.Limits(1_000_000,10_000_000,16<<20,Duration.ofSeconds(15)))
                .function("littletiles.design",name,args->{
                    captured.add(decode(name,args));
                    return Map.of("id","test","folder","preview","blocks",1L,"boxes",1L);
                }).build();
            var result=sandbox.start("native",example.replace("local kind = 'curve'","local kind = '"+name+"'"),
                List.of(),outcome->{}).await();
            assert result.finished() && captured.size()==1:result;
            var request=captured.getFirst();
            var d=Workers.async(()->NativePaths.generate(request,studio.limits,()->false)).get(15,TimeUnit.SECONDS);
            var draft=studio.save(d.spec(),d.plan()).get(30,TimeUnit.SECONDS);
            var spec=d.spec();
            var dir=studio.root.resolve("imports");
            Files.copy(draft.dir().resolve("blueprint.snbt"),dir.resolve(name+".snbt"));
            var bp=Blueprint.read(dir,name+".snbt",spec.ox(),spec.oy(),spec.oz(),()->false,studio.limits);
            assert bp.plan().equals(d.plan()):name;
            Path png=studio.base.resolve(Preview.camera(studio,new Scene.Camera(draft.id(),name.equals("curve_wall")?25:12,25,640)));
            Files.copy(png,Path.of("build","native-"+name+".png"),StandardCopyOption.REPLACE_EXISTING);
            System.out.println("Lua example "+name+" -> "+d.plan().cells().size()+" cells, "+d.plan().voxels()+" samples, blueprint round trip OK");
        }
    }
}
