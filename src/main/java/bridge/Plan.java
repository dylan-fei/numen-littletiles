package bridge;

import java.util.*;
import java.util.function.Consumer;
import java.util.function.BooleanSupplier;
import java.util.concurrent.CancellationException;
import java.util.regex.Pattern;

/** Pure geometry. No game objects or calls from worker threads. */
record Plan(List<Cell> cells, long voxels, int boxes) {
    static final Pattern BLOCK_ID = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+(?:#[A-Fa-f0-9]{6})?");
    private static final ThreadLocal<short[]> SCRATCH = new ThreadLocal<>();

    static short[] scratch(int len) {

        short[] buf = SCRATCH.get();
        if (buf == null || buf.length < len) {
            buf = new short[len];
            SCRATCH.set(buf);
        } else {
            Arrays.fill(buf, 0, len, (short) 0);
        }
        return buf;
    }

    boolean uniform(Spec s) {
        if(cells.size()!=(long)s.sx*s.sy*s.sz||cells.isEmpty()||!cells.getFirst().full()) return false;
        var parts=cells.getFirst().parts;
        for(Cell cell:cells) if(!cell.full()||!cell.parts.equals(parts)) return false;
        return true;
    }

    record Rule(String material, int grid, Expression.Node predicate) {}
    // Full cells share immutable geometry per worker. Only coordinates and command state are per-cell.
    private static final ThreadLocal<Map<String,Map<String,List<Box>>>> SOLIDS=ThreadLocal.withInitial(HashMap::new);
    static Cell solid(int x,int y,int z,int g,String id) {
        var cache=SOLIDS.get();
        if(cache.size()>512) cache.clear();
        var parts=cache.get(id);
        if(parts==null||parts.get(id).getFirst().u()!=g) {
            parts=Map.of(id,List.of(new Box(0,0,0,g,g,g)));
            cache.put(id,parts);
        }
        int tintDelta=id.indexOf('#')<0?0:Integer.toString(Tint.color(id)).length()-9;
        return new Cell(x,y,z,g,parts,g*g*g,1,tintDelta+86+digits(x)+digits(y)+digits(z)+4*digits(g)+id.length());
    }
    static int index(Spec spec,Cell c) {
        return ((c.y-spec.oy)*spec.sz+c.z-spec.oz)*spec.sx+c.x-spec.ox;
    }
    static final class Cell {
        private final int x, y, z, grid, voxels, boxes, commandLength;
        private final Map<String,List<Box>> parts;
        private volatile String command;

        Cell(int x, int y, int z, int grid, Map<String,List<Box>> parts, int voxels, int boxes, int commandLength) {
            this.x = x; this.y = y; this.z = z; this.grid = grid;
            this.parts = parts; this.voxels = voxels; this.boxes = boxes;
            this.commandLength = commandLength;
        }
        int x() { return x; }
        int y() { return y; }
        int z() { return z; }
        int grid() { return grid; }
        Map<String,List<Box>> parts() { return parts; }
        int voxels() { return voxels; }
        int boxes() { return boxes; }
        boolean full() { return boxes==1 && voxels==grid*grid*grid && !inclined(); }
        boolean inclined() {
            for(var list:parts.values()) for(var b:list) if(b.roof!=null) return true;
            return false;
        }
        int commandLength() { return commandLength; }
        String preparedCommand() {
            String s=command;
            if(s==null) throw new IllegalStateException("Command window not ready");
            return s;
        }
        void discardCommand() { command=null; }
        String command() {
            String s = command;
            if (s != null) return s;
            var sb = new StringBuilder(commandLength);
            sb.append("setblock ").append(x).append(' ').append(y).append(' ').append(z)
              .append(" littletiles:tiles{grid:").append(grid).append(",content:{tiles:{");
            if(parts.keySet().stream().anyMatch(id->id.indexOf('#')>=0)) {
                s=sb.append(Tint.command(parts,grid)).append("}}} keep").toString();
                command=s;
                return s;
            }
            boolean first = true;
            for (var entry : parts.entrySet()) {
                if (!first) sb.append(',');
                first = false;
                sb.append('"').append(entry.getKey()).append("\":[[I;-1]");
                for (Box b : entry.getValue()) {
                    sb.append(",[I;0,").append(b.x()).append(',').append(b.y()).append(',').append(b.z())
                      .append(',').append(b.u()).append(',').append(b.v()).append(',').append(b.w());
                    if(b.roof()!=null) sb.append(b.roof().suffix(grid));
                    sb.append(']');
                }
                sb.append(']');
            }
            sb.append("}}} keep");
            s = sb.toString();
            command = s;
            return s;
        }
        @Override public boolean equals(Object o) {
            return this == o || (o instanceof Cell c && x == c.x && y == c.y && z == c.z && grid == c.grid
                && voxels == c.voxels && boxes == c.boxes && parts.equals(c.parts));
        }
        @Override public int hashCode() {
            int h = x;
            h = 31 * h + y; h = 31 * h + z; h = 31 * h + grid;
            h = 31 * h + voxels; h = 31 * h + boxes;
            return 31 * h + parts.hashCode();
        }
        @Override public String toString() {
            return "Cell["+x+","+y+","+z+",grid="+grid+",boxes="+boxes+",voxels="+voxels+"]";
        }
    }
    record Box(int x, int y, int z, int u, int v, int w, Roof roof) {
        Box(int x,int y,int z,int u,int v,int w) { this(x,y,z,u,v,w,null); }
        int[] vertices() {
            return roof!=null?roof.vertices(u):new int[]{x,y,z,u,y,z,u,y,w,x,y,w,x,v,z,u,v,z,u,v,w,x,v,w};
        }
        team.creative.littletiles.common.math.box.LittleBox nativeBox() {
            return roof==null?new team.creative.littletiles.common.math.box.LittleBox(x,y,z,u,v,w):roof.nativeBox(u);
        }
        String tag() { return "[I;0,"+x+","+y+","+z+","+u+","+v+","+w+"]"; }
        int volume() { return roof==null?(u-x)*(v-y)*(w-z):roof.volume(u); }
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
            if (fields.length>2 || id.length()>192 || !BLOCK_ID.matcher(id).matches())
                throw new IllegalArgumentException("Bad block id: " + id);
            if(id.indexOf('#')>=0) id=Tint.key(id,Tint.color(id));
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
        int maxG = 1;
        boolean lastAlwaysTrue = false;
        for (Rule rule : rules) {
            int classification = rule.predicate.classify(x0,y0,z0,1);
            if (classification<0) continue;
            if (classification>0 && candidates.isEmpty())
                return solid(wx,wy,wz,g,rule.material);
            candidates.add(rule);
            if (classification>0) { lastAlwaysTrue = true; break; }
            if (rule.grid > maxG) maxG = rule.grid;
        }
        if (candidates.isEmpty()) return null;
        int wg = maxG;
        int len = wg * wg * wg;
        String[] palette = new String[candidates.size() + 1];
        short[] ruleMats = new short[candidates.size()];
        int nextId = 1;
        if (candidates.size() == 1) {
            palette[1] = candidates.getFirst().material;
            ruleMats[0] = 1;
        } else {
            var matToId = new HashMap<String, Short>(candidates.size() * 2);
            for (int r = 0; r < candidates.size(); r++) {
                String m = candidates.get(r).material;
                Short existing = matToId.get(m);
                if (existing == null) {
                    short id = (short) nextId++;
                    matToId.put(m, id);
                    palette[id] = m;
                    ruleMats[r] = id;
                } else {
                    ruleMats[r] = existing;
                }
            }
        }
        short[] field = scratch(len);
        int remaining = len;
        for (int ri = 0; ri < candidates.size() && remaining > 0; ri++) {
            Rule rule = candidates.get(ri);
            short mat = ruleMats[ri];
            boolean first = (ri == 0);
            if (lastAlwaysTrue && ri == candidates.size() - 1) {
                if (first) Arrays.fill(field, 0, len, mat);
                else for (int p = 0; p < len; p++) if (field[p] == 0) field[p] = mat;
                remaining = 0;
                break;
            }
            if (rule.grid < wg) {
                int rg = rule.grid, d = wg / rg;
                double invRg = 1.0 / rg;
                for (int ry = 0; ry < rg; ry++) {
                    if (stopped.getAsBoolean()) throw new CancellationException();
                    double py = y0 + (ry + 0.5) * invRg;
                    int by = ry * d;
                    for (int rz = 0; rz < rg; rz++) {
                        double pz = z0 + (rz + 0.5) * invRg;
                        int bz = rz * d;
                        for (int rx = 0; rx < rg; rx++) {
                            int bx = rx * d;
                            if (!first && !hasEmpty(field, wg, bx, by, bz, d)) continue;
                            if (rule.predicate.at(x0 + (rx + 0.5) * invRg, py, pz) != 0) {
                                remaining -= fillBox(field, wg, bx, by, bz, d, mat, first);
                            }
                        }
                    }
                }
            } else if (rule.predicate.canClassify()) {
                remaining -= subdivide(field, wg, 0, 0, 0, wg, x0, y0, z0, rule.predicate, mat, first, stopped);
            } else {
                double invWg = 1.0 / wg;
                for (int y = 0; y < wg; y++) {
                    if (stopped.getAsBoolean()) throw new CancellationException();
                    double py = y0 + (y + 0.5) * invWg;
                    int yOff = y * wg;
                    for (int z = 0; z < wg; z++) {
                        double pz = z0 + (z + 0.5) * invWg;
                        int row = (yOff + z) * wg;
                        for (int x = 0; x < wg; x++) {
                            int pos = row + x;
                            if (!first && field[pos] != 0) continue;
                            if (rule.predicate.at(x0 + (x + 0.5) * invWg, py, pz) != 0) {
                                field[pos] = mat;
                                remaining--;
                            }
                        }
                    }
                }
            }
        }
        if (remaining == len) return null;
        var merged = merge(field, palette, wg, l);
        if (wg < g) {
            int scale = g / wg;
            var scaled = new LinkedHashMap<String, List<Box>>(merged.size() * 2);
            for (var e : merged.entrySet()) {
                var src = e.getValue();
                var dst = new ArrayList<Box>(src.size());
                for (var b : src) dst.add(new Box(b.x()*scale, b.y()*scale, b.z()*scale, b.u()*scale, b.v()*scale, b.w()*scale));
                scaled.put(e.getKey(), dst);
            }
            merged = scaled;
        }
        return cell(wx,wy,wz,g,merged);
    }

    private static boolean hasEmpty(short[] field,int g,int i,int j,int k,int n) {
        for (int y=j; y<j+n; y++) {
            int yOff = y*g;
            for (int z=k; z<k+n; z++) {
                int base = (yOff+z)*g+i;
                for (int x=0; x<n; x++) if (field[base+x] == 0) return true;
            }
        }
        return false;
    }

    private static int fillBox(short[] field,int g,int i,int j,int k,int n,short mat,boolean first) {
        if (first) {
            for (int y=j; y<j+n; y++) {
                int yOff = y*g;
                for (int z=k; z<k+n; z++) Arrays.fill(field, (yOff+z)*g+i, (yOff+z)*g+i+n, mat);
            }
            return n * n * n;
        }
        int filled = 0;
        for (int y=j; y<j+n; y++) {
            int yOff = y*g;
            for (int z=k; z<k+n; z++) {
                int base = (yOff+z)*g+i;
                for (int x=0; x<n; x++) {
                    if (field[base+x] == 0) { field[base+x] = mat; filled++; }
                }
            }
        }
        return filled;
    }

    // Eight children only at an uncertain boundary. An arbitrary expression has no such guarantee.
    private static int subdivide(short[] field,int g,int i,int j,int k,int n,double x,double y,double z,
                                 Expression.Node node,short mat,boolean first,BooleanSupplier stopped) {
        if (n >= 8 && stopped.getAsBoolean()) throw new CancellationException();
        double d = (double) n / g;
        int region = node.classify(x,y,z,d);
        if (region < 0) return 0;
        if (region > 0) return fillBox(field,g,i,j,k,n,mat,first);
        if (!first && !hasEmpty(field,g,i,j,k,n)) return 0;
        if (n <= 4) {
            double invG = 1.0 / g;
            int filled = 0;
            for (int dy = 0; dy < n; dy++) {
                double py = y + (dy + 0.5) * invG;
                int yOff = (j + dy) * g;
                for (int dz = 0; dz < n; dz++) {
                    double pz = z + (dz + 0.5) * invG;
                    int base = (yOff + k + dz) * g + i;
                    for (int dx = 0; dx < n; dx++) {
                        int pos = base + dx;
                        if (!first && field[pos] != 0) continue;
                        if (node.at(x + (dx + 0.5) * invG, py, pz) != 0) {
                            field[pos] = mat;
                            filled++;
                        }
                    }
                }
            }
            return filled;
        }
        int h = n/2, filled = 0;
        double hd = d*0.5;
        for (int b=0; b<2; b++) for (int c=0; c<2; c++) for (int a=0; a<2; a++)
            filled += subdivide(field,g,i+h*a,j+h*b,k+h*c,h,x+a*hd,y+b*hd,z+c*hd,node,mat,first,stopped);
        return filled;
    }

    private static int digits(int v) {
        if (v >= 0 && v < 10) return 1;
        if (v >= 10 && v < 100) return 2;
        return Integer.toString(v).length();
    }

    static Cell cell(int x,int y,int z,int g,Map<String,List<Box>> parts) {
        if (parts.isEmpty()) return null;
        int boxes=0, voxels=0;
        int cmdLen = 60 + digits(x) + digits(y) + digits(z) + digits(g) + Math.max(0, parts.size() - 1);
        for (var entry : parts.entrySet()) {
            cmdLen += 11 + entry.getKey().length();
            for (Box box : entry.getValue()) {
                cmdLen += 12 + digits(box.x()) + digits(box.y()) + digits(box.z())
                             + digits(box.u()) + digits(box.v()) + digits(box.w());
                if(box.roof()!=null) cmdLen+=box.roof().suffix(g).length();
                voxels += box.volume();
                boxes++;
            }
        }
        if(boxes==1&&voxels==g*g*g&&parts.values().iterator().next().getFirst().roof()==null)
            return solid(x,y,z,g,parts.keySet().iterator().next());
        if(parts.keySet().stream().anyMatch(id->id.indexOf('#')>=0))
            cmdLen=60+digits(x)+digits(y)+digits(z)+digits(g)+Tint.command(parts,g).length();
        return new Cell(x,y,z,g,parts,voxels,boxes,cmdLen);
    }

    // Reference path for deterministic tests.
    static Plan sample(int ox,int oy,int oz,int sx,int sy,int sz,int grid,String rules,Consumer<String> check) {
        Spec s=new Spec(ox,oy,oz,sx,sy,sz,grid,rules);
        var program=compile(s,Limits.DEFAULT);
        program.forEach(r->check.accept(r.material));
        var cells=new ArrayList<Cell>();
        long count=0; int boxes=0;
        for (int i=0;i<s.volume();i++) {
            var c=render(s,s,program,i,()->false,Limits.DEFAULT);
            if (c!=null) { cells.add(c); count+=c.voxels(); boxes+=c.boxes(); }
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

    static Map<String,List<Box>> merge(short[] field, String[] palette, int g, Limits l) {
        var result = new LinkedHashMap<String,List<Box>>();
        int count = 0;
        int gg = g * g;
        for (int y=0; y<g; y++) {
            int yBase = y * gg;
            for (int z=0; z<g; z++) {
                int rowBase = yBase + z * g;
                for (int x=0; x<g; x++) {
                    short mat = field[rowBase + x];
                    if (mat == 0) continue;
                    if (++count > l.perCell) throw new IllegalArgumentException("maxBoxesPerBlock="+l.perCell+" exceeded");
                    int u=x+1, v=y+1, w=z+1;
                    while (u<g && field[rowBase + u] == mat) u++;
                    rows: while (w<g) {
                        int r = yBase + w * g;
                        for (int a=x; a<u; a++) if (field[r + a] != mat) break rows;
                        w++;
                    }
                    layers: while (v<g) {
                        int vb = v * gg;
                        for (int c=z; c<w; c++) {
                            int r = vb + c * g;
                            for (int a=x; a<u; a++) if (field[r + a] != mat) break layers;
                        }
                        v++;
                    }
                    for (int b=y; b<v; b++) {
                        int bb = b * gg;
                        for (int c=z; c<w; c++) Arrays.fill(field, bb + c * g + x, bb + c * g + u, (short) 0);
                    }
                    result.computeIfAbsent(palette[mat], ignored -> new ArrayList<>()).add(new Box(x,y,z,u,v,w));
                }
            }
        }
        return result;
    }
}
