package bridge;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.Arrays;
import javax.imageio.ImageIO;

/** Worker-only detail renders. Crop geometry before projection so hidden interior cells can be seen. */
final class Focus {
    private Focus() {}

    static String render(Studio studio,String id,int x,int y,int z,int width,int height,int depth,String view)
            throws Exception {
        int camera=Arrays.asList(Preview.ListHolder.VIEWS).indexOf(view);
        if(camera<0) throw new IllegalArgumentException("Expected front, back, top or elevation");
        boolean all=width==0 && height==0 && depth==0;
        if(!all && (width<=0 || height<=0 || depth<=0))
            throw new IllegalArgumentException("Use three positive dimensions or three zeros for the entire draft");
        var projects=new ProjectFiles(studio);
        var index=id.startsWith("p-")?projects.open(id.substring(2)):null;
        var draft=index==null?studio.load(id):null;
        var spec=index==null?draft.spec():index.bounds();
        var plan=index==null?draft.plan():null;
        var folder=index==null?draft.dir():index.dir();
        long boxes=index==null?plan.boxes():index.boxes();
        Preview frame=null;
        long cells=0;
        if(!all) {
            if(x<spec.ox() || y<spec.oy() || z<spec.oz() ||
                (long)x+width>(long)spec.ox()+spec.sx() ||
                (long)y+height>(long)spec.oy()+spec.sy() ||
                (long)z+depth>(long)spec.oz()+spec.sz())
                throw new IllegalArgumentException("Focus bounds must be inside the draft");
            spec=new Plan.Spec(x,y,z,width,height,depth,spec.grid(),spec.rules());
            frame=new Preview(spec,camera);
            boxes=0;
            for(int i=0;i<(index==null?1:index.ids().size());i++) {
                var part=index==null?plan:projects.parts.load(index.ids().get(i)).plan();
                var selected=new ArrayList<Plan.Cell>();
                for(var c:part.cells()) if(Region.inside(spec,c)) {
                    boxes+=c.boxes(); cells++; selected.add(c);
                }
                frame.include(new Plan(selected,0,0));
            }
        }
        int span=Math.max(spec.sx(),Math.max(spec.sy(),spec.sz()));
        int target=span<=4 && boxes<=64 ? 480 : span<=16 && boxes<=1024 ? 720 : 960;
        String key=all?"all":x+"_"+y+"_"+z+"_"+width+"_"+height+"_"+depth;
        Path output=folder.resolve("focus-"+view+"-"+key+".png");
        Path temp=Files.createTempFile(folder,".focus-",".png");
        try {
            // Full draft views are already verified by Studio.load.
            if(all) Files.copy(folder.resolve(view+".png"),temp,StandardCopyOption.REPLACE_EXISTING);
            else frame.finish(spec,temp,camera,cells,boxes);
            if(target<960) {
                BufferedImage source=ImageIO.read(temp.toFile());
                if(source==null) throw new IOException("Unreadable detail render");
                var result=new BufferedImage(target,target*source.getHeight()/source.getWidth(),BufferedImage.TYPE_INT_RGB);
                Graphics2D g=result.createGraphics();
                try {
                    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                    g.drawImage(source,0,0,result.getWidth(),result.getHeight(),null);
                } finally { g.dispose(); }
                if(!ImageIO.write(result,"png",temp.toFile())) throw new IOException("PNG writer unavailable");
            }
            Files.move(temp,output,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
            return studio.relative(output);
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
