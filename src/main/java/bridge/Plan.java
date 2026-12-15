package bridge;

import java.util.*;
import java.util.function.Consumer;
import java.util.function.BooleanSupplier;
import java.util.concurrent.CancellationException;

/** Pure geometry. No game objects or calls from worker threads. */
record Plan(List<Cell> cells, long voxels, int boxes) {
    record Rule(String material, int grid, Expression.Node predicate) {}
    record Cell(int x, int y, int z, int grid, Map<String,List<Box>> parts,
                int voxels, int boxes, String command) {}
    record Box(int x, int y, int z, int u, int v, int w) {
        String tag() { return "[I;0,"+x+","+y+","+z+","+u+","+v+","+w+"]"; }
        int volume() { return (u-x)*(v-y)*(w-z); }
    }
    record Spec(int ox,int oy,int oz,int sx,int sy,int sz,int grid,String rules) {
        int volume() { return sx*sy*sz; }
        void check(Limits l) {
            bounds(l);
            if(sx>l.axis||sy>l.axis||sz>l.axis || (long)sx*sy>l.capacity(grid)/sz)
                throw new Limits.PartitionFull("maxAxis="+l.axis+" maxBlocks="+l.blocks+" maxSamples="+l.samples+
                    " effective cells="+l.capacity(grid)+". Use project.stage.");
        }
        void bounds(Limits l) {
            if(grid<1||grid>l.grid||Integer.bitCount(grid)!=1||l.capacity(grid)<1)
                throw new IllegalArgumentException("Grid unavailable under maxGrid="+l.grid+" maxSamples="+l.samples);
            if(sx<1||sy<1||sz<1||sx>60000000||sy>60000000||sz>60000000)
                throw new IllegalArgumentException("Invalid dimensions");
            if (ox< -30000000 || (long)ox+sx>30000000 || oz< -30000000 || (long)oz+sz>30000000 || Math.abs((long)oy)>30000000)
                throw new IllegalArgumentException("Coordinates out of range");
            if (rules.isBlank() || rules.length()>l.chars) throw new IllegalArgumentException("Expected 1.."+l.chars+" rule characters");
        }
    }

    static List<Rule> compile(Spec s,Limits l) {
        s.check(l);
        Set<String> materials=new HashSet<>();
        var rules = new ArrayList<Rule>();
        for (String part : s.rules.split(";", -1)) {
            String[] pair = part.split("=", 2);
            if (pair.length != 2 || rules.size() >= l.rules)
                throw new IllegalArgumentException("Expected 1.."+l.rules+" material[@grid]=condition rules");
            String[] fields = pair[0].strip().split("@",-1);
            String id = fields[0];
            if (!id.contains(":")) id = "minecraft:" + id;
            if (fields.length>2 || id.length()>192 || !id.matches("[a-z0-9_.-]+:[a-z0-9_./-]+"))
                throw new IllegalArgumentException("Bad block id: " + id);
            int g = fields.length==1 ? s.grid : Integer.parseInt(fields[1]);
            if (g<=0 || s.grid%g!=0) throw new IllegalArgumentException("Rule grid must divide output grid");
            if(materials.add(id)&&materials.size()>l.materials) throw new IllegalArgumentException("maxMaterials="+l.materials+" exceeded");
            rules.add(new Rule(id,g,Expression.compile(pair[1],l)));
        }
        return List.copyOf(rules);
    }

    // One independent world cell, retaining the center of the entire design.
    static Cell render(Spec s,Spec whole,List<Rule> rules,int index,BooleanSupplier stopped,Limits l) {
        int i=index%s.sx,k=index/s.sx%s.sz,j=index/s.sx/s.sz,g=s.grid;
        int wx=s.ox+i, wy=s.oy+j, wz=s.oz+k;
        double x0=wx-whole.ox-whole.sx*.5,y0=wy-whole.oy-whole.sy*.5,z0=wz-whole.oz-whole.sz*.5;
        var candidates = new ArrayList<Rule>();
        for (Rule rule : rules) {
            int classification = rule.predicate.classify(x0,y0,z0,1);
            if (classification<0) continue;
            if (classification>0 && candidates.isEmpty())
                return cell(wx,wy,wz,g,Map.of(rule.material,List.of(new Box(0,0,0,g,g,g))));
            candidates.add(rule);
            if (classification>0) break;
        }
        if (candidates.isEmpty()) return null;
        String[] field = new String[g*g*g];
        if(candidates.size()==1 && candidates.getFirst().grid==g && candidates.getFirst().predicate instanceof Geometry.Solid solid) {
            subdivide(field,g,0,0,0,g,x0,y0,z0,solid,candidates.getFirst().material,stopped);
            return cell(wx,wy,wz,g,merge(field,g,l));
        }
        for (int y=0; y<g; y++) {
            if (stopped.getAsBoolean()) throw new CancellationException();
            for (int z=0; z<g; z++) for (int x=0; x<g; x++) {
                for (Rule rule : candidates) {
                    int d = g/rule.grid;
                    if (rule.predicate.at(x0+(x/d+.5)/rule.grid,y0+(y/d+.5)/rule.grid,z0+(z/d+.5)/rule.grid)!=0) {
                        field[(y*g+z)*g+x] = rule.material;
                        break;
                    }
                }
            }
        }
        return cell(wx,wy,wz,g,merge(field,g,l));
    }

    // Eight children only at an uncertain boundary. An arbitrary expression has no such guarantee.
    private static void subdivide(String[] field,int g,int i,int j,int k,int n,double x,double y,double z,
                                  Geometry.Solid solid,String id,BooleanSupplier stopped) {
        if(stopped.getAsBoolean()) throw new CancellationException();
        double d=(double)n/g;
        int region=solid.classify(x,y,z,d);
        if(region<0) return;
        if(region>0 || n==1) {
            if(region>0 || solid.at(x+d/2,y+d/2,z+d/2)!=0)
                Volumes.paint(field,g,g,new Box(i,j,k,i+n,j+n,k+n),id);
            return;
        }
        int h=n/2;
        for(int a=0;a<2;a++) for(int b=0;b<2;b++) for(int c=0;c<2;c++)
            subdivide(field,g,i+h*a,j+h*b,k+h*c,h,x+a*d/2,y+b*d/2,z+c*d/2,solid,id,stopped);
    }

    static Cell cell(int x,int y,int z,int g,Map<String,List<Box>> parts) {
        if (parts.isEmpty()) return null;
        int boxes=0, voxels=0;
        StringJoiner materials = new StringJoiner(",");
        for (var entry : parts.entrySet()) {
            StringJoiner tags = new StringJoiner(",");
            tags.add("[I;-1]");
            for (Box box : entry.getValue()) {
                tags.add(box.tag());
                voxels+=box.volume();
                boxes++;
            }
            materials.add("\"" + entry.getKey() + "\":[" + tags + "]");
        }
        String cmd = "setblock "+x+" "+y+" "+z+" littletiles:tiles{grid:"+g+
                     ",content:{tiles:{"+materials+"}}} keep";
        return new Cell(x,y,z,g,parts,voxels,boxes,cmd);
    }

    // Reference path for deterministic tests.
    static Plan sample(int ox,int oy,int oz,int sx,int sy,int sz,int grid,String rules,Consumer<String> check) {
        Spec s=new Spec(ox,oy,oz,sx,sy,sz,grid,rules);
        var program=compile(s,Limits.DEFAULT);
        program.forEach(r->check.accept(r.material));
        var cells=new ArrayList<Cell>();
        int count=0, boxes=0;
        for (int i=0;i<s.volume();i++) {
            var c=render(s,s,program,i,()->false,Limits.DEFAULT);
            if (c!=null) { cells.add(c); count+=c.voxels; boxes+=c.boxes; }
        }
        return new Plan(List.copyOf(cells),count,boxes);
    }

    // Expand a run into a rectangle then a cuboid. Consume each voxel once.
    static Map<String,List<Box>> merge(String[] field, int g) { return merge(field,g,Limits.DEFAULT); }
    static Map<String,List<Box>> merge(String[] field, int g,Limits l) {
        var result = new LinkedHashMap<String,List<Box>>();
        int count = 0;
        for (int y=0; y<g; y++) for (int z=0; z<g; z++) for (int x=0; x<g; x++) {
            String id = field[(y*g+z)*g+x];
            if (id==null) continue;
            if (++count > l.perCell) throw new IllegalArgumentException("maxBoxesPerBlock="+l.perCell+" exceeded");
            int u=x+1, v=y+1, w=z+1;
            while (u<g && id.equals(field[(y*g+z)*g+u])) u++;
            rows: while (w<g) {
                for (int a=x; a<u; a++) if (!id.equals(field[(y*g+w)*g+a])) break rows;
                w++;
            }
            layers: while (v<g) {
                for (int c=z; c<w; c++) for (int a=x; a<u; a++)
                    if (!id.equals(field[(v*g+c)*g+a])) break layers;
                v++;
            }
            for (int b=y; b<v; b++) for (int c=z; c<w; c++)
                Arrays.fill(field,(b*g+c)*g+x,(b*g+c)*g+u,null);
            result.computeIfAbsent(id, ignored -> new ArrayList<>()).add(new Box(x,y,z,u,v,w));
        }
        return result;
    }
}
