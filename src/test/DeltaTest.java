package bridge;
import java.util.*;
import net.minecraft.nbt.TagParser;
final class DeltaTest {
    static void run() throws Exception {
        var a=Plan.solid(-2,1,9,16,"minecraft:stone");
        var b=Plan.solid(-1,1,9,16,"minecraft:stone");
        var c=Plan.solid(-1,1,9,16,"minecraft:stone#00ff00");
        var d=Plan.solid(0,1,9,16,"minecraft:gold_block");
        var x=Delta.between(List.of(a,b),List.of(c,d));
        assert Delta.summary(x).equals("changed=3 added=1 removed=1 modified=1");
        assert x.getFirst().command().endsWith("minecraft:air") && x.getLast().command().endsWith("keep");
        var cmd=x.get(1).command();
        assert cmd.startsWith("data modify block -1 1 9 content.tiles set value ");
        assert TagParser.parseTag(cmd.substring(cmd.indexOf('{'))).getList("minecraft:stone",11).getIntArray(0)[0]==0xff00ff00;
        var snapshot=new Volumes.Snapshot(16,List.of(new Volumes.Occupied(new Plan.Box(0,0,0,16,16,16),"minecraft:stone",-1)));
        assert Delta.matches(b,snapshot)&&!Delta.matches(c,snapshot)&&!Delta.matches(null,snapshot);
        assert !Delta.matches(null,null)&&Delta.matches(null,Volumes.Snapshot.AIR);
        assert Delta.between(List.of(b),List.of(b)).isEmpty();
        System.out.println("Minimal world edits, matching guards and replacement commands OK");
    }
}
