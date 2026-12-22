package bridge;

import java.util.List;

final class QualityTest {
    static void run() {
        var s=new Plan.Spec(-3,70,8,3,3,2,8,"stone=1");
        var empty=new Plan(List.of(),0,0);
        assert Quality.audit(s,empty).startsWith("EMPTY");
        var cube=Plan.sample(-3,70,8,3,3,3,2,"stone=1",id->{});
        var solid=Quality.audit(new Plan.Spec(-3,70,8,3,3,3,2,"stone=1"),cube);
        assert solid.contains("boundary=26 base=9/9 components=1 floating=0") && solid.contains("openBelow=0"):solid;
        var foot=Plan.solid(-1,70,8,8,"minecraft:stone");
        var top=Plan.solid(-1,71,8,8,"minecraft:stone");
        var beam=Plan.solid(-2,71,8,8,"minecraft:stone");
        // Flat indices are consecutive across the row boundary, but these blocks are not neighbours.
        var part=Plan.solid(-3,71,9,8,"minecraft:stone");
        var cap=Plan.solid(-3,72,9,8,"minecraft:stone");
        var mixed=Quality.audit(s,new Plan(List.of(cap,part,beam,top,foot),2560,5));
        assert mixed.contains("base=1/6 components=2 floating=1 (2 cells) largest=2@(-3,71,9)"):mixed;
        assert mixed.contains("openBelow=2@(-2,71,8)"):mixed;
        var cantilever=Quality.audit(s,new Plan(List.of(beam,foot,top),1536,3));
        assert cantilever.contains("floating=0") && cantilever.contains("overhangs"):cantilever;
        var floating=Quality.audit(s,new Plan(List.of(cap),512,1));
        assert floating.contains("No contact") && floating.contains("floating=1"):floating;
        var checker=Plan.sample(-3,70,8,1,1,1,8,"stone=floor((x+y+z)*8)%2",id->{});
        var density=Quality.audit(s,checker);
        assert density.contains("dense(>=128 boxes)=1 peak=256@(-3,70,8)"):density;
        assert Quality.audit(s,new Plan(List.of(foot,foot),1024,2)).startsWith("INVALID");
        assert Quality.audit(s,cube).startsWith("INVALID");
        assert Quality.audit(new Plan.Spec(0,0,0,60000000,60000000,60000000,1,"stone=1"),cube).startsWith("SKIPPED");
        System.out.println("Draft occupancy, floating islands, support and density audit OK");
    }
}
