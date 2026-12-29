package bridge;

import bridge.RawMesh.V;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

/** A two-pass CPU renderer. Both views of a comparison use the same external frame. */
final class RawRender {
    private static final V LIGHT=new V(-.62,1,.48).unit();
    private static final V LIGHT_X=new V(LIGHT.z(),0,-LIGHT.x()).unit();
    private static final V LIGHT_Y=LIGHT_X.cross(LIGHT);
    private static final double[] CENTER={.5}, TWO={.25,.75}, FOUR={.375,.875,.125,.625};
    private static final double[] FOUR_Y={.125,.375,.625,.875};
    private final V center,right,down,view;
    private final double scale,focal,distance,floor,texels;
    private final int width,height,side,samples;
    private final float[] shadow,depth;
    private final int[] colors;
    private final BooleanSupplier stop;
    private final Textures.View textures;
    private final Map<String,Preview.Swatch> palette=new HashMap<>();
    private long work;

    static BufferedImage render(RawMesh mesh,V lo,V hi,int azimuth,int elevation,int width,BooleanSupplier stop) {
        return render(mesh.faces(),lo,hi,azimuth,elevation,width,stop,Textures.current());
    }

    static BufferedImage render(Iterable<RawMesh.Tri> mesh,V lo,V hi,int azimuth,int elevation,int width,
                                BooleanSupplier stop,Textures.View textures) {
        if(width<320||width>1200||elevation<0||elevation>90)
            throw new IllegalArgumentException("Use width 320..1200 and elevation 0..90 degrees");
        if(stop.getAsBoolean()) throw new CancellationException();
        var r=new RawRender(lo,hi,azimuth,elevation,width,stop,textures);
        r.pass(mesh,true);
        r.pass(mesh,false);
        return r.resolve();
    }

    private RawRender(V lo,V hi,int azimuth,int elevation,int width,BooleanSupplier stop,Textures.View textures) {
        this.width=width;
        height=width*4/5;
        this.stop=stop;
        this.textures=textures;
        center=lo.add(hi).mul(.5);
        scale=2/hi.sub(lo).length();
        if(!Double.isFinite(scale)||scale<=0) throw new IllegalArgumentException("Invalid camera bounds");
        floor=(lo.y()-center.y())*scale-.002;
        double yaw=Math.toRadians(Math.floorMod(azimuth,360)),pitch=Math.toRadians(elevation);
        right=new V(Math.cos(yaw),0,-Math.sin(yaw));
        view=new V(Math.sin(yaw)*Math.cos(pitch),Math.sin(pitch),Math.cos(yaw)*Math.cos(pitch));
        down=right.cross(view);
        focal=height*1.45;
        // Fit all eight corners in perspective, including the nearest ones.
        double fit=1.12;
        for(int i=0;i<8;i++) {
            var p=local(new V((i&1)==0?lo.x():hi.x(),(i&2)==0?lo.y():hi.y(),(i&4)==0?lo.z():hi.z()));
            fit=Math.max(fit,view.dot(p)+focal*Math.max(Math.abs(right.dot(p))/(.445*width),
                Math.abs(down.dot(p))/(.409*height)));
        }
        distance=fit;
        side=Math.min(1280,width*2);
        texels=side*.49;
        shadow=new float[side*side];
        Arrays.fill(shadow,Float.NEGATIVE_INFINITY);
        samples=width<=800?4:2;
        colors=new int[width*height*samples];
        depth=new float[colors.length];
    }

    private V local(V p) { return p.sub(center).mul(scale); }
    private V light(V p) {
        return new V(side*.5+LIGHT_X.dot(p)*texels,side*.5+LIGHT_Y.dot(p)*texels,LIGHT.dot(p));
    }
    private V screen(V p) {
        double q=1/(distance-view.dot(p));
        if(!(q>0)) throw new IllegalArgumentException("Geometry outside the camera frame");
        return new V(width*.5+right.dot(p)*focal*q,height*.47+down.dot(p)*focal*q,q);
    }
    private void check() {
        if(stop.getAsBoolean()) throw new CancellationException();
    }

    // The orthographic light pass interpolates UVs directly. The eye pass stores
    // UVs divided by camera depth and recovers them with the interpolated reciprocal.
    private record UV(Textures.Surface surface,int dir,double au,double av,double bu,double bv,double cu,double cv) {
        static UV of(Textures.Surface surface,int dir,RawMesh.Tri f,double aq,double bq,double cq) {
            if(surface==null) return null;
            return new UV(surface,dir,Preview.textureU(dir,f.a().x(),f.a().z())*aq,Preview.textureV(dir,f.a().y(),f.a().z())*aq,
                Preview.textureU(dir,f.b().x(),f.b().z())*bq,Preview.textureV(dir,f.b().y(),f.b().z())*bq,
                Preview.textureU(dir,f.c().x(),f.c().z())*cq,Preview.textureV(dir,f.c().y(),f.c().z())*cq);
        }
        int sample(double t,double u,double v,double q) {
            return surface.argb(dir,(t*au+u*bu+v*cu)/q,(t*av+u*bv+v*cv)/q);
        }
    }

    private void pass(Iterable<RawMesh.Tri> mesh,boolean lightPass) {
        int i=0;
        for(var face:mesh) {
            if((i++&255)==0) check();
            V a=local(face.a()),b=local(face.b()),c=local(face.c());
            V la=light(a),lb=light(b),lc=light(c);
            var paint=palette.computeIfAbsent(face.material(),id->Preview.Swatch.of(textures,id));
            V n=b.sub(a).cross(c.sub(a));
            int dir=Preview.direction(n.x(),n.y(),n.z());
            if(lightPass) {
                draw(la,lb,lc,null,null,null,0,0,0,UV.of(paint.surface(),dir,face,1,1,1));
                continue;
            }
            double len=n.length();
            if(!(len>0)) continue;
            n=n.mul(1/len);
            if(n.dot(view)*distance<n.dot(a)) n=n.mul(-1); // double-sided patches
            double sun=Math.max(0,n.dot(LIGHT));
            double fill=.55+.16*n.y()+.09*Math.max(0,n.dot(right));
            double light=.49*sun;
            V u=screen(a),v=screen(b),w=screen(c);
            // Interpolate light coordinates divided by camera depth, then divide by q per sample.
            draw(u,v,w,la.mul(u.z()),lb.mul(v.z()),lc.mul(w.z()),paint.fallback(),fill,light,
                UV.of(paint.surface(),dir,face,u.z(),v.z(),w.z()));
        }
    }

    private void draw(V a,V b,V c,V la,V lb,V lc,int base,double ambient,double sun,UV uv) {
        boolean map=la==null;
        int w=map?side:width,h=map?side:height,count=map?1:samples;
        int x0=Math.max(0,(int)Math.floor(Math.min(a.x(),Math.min(b.x(),c.x()))));
        int x1=Math.min(w,(int)Math.ceil(Math.max(a.x(),Math.max(b.x(),c.x()))));
        int y0=Math.max(0,(int)Math.floor(Math.min(a.y(),Math.min(b.y(),c.y()))));
        int y1=Math.min(h,(int)Math.ceil(Math.max(a.y(),Math.max(b.y(),c.y()))));
        if(x0>=x1||y0>=y1) return;
        double bx=b.x()-a.x(),by=b.y()-a.y(),cx=c.x()-a.x(),cy=c.y()-a.y();
        double det=bx*cy-by*cx;
        if(Math.abs(det)<1e-10) return;
        work+=(long)(x1-x0)*(y1-y0)*count;
        if(work>300_000_000L) throw new IllegalArgumentException("Render budget exceeded. Reduce view width or overlaps.");
        double ux=cy/det,uy=-cx/det,vx=-by/det,vy=bx/det;
        double[] ox=map?CENTER:samples==4?FOUR:TWO,oy=map?CENTER:samples==4?FOUR_Y:TWO;
        float[] buffer=map?shadow:depth;
        double bias=Math.min(9,.75/Math.max(.04,sun))/texels;
        for(int y=y0;y<y1;y++) {
            if((y&63)==0) check();
            for(int k=0;k<count;k++) {
                double dx=x0+ox[k]-a.x(),dy=y+oy[k]-a.y();
                double u=dx*ux+dy*uy,v=dx*vx+dy*vy;
                int pixel=(y*w+x0)*count+k;
                for(int x=x0;x<x1;x++,u+=ux,v+=vx,pixel+=count) {
                    double t=1-u-v;
                    if(u< -1e-8||v< -1e-8||t< -1e-8) continue;
                    double q=t*a.z()+u*b.z()+v*c.z();
                    if((float)q<=buffer[pixel]) continue;
                    int value=base;
                    if(uv!=null) {
                        value=uv.sample(t,u,v,map?1:q);
                        if(!Preview.covered(value,x,y,k,count)) continue;
                    }
                    buffer[pixel]=(float)q;
                    if(map) continue;
                    double visible=sun==0?0:visibility((t*la.x()+u*lb.x()+v*lc.x())/q,
                        (t*la.y()+u*lb.y()+v*lc.y())/q,(t*la.z()+u*lb.z()+v*lc.z())/q+bias);
                    colors[pixel]=tint(value,ambient+sun*visible);
                }
            }
        }
    }

    /** Small tent filter on the directional light's orthographic map. */
    private double visibility(double x,double y,double z) {
        int i=(int)Math.floor(x),j=(int)Math.floor(y);
        if(i<1||i>=side-1||j<1||j>=side-1) return 1;
        int sum=0;
        for(int row=-1;row<=1;row++) {
            int p=(j+row)*side+i;
            int line=(shadow[p-1]<=z?1:0)+(shadow[p]<=z?2:0)+(shadow[p+1]<=z?1:0);
            sum+=row==0?line*2:line;
        }
        return sum/16.0;
    }

    private int backdrop(double x,double y) {
        double u=(x-width*.5)/focal,v=(y-height*.47)/focal;
        double strength=1.05-.21*y/height-.48*u*u;
        double slope=view.y()-v*down.y();
        if(slope>0) {
            double along=(distance*view.y()-floor)/slope;
            double px=(distance-along)*view.x()+(u*right.x()+v*down.x())*along;
            double pz=(distance-along)*view.z()+(u*right.z()+v*down.z())*along;
            if(Math.abs(px)<2&&Math.abs(pz)<2) {
                V p=light(new V(px,floor,pz));
                strength*=1-.24*(1-visibility(p.x(),p.y(),p.z()+.7/texels));
                strength*=1-.09*Math.exp(-2*(px*px+pz*pz));
            }
        }
        return tint(0xe6edf4,strength);
    }
    private static int tint(int rgb,double factor) {
        return Math.min(255,(int)((rgb>>16&255)*factor))<<16 |
            Math.min(255,(int)((rgb>>8&255)*factor))<<8 | Math.min(255,(int)((rgb&255)*factor));
    }

    private BufferedImage resolve() {
        var output=new BufferedImage(width,height,BufferedImage.TYPE_INT_RGB);
        int[] pixels=((DataBufferInt)output.getRaster().getDataBuffer()).getData();
        for(int y=0;y<height;y++) {
            check();
            for(int x=0;x<width;x++) {
                int p=y*width+x,r=0,g=0,b=0,bg=-1;
                for(int k=p*samples;k<(p+1)*samples;k++) {
                    if(depth[k]==0&&bg<0) bg=backdrop(x+.5,y+.5);
                    int c=depth[k]==0?bg:colors[k];
                    int cr=c>>16&255,cg=c>>8&255,cb=c&255;
                    r+=cr*cr; g+=cg*cg; b+=cb*cb;
                }
                pixels[p]=(int)Math.sqrt(r/samples)<<16|(int)Math.sqrt(g/samples)<<8|(int)Math.sqrt(b/samples);
            }
        }
        Preview.label(output,textures,false);
        return output;
    }
}
