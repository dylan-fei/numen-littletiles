package bridge;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.*;
import javax.imageio.ImageIO;

/** CPU orthographic rendering with a depth buffer. Never touches Minecraft or OpenGL. */
final class Preview {
    private static final int W=960,H=768;
    private final BufferedImage img=new BufferedImage(W,H,BufferedImage.TYPE_INT_RGB);
    private final float[] depth=new float[W*H];
    private final double ax,az,bx,by,bz,cx,cy,cz,scale,mx,my,mz;
    private record Point(double x,double y,double d) {}

    record Marker(double x,double y,double z) {}
    static java.util.List<Marker> markers(Plan plan) {
        var points=new ArrayList<Marker>();
        int stride=Math.max(1,(plan.boxes()*8+479)/480),index=0,boxIndex=0;
        for(var cell:plan.cells()) for(var part:cell.parts().values()) for(var b:part) {
            double g=cell.grid();
            for(int mask=0;mask<8;mask++) {
                if(index++%stride!=0) continue;
                int vertex=(mask+boxIndex)&7;
                points.add(new Marker(cell.x()+((vertex&1)==0?b.x():b.u())/g,
                    cell.y()+((vertex&2)==0?b.y():b.v())/g,cell.z()+((vertex&4)==0?b.z():b.w())/g));
            }
            boxIndex++;
        }
        return points;
    }

    Preview(Plan.Spec s,int view) {
        mx=s.ox()+s.sx()*.5; my=s.oy()+s.sy()*.5; mz=s.oz()+s.sz()*.5;
        double yaw=view==0?.68:view==1?Math.PI+.68:0;
        double tilt=view==2?Math.PI/2:view==3?0:.52;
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
    private Point project(double x,double y,double z) {
        x-=mx; y-=my; z-=mz;
        return new Point(W*.5+scale*(ax*x+az*z),H*.5+scale*(bx*x+by*y+bz*z),cx*x+cy*y+cz*z);
    }
    private void face(Point a,Point b,Point c,int rgb) {
        double ux=b.x-a.x,uy=b.y-a.y,vx=c.x-a.x,vy=c.y-a.y;
        double det=ux*vy-uy*vx;
        if(Math.abs(det)<1e-8) return;
        int x0=(int)Math.floor(a.x+Math.min(0,ux)+Math.min(0,vx));
        int x1=(int)Math.ceil(a.x+Math.max(0,ux)+Math.max(0,vx));
        int y0=(int)Math.floor(a.y+Math.min(0,uy)+Math.min(0,vy));
        int y1=(int)Math.ceil(a.y+Math.max(0,uy)+Math.max(0,vy));
        for(int y=Math.max(0,y0);y<Math.min(y1,H);y++) for(int x=Math.max(0,x0);x<Math.min(x1,W);x++) {
            double dx=x+.5-a.x,dy=y+.5-a.y;
            double u=(dx*vy-dy*vx)/det,v=(dy*ux-dx*uy)/det;
            if(u< -1e-8||u>1.00000001||v< -1e-8||v>1.00000001) continue;
            float z=(float)(a.d+u*(b.d-a.d)+v*(c.d-a.d));
            int i=y*W+x;
            if(z>depth[i]) { depth[i]=z; img.setRGB(x,y,rgb); }
        }
    }
    static int color(String id) {
        String[] names={"gold","quartz","deepslate","dark_oak","spruce","oak","warped","glass","brick","copper","andesite","stone","white","black","orange","yellow","red","blue","green","sand","iron"};
        int[] colors={0xffca49,0xfff8e4,0x495265,0x754934,0x925f3b,0xd8a360,0x33a998,0x91e6ea,0xb35d46,0xc87851,0xa9b0be,0x999fa8,0xfafafa,0x292c33,0xf08a32,0xf2ce40,0xe74937,0x3f72db,0x5ba845,0xeed399,0xceced4};
        for(int i=0;i<names.length;i++) if(id.contains(names[i])) return colors[i];
        return Color.HSBtoRGB((id.hashCode()&65535)/65536f,.48f,.87f)&0xffffff;
    }
    private void draw(Plan.Cell cell,Plan.Box box,int col) {
        double g=cell.grid();
        double x=cell.x()+(cx>=0?box.u():box.x())/g, X=cell.x()+(cx>=0?box.x():box.u())/g;
        double y=cell.y()+box.v()/g,Y=cell.y()+box.y()/g;
        double z=cell.z()+(cz>=0?box.w():box.z())/g,Z=cell.z()+(cz>=0?box.z():box.w())/g;
        Point p=project(x,y,z),a=project(X,y,z),b=project(x,Y,z),c=project(x,y,Z);
        face(p,a,c,col);
        face(p,a,b,((col&0xfcfcfc)>>>2)*3);
        face(p,b,c,(col&0xfefefe)>>>1);
    }
    static void render(Plan.Spec spec,Plan model,Path file,int view) throws IOException {
        Preview p=new Preview(spec,view);
        p.include(model);
        p.finish(spec,file,view,model.cells().size(),model.boxes());
    }
    void include(Plan model) {
        var palette=new HashMap<String,Integer>();
        for(var cell:model.cells()) cell.parts().forEach((name,boxes)->{
            int rgb=palette.computeIfAbsent(name,Preview::color);
            for(var box:boxes) draw(cell,box,rgb);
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
        if(!ImageIO.write(img,"png",file.toFile())) throw new IOException("PNG writer unavailable");
    }
    static final class ListHolder { static final String[] VIEWS={"front","back","top","elevation"}; }
}
