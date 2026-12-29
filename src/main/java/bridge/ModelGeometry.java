package bridge;

import bridge.RawMesh.*;
import com.google.gson.*;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import static java.lang.Math.*;
import static bridge.ModelSource.require;

/** Ordered parts use one local coordinate frame from preview through conversion. */
record ModelGeometry(RawMesh mesh,List<Part> parts) {
    interface Field { double distance(V p); }
    record Part(String path,String material,Bounds bounds,Field field,boolean axisBox,int start,int end) {}
    private static final V ONE=new V(1,1,1);
    private static final V X=new V(1,0,0),Y=new V(0,1,0),Z=new V(0,0,1);
    private static final Frame IDENTITY=new Frame(V.ZERO,X,Y,Z);

    private record Frame(V pos,V a,V b,V c) {
        V vector(V p) {return a.mul(p.x()).add(b.mul(p.y())).add(c.mul(p.z()));}
        V point(V p) {return pos.add(vector(p));}
        boolean aligned() {return axial(a)&&axial(b)&&axial(c);}
        private static boolean axial(V v) {
            double t=v.maxAbs()*1e-12;
            return (abs(v.x())>t?1:0)+(abs(v.y())>t?1:0)+(abs(v.z())>t?1:0)==1;
        }
        double det(){return a.dot(b.cross(c));}
        Frame child(V move,V angles,V scale) {
            V r=angles.mul(PI/180);
            return new Frame(point(move),vector(rotate(X.mul(scale.x()),r)),
                vector(rotate(Y.mul(scale.y()),r)),vector(rotate(Z.mul(scale.z()),r)));
        }
        static V rotate(V p,V r) {
            double x=p.x(),y=p.y()*cos(r.x())-p.z()*sin(r.x()),z=p.y()*sin(r.x())+p.z()*cos(r.x());
            double i=x*cos(r.y())+z*sin(r.y()),k=-x*sin(r.y())+z*cos(r.y());
            return new V(i*cos(r.z())-y*sin(r.z()),i*sin(r.z())+y*cos(r.z()),k);
        }
        // Frobenius norm bounds the inverse stretch, including parent shear.
        Field world(Field local) {
            double d=1/det();
            V u=b.cross(c).mul(d),v=c.cross(a).mul(d),w=a.cross(b).mul(d);
            double k=1/sqrt(u.dot(u)+v.dot(v)+w.dot(w));
            return p->{
                V q=p.sub(pos);
                return k*local.distance(new V(u.dot(q),v.dot(q),w.dot(q)));
            };
        }
    }

    static ModelGeometry build(JsonObject doc,Limits limits,BooleanSupplier stop) {
        keys(doc,"schema","materials","nodes","importNotes");
        require(!doc.has("schema")||number(doc.get("schema"))==1,"Expected scene schema 1");
        var b=new Builder(limits,stop);
        if(doc.has("materials")) for(var e:object(doc,"materials").entrySet()) {
            name(e.getKey());
            b.palette.put(e.getKey(),block(string(e.getValue())));
        }
        require(b.palette.size()<=limits.materials,"Too many materials");
        b.visit(object(doc,"nodes"),IDENTITY,"",null);
        require(!b.faces.isEmpty(),"Empty scene");
        return new ModelGeometry(new RawMesh(List.copyOf(b.faces)),List.copyOf(b.parts));
    }
    private static void name(String k) {require(k.matches("[a-zA-Z][a-zA-Z0-9_-]{0,47}"),"Invalid component or palette name");}
    private static void keys(JsonObject o,String... allowed) {
        var all=List.of(allowed);
        for(String key:o.keySet()) require(all.contains(key),"Unknown field "+key);
    }
    private static JsonObject object(JsonObject o,String k) {
        require(o.has(k)&&o.get(k).isJsonObject(),"Expected object "+k);
        return o.getAsJsonObject(k);
    }
    private static String block(String id) {
        if(!id.contains(":")) id="minecraft:"+id;
        require(id.length()<=192 && Plan.BLOCK_ID.matcher(id).matches(),"Expected block or block#rrggbb");
        return Tint.key(id,Tint.color(id));
    }
    private static String string(JsonElement e) {
        require(e!=null&&e.isJsonPrimitive()&&e.getAsJsonPrimitive().isString(),"Expected a string");
        return e.getAsString();
    }
    private static double number(JsonElement e) {
        require(e!=null&&e.isJsonPrimitive()&&e.getAsJsonPrimitive().isNumber(),"Expected a number");
        double v=e.getAsDouble();
        require(Double.isFinite(v)&&abs(v)<=1_000_000,"Invalid or excessive coordinate");
        return v;
    }
    private static double positive(JsonObject o,String key) {
        double v=number(o.get(key));
        require(v>0,key+" must be positive");
        return v;
    }
    private static V xyz(JsonElement e) {
        require(e!=null&&e.isJsonArray()&&e.getAsJsonArray().size()==3,"Expected [x,y,z]");
        var a=e.getAsJsonArray();
        return new V(number(a.get(0)),number(a.get(1)),number(a.get(2)));
    }
    private static V vector(JsonObject o,String key,V fallback) {return o.has(key)?xyz(o.get(key)):fallback;}
    private static List<V> points(JsonObject o) {
        require(o.has("points")&&o.get("points").isJsonArray(),"Expected XYZ control points");
        var values=new ArrayList<V>();
        for(JsonElement p:o.getAsJsonArray("points")) values.add(xyz(p));
        return values;
    }

    private static final class Builder {
        final Limits limits;
        final BooleanSupplier stop;
        final Map<String,String> palette=new LinkedHashMap<>();
        final Set<String> used=new HashSet<>();
        final List<Part> parts=new ArrayList<>();
        final List<Tri> faces=new ArrayList<>();
        long visits;
        Builder(Limits l,BooleanSupplier stop){this.limits=l;this.stop=stop;}
        void visit(JsonObject nodes,Frame parent,String prefix,String inherited) {
            for(var e:nodes.entrySet()) {
                name(e.getKey());
                String path=prefix+e.getKey();
                require(path.length()<=384,"Component path too long");
                var o=object(nodes,e.getKey());
                V offset=vector(o,"move",V.ZERO),angles=vector(o,"rotate",V.ZERO),scale=vector(o,"scale",ONE);
                String material=inherited;
                if(o.has("material")) {
                    String key=string(o.get("material"));
                    material=palette.containsKey(key)?palette.get(key):block(key);
                }
                int count=1;
                V step=V.ZERO;
                if(o.has("array")) {
                    var a=object(o,"array");
                    keys(a,"count","step");
                    double n=positive(a,"count");
                    require(n==(int)n && n<=limits.blocks,"Invalid array count");
                    count=(int)n;
                    step=xyz(a.get("step"));
                }
                for(int i=0;i<count;i++) {
                    if(stop.getAsBoolean()) throw new CancellationException();
                    require(++visits<=limits.memory/8192,"Scene node budget exceeded");
                    String key=path+(count==1?"":".i"+i);
                    Frame frame=parent.child(offset.add(step.mul(i)),angles,scale);
                    require(abs(frame.det())>=1e-12 && Double.isFinite(frame.det()),"Singular transform at "+key);
                    if(o.has("children")) {
                        keys(o,"move","rotate","scale","array","material","children");
                        visit(object(o,"children"),frame,key+".",material);
                    } else {
                        require(material!=null,"Missing material at "+key);
                        used.add(material);
                        require(used.size()<=limits.materials,"Too many materials");
                        shape(o,key,frame,material);
                    }
                }
            }
        }

        void shape(JsonObject o,String path,Frame frame,String material) {
            String type=string(o.get("type"));
            String params=switch(type) {
                case "box" -> "size";
                case "sphere" -> "radius";
                case "cylinder" -> "radius top height";
                case "torus" -> "radius minor";
                case "tube" -> "radius points";
                case "patch" -> "points";
                case "mesh" -> "data";
                default -> throw new IllegalArgumentException("Unknown shape at "+path);
            };
            keys(o,("type move rotate scale array material steps "+params).split(" "));
            double steps=o.has("steps")?number(o.get("steps")):32;
            require(steps==(int)steps && steps>=4 && steps<=128,"steps must be an integer from 4 to 128");
            int n=(int)steps,start=faces.size();
            boolean reverse=frame.det()<0;
            Face emit=(a,b,c)->{
                if((faces.size()&255)==0 && stop.getAsBoolean()) throw new CancellationException();
                V u=frame.point(a),v=frame.point(b),w=frame.point(c);
                require(max(u.maxAbs(),max(v.maxAbs(),w.maxAbs()))<=1_000_000,"Transform out of range");
                if(v.sub(u).cross(w.sub(u)).length()<1e-12) return;
                require(faces.size()<limits.memory/512,"Source triangle budget exceeded. Reduce steps or copies.");
                faces.add(new Tri(u,reverse?w:v,reverse?v:w,material,path));
            };
            V half=null;
            Field field=null;
            switch(type) {
                case "box" -> {
                    V h=xyz(o.get("size")).mul(.5);
                    require(min(h.x(),min(h.y(),h.z()))>0,"Box size must be positive");
                    half=h;
                    RawMesh.box(h.mul(-1),h,emit);
                    field=p->max(abs(p.x())-h.x(),max(abs(p.y())-h.y(),abs(p.z())-h.z()));
                }
                case "sphere" -> {
                    double r=positive(o,"radius");
                    half=ONE.mul(r);
                    Surfaces.sphere(r,n,emit);
                    field=p->p.length()-r;
                }
                case "cylinder" -> {
                    double r=positive(o,"radius"),h=positive(o,"height"),t=o.has("top")?number(o.get("top")):r;
                    require(t>=0,"Negative top radius");
                    half=new V(max(r,t),h/2,max(r,t));
                    Surfaces.cylinder(r,t,h,n,emit);
                    double k=(t-r)/h,normal=hypot(k,1);
                    field=p->max(abs(p.y())-h/2,(hypot(p.x(),p.z())-r-(p.y()+h/2)*k)/normal);
                }
                case "torus" -> {
                    double r=positive(o,"radius"),t=positive(o,"minor");
                    require(r>t,"Torus radius must exceed minor");
                    half=new V(r+t,t,r+t);
                    Surfaces.torus(r,t,n,emit);
                    field=p->hypot(hypot(p.x(),p.z())-r,p.y())-t;
                }
                case "tube" -> Surfaces.tube(points(o),positive(o,"radius"),n,emit);
                case "patch" -> Surfaces.patch(points(o),n,emit);
                case "mesh" -> ModelImport.triangles(string(o.get("data")),emit);
            }
            require(faces.size()>start,"Degenerate geometry at "+path);
            Bounds bounds;
            if(half==null) bounds=new RawMesh(faces.subList(start,faces.size())).bounds();
            else {
                V lo=frame.pos,hi=frame.pos;
                for(var p:RawMesh.corners(half.mul(-1),half)){
                    V v=frame.point(p);lo=lo.min(v);hi=hi.max(v);
                }
                bounds=new Bounds(lo,hi);
            }
            parts.add(new Part(path,material,bounds,field==null?null:frame.world(field),type.equals("box")&&frame.aligned(),start,faces.size()));
        }
    }
}
