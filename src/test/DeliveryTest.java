package bridge;

import java.util.ArrayList;

final class DeliveryTest {
    static void run() {
        var skill=Bridge.skill;
        var a=new Object();
        var b=new Object();
        var messages=new ArrayList<String>();
        String first="maxRules=40 当前线程预算=2 maxSamples=512";
        String changed="maxRules=41 当前线程预算=3 maxSamples=512";
        skill.deliver(a,10,1,first,messages::add);
        assert messages.size()==1 && messages.getFirst().contains("# LittleTiles");
        skill.deliver(a,10,2,first,messages::add);
        skill.deliver(a,10,4,first.replace("=2 ","=8 "),messages::add);
        assert messages.size()==1;
        skill.deliver(a,10,5,changed,messages::add);
        assert messages.size()==2 && messages.getLast().equals("maxRules=41");
        skill.deliver(a,10,3,first,messages::add);
        assert messages.size()==2;
        skill.deliver(a,11,6,changed,messages::add);
        skill.deliver(b,11,7,changed,messages::add);
        assert messages.size()==4 && messages.get(2).contains("# LittleTiles") && messages.get(3).contains("# LittleTiles");
        var limits=Limits.DEFAULT.describe(java.util.List.of(8,16,32));
        skill.deliver(a,11,8,limits,messages::add);
        skill.deliver(a,11,9,limits.replace("maxRules=128","maxRules=60"),messages::add);
        assert messages.getLast().equals("maxRules=60"):messages.getLast();
        var draft=new Studio.Draft("id",null,null,null,"silhouette");
        assert Bridge.summary("inspect",draft).equals("\nsilhouette");
        assert Bridge.summary("stage",draft).isEmpty();
        assert Bridge.summary("preview",draft).isEmpty();
    }
}
