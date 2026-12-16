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
        var draft=studio.load(id);
        var spec=draft.spec();
        var plan=draft.plan();
        if(!all) {
            if(x<spec.ox() || y<spec.oy() || z<spec.oz() ||
                (long)x+width>(long)spec.ox()+spec.sx() ||
                (long)y+height>(long)spec.oy()+spec.sy() ||
                (long)z+depth>(long)spec.oz()+spec.sz())
                throw new IllegalArgumentException("Focus bounds must be inside the draft");
            var cells=new ArrayList<Plan.Cell>();
            long voxels=0;
            int boxes=0;
            for(var c:plan.cells()) {
                if(c.x()<x || c.y()<y || c.z()<z || c.x()>=x+width || c.y()>=y+height || c.z()>=z+depth) continue;
                cells.add(c);
                boxes+=c.boxes();
                voxels+=c.voxels();
            }
            plan=new Plan(cells,voxels,boxes);
            spec=new Plan.Spec(x,y,z,width,height,depth,spec.grid(),spec.rules());
        }
        int span=Math.max(spec.sx(),Math.max(spec.sy(),spec.sz()));
        int target=span<=4 && plan.boxes()<=64 ? 480 : span<=16 && plan.boxes()<=1024 ? 720 : 960;
        String key=all?"all":x+"_"+y+"_"+z+"_"+width+"_"+height+"_"+depth;
        Path output=draft.dir().resolve("focus-"+view+"-"+key+".png");
        Path temp=Files.createTempFile(draft.dir(),".focus-",".png");
        try {
            // Full draft views are already verified by Studio.load.
            if(all) Files.copy(draft.dir().resolve(view+".png"),temp,StandardCopyOption.REPLACE_EXISTING);
            else Preview.render(spec,plan,temp,camera);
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
