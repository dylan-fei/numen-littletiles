package bridge;

import bridge.RawMesh.*;
import java.io.*;
import java.nio.*;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import com.google.gson.*;
import static bridge.ModelSource.require;

/** Keep a portable snapshot of every local material partition inside the editable JSON. */
final class ModelImport {
    private record Key(String name,String slot) {}
    record Result(JsonObject doc,String notes) {}

    static Result read(Studio s,String file,double span,Textures.View view,BooleanSupplier stop) throws IOException {
        require(span>0&&span<=s.limits.axis,"Span must fit maxAxis");
        var data=MeshMaterials.read(s,file,stop);
        var bounds=new RawMesh(data.faces()).bounds();
        double factor=span/bounds.hi().sub(bounds.lo()).maxAbs();
        require(Double.isFinite(factor),"Invalid mesh extent");
        require(data.faces().size()*48L<=s.limits.memory/32,"Mesh too large for editable scene. Decimate the source.");
        var groups=new LinkedHashMap<Key,List<Tri>>();
        for(var t:data.faces())groups.computeIfAbsent(new Key(t.node(),t.material()),k->new ArrayList<>()).add(t);
        require(groups.size()<=s.limits.rules,"Too many mesh partitions");
        var doc=new JsonObject();
        doc.addProperty("schema",1.0);
        var palette=new JsonObject();var nodes=new JsonObject();
        doc.add("materials",palette);doc.add("nodes",nodes);
        var info=new StringJoiner("\n");
        for(var warning:data.warnings().stream().filter(w->!w.matches("m\\d+: .*")).limit(5).toList())info.add(warning);
        int index=0;
        for(var e:data.colors().entrySet()) {
            if(stop.getAsBoolean())throw new CancellationException();
            String key=e.getKey();
            String match=Palette.auto(view,e.getValue(),"");
            palette.addProperty(key,match);
            if(index++<5)info.add(key+" "+Palette.hex(e.getValue())+" -> "+match);
        }
        if(index>5)info.add("Read materials for "+index+" slots");
        // Report missing material defaults even when the affected slot is beyond the first page.
        if(data.warnings().stream().anyMatch(w->w.contains("missing material")))
            info.add("Unspecified color defaults to #c0c0c0");
        if(!data.warnings().isEmpty()) {
            var labels=new JsonArray();
            data.warnings().forEach(labels::add);
            doc.add("importNotes",labels);
        }
        int group=0;
        for(var e:groups.entrySet()) {
            if(stop.getAsBoolean())throw new CancellationException();
            var bytes=ByteBuffer.allocate(e.getValue().size()*36).order(ByteOrder.LITTLE_ENDIAN);
            for(Tri t:e.getValue())for(V p:List.of(t.a(),t.b(),t.c())) {
                var v=p.sub(bounds.lo()).mul(factor);
                bytes.putFloat((float)v.x()).putFloat((float)v.y()).putFloat((float)v.z());
            }
            var node=new JsonObject();
            node.addProperty("type","mesh");
            node.addProperty("material",e.getKey().slot);
            node.addProperty("data",Base64.getEncoder().encodeToString(bytes.array()));
            nodes.add("part"+group++,node);
        }
        return new Result(doc,info.toString());
    }
    static void triangles(String data,Face emit) {
        byte[] bytes=Base64.getDecoder().decode(data);
        require(bytes.length%36==0,"Expected triangle positions");
        var in=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        while(in.hasRemaining())emit.triangle(vertex(in),vertex(in),vertex(in));
    }
    private static V vertex(ByteBuffer in) {return new V(in.getFloat(),in.getFloat(),in.getFloat());}

    static void resolve(JsonObject source,Textures.View view) {
        if(!source.has("materials")||!source.get("materials").isJsonObject())return;
        for(var e:source.getAsJsonObject("materials").entrySet()) if(e.getValue().isJsonObject()) {
            var request=e.getValue().getAsJsonObject();
            require(request.has("color") && request.keySet().stream().allMatch(k->k.equals("color")||k.equals("filter")),
                "Automatic material needs color and optional filter");
            String filter=request.has("filter")?request.get("filter").getAsString():"";
            e.setValue(new JsonPrimitive(Palette.auto(view,Palette.parse(request.get("color").getAsString()),filter)));
        }
    }
}
