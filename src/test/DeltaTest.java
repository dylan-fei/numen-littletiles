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
        assert x.get(0).command().endsWith("minecraft:air") && x.get(x.size()-1).command().endsWith("keep");
        var cmd=x.get(1).command();
        assert cmd.startsWith("data modify block -1 1 9 content.tiles set value ");
        assert TagParser.parseTag(cmd.substring(cmd.indexOf('{'))).getList("minecraft:stone",11).getIntArray(0)[0]==0xff00ff00;
        var snapshot=new Volumes.Snapshot(16,List.of(new Volumes.Occupied(new Plan.Box(0,0,0,16,16,16),"minecraft:stone",-1)));
        assert Delta.matches(b,snapshot)&&!Delta.matches(c,snapshot)&&!Delta.matches(null,snapshot);
        assert !Delta.matches(null,null)&&Delta.matches(null,Volumes.Snapshot.AIR);
        assert Delta.between(List.of(b),List.of(b)).isEmpty();
        // The live site was reduced by LittleTiles from 16 to 4 to 1 after removing a glass cap.
        var ramp=new Roof(0,16,16,0).box(16);
        var slope=Plan.cell(1,-60,2,16,Map.of("minecraft:quartz_block#49baaa",List.of(ramp)));
        for(int g:new int[]{1,4,16,32}) {
            var piece=new Volumes.Occupied(new Roof(0,g,g,0).box(g),"minecraft:quartz_block",-11945302);
            var equivalent=new Volumes.Snapshot(g,List.of(piece));
            assert Delta.matches(slope,equivalent);
            assert !Delta.matches(slope,new Volumes.Snapshot(g,List.of(piece,piece)));
            assert !Delta.matches(slope,new Volumes.Snapshot(g,List.of(new Volumes.Occupied(piece.box(),piece.material(),-1))));
            assert !Delta.matches(slope,new Volumes.Snapshot(g,List.of(new Volumes.Occupied(piece.box(),"minecraft:stone",piece.color()))));
            assert !Delta.matches(slope,new Volumes.Snapshot(g,List.of(new Volumes.Occupied(new Roof(g,0,0,g).box(g),piece.material(),piece.color()))));
            var encoded=new Delta.Edit(slope,slope).command(g);
            var array=TagParser.parseTag(encoded.substring(encoded.indexOf('{'))).getList(piece.material(),11).getIntArray(1);
            assert Roof.decode(Arrays.copyOfRange(array,1,array.length),g).equals(piece.box());
        }
        BridgeTest.rejects(()->Fragments.exact(new Plan.Box(0,0,0,1,16,16),16,1));
        assert Delta.matches(b,new Volumes.Snapshot(1,List.of(new Volumes.Occupied(new Plan.Box(0,0,0,1,1,1),"minecraft:stone",-1))));
        System.out.println("Minimal world edits, matching guards and replacement commands OK");
    }
}
