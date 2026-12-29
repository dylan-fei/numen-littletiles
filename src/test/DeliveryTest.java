package bridge;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

final class DeliveryTest {
    static void run() {
        var skill=Bridge.skill;
        var a=new Object();
        var b=new Object();
        var messages=new ArrayList<String>();
        var grids=List.of(1,2,4,8,16,32);
        var defaults=Limits.DEFAULT.settings(grids);
        skill.deliver(a,10,1,defaults,false,messages::add);
        var first=messages.get(0);
        assert first.contains("# LittleTiles") && first.contains("maxRules=128");
        assert first.contains("32=16384") && first.contains("writeMode=batched");
        assert first.length()<530 && !first.contains("maxImportMiB") && !first.contains("当前线程预算"):first;
        System.out.println("First event with effective limits: "+first.length()+" characters");
        String explicit=Limits.DEFAULT.describe(grids);
        assert explicit.contains("当前线程预算=") && explicit.contains("maxImportMiB=16");
        skill.deliver(a,10,2,Limits.DEFAULT.settings(grids),false,messages::add);
        assert messages.size()==1;
        var changed=ProjectTest.settings("maxRules","41").settings(grids);
        skill.deliver(a,10,5,changed,false,messages::add);
        assert messages.size()==2 && messages.get(messages.size()-1).equals("maxRules=41");
        skill.deliver(a,10,3,defaults,false,messages::add);
        assert messages.size()==2;
        skill.deliver(a,11,6,changed,false,messages::add);
        skill.deliver(b,11,7,changed,false,messages::add);
        assert messages.size()==4 && messages.get(2).contains("# LittleTiles") && messages.get(3).contains("# LittleTiles");

        // Even settings omitted from the first receipt still send accurate diffs.
        var imports=ProjectTest.settings("maxRules","41","maxImportMiB","32");
        skill.deliver(a,11,8,imports.settings(grids),false,messages::add);
        assert messages.get(messages.size()-1).equals("maxImportMiB=32");
        skill.deliver(a,11,9,imports.settings(List.of(8,16)),false,messages::add);
        assert messages.get(messages.size()-1).equals(Limits.GRID_CAPS+"={8=65536, 16=65536}"):messages.get(messages.size()-1);
        skill.deliver(a,11,10,defaults,true,messages::add);
        skill.deliver(a,11,11,defaults,false,messages::add);
        assert messages.size()==6;

        var error=Map.<String,Object>of("error","invalid config");
        skill.deliver(a,11,12,error,false,messages::add);
        skill.deliver(a,11,13,error,false,messages::add);
        assert messages.size()==7 && messages.get(messages.size()-1).equals("invalid config");
        var single=ProjectTest.settings("writeMode","single","singleMaxBlocks","17","maxBoxes","50");
        skill.deliver(a,11,14,single.settings(grids),false,messages::add);
        assert messages.size()==8 && messages.get(messages.size()-1).contains("singleMaxBlocks=17");
        assert messages.get(messages.size()-1).contains("maxBoxesPerBlock=50") && !messages.get(messages.size()-1).contains("# LittleTiles");
        var draft=new Studio.Draft("id",null,null,null,"silhouette");
        assert Bridge.summary("inspect",draft).equals("\nsilhouette");
        assert Bridge.summary("stage",draft).isEmpty();
        assert Bridge.summary("preview",draft).isEmpty();
    }
}
