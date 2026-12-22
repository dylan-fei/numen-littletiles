package bridge;

import net.minecraft.nbt.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.regex.Pattern;

/** LittleGroup SNBT for plain non-structure cuboids. Coordinates relative to the draft origin. */
final class Blueprint {
    private static final Pattern FILE_NAME = Pattern.compile("[a-zA-Z0-9_-]{1,64}[.]snbt");

    static void write(Path file, Plan.Spec spec, Plan model) throws IOException {
        int g=spec.grid(),minX=Integer.MAX_VALUE,minY=minX,minZ=minX,maxX=0,maxY=0,maxZ=0;
        if(model.cells().size()>=8192 && model.uniform(spec)) {
            String id=model.cells().getFirst().parts().keySet().iterator().next();
            String size=spec.sx()*g+","+spec.sy()*g+","+spec.sz()*g;
            Files.writeString(file,"{boxes:1,grid:"+g+",min:[I;0,0,0],size:[I;"+size+"],t:{\""+Tint.base(id)+"\":[[I;"+Tint.color(id)+"],[I;0,0,0,"+size+"]]},tiles:1}");
            return;
        }
        var byMat=new LinkedHashMap<String,List<Plan.Cell>>();
        for(var c:model.cells()) {
            int x=(c.x()-spec.ox())*g,y=(c.y()-spec.oy())*g,z=(c.z()-spec.oz())*g;
            for(var e:c.parts().entrySet()) {
                byMat.computeIfAbsent(e.getKey(),k->new ArrayList<>()).add(c);
                for(var b:e.getValue()) {
                    minX=Math.min(minX,x+b.x());minY=Math.min(minY,y+b.y());minZ=Math.min(minZ,z+b.z());
                    maxX=Math.max(maxX,x+b.u());maxY=Math.max(maxY,y+b.v());maxZ=Math.max(maxZ,z+b.w());
                }
            }
        }
        if(model.cells().isEmpty()) minX=minY=minZ=0;
        var sb=new StringBuilder(65536);
        try(var out=new BufferedOutputStream(Files.newOutputStream(file),65536)) {
            sb.append("{boxes:").append(model.boxes())
              .append(",grid:").append(g)
              .append(",min:[I;").append(minX).append(',').append(minY).append(',').append(minZ)
              .append("],size:[I;").append(maxX-minX).append(',').append(maxY-minY).append(',').append(maxZ-minZ)
              .append("],t:{");
            boolean firstMat=true;
            for(var e:Tint.groups(byMat.keySet()).entrySet()) {
                if(!firstMat) sb.append(',');
                firstMat=false;
                sb.append('"').append(e.getKey()).append("\":[");
                boolean firstTint=true;
                for(String id:e.getValue()) {
                    if(!firstTint) sb.append(',');
                    firstTint=false;
                    sb.append("[I;").append(Tint.color(id)).append(']');
                    for(var c:byMat.get(id)) {
                        int x=(c.x()-spec.ox())*g,y=(c.y()-spec.oy())*g,z=(c.z()-spec.oz())*g;
                        for(var b:c.parts().get(id)) {
                            sb.append(",[I;").append(x+b.x()).append(',').append(y+b.y()).append(',').append(z+b.z())
                              .append(',').append(x+b.u()).append(',').append(y+b.v()).append(',').append(z+b.w());
                            if(b.roof()!=null) sb.append(b.roof().suffix(g));
                            sb.append(']');
                            if(sb.length()>=57344) {
                                out.write(sb.toString().getBytes(StandardCharsets.UTF_8));
                                sb.setLength(0);
                            }
                        }
                    }
                }
                sb.append(']');
            }
            sb.append("},tiles:").append(byMat.size()).append('}');
            out.write(sb.toString().getBytes(StandardCharsets.UTF_8));
        }
    }

    static CompoundTag export(Plan.Spec spec,Plan model) {
        var group=new CompoundTag();
        var tiles=new CompoundTag();
        var groups=new LinkedHashMap<String,ListTag>();
        int g=spec.grid(),minX=Integer.MAX_VALUE,minY=minX,minZ=minX,maxX=0,maxY=0,maxZ=0;
        for(var c:model.cells()) {
            int x=(c.x()-spec.ox())*g,y=(c.y()-spec.oy())*g,z=(c.z()-spec.oz())*g;
            for(var e:c.parts().entrySet()) {
                var list=groups.computeIfAbsent(e.getKey(),id->new ListTag());
                if(list.isEmpty()) list.add(new IntArrayTag(new int[]{Tint.color(e.getKey())}));
                for(var b:e.getValue()) {
                    int[] data=b.roof()==null?new int[6]:b.roof().nativeBox(g).getArray();
                    data[0]=x+b.x(); data[1]=y+b.y(); data[2]=z+b.z(); data[3]=x+b.u(); data[4]=y+b.v(); data[5]=z+b.w();
                    list.add(new IntArrayTag(data));
                    minX=Math.min(minX,x+b.x());minY=Math.min(minY,y+b.y());minZ=Math.min(minZ,z+b.z());
                    maxX=Math.max(maxX,x+b.u());maxY=Math.max(maxY,y+b.v());maxZ=Math.max(maxZ,z+b.w());
                }
            }
        }
        if(model.cells().isEmpty()) minX=minY=minZ=0;
        groups.forEach((id,content)->{
            String base=Tint.base(id);
            if(tiles.contains(base)) tiles.getList(base,11).addAll(content);
            else tiles.put(base,content);
        });
        group.put("t",tiles); group.putInt("grid",g);
        group.putInt("tiles",groups.size()); group.putInt("boxes",model.boxes());
        group.putIntArray("min",new int[]{minX,minY,minZ});
        group.putIntArray("size",new int[]{maxX-minX,maxY-minY,maxZ-minZ});
        return group;
    }

    static Models.Design read(Path imports,String file,int x,int y,int z,BooleanSupplier stop,Limits limits) throws Exception {
        if(!FILE_NAME.matcher(file).matches()) throw new IllegalArgumentException("Expected a simple .snbt filename");
        Path path=imports.resolve(file);
        if(Files.isSymbolicLink(path)||!Files.isRegularFile(path)||Files.size(path)>limits.importBytes)
            throw new IllegalArgumentException("Missing or oversized blueprint in imports/");
        String text=Files.readString(path);
        int level=0;
        for(int i=0;i<text.length();i++) {
            char ch=text.charAt(i);
            if(ch=='{'||ch=='[') level++;
            if(ch=='}'||ch==']') level--;
            if(level<0||level>16) throw new IllegalArgumentException("Invalid blueprint nesting");
        }
        return decode(TagParser.parseTag(text),x,y,z,stop,limits);
    }
    static Models.Design decode(CompoundTag group,int x,int y,int z,BooleanSupplier stop,Limits limits) {
        if(group.contains("c",10)&&!group.contains("t")) group=group.getCompound("c");
        if(group.contains("c")||group.contains("s")||group.contains("e"))
            throw new IllegalArgumentException("Only ordinary LittleGroup cuboids are supported");
        var tiles=group.getCompound("t");
        int g=group.contains("grid")?group.getInt("grid"):16;
        if(g<1||g>limits.grid||Integer.bitCount(g)!=1||tiles.isEmpty()||tiles.size()>limits.materials)
            throw new IllegalArgumentException("Unsupported grid or palette");
        int[] max=new int[3];
        int count=0;
        var palette=new HashSet<String>();
        for(String id:tiles.getAllKeys()) {
            if(id.length()>192||id.contains("#")||!Plan.BLOCK_ID.matcher(id).matches()) throw new IllegalArgumentException("Invalid block ID");
            var list=tiles.getList(id,11);
            if(list.size()<2||list.getIntArray(0).length!=1) throw new IllegalArgumentException("Expected color prefix");
            for(int i=0;i<list.size();i++) {
                int[] a=list.getIntArray(i);
                if(a.length==1) {
                    String key=Tint.key(id,a[0]);
                    if(key.length()>192||palette.add(key)&&palette.size()>limits.materials)
                        throw new IllegalArgumentException("Tinted palette exceeds limits");
                    if(i+1==list.size()||list.getIntArray(i+1).length==1)
                        throw new IllegalArgumentException("Missing geometry after color prefix");
                    continue;
                }
                if((a.length<6||a.length>19)||++count>limits.boxes) throw new IllegalArgumentException("Invalid box or box count");
                for(int j=0;j<3;j++) {
                    if(a[j]<0||a[j]>=a[j+3]||a[j+3]>limits.axis*g) throw new IllegalArgumentException("Invalid bounds");
                    max[j]=Math.max(max[j],a[j+3]);
                }
            }
        }
        var builder=new Models.Builder(new Plan.Spec(x,y,z,(max[0]+g-1)/g,(max[1]+g-1)/g,(max[2]+g-1)/g,g,"blueprint"),limits);
        for(String id:tiles.getAllKeys()) {
            var list=tiles.getList(id,11);
            String material=Tint.key(id,list.getIntArray(0)[0]);
            for(int i=1;i<list.size();i++) {
                int[] b=list.getIntArray(i);
                if(b.length==1) { material=Tint.key(id,b[0]); continue; }
                if(b.length!=6) {
                    int[] local=b.clone();
                    for(int t=0;t<6;t++) local[t]-=b[t%3]/g*g;
                    builder.add(b[0]/g,b[1]/g,b[2]/g,material,Roof.decode(local,g));
                    continue;
                }
                for(int j=b[1]/g;j*g<b[4];j++) for(int k=b[2]/g;k*g<b[5];k++) for(int h=b[0]/g;h*g<b[3];h++)
                    builder.add(h,j,k,material,new Plan.Box(Math.max(0,b[0]-h*g),Math.max(0,b[1]-j*g),Math.max(0,b[2]-k*g),
                        Math.min(g,b[3]-h*g),Math.min(g,b[4]-j*g),Math.min(g,b[5]-k*g)));
            }
        }
        return builder.finish(stop);
    }
}
