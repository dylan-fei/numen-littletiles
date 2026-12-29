package bridge;

import java.util.*;
import java.util.concurrent.*;
import java.nio.file.*;
import static bridge.Textures.*;

final class PaletteTest {
    private static Tile[] tiles(int a,int b) {
        var tile=new Tile(2,1,new int[]{a,b},0xffffff,false);
        var faces=new Tile[6];
        Arrays.fill(faces,tile);
        return faces;
    }
    private static void waitFor(java.util.function.BooleanSupplier condition) throws Exception {
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(10);
        while(!condition.getAsBoolean()) {
            if(System.nanoTime()>end)throw new AssertionError("Texture generation stalled");
            Thread.sleep(10);
        }
    }
    static void run() throws Exception {
        var studio=new Studio(Files.createTempDirectory(Path.of("build"),"atlas-"),UUID.randomUUID(),UUID.randomUUID(),"overworld");
        var entries=new ArrayList<Entry>();
        for(int i=0;i<15;i++)entries.add(new Entry("mod:stone"+i,"stone",0));
        entries.add(new Entry("minecraft:quartz_block","stone",0));
        entries.add(new Entry("mod:window","glass light",12));
        var spec=new Plan.Spec(0,0,0,1,1,1,4,"quartz_block=1");
        var plan=Plan.sample(0,0,0,1,1,1,4,spec.rules(),id->{});
        try {
            registry(entries);
            invalidate();
            waitFor(()->!registered().isEmpty());
            var ids=registered();
            var fallback=current();
            assert fallback.source().contains("Fallback");
            String page=Palette.page(fallback,"stone",null,1);
            assert page.contains("next=2") && page.lines().count()==6 && page.length()<520;
            assert !Palette.page(fallback,"stone",null,2).equals(page);
            assert Palette.page(fallback,"glass light",null,1).contains("mod:window");
            var draft=studio.save(spec,plan).get(25,TimeUnit.SECONDS);
            var front=draft.dir().resolve("front.png");
            byte[] before=Files.readAllBytes(front);
            String q="minecraft:quartz_block";
            var slot=tiles(0xffc8a064,0xffc8a064);
            slot[1]=new Tile(2,1,new int[]{0x00000000,0xffc8a064},0xffffff,true);
            publish(ids,Map.of(q,slot));
            waitFor(()->current()!=fallback);
            var first=current();
            assert first.get(q).argb(1,0,0)==0;
            assert first.get(q).argb(2,.6,0)==0xffc8a064;
            String match=Palette.auto(first,0x645032,"stone");
            assert match.startsWith(q+"#"):match;
            assert first.get(match).argb(2,.1,.1)==0xff645032;
            assert Palette.detail(first,match).contains("static frame");
            assert Palette.sample(studio,first,match).contains(".png");
            studio.load(draft.id());
            byte[] one=Files.readAllBytes(front);
            assert !Arrays.equals(one,before);
            invalidate();
            assert !current().get(q).textured();
            publish(ids,Map.of(q,tiles(0xff1177ee,0xff33ffff)));
            waitFor(()->!current().table.isEmpty());
            assert first.get(q).argb(2,.6,0)==0xffc8a064;
            assert current().get(q).argb(2,.6,0)==0xff33ffff;
            studio.load(draft.id());
            assert !Arrays.equals(one,Files.readAllBytes(front));
            var lines=Files.readAllLines(draft.dir().resolve("previews.sha256"));
            assert current().key.equals(lines.get(lines.size()-1));
            System.out.println("Material query chars="+page.length()+"; two synthetic atlas generations, alpha, tint and cache repair OK");
        } finally {registry(List.of());}
    }
    public static void main(String[] args) throws Exception {run();}
}
