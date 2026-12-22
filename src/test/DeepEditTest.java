package bridge;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.*;

final class DeepEditTest {
    private static Studio.Draft bind(Studio studio,String name,Models.Design model) throws Exception {
        var saved=studio.save(model.spec(),model.plan()).get(30,TimeUnit.SECONDS);
        Design.information(studio,new Design.Bind(name,saved.id()));
        return saved;
    }

    private static void rejected(CompletableFuture<?> future,Class<?> expected) throws Exception {
        try {
            future.get(15,TimeUnit.SECONDS);
            throw new AssertionError("Expected "+expected);
        } catch(ExecutionException|CancellationException failure) {
            Throwable t=failure;
            while(t.getCause()!=null) t=t.getCause();
            assert expected.isInstance(t):t;
        }
    }

    static void run() throws Exception {
        var base=Files.createTempDirectory(Path.of("build"),"deep-edit-");
        var studio=new Studio(base,UUID.randomUUID(),UUID.randomUUID(),"test");
        var stone=bind(studio,"stone",Design.shape(1,80,0,4,"stone",new Roof(4,4,4,4),studio.limits));
        var gold=bind(studio,"gold",Design.shape(1,80,0,4,"gold_block",new Roof(4,4,4,4),studio.limits));
        var pillar=bind(studio,"pillar",Design.shape(0,80,0,4,"oak_planks",new Roof(4,4,4,4),studio.limits));
        bind(studio,"west",Design.edit(studio,new Design.Nodes("post=pillar,cap=stone"),()->false));
        bind(studio,"hall",Design.edit(studio,new Design.Nodes("west=west"),()->false));
        var root=bind(studio,"palace",Design.edit(studio,new Design.Nodes("hall=hall"),()->false));
        String before=DeepEdit.query(studio,"palace","CAP",10);
        assert before.equals("hall.west.cap "+stone.id()+" @1,80,0 1x1x1"):before;
        assert DeepEdit.query(studio,root.id(),"*",2).lines().count()==2;
        assert DeepEdit.query(studio,"palace","nonexistent",3).isEmpty();
        assert DeepEdit.query(studio,"palace",stone.id(),1).equals(before);
        var changed=DeepEdit.revise(studio,"palace","hall.west.cap","gold",()->false).get(30,TimeUnit.SECONDS);
        assert !changed.id().equals(root.id());
        assert DeepEdit.query(studio,changed.id(),"cap",1).contains(gold.id());
        assert DeepEdit.query(studio,changed.id(),"post",1).contains(pillar.id());
        assert DeepEdit.query(studio,"palace","cap",1).equals(before);
        assert DeepEdit.revise(studio,root.id(),"hall.west.cap",stone.id(),()->false)
            .get(15,TimeUnit.SECONDS).id().equals(root.id());
        rejected(DeepEdit.revise(studio,"palace","hall.west.cap","gold",()->true),CancellationException.class);
        for(String invalid:new String[]{"","hall..cap","hall.west.none","hall.west.cap.foo","hall.".repeat(33)+"cap"})
            rejected(DeepEdit.revise(studio,root.id(),invalid,"gold",()->false),IllegalArgumentException.class);
        try { DeepEdit.query(studio,root.id(),"*",101); throw new AssertionError(); }
        catch(IllegalArgumentException expected) {}
        System.out.println("Nested component lookup, persistent revision, cancellation and bounds OK");
    }
}
