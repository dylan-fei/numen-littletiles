package bridge;

import com.google.gson.*;
import com.google.gson.stream.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import static java.nio.file.StandardCopyOption.*;

/** Immutable, workspace-local source revisions. A project never holds a world target. */
final class ModelSource {
    record Revision(String id,Path dir,JsonObject source) {}
    private static final Gson JSON=new GsonBuilder().disableHtmlEscaping().setPrettyPrinting().create();

    static void require(boolean test,String message) {
        if(!test) throw new IllegalArgumentException(message);
    }
    private static long limit(Limits l) {return Math.min(l.memory/32,Math.min(l.importBytes,l.modelBytes));}

    static JsonObject parse(String text,Limits limits) {
        require(text!=null && text.getBytes(StandardCharsets.UTF_8).length<=limit(limits),"Project exceeds the JSON budget");
        try(var r=new JsonReader(new StringReader(text))) {
            JsonElement value=read(r,0,new long[]{Math.max(1,limits.memory/512)});
            require(value.isJsonObject() && r.peek()==JsonToken.END_DOCUMENT,"Expected a single JSON object");
            return value.getAsJsonObject();
        } catch(IOException | NumberFormatException e) { throw new IllegalArgumentException("Invalid model JSON",e); }
    }
    private static JsonElement read(JsonReader r,int depth,long[] budget) throws IOException {
        require(depth<=48 && --budget[0]>=0,"JSON depth or size limit");
        return switch(r.peek()) {
            case BEGIN_OBJECT -> {
                r.beginObject();
                JsonObject o=new JsonObject();
                while(r.hasNext()) {
                    String k=r.nextName();
                    require(k.length()<=64 && !o.has(k),"Duplicate or long JSON key");
                    o.add(k,read(r,depth+1,budget));
                }
                r.endObject(); yield o;
            }
            case BEGIN_ARRAY -> {
                r.beginArray(); JsonArray a=new JsonArray();
                while(r.hasNext()) a.add(read(r,depth+1,budget));
                r.endArray(); yield a;
            }
            case STRING -> new JsonPrimitive(r.nextString());
            case NUMBER -> {
                double d=r.nextDouble();
                require(Double.isFinite(d),"Non-finite number");
                yield new JsonPrimitive(d);
            }
            case BOOLEAN -> new JsonPrimitive(r.nextBoolean());
            case NULL -> {r.nextNull();yield JsonNull.INSTANCE;}
            default -> throw new IllegalArgumentException("Expected JSON value");
        };
    }

    // Object merge patch: null deletes, lists and scalars replace as a whole.
    static JsonObject merge(JsonObject base,JsonObject patch) {
        var out=base.deepCopy();
        apply(out,patch,0);
        return out;
    }
    private static void apply(JsonObject out,JsonObject patch,int depth) {
        require(depth<=48,"Patch too deep");
        for(var e:patch.entrySet()) {
            String k=e.getKey(); var v=e.getValue();
            if(v.isJsonNull()) out.remove(k);
            else if(v.isJsonObject()) {
                if(!out.has(k)||!out.get(k).isJsonObject()) out.add(k,new JsonObject());
                apply(out.getAsJsonObject(k),v.getAsJsonObject(),depth+1);
            } else out.add(k,v.deepCopy());
        }
    }

    private static Path root(Studio s) throws IOException {
        Path root=s.root.resolve("models");
        Files.createDirectories(root);
        require(root.toRealPath().equals(s.base.toRealPath().resolve(s.relative(root))),"Unexpected models directory");
        return root;
    }
    private static String readFile(Path p,long max) throws IOException {
        require(Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS)&&Files.size(p)<=max,"Missing or oversized project");
        try(var in=Files.newInputStream(p,LinkOption.NOFOLLOW_LINKS)) {
            byte[] bytes=in.readNBytes((int)max+1);
            require(bytes.length<=max,"Project too large");
            return new String(bytes,StandardCharsets.UTF_8);
        }
    }
    static JsonObject imported(Studio s,String name) throws IOException {
        require(name.matches("[a-zA-Z0-9_-]{1,80}\\.json") &&
            !name.matches("(?i)(con|prn|aux|nul|com[0-9]|lpt[0-9])\\.json"),"Use a simple JSON filename in imports/");
        Path p=s.root.resolve("imports").resolve(name);
        require(p.toRealPath().equals(s.base.toRealPath().resolve(s.relative(p))),"Unexpected import path");
        return parse(readFile(p,limit(s.limits)),s.limits);
    }
    static Revision save(Studio s,JsonObject source) throws IOException {
        String body=JSON.toJson(source)+"\n";
        require(body.getBytes(StandardCharsets.UTF_8).length<=limit(s.limits),"Saved JSON exceeds project budget");
        String id="m-"+Studio.hash(body).substring(0,32);
        Path dir=root(s).resolve(id);
        Files.createDirectories(dir);
        require(!Files.isSymbolicLink(dir),"Unexpected revision directory");
        Files.createDirectories(s.root.resolve("imports"));
        Path target=dir.resolve("scene.json");
        if(!Files.exists(target,LinkOption.NOFOLLOW_LINKS)) {
            Path tmp=Files.createTempFile(dir,".source-",".tmp");
            try { Files.writeString(tmp,body); publish(tmp,target); }
            finally {Files.deleteIfExists(tmp);}
        }
        return load(s,id);
    }
    static void publish(Path tmp,Path target) throws IOException {
        Files.move(tmp,target,ATOMIC_MOVE,REPLACE_EXISTING);
    }
    static Revision load(Studio s,String id) throws IOException {
        require(id.matches("m-[0-9a-f]{32}"),"Use an m- project revision ID");
        Path dir=root(s).resolve(id);
        require(!Files.isSymbolicLink(dir),"Invalid revision directory");
        String body=readFile(dir.resolve("scene.json"),limit(s.limits));
        require(id.equals("m-"+Studio.hash(body).substring(0,32)),"Project checksum mismatch. Edit a copy in imports/.");
        return new Revision(id,dir,parse(body,s.limits));
    }
    static String list(Studio s) throws IOException {
        try(var entries=Files.list(root(s))) {
            return entries.filter(p->p.getFileName().toString().matches("m-[0-9a-f]{32}")&&!Files.isSymbolicLink(p))
                .map(p->p.resolve("scene.json")).filter(p->Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS))
                .sorted(Comparator.comparingLong((Path p)->p.toFile().lastModified()).reversed())
                .limit(30).map(p->p.getParent().getFileName().toString()).collect(java.util.stream.Collectors.joining("\n"));
        }
    }
}
