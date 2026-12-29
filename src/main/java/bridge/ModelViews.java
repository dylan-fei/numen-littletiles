package bridge;

import bridge.RawMesh.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.io.*;
import java.util.*;
import java.util.function.BooleanSupplier;
import javax.imageio.ImageIO;
import static bridge.ModelSource.require;

final class ModelViews {
    static void png(BufferedImage image,Path target) throws IOException {
        Path tmp=Files.createTempFile(target.getParent(),".view-",".png");
        try {
            if(!ImageIO.write(image,"png",tmp.toFile()))throw new IOException("No PNG writer");
            ModelSource.publish(tmp,target);
        } finally {Files.deleteIfExists(tmp);}
    }
    static BufferedImage pair(BufferedImage a,BufferedImage b,String left,String right) {
        int w=a.getWidth(),h=a.getHeight();
        BufferedImage image=new BufferedImage(w*2+2,h+34,BufferedImage.TYPE_INT_RGB);
        var g=image.createGraphics();
        g.setColor(new Color(0x172434));g.fillRect(0,0,image.getWidth(),image.getHeight());
        g.drawImage(a,0,34,null);g.drawImage(b,w+2,34,null);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setFont(new Font(Font.SANS_SERIF,Font.BOLD,15));g.setColor(Color.WHITE);
        g.drawString(left,14,22);g.drawString(right,w+16,22);g.dispose();
        return image;
    }
    // Replay small batches of boxes for each render pass without storing twelve triangles per box.
    private static Iterable<Tri> boxes(Plan model,V anchor) {
        return ()->model.cells().stream().flatMap(c->c.parts().entrySet().stream().flatMap(entry->
            entry.getValue().stream().flatMap(b->{
                require(b.roof()==null,"Expected an unchanged model conversion");
                var base=new V(c.x(),c.y(),c.z()).sub(anchor);
                double g=c.grid();
                var list=new ArrayList<Tri>(12);
                RawMesh.box(base.add(new V(b.x()/g,b.y()/g,b.z()/g)),base.add(new V(b.u()/g,b.v()/g,b.w()/g)),
                    (p,q,r)->list.add(new Tri(p,q,r,entry.getKey(),"tiles")));
                return list.stream();
            }))).iterator();
    }
    static String compare(Studio s,Model.Compare job,ModelSource.Revision source,RawMesh mesh,Textures.View textures,
                          BooleanSupplier stop) throws IOException {
        var draft=s.load(job.draft());
        var spec=draft.spec();
        var link=spec.rules().split(" ");
        require(link.length==5 && link[0].equals("model") && link[1].equals(source.id()),
            "Compare requires a draft converted from this exact revision");
        var anchor=new V(Integer.parseInt(link[2]),Integer.parseInt(link[3]),Integer.parseInt(link[4]));
        var lo=new V(spec.ox(),spec.oy(),spec.oz()).sub(anchor);
        var bounds=mesh.bounds().union(new Bounds(lo,lo.add(new V(spec.sx(),spec.sy(),spec.sz()))));
        var a=RawRender.render(mesh.faces(),bounds.lo(),bounds.hi(),job.azimuth(),job.elevation(),job.width(),stop,textures);
        var b=RawRender.render(boxes(draft.plan(),anchor),bounds.lo(),bounds.hi(),job.azimuth(),job.elevation(),job.width(),stop,textures);
        Path file=draft.dir().resolve("compare-"+Math.floorMod(job.azimuth(),360)+"-"+job.elevation()+"-"+job.width()+".png");
        png(pair(a,b,"SOURCE","LITTLETILES   /   "+spec.grid()+"   /   "+draft.plan().boxes()+" BOXES"),file);
        return s.relative(file);
    }
    static void export(RawMesh mesh,Path dir,BooleanSupplier stop) throws IOException {
        Path tmp=Files.createTempDirectory(dir,".export-");
        var files=java.util.List.of("original.mtl","original.obj","original.glb");
        try {
            RawExport.write(mesh,tmp,stop);
            for(String f:files) ModelSource.publish(tmp.resolve(f),dir.resolve(f));
        } finally {
            for(String f:files)Files.deleteIfExists(tmp.resolve(f));
            Files.deleteIfExists(tmp);
        }
    }
}
