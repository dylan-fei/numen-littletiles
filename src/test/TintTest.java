package bridge;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import net.minecraft.nbt.*;
import team.creative.creativecore.common.util.mc.ColorUtils;

final class TintTest {
    static void run() throws Exception {
        String id="minecraft:stone", pink=id+"#ff0088", navy=id+"#0000ab";
        assert Tint.color(id)==-1 && Tint.key(id,-1).equals(id);
        assert Tint.color(pink)==ColorUtils.rgba(255,0,136,255);
        assert Tint.key(id,Tint.color(id+"#0000AB")).equals(navy);
        assert Tint.base(pink).equals(id);
        assert Tint.key(id,Tint.color(id+"#FFFFFF")).equals(id);
        reject(()->Tint.color(id+"#G00000"));
        reject(()->Tint.color(id+"#ff00"));
        reject(()->Tint.key(id,0x80ff0088));
        var parts=new LinkedHashMap<String,List<Plan.Box>>();
        parts.put(pink,List.of(new Plan.Box(0,0,0,4,16,16)));
        parts.put(navy,List.of(new Plan.Box(4,0,0,8,16,16)));
        parts.put(id,List.of(new Plan.Box(8,0,0,16,16,16)));
        var cmd=TagParser.parseTag("{"+Tint.command(parts,16)+"}");
        var tags=cmd.getList(id,11);
        assert cmd.size()==1&&tags.size()==6;
        assert tags.getIntArray(0)[0]==Tint.color(pink)&&tags.getIntArray(2)[0]==Tint.color(navy)&&tags.getIntArray(4)[0]==-1;
        var spec=new Plan.Spec(0,0,0,2,1,1,16,"tint");
        var cell=Plan.cell(0,0,0,16,parts);
        var ramp=Plan.cell(1,0,0,16,Map.of(navy,List.of(new Roof(0,16,16,0).box(16))));
        for(var sample:List.of(cell,ramp,Plan.solid(1,0,0,16,pink))) {
            assert sample.commandLength()==sample.command().length():sample.command();
        }
        var plan=new Plan(List.of(cell,ramp),cell.voxels()+ramp.voxels(),4);
        var nbt=Blueprint.export(spec,plan);
        Path file=Files.createTempFile(Path.of("build"),"tinted-",".snbt");
        Blueprint.write(file,spec,plan);
        assert TagParser.parseTag(Files.readString(file)).equals(nbt);
        assert nbt.getInt("tiles")==3;
        assert Blueprint.decode(nbt,0,0,0,()->false,Limits.DEFAULT).plan().equals(plan);
        nbt.getCompound("t").getList(id,11).set(2,new IntArrayTag(new int[]{0x7f0000ab}));
        reject(()->Blueprint.decode(nbt,0,0,0,()->false,Limits.DEFAULT));
        System.out.println("CreativeCore RGB layout, multi-tint groups, ramp blueprint and opacity checks OK");
    }
    private static void reject(Runnable r) {
        try { r.run(); throw new AssertionError("Invalid tint accepted"); }
        catch(IllegalArgumentException expected) {}
    }
}
