package bridge;

import com.dwinovo.numen.api.sdk.*;
import java.nio.file.*;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Named references resolve to immutable draft IDs at composition time. */
public final class Design {
    public record Curve(int x,int y,int z,int grid,String material,
                        @Doc("Flat XYZ triples in microcells relative to the world anchor") List<Integer> points,
                        @Doc("linear, cubic, hermite") String interpolation,int thickness) implements NativePaths.Input {}
    @Fn("Draft a native LittleTiles curve through control points. Thickness in microcells, 1..grid.")
    @Example("littletiles.design.curve(0,80,0,16,'quartz_block',{0,0,0,32,24,8,64,0,0},'hermite',2)")
    public static Job<Bridge.Report> curve(ServerCall call,Curve args) {
        return Job.of(new Construction.Order(call,args));
    }

    public record CurveWall(int x,int y,int z,int grid,String material,
                            @Doc("XYZ microcell offsets. Min and max along the wall axis set its inclusive span.") List<Integer> points,
                            @Doc("Extrusion axis x, y or z") String axis,
                            @Doc("linear, cubic, hermite") String interpolation,int thickness) implements NativePaths.Input {}
    @Fn(name="curve_wall",value="Draft a native curve wall. The other two axes describe its path. Thickness expands the full shape in microcells.")
    @Example("littletiles.design.curve_wall(0,80,0,16,'stone',{0,0,0,32,0,20,64,47,0},'y','cubic',1)")
    public static Job<Bridge.Report> curveWall(ServerCall call,CurveWall args) {
        return Job.of(new Construction.Order(call,args));
    }

    public record Catenary(int x,int y,int z,int grid,String material,
                           @Doc("Exactly two XYZ triples, integer microcell offsets from the anchor") List<Integer> points,
                           @Doc("Drop from the lower endpoint in microcells, 0..128") int drop,
                           @Doc("between or beyond") String mode,int thickness) implements NativePaths.Input {}
    @Fn("Draft a native LittleTiles catenary. The native solver can fall back to a straight line. Inspect the preview.")
    @Example("littletiles.design.catenary(0,80,0,16,'iron_block',{0,32,0,128,32,0},24,'between',2)")
    public static Job<Bridge.Report> catenary(ServerCall call,Catenary args) {
        return Job.of(new Construction.Order(call,args));
    }

    public record Vertices(int x,int y,int z,int grid,String material,List<Integer> xyz) {}
    @Fn("Deform a cell using 8 XYZ triples in grid units. Bottom then top, each NW NE SE SW.")
    public static Job<Bridge.Report> deform(ServerCall call,Vertices args) {
        return Job.of(new Construction.Order(call,args));
    }
    public record Ramp(int x,int y,int z,int grid,String material,String direction) {}
    public record Corners(int x,int y,int z,int grid,String material,int nw,int ne,int se,int sw) {}
    public record Profile(int x,int y,int z,int grid,String material,List<Integer> heights,int depth) {}
    public record Bind(String name,String id) {}
    public record Nodes(String nodes) {}
    public record Revision(String id,String node,String replacement) {}
    public record Copies(String id,int count,int dx,int dy,int dz) {}
    public record View(String id,int x,int y,int z,int width,int height,int depth,String view) {}
    public record Tree(String id) {}
    public record Catalog() {}

    @Fn("Native one-block LittleTiles slope. Direction east, west, south or north names the high edge.")
    public static Job<Bridge.Report> slope(ServerCall call,Ramp args) {
        return Job.of(new Construction.Order(call,args));
    }
    @Fn("Shape the four coplanar top heights in microcells, clockwise NW NE SE SW. NW+SE must equal NE+SW.")
    public static Job<Bridge.Report> corners(ServerCall call,Corners args) {
        return Job.of(new Construction.Order(call,args));
    }
    @Fn("Extrude a piecewise planar X height profile along +Z. One height per block boundary, in grid units from 0 through grid.")
    public static Job<Bridge.Report> profile(ServerCall call,Profile args) {
        return Job.of(new Construction.Order(call,args));
    }
    @Fn("Save or update a component name pointing at a verified draft. Existing trees retain pinned IDs.")
    public static Pending<Bridge.Report> bind(ServerCall call,Bind args) { return call.sync(new Construction.Order(call,args)); }
    @Fn("List up to 100 component aliases and draft IDs in details.")
    public static Pending<Bridge.Report> catalog(ServerCall call) { return call.sync(new Construction.Order(call,new Catalog())); }
    @Fn("Create a design from name=component,name=component. Values are draft IDs or aliases at their saved world coordinates.")
    public static Job<Bridge.Report> compose(ServerCall call,Nodes args) { return Job.of(new Construction.Order(call,args)); }
    @Fn("Read the direct child names and pinned draft IDs in details. Query children to descend.")
    public static Pending<Bridge.Report> tree(ServerCall call,Tree args) { return call.sync(new Construction.Order(call,args)); }
    @Fn("Replace one named child by ID or alias at its own saved coordinates, keeping all other children.")
    public static Job<Bridge.Report> revise(ServerCall call,Revision args) { return Job.of(new Construction.Order(call,args)); }
    @Fn("Repeat a draft or alias count times including the original. Offsets are whole blocks.")
    public static Job<Bridge.Report> array(ServerCall call,Copies args) { return Job.of(new Construction.Order(call,args)); }
    @Fn("Render a world-space crop. Use zero dimensions for a thumbnail. View front/back/top/elevation. Read details for path.")
    public static Pending<Bridge.Report> focus(ServerCall call,View args) { return call.sync(new Construction.Order(call,args)); }

    static Models.Design slope(Ramp a,Limits limits) {
        int g=a.grid;
        Roof r=switch(a.direction) {
            case "east" -> new Roof(0,g,g,0);
            case "west" -> new Roof(g,0,0,g);
            case "north" -> new Roof(g,g,0,0);
            case "south" -> new Roof(0,0,g,g);
            default -> throw new IllegalArgumentException("Expected east, west, north or south");
        };
        return shape(a.x,a.y,a.z,g,a.material,r,limits);
    }
    static Models.Design shape(int x,int y,int z,int g,String id,Roof r,Limits limits) {
        if(!id.contains(":")) id="minecraft:"+id;
        if(id.length()>192||!Plan.BLOCK_ID.matcher(id).matches()) throw new IllegalArgumentException("Invalid material ID");
        var spec=new Plan.Spec(x,y,z,1,1,1,g,"corners "+id+" "+r);
        spec.check(limits);
        var c=Plan.cell(x,y,z,g,Map.of(id,List.of(r.box(g))));
        return new Models.Design(spec,new Plan(List.of(c),c.voxels(),1));
    }
    private static String key(String name) {
        if(!name.matches("[a-z][a-z0-9_-]{0,47}") || name.matches("[a-f0-9]{32}"))
            throw new IllegalArgumentException("Use a lowercase component name of 1..48 characters");
        return name;
    }
    static String resolve(Studio s,String value) throws Exception {
        if(value.matches("[a-f0-9]{32}")) return value;
        Path file=s.root.resolve("components").resolve(key(value)+".ref");
        if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)||Files.size(file)!=32)
            throw new IllegalArgumentException("Missing component "+value);
        String id=Files.readString(file);
        if(!id.matches("[a-f0-9]{32}")) throw new IllegalArgumentException("Invalid component reference");
        return id;
    }
    static String information(Studio s,Object request) throws Exception {
        Path dir=s.root.resolve("components");
        if(request instanceof Bind b) {
            String name=key(b.name);
            s.load(b.id);
            Files.createDirectories(dir);
            var tmp=Files.createTempFile(dir,".bind-",".tmp");
            Files.writeString(tmp,b.id);
            Files.move(tmp,dir.resolve(name+".ref"),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
            return name+"="+b.id;
        }
        if(request instanceof Catalog) {
            if(!Files.isDirectory(dir)) return "";
            try(var files=Files.list(dir)) {
                var names=files.map(p->p.getFileName().toString()).filter(n->n.endsWith(".ref")).sorted().limit(100).toList();
                var result=new StringJoiner("\n");
                for(String file:names) {
                    String name=file.substring(0,file.length()-4);
                    result.add(name+"="+resolve(s,name));
                }
                return result.toString();
            }
        }
        if(request instanceof View v) return Focus.render(s,v.id.startsWith("p-")?v.id:resolve(s,v.id),v.x,v.y,v.z,v.width,v.height,v.depth,v.view);
        return s.load(resolve(s,((Tree)request).id)).spec().rules();
    }

    static Models.Design edit(Studio s,Object edit,BooleanSupplier stop) throws Exception {
        if(edit instanceof Vertices a) {
            String id=a.material.contains(":")?a.material:"minecraft:"+a.material;
            if(id.length()>192||!Plan.BLOCK_ID.matcher(id).matches()) throw new IllegalArgumentException("Bad material");
            var spec=new Plan.Spec(a.x,a.y,a.z,1,1,1,a.grid,"vertices "+id+" "+a.xyz);
            spec.check(s.limits);
            var cell=Plan.cell(a.x,a.y,a.z,a.grid,Map.of(id,List.of(Roof.deform(a.xyz,a.grid))));
            return new Models.Design(spec,new Plan(List.of(cell),cell.voxels(),1));
        }
        if(edit instanceof Ramp a) return slope(a,s.limits);
        if(edit instanceof Corners a) return shape(a.x,a.y,a.z,a.grid,a.material,new Roof(a.nw,a.ne,a.se,a.sw),s.limits);
        if(edit instanceof Profile a) {
            int width=a.heights.size()-1, g=a.grid;
            String m=a.material.contains(":")?a.material:"minecraft:"+a.material;
            if(m.length()>192||!Plan.BLOCK_ID.matcher(m).matches()) throw new IllegalArgumentException("Invalid material");
            var spec=new Plan.Spec(a.x,a.y,a.z,width,1,a.depth,g,"profile "+m+" "+a.heights);
            spec.check(s.limits);
            var builder=new Models.Builder(spec,s.limits);
            for(int i=0;i<width;i++) {
                int left=a.heights.get(i),right=a.heights.get(i+1);
                if(left==0&&right==0) continue;
                var b=new Roof(left,right,right,left).box(g);
                for(int k=0;k<a.depth;k++) builder.add(i,0,k,m,b);
            }
            return builder.finish(stop);
        }
        if(edit instanceof Copies a) {
            var d=s.load(resolve(s,a.id)); var p=d.spec();
            if(a.count<1||a.count>s.limits.blocks||(long)d.plan().boxes()*a.count>s.limits.boxes)
                throw new IllegalArgumentException("Array exceeds draft budget");
            int dx=Math.multiplyExact(a.dx,a.count-1),dy=Math.multiplyExact(a.dy,a.count-1),dz=Math.multiplyExact(a.dz,a.count-1);
            var spec=new Plan.Spec(Math.addExact(p.ox(),Math.min(0,dx)),Math.addExact(p.oy(),Math.min(0,dy)),Math.addExact(p.oz(),Math.min(0,dz)),
                Math.addExact(p.sx(),Math.absExact(dx)),Math.addExact(p.sy(),Math.absExact(dy)),Math.addExact(p.sz(),Math.absExact(dz)),
                p.grid(),"array "+d.id()+" "+a.count+" "+a.dx+" "+a.dy+" "+a.dz);
            var builder=new Models.Builder(spec,s.limits);
            for(int i=0;i<a.count;i++) {
                if(stop.getAsBoolean()) throw new java.util.concurrent.CancellationException();
                for(var c:d.plan().cells()) for(var e:c.parts().entrySet()) for(var box:e.getValue())
                    builder.add(c.x()+i*a.dx-spec.ox(),c.y()+i*a.dy-spec.oy(),c.z()+i*a.dz-spec.oz(),e.getKey(),box);
            }
            return builder.finish(stop);
        }
        String text;
        if(edit instanceof Revision a) {
            text=s.load(resolve(s,a.id)).spec().rules();
            if(!text.startsWith("tree ")) throw new IllegalArgumentException("Expected a composed design");
            text=text.substring(5);
        } else text=((Nodes)edit).nodes;
        if(text.length()>s.limits.chars) throw new IllegalArgumentException("Tree too large");
        Map<String,String> ids=new LinkedHashMap<>();
        for(String item:text.split(",",-1)) {
            String[] pair=item.strip().split("=",-1);
            if(pair.length!=2||ids.put(key(pair[0]),resolve(s,pair[1]))!=null)
                throw new IllegalArgumentException("Expected unique name=component pairs");
        }
        if(edit instanceof Revision r && ids.replace(r.node,resolve(s,r.replacement))==null)
            throw new IllegalArgumentException("Unknown node "+r.node);
        var refs=new StringJoiner(",","tree ","");
        Studio.Draft merged=null;
        for(var entry:ids.entrySet()) {
            if(stop.getAsBoolean()) throw new java.util.concurrent.CancellationException();
            refs.add(entry.getKey()+"="+entry.getValue());
            if(refs.length()>s.limits.chars) throw new IllegalArgumentException("Tree too large");
            var d=s.load(entry.getValue());
            if(merged==null) merged=d;
            else {
                var union=Models.combine(merged,d,"append",stop,s.limits);
                merged=new Studio.Draft("node",union.spec(),union.plan(),s.root,"");
            }
        }
        var p=merged.spec();
        return new Models.Design(new Plan.Spec(p.ox(),p.oy(),p.oz(),p.sx(),p.sy(),p.sz(),p.grid(),refs.toString()),merged.plan());
    }
}
