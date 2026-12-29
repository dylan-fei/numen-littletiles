package bridge;

import java.util.List;
import bridge.Expression.Node;

/** Static curve parameters and transforms are computed once per expression, never per voxel. */
final class Curves {
    private Curves() {}

    static boolean known(String name) {
        return switch(name) {
            case "bezier","sweep","loft","rings","radial","path","gradient","bspline","scatter","surface","hyperboloid" -> true;
            default -> false;
        };
    }

    static Node make(String name,List<Node> args) {
        boolean array=name.equals("scatter") || name.equals("surface") || name.equals("radial") || name.equals("path") || name.equals("gradient");
        int n=args.size()-(array?1:0);
        boolean valid=switch(name) {
            case "bezier" -> n==13;
            case "bspline" -> n>=13 && (n-1)%3==0;
            case "scatter" -> n==5;
            case "surface" -> n==2;
            case "hyperboloid" -> n==3;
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
        if(name.equals("hyperboloid")) {
            positive(a[0]); positive(a[1]); positive(a[2]);
            double ratio=a[1]/a[0],slope=2*Math.sqrt(Math.max(0,ratio*ratio-1))*a[0]/a[2];
            if(ratio<1||!Double.isFinite(slope)) throw new IllegalArgumentException("Rim must be wider than waist");
            double correction=1/Math.hypot(1,slope);
            return new Geometry.Solid((x,y,z)->Math.max(Math.abs(y)-a[2]/2,
                (Math.hypot(x,z)-Math.hypot(a[0],slope*y))*correction));
        }
        if(name.equals("bspline")) {
            positive(a[0]);
            // Uniform cubic B-spline spans represented as equivalent cubic Bezier segments.
            var points=new java.util.ArrayList<Double>();
            points.add(a[0]);
            for(int first=1;first+11<a.length;first+=3) {
                double[] b=new double[13];
                for(int k=0;k<3;k++) {
                    double p=a[first+k],q=a[first+3+k],r=a[first+6+k],s=a[first+9+k];
                    b[1+k]=(p+4*q+r)/6;
                    b[4+k]=(2*q+r)/3;
                    b[7+k]=(q+2*r)/3;
                    b[10+k]=(q+4*r+s)/6;
                }
                double[] span=bezier(b);
                for(int i=first==1?1:4;i<span.length;i++) points.add(span[i]);
            }
            return tube(points.stream().mapToDouble(Double::doubleValue).toArray(),a[0]);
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
        if(!(args.get(args.size()-1) instanceof Geometry.Solid solid))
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
        int count=Numbers.clamp((int)Math.ceil(Math.sqrt(max*64)),1,512);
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
            double t=length2==0?0:Numbers.clamp((u*dx+v*dy+w*dz)/length2,0,1);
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
        var tree=new Bounds(lines,0,lines.length);
        return new Geometry.Solid((x,y,z)->Math.sqrt(tree.closest(x,y,z,Double.POSITIVE_INFINITY))-radius);
    }

    // Consecutive curve segments are spatially local. Reject whole spans by their AABB.
    private static final class Bounds {
        final Segment[] lines;
        final int start,end;
        final Bounds left,right;
        double x0=Double.POSITIVE_INFINITY,y0=x0,z0=x0,x1=-x0,y1=-x0,z1=-x0;
        Bounds(Segment[] lines,int start,int end) {
            this.lines=lines; this.start=start; this.end=end;
            for(int i=start;i<end;i++) {
                var l=lines[i];
                x0=Math.min(x0,l.x+Math.min(0,l.dx)); x1=Math.max(x1,l.x+Math.max(0,l.dx));
                y0=Math.min(y0,l.y+Math.min(0,l.dy)); y1=Math.max(y1,l.y+Math.max(0,l.dy));
                z0=Math.min(z0,l.z+Math.min(0,l.dz)); z1=Math.max(z1,l.z+Math.max(0,l.dz));
            }
            int mid=(start+end)/2;
            left=end-start<=8?null:new Bounds(lines,start,mid);
            right=left==null?null:new Bounds(lines,mid,end);
        }
        double lower(double x,double y,double z) {
            double a=Math.max(0,Math.max(x0-x,x-x1)),b=Math.max(0,Math.max(y0-y,y-y1)),c=Math.max(0,Math.max(z0-z,z-z1));
            return a*a+b*b+c*c;
        }
        double closest(double x,double y,double z,double best) {
            if(left==null) {
                for(int i=start;i<end;i++) best=Math.min(best,lines[i].distance2(x,y,z));
                return best;
            }
            double l=left.lower(x,y,z),r=right.lower(x,y,z);
            if(Math.min(l,r)<best) best=(l<=r?left:right).closest(x,y,z,best);
            if(Math.max(l,r)<best) best=(l<=r?right:left).closest(x,y,z,best);
            return best;
        }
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
            double i=step2==0?0:Numbers.clamp(Math.rint((u*dr+v*dy)/step2),0,count-1);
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
            case "surface" -> {
                positive(a[1]);
                for(int i=0;i<count;i++) {
                    double y=1-2*(i+.5)/count, r=a[1]*Math.sqrt(1-y*y);
                    double angle=i*Math.PI*(3-Math.sqrt(5)),c=Math.cos(angle),s=Math.sin(angle);
                    copies[i]=new Copy(r*c,y*a[1],r*s,c,s,1);
                }
            }
            case "scatter" -> {
                if(a[1]!=Math.rint(a[1])||a[2]<0||a[3]<0||a[4]<0)
                    throw new IllegalArgumentException("Use an integer seed and nonnegative dimensions");
                var rng=new java.util.SplittableRandom((long)a[1]);
                for(int i=0;i<count;i++) copies[i]=new Copy((rng.nextDouble()-.5)*a[2],(rng.nextDouble()-.5)*a[3],(rng.nextDouble()-.5)*a[4],1,0,1);
            }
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
                    double t=line.length2==0?0:Numbers.clamp((s-start)/Math.sqrt(line.length2),0,1);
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
