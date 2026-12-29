package bridge;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.*;
import javax.imageio.ImageIO;

/** CPU orthographic rendering with a depth buffer. Never touches Minecraft or OpenGL. */
final class Preview {
    private final int W,H;
    private final BufferedImage img;
    private final int[] pixels;
    private final float[] depth;
    private final double ax,az,bx,by,bz,cx,cy,cz,scale,mx,my,mz;
    private final Textures.View textures;
    private final Map<String,Swatch> palette=new HashMap<>();

    record Swatch(int fallback,Textures.Surface surface) {
        static Swatch of(Textures.View textures,String id) {
            var surface=textures.get(id);
            return new Swatch(color(id),surface.textured()?surface:null);
        }
    }
    private Swatch swatch(String id) {
        return palette.computeIfAbsent(id,name->Swatch.of(textures,name));
    }
    // Minecraft block UVs. Negative coordinates wrap at block edges in the sampler.
    static int direction(double nx,double ny,double nz) {
        if(Math.abs(ny)>=Math.max(Math.abs(nx),Math.abs(nz))) return ny<0?0:1;
        if(Math.abs(nx)>Math.abs(nz)) return nx<0?4:5;
        return nz<0?2:3;
    }
    static double textureU(int face,double x,double z) {
        return switch(face) {case 2 -> -x; case 4 -> z; case 5 -> -z; default -> x;};
    }
    static double textureV(int face,double y,double z) {
        return switch(face) {case 0 -> -z; case 1 -> z; default -> -y;};
    }
    private static final int[] BAYER={0,8,2,10,12,4,14,6,3,11,1,9,15,7,13,5};
    static boolean covered(int argb,int x,int y,int sample,int count) {
        int alpha=argb>>>24;
        if(alpha==255) return true;
        int rank=(BAYER[(y&3)*4+(x&3)]+sample*(16/count))&15;
        return alpha>rank*16+8;
    }
    static void label(BufferedImage image,Textures.View view,boolean dark) {
        Graphics2D g=image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setFont(new Font(Font.SANS_SERIF,Font.PLAIN,Math.clamp(image.getWidth()/68,10,14)));
        g.setColor(dark?new Color(0xd3e3ed):new Color(0x425565));
        String text=view.source();
        g.drawString(text,Math.max(8,image.getWidth()-g.getFontMetrics().stringWidth(text)-16),dark?30:19);
        g.dispose();
    }

    record Marker(double x,double y,double z) {}
    static java.util.List<Marker> markers(Plan plan) {
        var points=new ArrayList<Marker>();
        int stride=Math.max(1,(plan.boxes()*8+479)/480),index=0,boxIndex=0;
        for(var cell:plan.cells()) for(var part:cell.parts().values()) for(var b:part) {
            double g=cell.grid();
            for(int mask=0;mask<8;mask++) {
                if(index++%stride!=0) continue;
                int vertex=(mask+boxIndex)&7;
                int[] v=b.vertices();
                int index3=3*((vertex&4)==0?vertex&1:3-(vertex&1))+((vertex&2)==0?0:12);
                points.add(new Marker(cell.x()+v[index3]/g,cell.y()+v[index3+1]/g,cell.z()+v[index3+2]/g));
            }
            boxIndex++;
        }
        return points;
    }

    Preview(Plan.Spec s,int view) {
        this(s,view,Textures.current());
    }
    Preview(Plan.Spec s,int view,Textures.View textures) {
        this(s,view==0?.68:view==1?Math.PI+.68:0,view==2?Math.PI/2:view==3?0:.52,960,textures);
    }
    private Preview(Plan.Spec s,double yaw,double tilt,int width,Textures.View textures) {
        this.textures=textures;
        W=width; H=width*4/5;
        img=new BufferedImage(W,H,BufferedImage.TYPE_INT_RGB);
        pixels=((java.awt.image.DataBufferInt)img.getRaster().getDataBuffer()).getData();
        depth=new float[W*H];
        mx=s.ox()+s.sx()*.5; my=s.oy()+s.sy()*.5; mz=s.oz()+s.sz()*.5;
        ax=Math.cos(yaw); az=-Math.sin(yaw);
        bx=Math.sin(yaw)*Math.sin(tilt); by=-Math.cos(tilt); bz=ax*Math.sin(tilt);
        cx=Math.sin(yaw)*Math.cos(tilt); cy=Math.sin(tilt); cz=ax*Math.cos(tilt);
        scale=Math.min((W-90)/(s.sx()*Math.abs(ax)+s.sz()*Math.abs(az)),
            (H-100)/(s.sx()*Math.abs(bx)+s.sy()*Math.abs(by)+s.sz()*Math.abs(bz)));
        Arrays.fill(depth,Float.NEGATIVE_INFINITY);
        Graphics2D g=img.createGraphics();
        g.setPaint(new GradientPaint(0,0,new Color(0x172434),0,H,new Color(0x31465a)));
        g.fillRect(0,0,W,H);
        g.setColor(new Color(0x496073));
        for (int i=0;i<W;i+=32) for(int j=0;j<H;j+=32) g.fillRect(i,j,1,1);
        g.dispose();
    }
    static String camera(Studio studio,Scene.Camera args) throws Exception {
        return camera(studio,args,Textures.current());
    }
    static String camera(Studio studio,Scene.Camera args,Textures.View textures) throws Exception {
        if(args.width()<320||args.width()>1920||args.elevation()<0||args.elevation()>90)
            throw new IllegalArgumentException("Use width 320..1920 and elevation 0..90 degrees");
        var projects=new ProjectFiles(studio);
        var index=args.id().startsWith("p-")?projects.open(args.id().substring(2)):null;
        var draft=index==null?studio.load(Design.resolve(studio,args.id())):null;
        var spec=index==null?draft.spec():index.bounds();
        int angle=Math.floorMod(args.azimuth(),360);
        var dir=index==null?draft.dir():index.dir();
        var target=dir.resolve("camera-"+angle+"-"+args.elevation()+"-"+args.width()+".png");
        int w=args.width(),h=w*4/5;
        var view=new Preview(spec,Math.toRadians(angle),Math.toRadians(args.elevation()),w<=960?w*2:w,textures);
        if(index==null) view.include(draft.plan());
        else for(String part:index.ids()) view.include(projects.parts.load(part).plan());
        BufferedImage output=view.img;
        if(view.W!=w) {
            output=new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);
            var graphics=output.createGraphics();
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            graphics.drawImage(view.img,0,0,w,h,null);
            graphics.dispose();
        }
        label(output,textures,true);
        var tmp=java.nio.file.Files.createTempFile(dir,".camera-",".png");
        try {
            if(!ImageIO.write(output,"png",tmp.toFile())) throw new IOException("No PNG encoder");
            java.nio.file.Files.move(tmp,target,java.nio.file.StandardCopyOption.ATOMIC_MOVE,java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } finally { java.nio.file.Files.deleteIfExists(tmp); }
        return studio.relative(target);
    }
    private static int shade(int rgb,int face) {
        return face<2?rgb:face<4?((rgb&0xfcfcfc)>>>2)*3:(rgb&0xfefefe)>>>1;
    }
    private void face(double axp,double ayp,double ad,double bxp,double byp,double bd,double cxp,double cyp,double cd,
                      Swatch paint,int face,boolean triangle) {
        double ux=bxp-axp,uy=byp-ayp,vx=cxp-axp,vy=cyp-ayp;
        double det=ux*vy-uy*vx;
        if(Math.abs(det)<1e-8) return;
        int x0=Math.max(0,(int)Math.floor(axp+Math.min(0,ux)+Math.min(0,vx)));
        int x1=Math.min(W,(int)Math.ceil(axp+Math.max(0,ux)+Math.max(0,vx)));
        if(x0>=x1) return;
        int y0=Math.max(0,(int)Math.floor(ayp+Math.min(0,uy)+Math.min(0,vy)));
        int y1=Math.min(H,(int)Math.ceil(ayp+Math.max(0,uy)+Math.max(0,vy)));
        if(y0>=y1) return;
        double invDet=1.0/det;
        double dux=vy*invDet,duy=-vx*invDet,dvx=-uy*invDet,dvy=ux*invDet;
        double bda=bd-ad,cda=cd-ad;
        double dx0=x0+.5-axp;
        int rgb=shade(paint.fallback(),face);
        for(int y=y0;y<y1;y++) {
            double dy=y+.5-ayp;
            double u=dx0*dux+dy*duy,v=dx0*dvx+dy*dvy;
            int row=y*W;
            for(int x=x0;x<x1;x++,u+=dux,v+=dvx) {
                if(u>= -1e-8 && u<=1.00000001 && v>= -1e-8 && v<=1.00000001 && (!triangle||u+v<=1.00000001)) {
                    double d=ad+u*bda+v*cda;
                    int i=row+x;
                    if((float)d>depth[i]) {
                        int value=rgb;
                        if(paint.surface()!=null) {
                            // Invert the orthonormal camera frame for exact block-space UVs,
                            // including clipped and sloped triangles and multi-block uniform boxes.
                            double sx=(x+.5-W*.5)/scale,sy=(y+.5-H*.5)/scale;
                            double wx=mx+ax*sx+bx*sy+cx*d,wy=my+by*sy+cy*d,wz=mz+az*sx+bz*sy+cz*d;
                            int argb=paint.surface().argb(face,textureU(face,wx,wz),textureV(face,wy,wz));
                            if(!covered(argb,x,y,0,1)) continue;
                            value=shade(argb,face);
                        }
                        depth[i]=(float)d;
                        pixels[i]=value;
                    }
                }
            }
        }
    }
    static int color(String id) {
        if(id.indexOf('#')>=0) return Tint.color(id)&0xffffff;
        String[] names={"gold","quartz","deepslate","dark_oak","spruce","oak","warped","glass","brick","copper","andesite","stone","white","black","orange","yellow","red","blue","green","sand","iron"};
        int[] colors={0xffca49,0xfff8e4,0x495265,0x754934,0x925f3b,0xd8a360,0x33a998,0x91e6ea,0xb35d46,0xc87851,0xa9b0be,0x999fa8,0xfafafa,0x292c33,0xf08a32,0xf2ce40,0xe74937,0x3f72db,0x5ba845,0xeed399,0xceced4};
        for(int i=0;i<names.length;i++) if(id.contains(names[i])) return colors[i];
        return Color.HSBtoRGB((id.hashCode()&65535)/65536f,.48f,.87f)&0xffffff;
    }
    private void triangle(double[] a,double[] b,double[] c,Swatch paint,int dir) {
        face(a[0],a[1],a[2],b[0],b[1],b[2],c[0],c[1],c[2],paint,dir,true);
    }
    private double[] point(Plan.Cell c,team.creative.creativecore.common.util.math.vec.Vec3f v) {
        double g=c.grid(),x=c.x()+v.x/g-mx,y=c.y()+v.y/g-my,z=c.z()+v.z/g-mz;
        return new double[]{W*.5+scale*(ax*x+az*z),H*.5+scale*(bx*x+by*y+bz*z),cx*x+cy*y+cz*z};
    }
    private void slope(Plan.Cell c,Roof r,Swatch paint) {
        if(r.points()!=null) {
            r.faces(c.grid(),(a,b,d)->{
                double nx=(b.y-a.y)*(d.z-a.z)-(b.z-a.z)*(d.y-a.y);
                double ny=(b.z-a.z)*(d.x-a.x)-(b.x-a.x)*(d.z-a.z);
                double nz=(b.x-a.x)*(d.y-a.y)-(b.y-a.y)*(d.x-a.x);
                int dir=nx*cx+ny*cy+nz*cz<0?direction(-nx,-ny,-nz):direction(nx,ny,nz);
                triangle(point(c,a),point(c,b),point(c,d),paint,dir);
            });
            return;
        }
        double[][] p=new double[8][3];
        int[] heights={r.nw(),r.ne(),r.se(),r.sw()};
        for(int i=0;i<8;i++) {
            double x=c.x()+((i%4==1||i%4==2)?1:0)-mx;
            double y=c.y()+(i<4?0:heights[i-4]/(double)c.grid())-my;
            double z=c.z()+(i%4<2?0:1)-mz;
            p[i]=new double[]{W*.5+scale*(ax*x+az*z),H*.5+scale*(bx*x+by*y+bz*z),cx*x+cy*y+cz*z};
        }
        for(int i=0;i<4;i++) {
            int j=(i+1)%4,side=switch(i){case 0->2;case 1->5;case 2->3;default->4;};
            triangle(p[i],p[j],p[j+4],paint,side);
            triangle(p[i],p[j+4],p[i+4],paint,side);
        }
        triangle(p[4],p[5],p[6],paint,1);
        triangle(p[4],p[6],p[7],paint,1);
    }
    private void draw(Plan.Cell cell,Plan.Box box,Swatch paint) {
        if(box.roof()!=null) { slope(cell,box.roof(),paint); return; }
        double invG=1.0/cell.grid();
        double x=cell.x()+(cx>=0?box.u():box.x())*invG-mx, X=cell.x()+(cx>=0?box.x():box.u())*invG-mx;
        double y=cell.y()+box.v()*invG-my, Y=cell.y()+box.y()*invG-my;
        double z=cell.z()+(cz>=0?box.w():box.z())*invG-mz, Z=cell.z()+(cz>=0?box.z():box.w())*invG-mz;
        double px=W*.5+scale*(ax*x+az*z), py=H*.5+scale*(bx*x+by*y+bz*z), pd=cx*x+cy*y+cz*z;
        double aX=W*.5+scale*(ax*X+az*z), aY=H*.5+scale*(bx*X+by*y+bz*z), aD=cx*X+cy*y+cz*z;
        double bX=px,                     bY=H*.5+scale*(bx*x+by*Y+bz*z), bD=cx*x+cy*Y+cz*z;
        double cX=W*.5+scale*(ax*x+az*Z), cY=H*.5+scale*(bx*x+by*y+bz*Z), cD=cx*x+cy*y+cz*Z;
        face(px,py,pd,aX,aY,aD,cX,cY,cD,paint,1,false);
        face(px,py,pd,aX,aY,aD,bX,bY,bD,paint,cz>=0?3:2,false);
        face(px,py,pd,bX,bY,bD,cX,cY,cD,paint,cx>=0?5:4,false);
    }
    static void render(Plan.Spec spec,Plan model,Path file,int view) throws IOException {
        render(spec,model,file,view,Textures.current());
    }
    static void render(Plan.Spec spec,Plan model,Path file,int view,Textures.View textures) throws IOException {
        Preview p=new Preview(spec,view,textures);
        if(model.cells().size()>=8192 && model.uniform(spec)) {
            int g=spec.grid();
            String id=model.cells().getFirst().parts().keySet().iterator().next();
            p.draw(model.cells().getFirst(),new Plan.Box(0,0,0,spec.sx()*g,spec.sy()*g,spec.sz()*g),p.swatch(id));
        } else p.include(model);
        p.finish(spec,file,view,model.cells().size(),model.boxes());
    }
    // Re-rasterize every occluder intersecting the changed screen rectangle, including
    // objects exposed by deletions. Reuse pixels outside it and refresh the labels.
    static void patch(Plan.Spec s,Plan model,Path output,int view,Path old,Plan.Spec dirty) throws IOException {
        patch(s,model,output,view,old,dirty,Textures.current());
    }
    static void patch(Plan.Spec s,Plan model,Path output,int view,Path old,Plan.Spec dirty,Textures.View textures) throws IOException {
        var preview=new Preview(s,view,textures);
        var image=ImageIO.read(old.toFile());
        if(image==null||image.getWidth()!=preview.W||image.getHeight()!=preview.H) {
            render(s,model,output,view,textures); return;
        }
        Rectangle area=preview.area(dirty.ox(),dirty.oy(),dirty.oz(),dirty.sx(),dirty.sy(),dirty.sz());
        for(var c:model.cells()) {
            if(!area.intersects(preview.area(c.x(),c.y(),c.z(),1,1,1))) continue;
            c.parts().forEach((id,boxes)->{
                var paint=preview.swatch(id);
                for(var b:boxes) preview.draw(c,b,paint);
            });
        }
        Graphics2D g=preview.img.createGraphics();
        var unchanged=new java.awt.geom.Area(new Rectangle(0,42,preview.W,preview.H-84));
        unchanged.subtract(new java.awt.geom.Area(area));
        g.setClip(unchanged); g.drawImage(image,0,0,null); g.dispose();
        preview.finish(s,output,view,model.cells().size(),model.boxes());
    }
    private Rectangle area(int x,int y,int z,int w,int h,int d) {
        double px=x+.5*w-mx,py=y+.5*h-my,pz=z+.5*d-mz;
        double u=W*.5+scale*(ax*px+az*pz),v=H*.5+scale*(bx*px+by*py+bz*pz);
        double dx=.5*scale*(Math.abs(ax)*w+Math.abs(az)*d),dy=.5*scale*(Math.abs(bx)*w+Math.abs(by)*h+Math.abs(bz)*d);
        return new Rectangle((int)Math.floor(u-dx)-2,(int)Math.floor(v-dy)-2,(int)Math.ceil(2*dx)+5,(int)Math.ceil(2*dy)+5);
    }
    void include(Plan model) {
        for(var cell:model.cells()) cell.parts().forEach((name,boxes)->{
            var paint=swatch(name);
            for(var box:boxes) draw(cell,box,paint);
        });
    }
    void finish(Plan.Spec spec,Path file,int view,long cells,long boxes) throws IOException {
        Graphics2D g=img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setFont(new Font(Font.MONOSPACED,Font.BOLD,16));
        g.setColor(Color.WHITE);
        g.drawString("LITTLE TILES   /   "+ListHolder.VIEWS[view].toUpperCase(Locale.ROOT),24,31);
        g.drawString(spec.sx()+" x "+spec.sy()+" x "+spec.sz()+"    "+cells+" BLOCKS    "+boxes+" BOXES",24,H-20);
        g.dispose();
        label(img,textures,true);
        if(!ImageIO.write(img,"png",file.toFile())) throw new IOException("PNG writer unavailable");
    }
    static final class ListHolder { static final String[] VIEWS={"front","back","top","elevation"}; }
}
