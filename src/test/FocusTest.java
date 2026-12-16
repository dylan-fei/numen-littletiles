package bridge;

import java.nio.file.*;
import java.util.Arrays;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;

final class FocusTest {
    static void run() throws Exception {
        var base=Files.createTempDirectory(Path.of("build"),"focus-");
        var studio=new Studio(base,UUID.randomUUID(),UUID.randomUUID(),"test");
        var spec=new Plan.Spec(-3,10,4,6,2,1,8,"gold_block=x<0;stone=1");
        var plan=Plan.sample(-3,10,4,6,2,1,8,spec.rules(),id->{});
        var draft=studio.save(spec,plan).get(30,TimeUnit.SECONDS);
        String id=draft.id();
        byte[] original=Files.readAllBytes(draft.dir().resolve("front.png"));
        String full=Focus.render(studio,id,0,0,0,0,0,0,"front");
        assert !Path.of(full).isAbsolute();
        assert ImageIO.read(base.resolve(full).toFile()).getWidth()==720;
        for(String view:Preview.ListHolder.VIEWS) {
            String left=Focus.render(studio,id,-3,10,4,1,1,1,view);
            String right=Focus.render(studio,id,2,10,4,1,1,1,view);
            var img=ImageIO.read(base.resolve(left).toFile());
            assert img.getWidth()==480 && img.getHeight()==384;
            assert Files.mismatch(base.resolve(left),base.resolve(right))!=-1;
            assert left.equals(Focus.render(studio,id,-3,10,4,1,1,1,view));
        }
        reject(studio,id,0,1,1,"top");
        reject(studio,id,1,1,1,"../bad");
        reject(studio,id,Integer.MAX_VALUE,1,1,"front");
        assert Arrays.equals(original,Files.readAllBytes(draft.dir().resolve("front.png")));
        try(var files=Files.list(draft.dir())) {
            assert files.noneMatch(p->p.getFileName().toString().startsWith(".focus-"));
        }
        System.out.println("World-coordinate detail views and adaptive PNG sizes OK");
    }
    private static void reject(Studio studio,String id,int w,int h,int d,String view) throws Exception {
        try {
            Focus.render(studio,id,2,10,4,w,h,d,view);
            throw new AssertionError("Invalid focus accepted");
        } catch(IllegalArgumentException expected) {}
    }
}
