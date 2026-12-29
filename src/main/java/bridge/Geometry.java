package bridge;

import java.util.List;
import bridge.Expression.Node;

/** Signed distances for centered solids. Lipschitz bounds skip uniform regions. */
final class Geometry {
    interface Distance { double at(double x,double y,double z); }
    record Solid(Distance distance) implements Node {
        public double at(double x,double y,double z) { return distance.at(x,y,z)<=0 ? 1 : 0; }
        public int classify(double x,double y,double z,double size) {
            double h=size/2, d=distance.at(x+h,y+h,z+h);
            return d>0.867*size ? -1 : d< -0.867*size ? 1 : 0;
        }
        public boolean canClassify() { return true; }
        public boolean isSafe() { return true; }
    }
    private static Node bounded(double minX,double maxX,double minY,double maxY,double minZ,double maxZ,Node body) {
        return new Node() {
            public double at(double x,double y,double z) { return body.at(x,y,z); }
            public int classify(double x,double y,double z,double s) {
                if (x>=maxX || x+s<=minX || y>=maxY || y+s<=minY || z>=maxZ || z+s<=minZ) return -1;
                return 0;
            }
            public boolean canClassify() { return true; }
            public boolean isSafe() { return true; }
        };
    }
    static boolean known(String name) {
        return switch(name) {
            case "sphere","box","cylinder","torus","cone","ellipsoid","arch","move","turn","repeat","mirror","shell","wedge","spiral","extrude","polygon" -> true;
            default -> Curves.known(name);
        };
    }
    static Node make(String name,List<Node> args) {
        if (Curves.known(name)) return Curves.make(name,args);
        int n=switch(name) {
            case "sphere" -> 1;
            case "torus","cylinder","cone","turn","shell","mirror","extrude" -> 2;
            case "box","ellipsoid","arch","wedge","spiral","polygon" -> 3;
            default -> 4;
        };
        if (args.size()!=n) throw new IllegalArgumentException(name+" needs "+n+" arguments");
        Node last=args.get(args.size()-1);
        boolean transform = switch(name) {
            case "move","turn","repeat","mirror","shell","extrude" -> true;
            default -> false;
        };
        double[] param=new double[3];
        for (int i=0;i<(transform?n-1:n);i++) {
            if (!(args.get(i) instanceof Expression.Constant c))
                throw new IllegalArgumentException(name+" parameters require numeric literals");
            double v=c.value();
            if (Math.abs(v)>1e6 || (v<=0 && !List.of("move","turn","repeat").contains(name)))
                throw new IllegalArgumentException("Invalid "+name+" dimension");
            param[i]=v;
        }
        double a=param[0],b=param[1],c=param[2];
        return switch(name) {
            case "box" -> new Solid((x,y,z)->Math.max(Math.abs(x)-a/2,Math.max(Math.abs(y)-b/2,Math.abs(z)-c/2)));
            case "sphere" -> new Solid((x,y,z)->Math.sqrt(x*x+y*y+z*z)-a);
            case "cylinder" -> new Solid((x,y,z)->Math.max(Math.sqrt(x*x+z*z)-a,Math.abs(y)-b/2));
            case "torus" -> new Solid((x,y,z)->Math.hypot(Math.sqrt(x*x+z*z)-a,y)-b);
            case "ellipsoid" -> bounded(-a,a,-b,b,-c,c,(x,y,z)-> x*x/(a*a)+y*y/(b*b)+z*z/(c*c)<=1 ? 1 : 0);
            case "cone" -> bounded(-a,a,-b/2,b/2,-a,a,(x,y,z)-> Math.abs(y)<=b/2 && Math.hypot(x,z)<=a*(.5-y/b) ? 1 : 0);
            case "arch" -> bounded(-(a+b/2),a+b/2,0,a+b/2,-c/2,c/2,(x,y,z)-> y>=0 && Math.abs(z)<=c/2 && Math.abs(Math.hypot(x,y)-a)<=b/2 ? 1 : 0);
            case "wedge" -> bounded(-a/2,a/2,-b/2,b/2,-c/2,c/2,(x,y,z)->Math.abs(x)<=a/2 && Math.abs(z)<=c/2 && y>=-b/2 && y<=b*x/a ? 1 : 0);
            case "spiral" -> (x,y,z)->Math.hypot(Math.hypot(x,z)-a,
                wrap(y-b*Math.atan2(z,x)/(2*Math.PI),b))<=c ? 1 : 0;
            case "extrude" -> new Node() {
                public double at(double x,double y,double z) { return Math.abs(y)<=a/2 && last.at(x,0,z)!=0 ? 1 : 0; }
                public int classify(double x,double y,double z,double s) {
                    return (y>=a/2 || y+s<=-a/2) ? -1 : 0;
                }
                public boolean canClassify() { return true; }
                public boolean isSafe() { return last.isSafe(); }
            };
            case "polygon" -> {
                if(a<3||a!=Math.rint(a)) throw new IllegalArgumentException("polygon needs at least three sides");
                double r=b/Math.cos(Math.PI/a);
                yield bounded(-r,r,-c/2,c/2,-r,r,(x,y,z)->Math.abs(y)<=c/2 && Math.hypot(x,z)*Math.cos(wrap(Math.atan2(z,x),2*Math.PI/a))<=b ? 1 : 0);
            }
            case "shell" -> {
                if (!(last instanceof Solid solid)) throw new IllegalArgumentException("shell needs a box, sphere, cylinder or torus");
                yield new Solid((x,y,z)->Math.abs(solid.distance.at(x,y,z))-a/2);
            }
            case "move" -> last instanceof Solid solid
                ? new Solid((x,y,z)->solid.distance.at(x-a,y-b,z-c))
                : new Node() {
                    public double at(double x,double y,double z) { return last.at(x-a,y-b,z-c); }
                    public int classify(double x,double y,double z,double s) { return last.classify(x-a,y-b,z-c,s); }
                    public boolean canClassify() { return last.canClassify(); }
                    public boolean isSafe() { return last.isSafe(); }
                };
            case "turn" -> {
                double cos=Math.cos(a), sin=Math.sin(a);
                yield last instanceof Solid solid
                    ? new Solid((x,y,z)->solid.distance.at(cos*x-sin*z,y,sin*x+cos*z))
                    : (x,y,z)-> last.at(cos*x-sin*z,y,sin*x+cos*z);
            }
            case "repeat" -> (x,y,z)->last.at(wrap(x,a),wrap(y,b),wrap(z,c));
            case "mirror" -> {
                if (a!=1 && a!=2 && a!=3) throw new IllegalArgumentException("mirror axis is 1, 2 or 3");
                yield last instanceof Solid solid
                    ? new Solid((x,y,z)->solid.distance.at(a==1?Math.abs(x):x,a==2?Math.abs(y):y,a==3?Math.abs(z):z))
                    : (x,y,z)->last.at(a==1?Math.abs(x):x,a==2?Math.abs(y):y,a==3?Math.abs(z):z);
            }
            default -> throw new IllegalArgumentException(name);
        };
    }
    private static double wrap(double v,double p) { return p==0?v:Math.IEEEremainder(v,p); }
}
