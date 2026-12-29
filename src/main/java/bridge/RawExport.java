package bridge;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

/** Exports the continuous scene's tessellated, Y-up geometry without voxelizing it. */
final class RawExport {
    private record Group(String node, String material) {}
    private record Data(int offset, int bytes, int count, float[] min, float[] max) {}

    static void write(RawMesh mesh, Path dir, BooleanSupplier stop) throws IOException {
        Objects.requireNonNull(mesh);
        Objects.requireNonNull(stop);
        Files.createDirectories(dir);
        var groups = new LinkedHashMap<Group,List<RawMesh.Tri>>();
        var materials = new LinkedHashMap<String,Integer>();
        for (var tri : mesh.faces()) {
            check(stop);
            if (tri == null || tri.node() == null || tri.material() == null ||
                !tri.node().matches("[A-Za-z0-9_-]+(?:\\.[A-Za-z0-9_-]+)*") ||
                !Plan.BLOCK_ID.matcher(tri.material()).matches())
                throw new IOException("Invalid scene node or material");
            normal(tri);
            materials.computeIfAbsent(tri.material(), ignored -> materials.size());
            groups.computeIfAbsent(new Group(tri.node(),tri.material()), ignored -> new ArrayList<>()).add(tri);
        }
        if (groups.isEmpty()) throw new IOException("Cannot export an empty scene");
        Path binary = Files.createTempFile(dir, ".geometry-", ".bin");
        try {
            var data = binary(groups,binary,stop);
            jsonAndGlb(groups,materials,data,binary,dir.resolve("original.glb"),stop);
            obj(groups,materials,dir,stop);
        } finally { Files.deleteIfExists(binary); }
    }

    private static void check(BooleanSupplier stop) {
        if (stop.getAsBoolean()) throw new CancellationException();
    }

    private static float coordinate(double value) throws IOException {
        float f = (float)value;
        if (!Double.isFinite(value) || !Float.isFinite(f)) throw new IOException("Non-finite mesh coordinate");
        return f;
    }

    private static float[] normal(RawMesh.Tri t) throws IOException {
        double ax=t.b().x()-t.a().x(), ay=t.b().y()-t.a().y(), az=t.b().z()-t.a().z();
        double bx=t.c().x()-t.a().x(), by=t.c().y()-t.a().y(), bz=t.c().z()-t.a().z();
        double x=ay*bz-az*by, y=az*bx-ax*bz, z=ax*by-ay*bx;
        double len=Math.hypot(Math.hypot(x,y),z);
        if (!Double.isFinite(len) || len < 1e-20) throw new IOException("Degenerate or non-finite triangle");
        return new float[]{coordinate(x/len),coordinate(y/len),coordinate(z/len)};
    }

    private static void number(DataOutputStream out, float value) throws IOException {
        out.writeInt(Integer.reverseBytes(Float.floatToRawIntBits(value)));
    }

    private static Map<Group,Data> binary(Map<Group,List<RawMesh.Tri>> groups,Path path,BooleanSupplier stop) throws IOException {
        var result=new LinkedHashMap<Group,Data>();
        long offset=0;
        try (var out=new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(path)))) {
            for (var entry:groups.entrySet()) {
                long size=(long)entry.getValue().size()*3*24;
                if (size>Integer.MAX_VALUE || offset+size>Integer.MAX_VALUE-1024*1024)
                    throw new IOException("GLB binary exceeds supported size");
                float[] min={Float.POSITIVE_INFINITY,Float.POSITIVE_INFINITY,Float.POSITIVE_INFINITY};
                float[] max={Float.NEGATIVE_INFINITY,Float.NEGATIVE_INFINITY,Float.NEGATIVE_INFINITY};
                for (var t:entry.getValue()) {
                    check(stop);
                    var n=normal(t);
                    for (var v:List.of(t.a(),t.b(),t.c())) {
                        float[] p={coordinate(v.x()),coordinate(v.y()),coordinate(v.z())};
                        for(int i=0;i<3;i++) { min[i]=Math.min(min[i],p[i]); max[i]=Math.max(max[i],p[i]); number(out,p[i]); }
                        for(float f:n) number(out,f);
                    }
                }
                result.put(entry.getKey(),new Data((int)offset,(int)size,entry.getValue().size()*3,min,max));
                offset+=size;
            }
        }
        return result;
    }

    private static JsonArray array(float... values) {
        var a=new JsonArray(); for(float v:values) a.add(v); return a;
    }
    private static int rgb(String material) {
        return material.indexOf('#')>=0 ? Tint.color(material) : Preview.color(material);
    }
    private static float linear(int component) {
        double s=component/255.0;
        return (float)(s<=0.04045 ? s/12.92 : Math.pow((s+0.055)/1.055,2.4));
    }

    private static void jsonAndGlb(Map<Group,List<RawMesh.Tri>> groups,Map<String,Integer> materials,
                                   Map<Group,Data> data,Path binary,Path target,BooleanSupplier stop) throws IOException {
        var root=new JsonObject();
        var asset=new JsonObject(); asset.addProperty("version","2.0"); asset.addProperty("generator","Numen LittleTiles"); root.add("asset",asset);
        var scene=new JsonObject(); var roots=new JsonArray(); scene.add("nodes",roots);
        var scenes=new JsonArray(); scenes.add(scene); root.add("scenes",scenes); root.addProperty("scene",0);
        var nodes=new JsonArray(); root.add("nodes",nodes);
        var meshes=new JsonArray(); root.add("meshes",meshes);
        var views=new JsonArray(); root.add("bufferViews",views);
        var accessors=new JsonArray(); root.add("accessors",accessors);
        var mats=new JsonArray(); root.add("materials",mats);
        var buffers=new JsonArray(); var buffer=new JsonObject(); buffer.addProperty("byteLength",Files.size(binary)); buffers.add(buffer); root.add("buffers",buffers);
        for (var entry:materials.entrySet()) {
            int color=rgb(entry.getKey());
            var m=new JsonObject(); m.addProperty("name",entry.getKey()); m.addProperty("doubleSided",true);
            var pbr=new JsonObject(); pbr.add("baseColorFactor",array(linear(color>>16&255),linear(color>>8&255),linear(color&255),1));
            pbr.addProperty("metallicFactor",0); pbr.addProperty("roughnessFactor",0.85); m.add("pbrMetallicRoughness",pbr); mats.add(m);
        }
        var indices=new LinkedHashMap<String,Integer>();
        var meshForNode=new LinkedHashMap<String,JsonObject>();
        for (var entry:groups.entrySet()) {
            check(stop);
            Group key=entry.getKey();
            String prefix=""; int parent=-1;
            for(String part:key.node().split("\\.")) {
                prefix=prefix.isEmpty()?part:prefix+"."+part;
                Integer idx=indices.get(prefix);
                if(idx==null) {
                    idx=nodes.size(); indices.put(prefix,idx);
                    var node=new JsonObject(); node.addProperty("name",part); nodes.add(node);
                    if(parent<0) roots.add(idx);
                    else {
                        JsonObject p=nodes.get(parent).getAsJsonObject();
                        if(!p.has("children")) p.add("children",new JsonArray());
                        p.getAsJsonArray("children").add(idx);
                    }
                }
                parent=idx;
            }
            JsonObject model=meshForNode.get(key.node());
            if(model==null) {
                model=new JsonObject(); model.addProperty("name",key.node()); model.add("primitives",new JsonArray());
                nodes.get(parent).getAsJsonObject().addProperty("mesh",meshes.size()); meshes.add(model); meshForNode.put(key.node(),model);
            }
            Data d=data.get(key);
            var view=new JsonObject(); view.addProperty("buffer",0); view.addProperty("byteOffset",d.offset());
            view.addProperty("byteLength",d.bytes()); view.addProperty("byteStride",24); view.addProperty("target",34962);
            int viewIndex=views.size(); views.add(view);
            int position=accessors.size();
            var pos=new JsonObject(); pos.addProperty("bufferView",viewIndex); pos.addProperty("byteOffset",0);
            pos.addProperty("componentType",5126); pos.addProperty("count",d.count()); pos.addProperty("type","VEC3");
            pos.add("min",array(d.min())); pos.add("max",array(d.max())); accessors.add(pos);
            var norm=new JsonObject(); norm.addProperty("bufferView",viewIndex); norm.addProperty("byteOffset",12);
            norm.addProperty("componentType",5126); norm.addProperty("count",d.count()); norm.addProperty("type","VEC3"); accessors.add(norm);
            var attributes=new JsonObject(); attributes.addProperty("POSITION",position); attributes.addProperty("NORMAL",position+1);
            var primitive=new JsonObject(); primitive.add("attributes",attributes); primitive.addProperty("material",materials.get(key.material()));
            primitive.addProperty("mode",4); model.getAsJsonArray("primitives").add(primitive);
        }
        byte[] json=root.toString().getBytes(StandardCharsets.UTF_8);
        int padded=(json.length+3)&~3;
        long total=12L+8+padded+8+Files.size(binary);
        if(total>Integer.MAX_VALUE) throw new IOException("GLB exceeds supported size");
        try(var out=new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(target)))) {
            out.writeInt(Integer.reverseBytes(0x46546c67)); out.writeInt(Integer.reverseBytes(2)); out.writeInt(Integer.reverseBytes((int)total));
            out.writeInt(Integer.reverseBytes(padded)); out.writeInt(Integer.reverseBytes(0x4e4f534a)); out.write(json);
            for(int i=json.length;i<padded;i++) out.writeByte(' ');
            out.writeInt(Integer.reverseBytes((int)Files.size(binary))); out.writeInt(Integer.reverseBytes(0x004e4942));
            try(var in=new BufferedInputStream(Files.newInputStream(binary))) {
                byte[] buf=new byte[65536]; int n;
                while((n=in.read(buf))!=-1) { check(stop); out.write(buf,0,n); }
            }
        }
    }

    private static void obj(Map<Group,List<RawMesh.Tri>> groups,Map<String,Integer> materials,Path dir,BooleanSupplier stop) throws IOException {
        try(var out=Files.newBufferedWriter(dir.resolve("original.obj"),StandardCharsets.UTF_8);
            var mtl=Files.newBufferedWriter(dir.resolve("original.mtl"),StandardCharsets.UTF_8)) {
            out.write("# Y up, one unit per block, local scene coordinates\nmtllib original.mtl\ns off\n");
            for(var entry:materials.entrySet()) {
                int c=rgb(entry.getKey());
                mtl.write("# "+entry.getKey()+"\nnewmtl material_"+entry.getValue()+"\nKd "+((c>>16)&255)/255.0+" "+((c>>8)&255)/255.0+" "+(c&255)/255.0+"\nd 1\nillum 1\n\n");
            }
            int vertex=0,normal=0;
            for(var entry:groups.entrySet()) {
                out.write("g "+entry.getKey().node()+"\nusemtl material_"+materials.get(entry.getKey().material())+"\n");
                for(var t:entry.getValue()) {
                    check(stop);
                    for(var v:List.of(t.a(),t.b(),t.c())) {
                        out.write("v "+coordinate(v.x())+" "+coordinate(v.y())+" "+coordinate(v.z())+"\n");
                    }
                    float[] n=normal(t); normal++;
                    out.write("vn "+n[0]+" "+n[1]+" "+n[2]+"\n");
                    out.write("f "+(vertex+1)+"//"+normal+" "+(vertex+2)+"//"+normal+" "+(vertex+3)+"//"+normal+"\n");
                    vertex+=3;
                }
            }
        }
    }
}
