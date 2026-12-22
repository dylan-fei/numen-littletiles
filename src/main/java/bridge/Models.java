package bridge;

import java.util.*;
import java.util.function.BooleanSupplier;

/** Geometry editing on saved drafts. Coordinates are block-aligned, cuboids use half-open ends. */
final class Models {
    record Design(Plan.Spec spec,Plan plan) {}
    static final class Builder {
        private final Plan.Spec spec;
        private final TreeMap<Integer,Map<String,List<Plan.Box>>> data=new TreeMap<>();
        private int total;
        final Limits limits;
        Builder(Plan.Spec spec,Limits limits) { this.spec=spec; this.limits=limits; spec.check(limits); }
        void add(int x,int y,int z,String material,Plan.Box b) {
            if(x<0 || y<0 || z<0 || x>=spec.sx() || y>=spec.sy() || z>=spec.sz())
                throw new IllegalArgumentException("Part outside design");
            if(++total>limits.boxes) throw new IllegalArgumentException("Too many parts");
            data.computeIfAbsent((y*spec.sz()+z)*spec.sx()+x,k->new LinkedHashMap<>())
                .computeIfAbsent(material,k->new ArrayList<>()).add(b);
        }
        Design finish(BooleanSupplier stop) {
            var cells=new ArrayList<Plan.Cell>(data.size());
            long voxels=0; int count=0;
            var palette=new HashSet<String>();
            int g=spec.grid(), len=g*g*g;
            for(var entry:data.entrySet()) {
                if(stop.getAsBoolean()) throw new java.util.concurrent.CancellationException();
                int index=entry.getKey();
                if(entry.getValue().values().stream().flatMap(List::stream).anyMatch(box->box.roof()!=null)) {
                    Fragments.check(entry.getValue(),limits);
                    palette.addAll(entry.getValue().keySet());
                    if(palette.size()>limits.materials) throw new IllegalArgumentException("Too many materials");
                    var slope=Plan.cell(spec.ox()+index%spec.sx(),spec.oy()+index/spec.sx()/spec.sz(),
                        spec.oz()+index/spec.sx()%spec.sz(),g,entry.getValue());
                    cells.add(slope); count+=slope.boxes(); voxels+=slope.voxels(); continue;
                }
                short[] field=Plan.scratch(len);
                var names=new String[entry.getValue().size()+1];
                int expected=0, next=1;
                for(var e:entry.getValue().entrySet()) {
                    palette.add(e.getKey());
                    if(palette.size()>limits.materials) throw new IllegalArgumentException("maxMaterials="+limits.materials+" exceeded");
                    short id=(short)next++;
                    names[id]=e.getKey();
                    for(var b:e.getValue()) {
                        expected+=b.volume();
                        if(expected>len) throw new IllegalArgumentException("Overlap in input");
                        Volumes.paint(field,g,g,b,id);
                    }
                }
                var cell=Plan.cell(spec.ox()+index%spec.sx(),spec.oy()+index/spec.sx()/spec.sz(),
                    spec.oz()+index/spec.sx()%spec.sz(),g,Plan.merge(field,names,g,limits));
                if(cell==null||expected!=cell.voxels()) throw new IllegalArgumentException("Overlapping pieces");
                cells.add(cell); count+=cell.boxes(); voxels+=expected;
            }
            return new Design(spec,new Plan(List.copyOf(cells),voxels,count));
        }
    }

    static Design move(Studio.Draft d,int x,int y,int z,String op,BooleanSupplier stop,Limits limits) {
        var s=d.spec();
        boolean swap=op.equals("right")||op.equals("left");
        int g=s.grid();
        var out=new Builder(new Plan.Spec(x,y,z,swap?s.sz():s.sx(),s.sy(),swap?s.sx():s.sz(),g,op+" "+d.id()),limits);
        for(var c:d.plan().cells()) {
            int i=c.x()-s.ox(),j=c.y()-s.oy(),k=c.z()-s.oz();
            for(var e:c.parts().entrySet()) for(var b:e.getValue()) {
                String m=e.getKey();
                switch(op) {
                    case "move" -> out.add(i,j,k,m,b);
                    case "mirror_x" -> out.add(s.sx()-1-i,j,k,m,b.roof()!=null?b.roof().rotate(op).box(g):new Plan.Box(g-b.u(),b.y(),b.z(),g-b.x(),b.v(),b.w()));
                    case "mirror_z" -> out.add(i,j,s.sz()-1-k,m,b.roof()!=null?b.roof().rotate(op).box(g):new Plan.Box(b.x(),b.y(),g-b.w(),b.u(),b.v(),g-b.z()));
                    case "right" -> out.add(s.sz()-1-k,j,i,m,b.roof()!=null?b.roof().rotate(op).box(g):new Plan.Box(g-b.w(),b.y(),b.x(),g-b.z(),b.v(),b.u()));
                    case "left" -> out.add(k,j,s.sx()-1-i,m,b.roof()!=null?b.roof().rotate(op).box(g):new Plan.Box(b.z(),b.y(),g-b.u(),b.w(),b.v(),g-b.x()));
                    default -> throw new IllegalArgumentException("Use move, right, left, mirror_x or mirror_z");
                }
            }
        }
        return out.finish(stop);
    }

    private static Plan.Cell rescale(Plan.Cell c,int g) {
        if(c.grid()==g) return c;
        int scale=g/c.grid();
        var scaled=new LinkedHashMap<String,List<Plan.Box>>(c.parts().size()*2);
        for(var e:c.parts().entrySet()) {
            var list=new ArrayList<Plan.Box>(e.getValue().size());
            for(var b:e.getValue()) list.add(b.roof()!=null?b.roof().scale(scale).box(g):new Plan.Box(b.x()*scale,b.y()*scale,b.z()*scale,b.u()*scale,b.v()*scale,b.w()*scale));
            scaled.put(e.getKey(),list);
        }
        return Plan.cell(c.x(),c.y(),c.z(),g,scaled);
    }

    static Design combine(Studio.Draft a,Studio.Draft b,String op,BooleanSupplier stop,Limits limits) {
        if(!List.of("append","union","overwrite","subtract","intersect","replace").contains(op))
            throw new IllegalArgumentException("Unknown draft operation");
        var p=a.spec(); var q=b.spec();
        int x=Math.min(p.ox(),q.ox()),y=Math.min(p.oy(),q.oy()),z=Math.min(p.oz(),q.oz());
        int g=Math.max(p.grid(),q.grid());
        var s=new Plan.Spec(x,y,z,Math.max(p.ox()+p.sx(),q.ox()+q.sx())-x,
            Math.max(p.oy()+p.sy(),q.oy()+q.sy())-y,Math.max(p.oz()+p.sz(),q.oz()+q.sz())-z,g,
            op+" "+a.id()+" "+b.id());
        s.check(limits);
        // Each draft already uses Y/Z/X order. Walk both lists instead of building a
        // second spatial index with a map node and array for every occupied position.
        var lhs=a.plan().cells();
        var rhs=b.plan().cells();
        var cells=new ArrayList<Plan.Cell>(Math.max(lhs.size(),rhs.size()));
        long voxels=0,cost=0; int count=0, len=g*g*g;
        Set<String> palette=new HashSet<>();
        short[] rightBuf=null;
        int iLeft=0,iRight=0;
        while(iLeft<lhs.size()||iRight<rhs.size()) {
            if(stop.getAsBoolean()) throw new java.util.concurrent.CancellationException();
            int li=iLeft<lhs.size()?Plan.index(s,lhs.get(iLeft)):Integer.MAX_VALUE;
            int ri=iRight<rhs.size()?Plan.index(s,rhs.get(iRight)):Integer.MAX_VALUE;
            var first=li<=ri?lhs.get(iLeft++):null;
            var second=ri<=li?rhs.get(iRight++):null;
            Plan.Cell combined;
            if(second==null) {
                combined=op.equals("intersect")?null:rescale(first,g);
            } else if(first==null) {
                combined=(op.equals("append")||op.equals("union")||op.equals("overwrite"))?rescale(second,g):null;
            } else if(first.equals(second) && !op.equals("append")) {
                combined=op.equals("subtract")?null:rescale(first,g);
            } else if(first.full() && (op.equals("union")||op.equals("append"))) {
                if(op.equals("append")) throw new IllegalArgumentException("Drafts overlap");
                combined=rescale(first,g);
            } else if(second.full() && !op.equals("append") && !op.equals("replace") && !op.equals("union")) {
                combined=switch(op) {
                    case "intersect" -> rescale(first,g);
                    case "overwrite" -> rescale(second,g);
                    default -> null;
                };
            } else if(op.equals("append")&&(first.inclined()||second.inclined())) {
                combined=Fragments.join(first,second,g,limits);
            } else {
                var c=first;
                var matToId=new HashMap<String,Short>();
                var names=new ArrayList<String>();
                names.add(null);
                short[] left=Plan.scratch(len);
                if(rightBuf==null) rightBuf=new short[len]; else Arrays.fill(rightBuf,(short)0);
                for(var e:first.parts().entrySet()) {
                    short id=matToId.computeIfAbsent(e.getKey(),k->{ names.add(k); return (short)(names.size()-1); });
                    for(var box:e.getValue()) Volumes.paint(left,g,first.grid(),box,id);
                }
                for(var e:second.parts().entrySet()) {
                    short id=matToId.computeIfAbsent(e.getKey(),k->{ names.add(k); return (short)(names.size()-1); });
                    for(var box:e.getValue()) Volumes.paint(rightBuf,g,second.grid(),box,id);
                }
                for(int i=0;i<len;i++) {
                    short l=left[i], r=rightBuf[i];
                    if(r!=0 && l!=0 && op.equals("append")) throw new IllegalArgumentException("Drafts overlap");
                    left[i]=switch(op) {
                        case "append","union" -> l==0?r:l;
                        case "overwrite" -> r==0?l:r;
                        case "subtract" -> r==0?l:(short)0;
                        case "intersect" -> r==0?(short)0:l;
                        case "replace" -> l!=0 && r!=0?r:l;
                        default -> throw new IllegalArgumentException("Unknown draft operation");
                    };
                }
                combined=Plan.cell(c.x(),c.y(),c.z(),g,Plan.merge(left,names.toArray(String[]::new),g,limits));
            }
            if(combined!=null) {
                palette.addAll(combined.parts().keySet());
                if((count+=combined.boxes())>limits.boxes||palette.size()>limits.materials) throw new IllegalArgumentException("Combined plan too large");
                limits.checkCounts(count,cost+=Limits.cost(combined));
                voxels+=combined.voxels(); cells.add(combined);
            }
        }
        return new Design(s,new Plan(List.copyOf(cells),voxels,count));
    }
    static String[] field(Plan.Cell c,int grid) {
        String[] result=new String[grid*grid*grid];
        if(c!=null) c.parts().forEach((id,boxes)->boxes.forEach(b->Volumes.paint(result,grid,c.grid(),b,id)));
        return result;
    }
}
