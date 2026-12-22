package bridge;
import java.nio.file.*;
import java.util.UUID;
final class JournalTest {
    static void run() throws Exception {
        var studio=new Studio(Files.createTempDirectory(Path.of("build"),"history-"),UUID.randomUUID(),UUID.randomUUID(),"test");
        Journal j=new Journal(studio);
        var a=new Journal.Entry("","a".repeat(32),false);
        var b=new Journal.Entry(a.to(),"b".repeat(32),false);
        j.push(a); j.push(b); j.checkpoint(b.to(),"update",13,100);
        j=new Journal(studio);
        assert j.peek(false).equals(b) && j.report().contains("13 of 100");
        j.advance(false,b); j.advance(false,a);
        assert j.peek(true).equals(a);
        j.advance(true,a);
        j.push(new Journal.Entry("","c".repeat(32),true));
        assert j.report().contains("redo=0") && j.peek(false).project();
        Files.writeString(studio.root.resolve("history/index"),"bad");
        try { j.report(); throw new AssertionError(); } catch(java.io.IOException expected) {}
        System.out.println("Persistent undo, redo truncation, progress and damaged history checks OK");
    }
}
