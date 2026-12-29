package bridge;

import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Pattern;

/** Content-addressed immutable drafts. All methods touching disk run in Workers. */
final class Studio {
    private static final Pattern HEX32 = Pattern.compile("[0-9a-f]{32}");
    record PartCounts(long blocks, long voxels, long boxes) {}
    record Draft(String id,Plan.Spec spec,Plan plan,Path dir,String summary) {}
    record Options(boolean single,int batch,int micros,int singleLimit) {
        int allowance(int total,double mspt) {
            if(single && total>singleLimit)
                throw new IllegalArgumentException("singleMaxBlocks exceeded. Choose batched or reduce the design.");
            if(single) return total;
            return Math.min(total,Math.max(1,batch/(mspt>=48?4:mspt>=40?2:1)));
        }
        static Options load(Path config) throws IOException {
            try { return Limits.read(config).options; }
            catch(IllegalArgumentException ex) { throw new IOException(ex); }
        }
        static Options parse(Properties p) {
            String mode=p.getProperty("writeMode","batched").strip();
            if(!mode.equals("single")&&!mode.equals("batched")) throw new IllegalArgumentException("writeMode must be single or batched");
            return new Options(mode.equals("single"),Limits.value(p,"blocksPerTick",4,1,128),
                Limits.value(p,"microsPerTick",1800,100,10000),Limits.value(p,"singleMaxBlocks",512,1,4096));
        }
    }
    final boolean part;
    final Limits limits;
    final Path root,config,base;
    final String dimension;
    Studio(Path base,UUID owner,UUID companion,String dimension) {
        this(base,owner,companion,dimension,Limits.DEFAULT);
    }
    Studio(Path base,UUID owner,UUID companion,String dimension,Limits limits) {
        this.limits=limits;
        part=false;
        this.dimension=dimension;
        this.base=base;
        config=base.resolve("config/numen-littletiles.properties");
        root=base.resolve("numen-littletiles-workspaces").resolve(hash(owner+"/"+companion).substring(0,24))
            .resolve(hash(dimension).substring(0,16));
    }
    Studio(Studio parent) {
        part=true; limits=parent.limits; base=parent.base; config=parent.config;
        root=parent.root.resolve("parts"); dimension=parent.dimension;
    }
    String relative(Path path) { return base.relativize(path).toString().replace('\\','/'); }
    static String hash(String text) {
        return HexFormat.of().formatHex(sha().digest(text.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }
    private static MessageDigest sha() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException e) { throw new AssertionError(e); }
    }
    static <T> T io(Callable<T> f) {
        try { return f.call(); }
        catch(Exception ex) { throw new CompletionException(ex); }
    }
    private String signature(Plan.Spec spec) {
        return hash(spec.toString());
    }
    private Path folder(String id) {
        if(!HEX32.matcher(id).matches()) throw new IllegalArgumentException("Use the exact 32-character draft id");
        return root.resolve(id);
    }
    private void writeRef(Plan.Spec spec, String id) throws IOException {
        Path index=Files.createTempFile(root,".index-",".tmp");
        Files.writeString(index,id);
        Files.move(index,root.resolve(signature(spec)+".ref"),StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
    }
    // Derived assets may be repaired only after the model or project manifest was verified.
    // A cache from before hashes were introduced is rebuilt once, never blindly trusted.
    private static final String CHECKSUMS="previews.sha256";
    private static String asset(int index) {
        return index==4?"blueprint.snbt":Preview.ListHolder.VIEWS[index]+".png";
    }
    private static String digest(Path path) throws IOException {
        MessageDigest sha=sha();
        try(var in=new DigestInputStream(new BufferedInputStream(Files.newInputStream(path),65536),sha)) {
            in.transferTo(OutputStream.nullOutputStream());
        }
        return HexFormat.of().formatHex(sha.digest());
    }
    @FunctionalInterface private interface WriteFile { void write(Path path) throws IOException; }
    private static void replaceAsset(Path dest,WriteFile writer) throws IOException {
        Path temp=Files.createTempFile(dest.getParent(),".repair-",".tmp");
        try {
            writer.write(temp);
            Files.move(temp,dest,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(temp);
        }
    }
    static void sealPreviews(Path dir,boolean project,Textures.View textures) throws IOException {
        var hashes=new StringBuilder();
        for(int i=0;i<(project?4:5);i++) hashes.append(digest(dir.resolve(asset(i)))).append('\n');
        hashes.append(textures.key).append('\n');
        replaceAsset(dir.resolve(CHECKSUMS),temp->Files.writeString(temp,hashes));
    }
    private static BitSet damaged(Path dir,boolean project,Textures.View textures) throws IOException {
        Path manifest=dir.resolve(CHECKSUMS);
        String[] hashes=Files.isRegularFile(manifest,LinkOption.NOFOLLOW_LINKS) && Files.size(manifest)<=512
            ? new String(Files.readAllBytes(manifest),java.nio.charset.StandardCharsets.US_ASCII).split("\n")
            : new String[0];
        var missing=new BitSet();
        int keyIndex=project?4:5;
        if(hashes.length<=keyIndex || !textures.key.equals(hashes[keyIndex]))missing.set(0,4);
        for(int i=0;i<(project?4:5);i++) {
            Path file=dir.resolve(asset(i));
            if(i>=hashes.length || !Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)
                || Files.size(file)==0 || !hashes[i].equals(digest(file))) missing.set(i);
        }
        return missing;
    }
    private static void repairDraft(Path dir,Plan.Spec spec,Plan plan) throws IOException {
        var textures=Textures.current();
        BitSet bad=damaged(dir,false,textures);
        if(bad.isEmpty()) return;
        for(int i=bad.nextSetBit(0);i>=0;i=bad.nextSetBit(i+1)) {
            int view=i;
            replaceAsset(dir.resolve(asset(i)),temp->{
                if(view==4) Blueprint.write(temp,spec,plan);
                else Preview.render(spec,plan,temp,view,textures);
            });
        }
        sealPreviews(dir,false,textures);
    }
    static void repairProject(Path dir,Plan.Spec spec,List<String> ids,Studio parts,long blocks,long boxes) throws IOException {
        var textures=Textures.current();
        BitSet bad=damaged(dir,true,textures);
        if(bad.isEmpty()) return;
        var views=new LinkedHashMap<Integer,Preview>();
        for(int i=bad.nextSetBit(0);i>=0;i=bad.nextSetBit(i+1)) views.put(i,new Preview(spec,i,textures));
        for(var id:ids) {
            Plan plan=parts.load(id).plan();
            for(var frame:views.values()) frame.include(plan);
        }
        for(var entry:views.entrySet()) {
            int v=entry.getKey();
            replaceAsset(dir.resolve(asset(v)),temp->entry.getValue().finish(spec,temp,v,blocks,boxes));
        }
        sealPreviews(dir,true,textures);
    }
    CompletableFuture<Draft> save(Plan.Spec s,Plan plan) {
        return save(s,plan,null,null);
    }
    CompletableFuture<Draft> save(Plan.Spec s,Plan plan,Path parent,Plan.Spec dirty) {
        return Workers.async(()->io(()->{
            s.check(limits);
            long cost=0;
            for(var c:plan.cells()) cost+=Limits.cost(c);
            limits.checkCounts(plan.boxes(),cost);
            Files.createDirectories(part?root:root.resolve("imports"));
            Path temp=Files.createTempDirectory(root,".render-");
            MessageDigest sha=sha();
            try(var out=new DataOutputStream(new BufferedOutputStream(new DigestOutputStream(
                Files.newOutputStream(temp.resolve("model.bin")),sha),65536))) {
                boolean slopes=plan.cells().stream().anyMatch(Plan.Cell::inclined);
                boolean packed=!slopes && plan.cells().size()>=8192 && plan.cells().stream().allMatch(Plan.Cell::full);
                out.writeUTF(packed?"LT-STUDIO-3":slopes?"LT-STUDIO-4":"LT-STUDIO-1");
                out.writeUTF(dimension);
                for(int v:new int[]{s.ox(),s.oy(),s.oz(),s.sx(),s.sy(),s.sz(),s.grid()}) out.writeInt(v);
                out.writeUTF(s.rules());
                out.writeInt(plan.cells().size());
                if(packed) Packed.write(out,s,plan);
                else for(var cell:plan.cells()) {
                    out.writeInt(cell.x()); out.writeInt(cell.y()); out.writeInt(cell.z());
                    out.writeInt(cell.grid()); out.writeInt(cell.parts().size());
                    for(var e:cell.parts().entrySet()) {
                        out.writeUTF(e.getKey()); out.writeInt(e.getValue().size());
                        for(var b:e.getValue()) {
                            out.writeByte(b.x());out.writeByte(b.y());out.writeByte(b.z());
                            out.writeByte(b.u());out.writeByte(b.v());out.writeByte(b.w());
                            if(slopes) {
                                out.writeBoolean(b.roof()!=null);
                                if(b.roof()!=null) {
                                    for(int coordinate:b.vertices()) out.writeByte(coordinate);
                                }
                            }
                        }
                    }
                }
            }
            if(Files.size(temp.resolve("model.bin"))>limits.modelBytes) {
                Files.delete(temp.resolve("model.bin")); Files.delete(temp);
                throw new Limits.PartitionFull("maxModelMiB exceeded");
            }
            String digest=HexFormat.of().formatHex(sha.digest());
            String id=digest.substring(0,32);
            Path dest=folder(id);
            if(Files.exists(dest)) {
                Files.delete(temp.resolve("model.bin")); Files.delete(temp);
                verify(dest,id);
                String info=part?"":summary(s,plan);
                if(!part) {
                    repairDraft(dest,s,plan);
                    writeRef(s,id);
                }
                return new Draft(id,s,plan,dest,info);
            }
            if(part) return new Draft(id,s,plan,temp,"");
            String info=summary(s,plan);
            Files.writeString(temp.resolve("design.txt"),dimension+"\n"+s+"\n"+digest+"\n"+info);
            return new Draft(id,s,plan,temp,info);
        })).thenCompose(d->{
            if(d.dir.equals(folder(d.id))) return CompletableFuture.completedFuture(d);
            var textures=Textures.current();
            if(part) return Workers.async(()->io(()->publish(d,textures)));
            var frames=new CompletableFuture<?>[5];
            for(int i=0;i<4;i++) {
                int v=i;
                frames[i]=Workers.async(()->io(()->{
                    String file=Preview.ListHolder.VIEWS[v]+".png";
                    if(parent==null || !sameGeneration(parent,textures)) Preview.render(s,plan,d.dir.resolve(file),v,textures);
                    else Preview.patch(s,plan,d.dir.resolve(file),v,parent.resolve(file),dirty,textures);
                    return true;
                }));
            }
            frames[4]=Workers.async(()->io(()->{
                Blueprint.write(d.dir.resolve("blueprint.snbt"),s,plan);
                return true;
            }));
            return CompletableFuture.allOf(frames).thenCompose(ok->Workers.async(()->io(()->publish(d,textures))));
        });
    }
    private static boolean sameGeneration(Path dir,Textures.View textures) throws IOException {
        var file=dir.resolve(CHECKSUMS);
        return Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS) && Files.size(file)<=512
            && Files.readString(file).endsWith("\n"+textures.key+"\n");
    }
    private Draft publish(Draft d,Textures.View textures) throws IOException {
        Path dest=folder(d.id);
        if(!part) sealPreviews(d.dir,false,textures);
        synchronized(Studio.class) {
            if (!Files.exists(dest)) Files.move(d.dir,dest,StandardCopyOption.ATOMIC_MOVE);
        }
        if (Files.exists(d.dir)) {
            // Only the private scratch files of this render are discarded.
            if(!part) for(String v:Preview.ListHolder.VIEWS) Files.delete(d.dir.resolve(v+".png"));
            Files.delete(d.dir.resolve("model.bin")); if(!part) Files.delete(d.dir.resolve("design.txt"));
            if(!part) Files.delete(d.dir.resolve("blueprint.snbt"));
            if(!part) Files.delete(d.dir.resolve(CHECKSUMS));
            Files.delete(d.dir);
            verify(dest,d.id);
            if(!part) repairDraft(dest,d.spec,d.plan);
        }
        if(part) return new Draft(d.id,d.spec,d.plan,dest,"");
        writeRef(d.spec,d.id);
        return new Draft(d.id,d.spec,d.plan,dest,d.summary);
    }
    private void verify(Path dir,String id) throws IOException {
        Path model=dir.resolve("model.bin");
        if (Files.size(model)>limits.modelBytes) throw new IOException("Model too large");
        MessageDigest digest=sha();
        try(var in=new DigestInputStream(Files.newInputStream(model),digest)) { in.transferTo(OutputStream.nullOutputStream()); }
        if(!HexFormat.of().formatHex(digest.digest()).startsWith(id)) throw new IOException("Draft changed. Render again.");
    }
    Draft lookup(Plan.Spec spec) throws IOException {
        Path path=root.resolve(signature(spec)+".ref");
        if (!Files.isRegularFile(path)) throw new IOException("Run formula.preview with identical arguments before build");
        Draft d=load(Files.readString(path));
        if(!spec.equals(d.spec)) throw new IOException("Draft mismatch");
        return d;
    }
    PartCounts validatePart(String id) throws IOException {
        Path dir=folder(id);
        if (Files.size(dir.resolve("model.bin"))>limits.modelBytes) throw new IllegalArgumentException("maxModelMiB="+(limits.modelBytes>>20)+" exceeded");
        var digest=sha();
        try(var in=new DataInputStream(new BufferedInputStream(new DigestInputStream(Files.newInputStream(dir.resolve("model.bin")),digest),65536))) {
            String format=in.readUTF();
            if(format.equals("LT-STUDIO-2") || format.equals("LT-STUDIO-4") || format.equals("LT-STUDIO-3")) {
                long voxels=0,boxes=0;
                try(var reader=new CellReader(id)) {
                    for(Plan.Cell cell;(cell=reader.next())!=null;) {
                        voxels+=cell.voxels();
                        boxes+=cell.boxes();
                    }
                    return new PartCounts(reader.n,voxels,boxes);
                }
            }
            if (!format.equals("LT-STUDIO-1") || !dimension.equals(in.readUTF())) throw new IOException("Wrong world or format");
            var s=new Plan.Spec(in.readInt(),in.readInt(),in.readInt(),in.readInt(),in.readInt(),in.readInt(),in.readInt(),in.readUTF());
            s.check(limits);
            long voxels=0,cost=0;
            Set<String> palette=new HashSet<>();
            Set<String> cellMats=new HashSet<>();
            int n=in.readInt(), count=0, prev=-1;
            if(n<0||n>s.volume()) throw new IOException("Invalid cell count");
            for(int i=0;i<n;i++) {
                int x=in.readInt(),y=in.readInt(),z=in.readInt(),g=in.readInt(),m=in.readInt();
                int index=((y-s.oy())*s.sz()+z-s.oz())*s.sx()+x-s.ox();
                if(x<s.ox()||x>=s.ox()+s.sx()||y<s.oy()||y>=s.oy()+s.sy()||z<s.oz()||z>=s.oz()+s.sz()||
                   index<=prev||g!=s.grid()||m<1||m>limits.materials) throw new IOException("Invalid cell");
                prev=index;
                cellMats.clear();
                int perCell=0;
                boolean fullCell=false;
                int cmdLen=60+Integer.toString(x).length()+Integer.toString(y).length()+Integer.toString(z).length()
                    +Integer.toString(g).length()+Math.max(0,m-1);
                for(int j=0;j<m;j++) {
                    String material=in.readUTF();
                    int size=in.readInt();
                    if(material.length()>192 || !Plan.BLOCK_ID.matcher(material).matches()||!cellMats.add(material)
                        ||size<1||size>limits.perCell||(perCell+=size)>limits.perCell||(count+=size)>limits.boxes)
                        throw new IllegalArgumentException("Invalid model or maxBoxes="+limits.boxes+" maxBoxesPerBlock="+limits.perCell+" exceeded");
                    if(palette.add(material)&&palette.size()>limits.materials) throw new IllegalArgumentException("maxMaterials="+limits.materials+" exceeded");
                    cmdLen+=11+material.length();
                    for(int k=0;k<size;k++) {
                        int bx=in.readUnsignedByte(),by=in.readUnsignedByte(),bz=in.readUnsignedByte(),
                            bu=in.readUnsignedByte(),bv=in.readUnsignedByte(),bw=in.readUnsignedByte();
                        if(bx>=bu||by>=bv||bz>=bw||bu>g||bv>g||bw>g) throw new IOException("Invalid cuboid");
                        fullCell=bx==0&&by==0&&bz==0&&bu==g&&bv==g&&bw==g;
                        voxels+=(long)(bu-bx)*(bv-by)*(bw-bz);
                        cmdLen+=12+(bx<10?1:2)+(by<10?1:2)+(bz<10?1:2)+(bu<10?1:2)+(bv<10?1:2)+(bw<10?1:2);
                    }
                }
                cost+=perCell==1 && fullCell?96L:2L*cmdLen+512+96L*perCell;
                limits.checkCounts(count,cost);
            }
            if(in.read()!=-1 || !HexFormat.of().formatHex(digest.digest()).startsWith(id)) throw new IOException("Draft changed. Render again.");
            return new PartCounts(n,voxels,count);
        }
    }
    // Reopen at the saved offset for large fan-in so the merge does not hold
    // one OS file handle per part. The complete byte stream is still verified.
    private static final class Window extends InputStream {
        private final Path path;
        private long offset;
        Window(Path path) { this.path=path; }
        @Override public int read(byte[] b,int start,int length) throws IOException {
            try(var channel=java.nio.channels.FileChannel.open(path,StandardOpenOption.READ)) {
                int n=channel.read(java.nio.ByteBuffer.wrap(b,start,length),offset);
                if(n>0) offset+=n;
                return n;
            }
        }
        @Override public int read() throws IOException {
            byte[] b=new byte[1];
            return read(b,0,1)<0?-1:b[0]&255;
        }
    }

    /** Read at most one cell ahead per partition. The last read verifies the complete digest. */
    final class CellReader implements Closeable {
        private final DataInputStream in;
        private final MessageDigest digest=sha();
        private final String id;
        private final boolean packed,legacy,slopes;
        private final Set<String> palette=new HashSet<>();
        final Plan.Spec s;
        final int n;
        private int indexInFile,prev=-1,count,runLeft;
        private String runMaterial;
        private long cost;
        private boolean verified;

        CellReader(String id) throws IOException { this(id,false); }
        CellReader(String id,boolean many) throws IOException {
            this.id=id;
            Path file=folder(id).resolve("model.bin");
            if(Files.size(file)>limits.modelBytes) throw new IllegalArgumentException("maxModelMiB="+(limits.modelBytes>>20)+" exceeded");
            InputStream source=many?new Window(file):Files.newInputStream(file);
            in=new DataInputStream(new BufferedInputStream(new DigestInputStream(source,digest),many?4096:16384));
            try {
                String format=in.readUTF();
                packed=format.equals("LT-STUDIO-3");
                legacy=format.equals("LT-STUDIO-2");
                slopes=legacy||format.equals("LT-STUDIO-4");
                if((!packed&&!slopes&&!format.equals("LT-STUDIO-1"))||!dimension.equals(in.readUTF()))
                    throw new IOException("Wrong world or format");
                s=new Plan.Spec(in.readInt(),in.readInt(),in.readInt(),in.readInt(),in.readInt(),in.readInt(),in.readInt(),in.readUTF());
                s.check(limits);
                n=in.readInt();
                if(n<0||n>s.volume()) throw new IOException("Invalid cell count");
                if(packed) limits.checkCounts(n,96L*n);
            } catch(IOException|RuntimeException e) { in.close(); throw e; }
        }
        private Plan.Cell packedCell() throws IOException {
            if(runLeft==0) {
                int start=in.readInt();
                runLeft=in.readInt();
                runMaterial=in.readUTF();
                if(start<=prev||runLeft<=0||runLeft>n-indexInFile||start>s.volume()-runLeft||
                    runMaterial.length()>192||!Plan.BLOCK_ID.matcher(runMaterial).matches()||
                    palette.add(runMaterial)&&palette.size()>limits.materials) throw new IOException("Invalid packed run");
                prev=start-1;
            }
            runLeft--; indexInFile++; prev++;
            return Plan.solid(s.ox()+prev%s.sx(),s.oy()+prev/s.sx()/s.sz(),s.oz()+prev/s.sx()%s.sz(),s.grid(),runMaterial);
        }
        Plan.Cell next() throws IOException {
            if(verified) return null;
            if(indexInFile==n) {
                if(in.read()!=-1||!HexFormat.of().formatHex(digest.digest()).startsWith(id))
                    throw new IOException("Draft changed. Render again.");
                verified=true;
                return null;
            }
            if(packed) return packedCell();
            indexInFile++;
            int x=in.readInt(),y=in.readInt(),z=in.readInt(),g=in.readInt(),m=in.readInt();
            int index=((y-s.oy())*s.sz()+z-s.oz())*s.sx()+x-s.ox();
            if(x<s.ox()||x>=s.ox()+s.sx()||y<s.oy()||y>=s.oy()+s.sy()||z<s.oz()||z>=s.oz()+s.sz()||
               index<=prev||g!=s.grid()||m<1||m>limits.materials) throw new IOException("Invalid cell");
            prev=index;
            var parts=new LinkedHashMap<String,List<Plan.Box>>(m*2);
            int perCell=0;
            for(int j=0;j<m;j++) {
                String material=in.readUTF();
                int size=in.readInt();
                if(material.length()>192 || !Plan.BLOCK_ID.matcher(material).matches()||parts.containsKey(material)
                    ||size<1||size>limits.perCell||(perCell+=size)>limits.perCell||(count+=size)>limits.boxes)
                    throw new IllegalArgumentException("Invalid model or maxBoxes="+limits.boxes+" maxBoxesPerBlock="+limits.perCell+" exceeded");
                if(palette.add(material)&&palette.size()>limits.materials) throw new IllegalArgumentException("maxMaterials="+limits.materials+" exceeded");
                var boxes=new ArrayList<Plan.Box>(size);
                for(int k=0;k<size;k++) {
                    var b=new Plan.Box(in.readUnsignedByte(),in.readUnsignedByte(),in.readUnsignedByte(),
                        in.readUnsignedByte(),in.readUnsignedByte(),in.readUnsignedByte());
                    if(b.x()>=b.u()||b.y()>=b.v()||b.z()>=b.w()||b.u()>g||b.v()>g||b.w()>g)
                        throw new IOException("Invalid cuboid");
                    if(slopes && in.readBoolean()) {
                        Plan.Box shape;
                        if(legacy) shape=new Roof(in.readUnsignedByte(),in.readUnsignedByte(),in.readUnsignedByte(),in.readUnsignedByte()).box(g);
                        else {
                            var vertices=new ArrayList<Integer>(24);
                            for(int v=0;v<24;v++) vertices.add(in.readUnsignedByte());
                            shape=Roof.deform(vertices,g);
                        }
                        if(shape.roof()==null||shape.x()!=b.x()||shape.y()!=b.y()||shape.z()!=b.z()||
                            shape.u()!=b.u()||shape.v()!=b.v()||shape.w()!=b.w()) throw new IOException("Invalid geometry");
                        b=shape;
                    }
                    boxes.add(b);
                }
                parts.put(material,boxes);
            }
            var cell=Plan.cell(x,y,z,g,parts);
            limits.checkCounts(count,cost+=Limits.cost(cell));
            return cell;
        }
        public void close() throws IOException { in.close(); }
    }

    Draft load(String id) throws IOException {
        try(var reader=new CellReader(id)) {
            var cells=new ArrayList<Plan.Cell>(reader.n);
            long voxels=0;
            int boxes=0;
            for(Plan.Cell cell;(cell=reader.next())!=null;) {
                cells.add(cell); voxels+=cell.voxels(); boxes+=cell.boxes();
            }
            var plan=new Plan(Collections.unmodifiableList(cells),voxels,boxes);
            var dir=folder(id);
            if(!part) repairDraft(dir,reader.s,plan);
            return new Draft(id,reader.s,plan,dir,part?"":summary(reader.s,plan));
        }
    }
    String workspaceList() throws IOException {
        String ordinary=list();
        String projects=new ProjectFiles(this).list();
        if(projects.isEmpty()) return ordinary;
        return (ordinary.isEmpty()?"":ordinary+"\n")+"p-"+projects.replace("\n","\np-");
    }
    String list() throws IOException {
        if(!Files.isDirectory(root)) return "";
        try(var files=Files.list(root)) {
            return String.join("\n",files.filter(f->HEX32.matcher(f.getFileName().toString()).matches())
                .sorted(Comparator.comparingLong((Path p)->p.toFile().lastModified()).reversed()).limit(30)
                .map(p->p.getFileName().toString()).toList());
        }
    }
    static String summary(Plan.Spec s,Plan model) {
        var palette=new TreeMap<String,Long>();
        int w=Math.min(36,s.sx()*s.grid()),h=Math.min(18,s.sy()*s.grid());
        char[][] rows=new char[h][w];
        for(char[] row:rows) Arrays.fill(row,'.');
        if(model.uniform(s)) {
            for(char[] row:rows) Arrays.fill(row,'#');
            palette.put(model.cells().getFirst().parts().keySet().iterator().next(),model.voxels());
        } else for(var c:model.cells()) for(var entry:c.parts().entrySet()) {
            for(var b:entry.getValue()) {
                palette.merge(entry.getKey(),(long)b.volume(),Long::sum);
                int x=(c.x()-s.ox())*c.grid(),y=(c.y()-s.oy())*c.grid();
                int width=s.sx()*c.grid(),height=s.sy()*c.grid();
                for(int j=(y+b.y())*h/height;j<=(y+b.v()-1)*h/height;j++)
                    Arrays.fill(rows[h-1-j],(x+b.x())*w/width,(x+b.u()-1)*w/width+1,'#');
            }
        }
        var out=new StringBuilder("X/Y silhouette\n");
        for(char[] row:rows) out.append(row).append('\n');
        palette.forEach((name,count)->out.append(String.format("%06x %s %d%n",Preview.color(name),name,count)));
        return out.toString();
    }
}
