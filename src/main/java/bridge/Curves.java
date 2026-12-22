package bridge;

import java.util.List;
import bridge.Expression.Node;

/** Static curve parameters and transforms are computed once per expression, never per voxel. */
final class Curves {
    private Curves() {}

    static boolean known(String name) {
        return switch(name) {
            case "bezier","sweep","loft","rings","radial","path","gradient" -> true;
            default -> false;
        };
    }

    static Node make(String name,List<Node> args) {
        boolean array=name.equals("radial") || name.equals("path") || name.equals("gradient");
        int n=args.size()-(array?1:0);
        boolean valid=switch(name) {
            case "bezier" -> n==13;
            case "sweep","path" -> n>=7 && (n-1)%3==0;
            case "loft" -> n>=6 && n%3==0;
            case "rings","gradient" -> n==6;
            case "radial" -> n==2;
            default -> false;
        };
        if(!valid) throw new IllegalArgumentException("Invalid argument count for "+name);
        double[] a=new double[n];
        for(int i=0;i<n;i++) {
            if(!(args.get(i) instanceof Expression.Constant c) || Math.abs(c.value())>1e6)
                throw new IllegalArgumentException(name+" needs constant coordinates within ±1000000");
            a[i]=c.value();
        }
        if(name.equals("loft")) return loft(a);
        if(name.equals("bezier")||name.equals("sweep")) {
            positive(a[0]);
            double[] points=name.equals("bezier")?bezier(a):a;
            return tube(points,a[0]);
        }
        int count=(int)a[0];
        if(count<1||count>128||count!=a[0]) throw new IllegalArgumentException("Array count must be an integer in 1..128");
        if(name.equals("rings")) return rings(a,count);
        if(!(args.getLast() instanceof Geometry.Solid solid))
            throw new IllegalArgumentException(name+" requires a distance solid such as box, sphere, cylinder or torus");
        return copies(name,a,count,solid.distance());
    }

    private static void positive(double v) {
        if(v<=0) throw new IllegalArgumentException("Radii and scales must be positive");
    }

    // P is a cubic. The linear interpolation error is bounded by max|P''| / (8*n*n).
    private static double[] bezier(double[] a) {
        double max=0;
        for(int i=1;i<=4;i+=3) {
            double d=0;
            for(int j=i;j<i+3;j++) {
                double v=a[j]-2*a[j+3]+a[j+6];
                d+=v*v;
            }
            max=Math.max(max,6*Math.sqrt(d));
        }
        int count=Math.clamp((int)Math.ceil(Math.sqrt(max*64)),1,512);
        double[] p=new double[1+(count+1)*3];
        for(int i=0;i<=count;i++) {
            double t=(double)i/count,u=1-t;
            for(int k=1;k<=3;k++) p[3*i+k]=u*u*u*a[k]+3*u*u*t*a[k+3]+3*u*t*t*a[k+6]+t*t*t*a[k+9];
        }
        return p;
    }

    private record Segment(double x,double y,double z,double dx,double dy,double dz,double length2) {
        double distance2(double px,double py,double pz) {
            double u=px-x,v=py-y,w=pz-z;
            double t=length2==0?0:Math.clamp((u*dx+v*dy+w*dz)/length2,0,1);
            u-=t*dx; v-=t*dy; w-=t*dz;
            return u*u+v*v+w*w;
        }
    }
    private static Segment[] segments(double[] a) {
        Segment[] lines=new Segment[(a.length-1)/3-1];
        for(int i=0;i<lines.length;i++) {
            int j=1+3*i;
            double dx=a[j+3]-a[j],dy=a[j+4]-a[j+1],dz=a[j+5]-a[j+2];
            lines[i]=new Segment(a[j],a[j+1],a[j+2],dx,dy,dz,dx*dx+dy*dy+dz*dz);
        }
        return lines;
    }
    private static Node tube(double[] a,double radius) {
        var lines=segments(a);
        return new Geometry.Solid((x,y,z)->{
            double d=Double.POSITIVE_INFINITY;
            for(var line:lines) d=Math.min(d,line.distance2(x,y,z));
            return Math.sqrt(d)-radius;
        });
    }

    private static Node loft(double[] a) {
        double maxX=0,maxZ=0;
        for(int i=0;i<a.length;i+=3) {
            if(i!=0 && a[i]<=a[i-3]) throw new IllegalArgumentException("Loft heights must increase");
            positive(a[i+1]); positive(a[i+2]);
            maxX=Math.max(maxX,a[i+1]); maxZ=Math.max(maxZ,a[i+2]);
        }
        final double boundX=maxX,boundZ=maxZ;
        return new Node() {
            public double at(double x,double y,double z) {
                if(y<a[0]||y>a[a.length-3]) return 0;
                int i=3;
                while(y>a[i]) i+=3;
                double t=(y-a[i-3])/(a[i]-a[i-3]);
                double dx=x/((1-t)*a[i-2]+t*a[i+1]),dz=z/((1-t)*a[i-1]+t*a[i+2]);
                return dx*dx+dz*dz<=1?1:0;
            }
            public int classify(double x,double y,double z,double size) {
                return y>a[a.length-3]||y+size<a[0]||x>boundX||x+size< -boundX||z>boundZ||z+size< -boundZ ? -1:0;
            }
            public boolean canClassify() { return true; }
            public boolean isSafe() { return true; }
        };
    }

    private static Node rings(double[] a,int count) {
        positive(a[1]);positive(a[2]);positive(a[5]);
        double dr=(a[2]-a[1])/Math.max(1,count-1),dy=(a[4]-a[3])/Math.max(1,count-1);
        double step2=dr*dr+dy*dy;
        return new Geometry.Solid((x,y,z)->{
            double u=Math.sqrt(x*x+z*z)-a[1],v=y-a[3];
            double i=step2==0?0:Math.clamp(Math.rint((u*dr+v*dy)/step2),0,count-1);
            u-=i*dr; v-=i*dy;
            return Math.sqrt(u*u+v*v)-a[5];
        });
    }

    private record Copy(double x,double y,double z,double cos,double sin,double scale) {
        double distance(Geometry.Distance shape,double px,double py,double pz) {
            double u=(px-x)/scale,w=(pz-z)/scale;
            return scale*shape.at(cos*u+sin*w,(py-y)/scale,cos*w-sin*u);
        }
    }
    private static Node copies(String name,double[] a,int count,Geometry.Distance shape) {
        Copy[] copies=new Copy[count];
        switch(name) {
            case "radial" -> {
                positive(a[1]);
                for(int i=0;i<count;i++) {
                    double angle=2*Math.PI*i/count,c=Math.cos(angle),s=Math.sin(angle);
                    copies[i]=new Copy(a[1]*c,0,a[1]*s,c,s,1);
                }
            }
            case "gradient" -> {
                positive(a[4]);positive(a[5]);
                for(int i=0;i<count;i++) {
                    double t=(double)i/Math.max(1,count-1);
                    copies[i]=new Copy(i*a[1],i*a[2],i*a[3],1,0,a[4]*(1-t)+a[5]*t);
                }
            }
            case "path" -> {
                var lines=segments(a);
                double total=0;
                for(var line:lines) total+=Math.sqrt(line.length2);
                int k=0;
                double start=0;
                for(int i=0;i<count;i++) {
                    double s=total*i/Math.max(1,count-1);
                    while(k+1<lines.length && s>start+Math.sqrt(lines[k].length2))
                        start+=Math.sqrt(lines[k++].length2);
                    var line=lines[k];
                    double t=line.length2==0?0:Math.clamp((s-start)/Math.sqrt(line.length2),0,1);
                    copies[i]=new Copy(line.x+t*line.dx,line.y+t*line.dy,line.z+t*line.dz,1,0,1);
                }
            }
        }
        // Union instances retain the 1-Lipschitz bound under uniform scaling.
        // Use a Node instead of a Solid to prevent nested arrays multiplying per-sample work.
        return new Node() {
            public double at(double x,double y,double z) {
                for(var copy:copies) if(copy.distance(shape,x,y,z)<=0) return 1;
                return 0;
            }
            public int classify(double x,double y,double z,double size) {
                double h=size*.5,margin=.867*size;
                int result=-1;
                for(var copy:copies) {
                    double d=copy.distance(shape,x+h,y+h,z+h);
                    if(d< -margin) return 1;
                    if(d<=margin) result=0;
                }
                return result;
            }
            public boolean canClassify() { return true; }
            public boolean isSafe() { return true; }
        };
    }
}
