package bridge;

import com.google.gson.*;
import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

/** Static mesh surfaces. External data, textures and animation playback are unsupported. */
final class MeshIO {
    private record V(double x,double y,double z) {
        V {
            require(Double.isFinite(x)&&Double.isFinite(y)&&Double.isFinite(z),"Non-finite mesh coordinate");
        }
        V sub(V b) { return new V(x-b.x,y-b.y,z-b.z); }
        V mul(double k) { return new V(x*k,y*k,z*k); }
        V cross(V b) { return new V(y*b.z-z*b.y,z*b.x-x*b.z,x*b.y-y*b.x); }
        double dot(V b) { return x*b.x+y*b.y+z*b.z; }
        V min(V b) { return new V(Math.min(x,b.x),Math.min(y,b.y),Math.min(z,b.z)); }
        V max(V b) { return new V(Math.max(x,b.x),Math.max(y,b.y),Math.max(z,b.z)); }
        V fromZUp() { return new V(x,z,-y); }
    }
    private record Face(V a,V b,V c) {}
    private final List<Face> faces=new ArrayList<>();
    private final Limits limits;
    private final BooleanSupplier stop;
    private V lo,hi;
    private boolean captureMaterials;
    private String currentMaterial="default",currentNode="mesh";
    private final List<RawMesh.Tri> captured=new ArrayList<>();
    private final Map<String,String> materialKeys=new LinkedHashMap<>();
    private final Map<String,Integer> sourceColors=new HashMap<>();
    private final Map<String,Integer> colors=new LinkedHashMap<>();
    private final Set<String> warnings=new LinkedHashSet<>();
    private final Map<String,String> objNodes=new LinkedHashMap<>();
    private Path importDir;
    private long mtlBytes;
    private long tests;
    private int visits;
    private MeshIO(Limits limits,BooleanSupplier stop) { this.limits=limits; this.stop=stop; }
    private void check() { if(stop.getAsBoolean()) throw new CancellationException(); }
    private static void require(boolean ok,String message) {
        if(!ok) throw new IllegalArgumentException(message);
    }
    private void add(V a,V b,V c) {
        int count=captureMaterials?captured.size():faces.size();
        if((count&511)==0) check();
        require(count<limits.memory/256,"Mesh triangle budget exceeded");
        V normal=b.sub(a).cross(c.sub(a));
        if(normal.x==0 && normal.y==0 && normal.z==0) return;
        if(captureMaterials) {
            String key=materialKey(currentMaterial);
            captured.add(new RawMesh.Tri(new RawMesh.V(a.x,a.y,a.z),new RawMesh.V(b.x,b.y,b.z),
                new RawMesh.V(c.x,c.y,c.z),key,currentNode));
        } else faces.add(new Face(a,b,c));
        lo=(lo==null?a:lo.min(a)).min(b).min(c);
        hi=(hi==null?a:hi.max(a)).max(b).max(c);
    }

    static Models.Design read(Studio s,String file,int x,int y,int z,int span,int grid,String material,
                              BooleanSupplier stop) throws Exception {
        require(file.matches("(?i)[a-z0-9_-][a-z0-9_.-]{0,95}[.](obj|stl|gltf|glb)") &&
            !file.matches("(?i)(con|prn|aux|nul|com[0-9]|lpt[0-9])[.].*"),"Use a direct mesh filename in imports/");
        require(span>0 && span<=s.limits.axis,"Invalid mesh span");
        if(!material.contains(":")) material="minecraft:"+material;
        require(material.length()<=192 && Plan.BLOCK_ID.matcher(material).matches(),"Invalid mesh material");
        new Plan.Spec(x,y,z,1,1,1,grid,"mesh").check(s.limits);
        MeshIO mesh=new MeshIO(s.limits,stop);
        mesh.load(s,file);
        return mesh.sample(x,y,z,span,grid,material);
    }

    static MeshMaterials readMaterials(Studio s,String file,BooleanSupplier stop) throws IOException {
        MeshIO mesh=new MeshIO(s.limits,stop);
        mesh.captureMaterials=true;
        mesh.load(s,file);
        return new MeshMaterials(List.copyOf(mesh.captured),
            Collections.unmodifiableMap(new LinkedHashMap<>(mesh.colors)),List.copyOf(mesh.warnings));
    }

    private void load(Studio s,String file) throws IOException {
        require(file.matches("(?i)[a-z0-9_-][a-z0-9_.-]{0,95}[.](obj|stl|gltf|glb)") &&
            !file.matches("(?i)(con|prn|aux|nul|com[0-9]|lpt[0-9])[.].*"),"Use a direct mesh filename in imports/");
        check();
        Path path=s.root.resolve("imports").resolve(file);
        require(Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS) &&
            path.toRealPath().startsWith(s.base.toRealPath()) &&
            path.toRealPath().getParent().equals(s.base.toRealPath().resolve(s.relative(s.root)).resolve("imports")),
            "Mesh must be a regular file in imports/");
        byte[] raw;
        int cap=(int)Math.min(s.limits.importBytes,s.limits.memory/2);
        try(var in=Files.newInputStream(path,LinkOption.NOFOLLOW_LINKS)) {
            require(Files.size(path)<=cap,"Mesh file exceeds import or memory budget");
            raw=in.readNBytes(cap+1);
            require(raw.length<=cap,"Mesh file grew during import");
        }
        try {
            importDir=path.toRealPath().getParent();
            switch(file.substring(file.lastIndexOf('.')+1).toLowerCase(Locale.ROOT)) {
                case "obj" -> { if(captureMaterials) scanMaterials(raw,cap); text(raw,false); }
                case "stl" -> stl(raw);
                case "gltf" -> gltf(raw,false);
                case "glb" -> gltf(raw,true);
            }
        } catch(CancellationException | IllegalArgumentException e) { throw e; }
        catch(RuntimeException e) { throw new IllegalArgumentException("Malformed mesh data",e); }
        require(captureMaterials?!captured.isEmpty():!faces.isEmpty(),"No nondegenerate triangles");
    }

    private String materialKey(String source) {
        String existing=materialKeys.get(source);
        if(existing!=null) return existing;
        require(materialKeys.size()<limits.materials,"Mesh material budget exceeded");
        String key="m"+materialKeys.size();
        Integer rgb=sourceColors.get(source);
        if(rgb==null) {
            rgb=0xc0c0c0;
            warnings.add(key+": missing material "+safeLabel(source)+"; default #c0c0c0");
        } else warnings.add(key+": "+safeLabel(source));
        materialKeys.put(source,key);
        colors.put(key,rgb);
        return key;
    }
    private static String safeLabel(String label) {
        String s=label.replaceAll("[\\p{Cntrl}]","?");
        return s.length()>160?s.substring(0,160):s;
    }
    private static int srgb(double linear) {
        require(Double.isFinite(linear) && linear>=0 && linear<=1,"Invalid color component");
        double c=linear<=0.0031308?linear*12.92:1.055*Math.pow(linear,1/2.4)-0.055;
        return (int)Math.round(c*255);
    }
    private static int channel(String value) {
        double c=Double.parseDouble(value);
        require(Double.isFinite(c)&&c>=0&&c<=1,"Invalid MTL Kd");
        return (int)Math.round(c*255);
    }
    private void scanMaterials(byte[] raw,int cap) throws IOException {
        mtlBytes=raw.length;
        try(var reader=new BufferedReader(new InputStreamReader(new ByteArrayInputStream(raw),StandardCharsets.UTF_8))) {
            for(String line;(line=reader.readLine())!=null;) {
                check();
                require(line.length()<=65536,"OBJ line too long");
                int comment=line.indexOf('#');
                String item=(comment<0?line:line.substring(0,comment)).strip();
                if(!item.startsWith("mtllib ")) continue;
                String name=item.substring(7).strip();
                require(name.matches("(?i)[a-z0-9_-][a-z0-9_.-]{0,95}[.]mtl") &&
                    !name.matches("(?i)(con|prn|aux|nul|com[0-9]|lpt[0-9])[.].*"),
                    "External or unsafe OBJ material library reference rejected");
                Path file=importDir.resolve(name);
                if(!Files.exists(file,LinkOption.NOFOLLOW_LINKS)) {
                    warnings.add("Missing material library "+safeLabel(name));
                    continue;
                }
                require(Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS) &&
                    file.toRealPath().getParent().equals(importDir),"Unsafe material library");
                long size=Files.size(file);
                require(size<=cap-mtlBytes,"Material libraries exceed import budget");
                byte[] bytes;
                try(var in=Files.newInputStream(file,LinkOption.NOFOLLOW_LINKS)) {
                    bytes=in.readNBytes((int)(cap-mtlBytes)+1);
                }
                require(bytes.length<=cap-mtlBytes,"Material library grew during read");
                mtlBytes+=bytes.length;
                parseMtl(bytes);
            }
        }
    }
    private void parseMtl(byte[] raw) throws IOException {
        String current=null;
        try(var reader=new BufferedReader(new InputStreamReader(new ByteArrayInputStream(raw),StandardCharsets.UTF_8))) {
            for(String line;(line=reader.readLine())!=null;) {
                check();
                require(line.length()<=65536,"MTL line too long");
                int comment=line.indexOf('#');
                String item=(comment<0?line:line.substring(0,comment)).strip();
                String[] p=item.split("\\s+");
                if(p[0].equals("newmtl")) {
                    current=item.substring(6).strip();
                    require(!current.isBlank() && current.length()<=192,"Invalid MTL material name");
                } else if(p[0].equals("Kd") && current!=null) {
                    require(p.length==4,"Unsupported MTL Kd");
                    require(sourceColors.size()<limits.memory/256||sourceColors.containsKey(current),
                        "MTL definition budget exceeded");
                    sourceColors.put(current,(channel(p[1])<<16)|(channel(p[2])<<8)|channel(p[3]));
                } else if(p[0].startsWith("map_") || p[0].equals("bump") || p[0].equals("disp")) {
                    // Never resolve or open texture paths.
                    warnings.add("MTL textures and external texture references ignored");
                } else if(p[0].equals("d") || p[0].equals("Tr")) {
                    if(p.length>1 && ((p[0].equals("d") && Double.parseDouble(p[1])<1) ||
                        (p[0].equals("Tr") && Double.parseDouble(p[1])>0)))
                        warnings.add("MTL transparency ignored");
                }
            }
        }
    }

    // OBJ uses Y up, with fan triangulation for convex polygons. STL uses Z up.
    private void text(byte[] raw,boolean stl) throws IOException {
        var vertices=new ArrayList<V>();
        int lines=0;
        try(var reader=new BufferedReader(new InputStreamReader(new ByteArrayInputStream(raw),StandardCharsets.UTF_8))) {
            for(String line;(line=reader.readLine())!=null;) {
                if((lines++&255)==0) check();
                require(line.length()<=65536,"Mesh text line too long");
                int comment=line.indexOf('#');
                if(comment>=0) line=line.substring(0,comment);
                String[] p=line.strip().split("\\s+");
                if(captureMaterials && !stl && p[0].equals("usemtl")) {
                    currentMaterial=line.strip().substring(6).strip();
                    require(!currentMaterial.isEmpty()&&currentMaterial.length()<=192,"Invalid OBJ material name");
                    continue;
                }
                if(captureMaterials && !stl && (p[0].equals("g")||p[0].equals("o"))) {
                    String label=line.strip().substring(1).strip();
                    if(!label.isEmpty()) {
                        require(label.length()<=192,"Invalid OBJ node name");
                        String node=objNodes.get(label);
                        if(node==null) {
                            require(objNodes.size()<Math.min(4096,limits.memory/256),"OBJ node budget exceeded");
                            node="node"+objNodes.size();
                            objNodes.put(label,node);
                            warnings.add(node+": OBJ group "+safeLabel(label));
                        }
                        currentNode=node;
                    }
                    continue;
                }
                if(p[0].equals(stl?"vertex":"v")) {
                    require(p.length>=4 && vertices.size()<limits.memory/128,"Invalid or excessive mesh vertices");
                    V v=new V(Double.parseDouble(p[1]),Double.parseDouble(p[2]),Double.parseDouble(p[3]));
                    vertices.add(stl?v.fromZUp():v);
                    if(stl && vertices.size()==3) {
                        add(vertices.get(0),vertices.get(1),vertices.get(2));
                        vertices.clear();
                    }
                } else if(!stl && p[0].equals("f")) {
                    require(p.length>=4,"OBJ face needs three vertices");
                    V first=null,last=null;
                    for(int i=1;i<p.length;i++) {
                        int idx=Integer.parseInt(p[i].split("/",2)[0]);
                        int pos=idx>0?idx-1:vertices.size()+idx;
                        require(pos>=0 && pos<vertices.size(),"Invalid OBJ vertex reference");
                        V v=vertices.get(pos);
                        if(i==1) first=v;
                        if(i>=3) add(first,last,v);
                        last=v;
                    }
                }
            }
        }
        require(!stl||vertices.isEmpty(),"Incomplete STL triangle");
    }
    private static V vec(ByteBuffer bytes) { return new V(bytes.getFloat(),bytes.getFloat(),bytes.getFloat()); }
    private void stl(byte[] raw) throws IOException {
        var bytes=ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);
        if(raw.length<84 || 84+50L*bytes.getInt(80)!=raw.length) { text(raw,true); return; }
        for(int i=84;i<raw.length;i+=50) {
            bytes.position(i+12);
            add(vec(bytes).fromZUp(),vec(bytes).fromZUp(),vec(bytes).fromZUp());
        }
    }

    // glTF 2.0 stores column-major node matrices. Mesh references are instanced per node.
    private JsonObject doc;
    private final List<ByteBuffer> buffers=new ArrayList<>();
    private static int integer(JsonObject obj,String key,int fallback) {
        return obj.has(key)?obj.get(key).getAsBigDecimal().intValueExact():fallback;
    }
    private static JsonArray array(JsonObject obj,String key) {
        return obj.has(key)?obj.getAsJsonArray(key):new JsonArray();
    }
    private JsonObject item(String group,int i) {
        JsonArray items=array(doc,group);
        require(i>=0 && i<items.size(),"Invalid glTF index in "+group);
        return items.get(i).getAsJsonObject();
    }
    private static double[] numbers(JsonObject o,String key,double... fallback) {
        if(!o.has(key)) return fallback;
        var arr=array(o,key);
        require(arr.size()==fallback.length,"Invalid glTF transform");
        for(int i=0;i<arr.size();i++) fallback[i]=arr.get(i).getAsDouble();
        return fallback;
    }
    private static double[] identity() { return new double[]{1,0,0,0, 0,1,0,0, 0,0,1,0, 0,0,0,1}; }
    private static double[] matrix(JsonObject node) {
        if(node.has("matrix")) return numbers(node,"matrix",identity());
        var q=numbers(node,"rotation",0,0,0,1);
        var t=numbers(node,"translation",0,0,0);
        var s=numbers(node,"scale",1,1,1);
        // Exporters store rotations as float32. Normalize before composing node transforms.
        double norm=Math.hypot(Math.hypot(q[0],q[1]),Math.hypot(q[2],q[3]));
        require(Double.isFinite(norm)&&norm>0,"Invalid glTF quaternion");
        double x=q[0]/norm,y=q[1]/norm,z=q[2]/norm,w=q[3]/norm;
        return new double[]{
            (1-2*(y*y+z*z))*s[0],2*(x*y+w*z)*s[0],2*(x*z-w*y)*s[0],0,
            2*(x*y-w*z)*s[1],(1-2*(x*x+z*z))*s[1],2*(y*z+w*x)*s[1],0,
            2*(x*z+w*y)*s[2],2*(y*z-w*x)*s[2],(1-2*(x*x+y*y))*s[2],0,
            t[0],t[1],t[2],1};
    }
    private static double[] compose(double[] a,double[] b) {
        double[] out=new double[16];
        for(int c=0;c<4;c++) for(int r=0;r<4;r++) for(int k=0;k<4;k++)
            out[c*4+r]+=a[k*4+r]*b[c*4+k];
        return out;
    }
    private void gltf(byte[] raw,boolean binary) {
        byte[] bin=null, json=raw;
        if(binary) {
            var bytes=ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);
            require(bytes.getInt()==0x46546c67 && bytes.getInt()==2 && bytes.getInt()==raw.length,"Invalid GLB header");
            json=null;
            while(bytes.hasRemaining()) {
                int n=bytes.getInt(), type=bytes.getInt();
                require(n>=0 && n%4==0 && n<=bytes.remaining(),"Invalid GLB chunk");
                if(type==0x4e4f534a && json==null) bytes.get(json=new byte[n]);
                else if(type==0x004e4942 && bin==null) bytes.get(bin=new byte[n]);
                else bytes.position(bytes.position()+n);
            }
            require(json!=null,"Missing GLB JSON chunk");
        }
        // Reject deeply nested or disproportionately large JSON trees before Gson allocates them.
        int depth=0; long tokens=0; boolean quoted=false;
        for(int i=0;i<json.length;i++) {
            if((i&65535)==0) check();
            byte c=json[i];
            if(quoted && c=='\\') { i++; continue; }
            if(c=='"') quoted=!quoted;
            if(quoted) continue;
            if(c=='['||c=='{') { ++depth; tokens++; }
            if(c==']'||c=='}') --depth;
            if(c==','||c==':') tokens++;
            require(depth>=0&&depth<=64&&tokens<=limits.memory/192,"glTF JSON complexity budget exceeded");
        }
        require(depth==0&&!quoted,"Malformed glTF JSON");
        doc=JsonParser.parseString(new String(json,StandardCharsets.UTF_8)).getAsJsonObject();
        require(doc.getAsJsonObject("asset").get("version").getAsString().equals("2.0") &&
            array(doc,"extensionsRequired").isEmpty(),"Expected uncompressed core glTF 2.0");
        if(captureMaterials) readGltfMaterials();
        for(var entry:array(doc,"buffers")) {
            var buffer=entry.getAsJsonObject();
            byte[] data=bin;
            if(buffer.has("uri")) {
                String uri=buffer.get("uri").getAsString();
                require(uri.startsWith("data:application/octet-stream;base64,") ||
                    uri.startsWith("data:application/gltf-buffer;base64,"),"External buffers unsupported. Export a self-contained GLB.");
                data=Base64.getDecoder().decode(uri.substring(uri.indexOf(',')+1));
            } else require(buffers.isEmpty(),"Only the first GLB buffer can be internal");
            int n=integer(buffer,"byteLength",-1);
            require(data!=null && n>=0 && n<=data.length,"Missing glTF buffer bytes");
            buffers.add(ByteBuffer.wrap(data,0,n).order(ByteOrder.LITTLE_ENDIAN));
        }
        if(!array(doc,"scenes").isEmpty()) {
            var scene=item("scenes",integer(doc,"scene",0));
            for(var node:array(scene,"nodes")) node(node.getAsInt(),identity(),0);
        } else if(!array(doc,"nodes").isEmpty()) {
            var roots=new BitSet();
            roots.set(0,array(doc,"nodes").size());
            for(var node:array(doc,"nodes")) for(var child:array(node.getAsJsonObject(),"children")) roots.clear(child.getAsInt());
            roots.stream().forEach(i->node(i,identity(),0));
        } else for(int i=0;i<array(doc,"meshes").size();i++) {
            currentNode="mesh"+i;
            mesh(i,identity());
        }
    }
    private void readGltfMaterials() {
        if(!array(doc,"animations").isEmpty()) warnings.add("glTF animations ignored");
        for(var img:array(doc,"images")) {
            var image=img.getAsJsonObject();
            if(image.has("uri")) {
                String uri=image.get("uri").getAsString();
                require(uri.startsWith("data:"),"External glTF image URI rejected");
            }
            warnings.add("glTF images and textures ignored");
        }
        var materials=array(doc,"materials");
        require(materials.size()<=limits.materials,"Mesh material budget exceeded");
        for(int i=0;i<materials.size();i++) {
            var m=materials.get(i).getAsJsonObject();
            String label=m.has("name")?m.get("name").getAsString():"material "+i;
            require(label.length()<=192,"Invalid glTF material name");
            String source="gltf["+i+"] "+label;
            var pbr=m.has("pbrMetallicRoughness")?m.getAsJsonObject("pbrMetallicRoughness"):new JsonObject();
            double[] c=numbers(pbr,"baseColorFactor",1,1,1,1);
            require(Double.isFinite(c[3])&&c[3]>=0&&c[3]<=1,"Invalid glTF alpha");
            int rgb=(srgb(c[0])<<16)|(srgb(c[1])<<8)|srgb(c[2]);
            sourceColors.put(source,rgb);
            if(pbr.has("baseColorTexture")||pbr.has("metallicRoughnessTexture")||
                m.has("normalTexture")||m.has("occlusionTexture")||m.has("emissiveTexture"))
                warnings.add("glTF textures ignored");
            if(c[3]<1 || m.has("alphaMode")&&!m.get("alphaMode").getAsString().equals("OPAQUE"))
                warnings.add("glTF transparency ignored");
        }
    }
    private void node(int idx,double[] parent,int depth) {
        check();
        require(depth<=64 && ++visits<=100000,"glTF node budget exceeded");
        var node=item("nodes",idx);
        require(!node.has("skin"),"Bake skinned meshes before import");
        var world=compose(parent,matrix(node));
        String prior=currentNode;
        currentNode=(depth==0?"":prior+".")+"node"+idx;
        if(node.has("mesh")) mesh(integer(node,"mesh",-1),world);
        for(var child:array(node,"children")) node(child.getAsInt(),world,depth+1);
        currentNode=prior;
    }

    private record Access(ByteBuffer bytes,int offset,int stride,int count,int type) {
        int index(int i) {
            int pos=offset+stride*i;
            return switch(type) {
                case 5121 -> Byte.toUnsignedInt(bytes.get(pos));
                case 5123 -> Short.toUnsignedInt(bytes.getShort(pos));
                default -> bytes.getInt(pos);
            };
        }
        V point(int i,double[] m) {
            require(i>=0 && i<count,"glTF index outside vertex buffer");
            int p=offset+stride*i;
            double x=bytes.getFloat(p),y=bytes.getFloat(p+4),z=bytes.getFloat(p+8);
            return new V(m[0]*x+m[4]*y+m[8]*z+m[12],m[1]*x+m[5]*y+m[9]*z+m[13],m[2]*x+m[6]*y+m[10]*z+m[14]);
        }
    }
    private Access access(int index,boolean position) {
        var a=item("accessors",index);
        var view=item("bufferViews",integer(a,"bufferView",-1));
        var bytes=buffers.get(integer(view,"buffer",-1));
        int type=integer(a,"componentType",-1),count=integer(a,"count",-1);
        require(!a.has("sparse") && a.get("type").getAsString().equals(position?"VEC3":"SCALAR")
            && (position?type==5126:type==5121||type==5123||type==5125),"Unsupported glTF accessor");
        int size=position?12:type==5121?1:type==5123?2:4;
        int start=integer(view,"byteOffset",0), length=integer(view,"byteLength",-1);
        int offset=integer(a,"byteOffset",0),stride=integer(view,"byteStride",size);
        require(count>0 && start>=0 && length>=0 && (long)start+length<=bytes.limit() && offset>=0 && stride>=size &&
            stride<=252 && offset+(count-1L)*stride+size<=length,"glTF accessor outside buffer view");
        return new Access(bytes,start+offset,stride,count,type);
    }
    private long inputFaces;
    private void mesh(int index,double[] world) {
        for(var p:array(item("meshes",index),"primitives")) {
            var primitive=p.getAsJsonObject();
            if(captureMaterials) {
                if(primitive.has("material")) {
                    int id=integer(primitive,"material",-1);
                    var m=item("materials",id);
                    String label=m.has("name")?m.get("name").getAsString():"material "+id;
                    currentMaterial="gltf["+id+"] "+label;
                } else currentMaterial="default";
                var attrs=primitive.getAsJsonObject("attributes");
                for(String key:attrs.keySet()) if(key.startsWith("COLOR_")) warnings.add("glTF vertex colors ignored");
                if(primitive.has("extensions")) warnings.add("glTF optional primitive extensions ignored");
            }
            require(integer(primitive,"mode",4)==4&&!primitive.has("targets"),"Expected static glTF TRIANGLES");
            Access pos=access(integer(primitive.getAsJsonObject("attributes"),"POSITION",-1),true);
            Access ids=primitive.has("indices")?access(integer(primitive,"indices",-1),false):null;
            int n=ids==null?pos.count:ids.count;
            require(n%3==0 && (inputFaces+=n/3)<=limits.memory/256,"Invalid or excessive glTF triangles");
            for(int i=0;i<n;i+=3) add(pos.point(ids==null?i:ids.index(i),world),
                pos.point(ids==null?i+1:ids.index(i+1),world),pos.point(ids==null?i+2:ids.index(i+2),world));
        }
    }

    // Separating axes: the triangle normal and the nine edge/axis crosses.
    // The initial integer voxel bounds already handle the three coordinate axes.
    private record Plane(V axis,double min,double max) {
        static Plane of(V v,V a,V b,V c) {
            double x=v.dot(a),y=v.dot(b),z=v.dot(c);
            double eps=(Math.abs(v.x)+Math.abs(v.y)+Math.abs(v.z))*1e-7;
            return new Plane(v,Math.min(x,Math.min(y,z))-eps,Math.max(x,Math.max(y,z))+eps);
        }
        boolean separates(double x,double y,double z,double w,double h,double d) {
            double center=x*axis.x+y*axis.y+z*axis.z;
            double r=w*Math.abs(axis.x)+h*Math.abs(axis.y)+d*Math.abs(axis.z);
            return center+r<min || center-r>max;
        }
    }
    private Plan.Spec spec;
    private TreeMap<Integer,BitSet> filled=new TreeMap<>();
    private long used;
    private void visit(Plane[] planes,int x,int y,int z,int u,int v,int w) {
        if((++tests&1023)==0) check();
        require(tests<=Math.min(limits.samples*64,100_000_000L),"Mesh intersection budget exceeded");
        int dx=u-x,dy=v-y,dz=w-z;
        for(var p:planes) if(p.separates((x+u)*.5,(y+v)*.5,(z+w)*.5,dx*.5,dy*.5,dz*.5)) return;
        if(dx==1&&dy==1&&dz==1) {
            int g=spec.grid(),i=((y/g)*spec.sz()+z/g)*spec.sx()+x/g;
            var bits=filled.computeIfAbsent(i,key->{
                require((used+=128+(g*g*g+7)/8)<=limits.memory,"Voxel storage budget exceeded");
                return new BitSet(g*g*g);
            });
            bits.set((y%g*g+z%g)*g+x%g);
        } else if(dx>=dy && dx>=dz) {
            int mid=x+dx/2;
            visit(planes,x,y,z,mid,v,w); visit(planes,mid,y,z,u,v,w);
        } else if(dy>=dz) {
            int mid=y+dy/2;
            visit(planes,x,y,z,u,mid,w); visit(planes,x,mid,z,u,v,w);
        } else {
            int mid=z+dz/2;
            visit(planes,x,y,z,u,v,mid); visit(planes,x,y,mid,u,v,w);
        }
    }
    private static int lower(double a) { return Math.max(0,(int)Math.floor(a-1e-8)); }
    private static int upper(double a,int max) { return Math.min(max,(int)Math.ceil(a+1e-8)); }
    // The error of subtracting the minimum and scaling is relative to the whole
    // extent, even at a vertex near zero. Never inflate the triangle-box test itself.
    static double snap(double pixel,double extent) {
        double nearest=Math.rint(pixel);
        double tolerance=Math.min(1e-3,3.0*Math.ulp((float)extent));
        return Math.abs(pixel-nearest)<=tolerance?nearest:pixel;
    }
    private static V snapped(V point,double extent) {
        return new V(snap(point.x,extent),snap(point.y,extent),snap(point.z,extent));
    }
    private static int blocks(double pixels,int grid,int span) {
        return Math.min(span,Math.max(1,(int)Math.ceil(pixels/grid)));
    }
    private void raster(V a,V b,V c) {
        int grid=spec.grid();
        V normal=b.sub(a).cross(c.sub(a));
        if(normal.x==0&&normal.y==0&&normal.z==0) return;
        V min=a.min(b).min(c),max=a.max(b).max(c);
        Plane[] planes=new Plane[10];
        planes[0]=Plane.of(normal,a,b,c);
        int next=1;
        for(V e:List.of(b.sub(a),c.sub(b),a.sub(c))) {
            planes[next++]=Plane.of(new V(0,e.z,-e.y),a,b,c);
            planes[next++]=Plane.of(new V(-e.z,0,e.x),a,b,c);
            planes[next++]=Plane.of(new V(e.y,-e.x,0),a,b,c);
        }
        visit(planes,lower(min.x),lower(min.y),lower(min.z),
            upper(max.x,spec.sx()*grid),upper(max.y,spec.sy()*grid),upper(max.z,spec.sz()*grid));
    }

    /** Reuse SAT with the caller's shared frame. No independent per-part scaling. */
    static final class SurfaceBatch {
        private final MeshIO mesh;
        SurfaceBatch(Plan.Spec spec,Limits limits,BooleanSupplier stop) {
            mesh=new MeshIO(limits,stop);
            mesh.spec=spec;
        }
        Map<Integer,BitSet> add(List<RawMesh.Tri> faces,RawMesh.V origin) {
            for(var t:faces) {
                mesh.check();
                mesh.raster(local(t.a(),origin),local(t.b(),origin),local(t.c(),origin));
            }
            var result=mesh.filled;
            mesh.filled=new TreeMap<>();
            return result;
        }
        private V local(RawMesh.V p,RawMesh.V origin) {
            var q=p.sub(origin).mul(mesh.spec.grid());
            return new V(q.x(),q.y(),q.z());
        }
    }

    private Models.Design sample(int x,int y,int z,int span,int grid,String material) {
        V size=hi.sub(lo);
        double extent=(double)span*grid;
        double scale=extent/Math.max(size.x,Math.max(size.y,size.z));
        V bounds=snapped(size.mul(scale),extent);
        spec=new Plan.Spec(x,y,z,blocks(bounds.x,grid,span),blocks(bounds.y,grid,span),blocks(bounds.z,grid,span),grid,"mesh");
        spec.check(limits);
        used=faces.size()*192L;
        for(var face:faces) {
            check();
            V a=snapped(face.a.sub(lo).mul(scale),extent),b=snapped(face.b.sub(lo).mul(scale),extent),
                c=snapped(face.c.sub(lo).mul(scale),extent);
            raster(a,b,c);
        }
        var cells=new ArrayList<Plan.Cell>();
        long voxels=0,cost=0;
        int boxes=0;
        String[] palette={null,material};
        for(var entry:filled.entrySet()) {
            check();
            int i=entry.getKey();
            var bits=entry.getValue();
            short[] field=Plan.scratch(grid*grid*grid);
            for(int b=bits.nextSetBit(0);b>=0;b=bits.nextSetBit(b+1)) field[b]=1;
            var cell=Plan.cell(x+i%spec.sx(),y+i/spec.sx()/spec.sz(),z+i/spec.sx()%spec.sz(),grid,
                Plan.merge(field,palette,grid,limits));
            voxels+=cell.voxels();
            limits.checkCounts(boxes+=cell.boxes(),cost+=Limits.cost(cell));
            cells.add(cell);
        }
        require(!cells.isEmpty(),"Mesh produced no surface");
        return new Models.Design(spec,new Plan(List.copyOf(cells),voxels,boxes));
    }
}
