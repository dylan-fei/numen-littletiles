package bridge;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import team.creative.creativecore.common.util.math.vec.Vec3f;

/** Draft-local Y-up Wavefront OBJ. In Blender use -Z Forward, Y Up and unit scale. */
final class Export {
    private record Point(double x,double y,double z) {}
    private record Triangle(Point a,Point b,Point c) {
        double signedVolume6() {
            return a.x*(b.y*c.z-b.z*c.y)+a.y*(b.z*c.x-b.x*c.z)+a.z*(b.x*c.y-b.y*c.x);
        }
    }

    // Bottom, top, west, east, north, south in the Plan.Box corner order.
    private static final int[][] QUADS={
        {0,1,2,3},{4,7,6,5},{0,3,7,4},{1,5,6,2},{0,4,5,1},{3,2,6,7}
    };
    private final Plan.Spec spec;
    private final BufferedWriter out;
    private final BitSet solid=new BitSet();
    private final Map<Point,Integer> vertices=new HashMap<>();
    private final Map<String,String> palette=new LinkedHashMap<>();
    private int count;
    private String active;

    static String obj(Studio s,String id) throws Exception {
        var project=new ProjectFiles(s);
        var index=id.startsWith("p-")?project.open(id.substring(2)):null;
        var draft=index==null?s.load(id):null;
        if(index==null?draft.plan().cells().isEmpty():index.blocks()==0)
            throw new IllegalArgumentException("Cannot export empty geometry");
        Path dir=index==null?draft.dir():index.dir(),file=dir.resolve("model.obj"),materials=dir.resolve("model.mtl");
        Path temp=Files.createTempFile(dir,"obj-",".tmp");
        try {
            Path colors=Files.createTempFile(dir,"mtl-",".tmp");
            try {
                try(var mesh=Files.newBufferedWriter(temp);var mtl=Files.newBufferedWriter(colors)) {
                    Export export=new Export(index==null?draft.spec():index.bounds(),mesh);
                    mesh.write("# Y up, one unit per block, relative to the minimum corner\nmtllib model.mtl\no LittleTiles\ns off\n");
                    if(index==null) {
                        export.mark(draft.plan());
                        export.write(draft.plan());
                    } else {
                        var bounds=index.bounds();
                        // Index occupancy once in the common frame so partition seams have no internal faces.
                        if((long)bounds.sx()*bounds.sy() <= (1L<<26)/bounds.sz())
                            for(String part:index.ids()) export.mark(project.parts.load(part).plan());
                        for(String part:index.ids()) export.write(project.parts.load(part).plan());
                    }
                    export.materials(mtl);
                }
                Files.move(colors,materials,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
                Files.move(temp,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
            } finally { Files.deleteIfExists(colors); }
        } finally { Files.deleteIfExists(temp); }
        return s.relative(file);
    }

    private Export(Plan.Spec spec,BufferedWriter out) { this.spec=spec; this.out=out; }

    private void materials(BufferedWriter mtl) throws IOException {
        for(var e:palette.entrySet()) {
            String id=e.getKey();
            int rgb=id.contains("#")?Tint.color(id):Preview.color(id);
            mtl.write("# "+id+"\nnewmtl "+e.getValue()+"\nKd "+((rgb>>16)&255)/255.0+" "+
                ((rgb>>8)&255)/255.0+" "+(rgb&255)/255.0+"\nd 1\nillum 1\n\n");
        }
    }

    private void mark(Plan model) {
        for(var cell:model.cells())
            if(!cell.inclined() && cell.voxels()==cell.grid()*cell.grid()*cell.grid())
                solid.set(Plan.index(spec,cell));
    }

    private void write(Plan model) throws IOException {
        for(var cell:model.cells()) {
            int x=cell.x()-spec.ox(),y=cell.y()-spec.oy(),z=cell.z()-spec.oz();
            for(var entry:cell.parts().entrySet()) {
                String m=palette.computeIfAbsent(entry.getKey(),k->"tile_"+palette.size());
                if(!m.equals(active)) { out.write("usemtl "+m+"\n"); active=m; }
                for(var b:entry.getValue()) {
                    if(vertices.size()>16384) vertices.clear();
                    if(b.roof()==null) box(x,y,z,cell.grid(),b);
                    else roof(x,y,z,cell.grid(),b.roof());
                }
            }
        }
    }

    private int vertex(Point p) throws IOException {
        Integer prior=vertices.get(p);
        if(prior!=null) return prior;
        out.write("v "+p.x+" "+p.y+" "+p.z+"\n");
        vertices.put(p,++count);
        return count;
    }
    private boolean full(int x,int y,int z) {
        return x>=0&&x<spec.sx() && y>=0&&y<spec.sy() && z>=0&&z<spec.sz() &&
            solid.get((y*spec.sz()+z)*spec.sx()+x);
    }
    private void box(int x,int y,int z,int g,Plan.Box b) throws IOException {
        int[] raw=b.vertices(),ids=new int[8];
        double scale=1.0/g;
        for(int side=0;side<QUADS.length;side++) {
            boolean hidden=switch(side) {
                case 0 -> b.y()==0&&full(x,y-1,z);
                case 1 -> b.v()==g&&full(x,y+1,z);
                case 2 -> b.x()==0&&full(x-1,y,z);
                case 3 -> b.u()==g&&full(x+1,y,z);
                case 4 -> b.z()==0&&full(x,y,z-1);
                default -> b.w()==g&&full(x,y,z+1);
            };
            if(hidden) continue;
            int[] q=QUADS[side];
            for(int k:q) if(ids[k]==0) ids[k]=vertex(new Point(x+raw[3*k]*scale,y+raw[3*k+1]*scale,z+raw[3*k+2]*scale));
            out.write("f "+ids[q[0]]+" "+ids[q[1]]+" "+ids[q[2]]+" "+ids[q[3]]+"\n");
        }
    }
    private static Point point(Vec3f v) { return new Point(v.x,v.y,v.z); }
    private int corner(Point p,int x,int y,int z,int g) throws IOException {
        return vertex(new Point(x+p.x/g,y+p.y/g,z+p.z/g));
    }
    private void roof(int x,int y,int z,int g,Roof roof) throws IOException {
        var triangles=new ArrayList<Triangle>();
        roof.faces(g,(a,b,c)->triangles.add(new Triangle(point(a),point(b),point(c))));
        boolean reverse=triangles.stream().mapToDouble(Triangle::signedVolume6).sum()<0;
        for(var t:triangles) {
            if(t.a.y==t.b.y&&t.a.y==t.c.y&&(t.a.y==0&&full(x,y-1,z)||t.a.y==g&&full(x,y+1,z)) ||
               t.a.x==t.b.x&&t.a.x==t.c.x&&(t.a.x==0&&full(x-1,y,z)||t.a.x==g&&full(x+1,y,z)) ||
               t.a.z==t.b.z&&t.a.z==t.c.z&&(t.a.z==0&&full(x,y,z-1)||t.a.z==g&&full(x,y,z+1))) continue;
            int a=corner(t.a,x,y,z,g),b=corner(t.b,x,y,z,g),c=corner(t.c,x,y,z,g);
            if(a!=b&&b!=c&&a!=c) out.write("f "+a+" "+(reverse?c:b)+" "+(reverse?b:c)+"\n");
        }
    }
}
