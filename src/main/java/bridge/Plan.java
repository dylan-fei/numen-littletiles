package bridge;

import java.util.*;
import java.util.function.Consumer;

record Plan(List<Cell> cells, int voxels, int boxes) {
    record Rule(String material, Expression.Node predicate) {}
    record Cell(int x, int y, int z, String command) {}
    record Box(int x, int y, int z, int u, int v, int w) {
        String tag() {
            // LittleCollection.loadExtended expects a face cache before the 6 coordinates.
            return "[I;0,"+x+","+y+","+z+","+u+","+v+","+w+"]";
        }
    }

    static Plan sample(int ox, int oy, int oz, int sx, int sy, int sz, int g,
                       String spec, Consumer<String> validate) {
        if (g < 1 || g > 64 || sx < 1 || sy < 1 || sz < 1 ||
            sx > 64 || sy > 64 || sz > 64 || sx*sy*sz > 64 ||
            (long)sx*sy*sz*g*g*g > 262144)
            throw new IllegalArgumentException("Limit: grid 1..64, 1..64 blocks total, 262144 samples");
        if (Math.abs((long)ox)+sx > 30000000 || Math.abs((long)oz)+sz > 30000000 || Math.abs((long)oy)>30000000)
            throw new IllegalArgumentException("Coordinates out of range");
        if (spec.length() > 1024) throw new IllegalArgumentException("Rules exceed 1024 characters");
        var rules = new ArrayList<Rule>();
        for (String part : spec.split(";", -1)) {
            String[] pair = part.split("=", 2);
            if (pair.length != 2 || rules.size() >= 8)
                throw new IllegalArgumentException("Expected 1..8 material=condition rules");
            String id = pair[0].strip();
            if (!id.contains(":")) id = "minecraft:" + id;
            if (!id.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")) throw new IllegalArgumentException("Bad block id: " + id);
            validate.accept(id);
            rules.add(new Rule(id, Expression.compile(pair[1])));
        }
        var cells = new ArrayList<Cell>();
        int voxels = 0, boxes = 0;
        for (int j=0; j<sy; j++) for (int k=0; k<sz; k++) for (int i=0; i<sx; i++) {
            String[] field = new String[g*g*g];
            for (int y=0; y<g; y++) for (int z=0; z<g; z++) for (int x=0; x<g; x++) {
                double px = i+(x+.5)/g-sx*.5, py = j+(y+.5)/g-sy*.5, pz = k+(z+.5)/g-sz*.5;
                for (Rule rule : rules) {
                    if (rule.predicate.at(px,py,pz) != 0) {
                        field[(y*g+z)*g+x] = rule.material;
                        voxels++;
                        break;
                    }
                }
            }
            var parts = merge(field,g);
            if (parts.isEmpty()) continue;
            StringJoiner materials = new StringJoiner(",");
            for (var entry : parts.entrySet()) {
                StringJoiner tags = new StringJoiner(",");
                tags.add("[I;-1]");
                entry.getValue().forEach(box -> tags.add(box.tag()));
                boxes += entry.getValue().size();
                materials.add("\"" + entry.getKey() + "\":[" + tags + "]");
            }
            int x=ox+i, y=oy+j, z=oz+k;
            String cmd = "setblock "+x+" "+y+" "+z+" littletiles:tiles{grid:"+g+
                         ",content:{tiles:{"+materials+"}}} keep";
            if (cmd.length()>30000 || boxes>8192)
                throw new IllegalArgumentException("Too many boxes. Reduce grid or simplify rules");
            cells.add(new Cell(x,y,z,cmd));
        }
        return new Plan(List.copyOf(cells),voxels,boxes);
    }

    // Expand a run into a rectangle then a cuboid. Consume each voxel once.
    static Map<String,List<Box>> merge(String[] field, int g) {
        var result = new LinkedHashMap<String,List<Box>>();
        int count = 0;
        for (int y=0; y<g; y++) for (int z=0; z<g; z++) for (int x=0; x<g; x++) {
            String id = field[(y*g+z)*g+x];
            if (id==null) continue;
            if (++count > 1024) throw new IllegalArgumentException("Over 1024 boxes in one block");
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
