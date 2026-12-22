package bridge;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/** One generation per companion, dimension and world. Access from a worker only. */
final class Journal {
    record Entry(String from,String to,boolean project) {
        Entry {
            if(!from.isEmpty()&&!from.matches("[0-9a-f]{32}")||!to.matches("[0-9a-f]{32}")||project&&!from.isEmpty())
                throw new IllegalArgumentException("Invalid history reference");
        }
        String encode() { return (project?"p":"d")+" "+from+" "+to; }
    }
    private final Path root;
    private record Log(int cursor,ArrayList<Entry> entries) {}
    Journal(Studio s) { root=s.root.resolve("history"); }

    private void write(String name,String body) throws IOException {
        Files.createDirectories(root);
        var temp=Files.createTempFile(root,".write-",".tmp");
        Files.writeString(temp,Studio.hash(body)+"\n"+body);
        Files.move(temp,root.resolve(name),StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
    }
    private String read(String name,String fallback) throws IOException {
        var file=root.resolve(name);
        if(!Files.exists(file)) return fallback;
        String text=Files.readString(file);
        if(text.length()<65||!Studio.hash(text.substring(65)).equals(text.substring(0,64))) throw new IOException("History checksum mismatch");
        return text.substring(65);
    }
    private Log log() throws IOException {
        String[] lines=read("index","0").split("\n");
        var entries=new ArrayList<Entry>();
        for(int i=1;i<lines.length;i++) {
            var fields=lines[i].split(" ",-1);
            if(fields.length!=3 || !Set.of("p","d").contains(fields[0])) throw new IOException("Wrong history format");
            entries.add(new Entry(fields[1],fields[2],fields[0].equals("p")));
        }
        int cursor=Integer.parseInt(lines[0]);
        if(cursor<0 || cursor>entries.size()) throw new IOException("Invalid history cursor");
        return new Log(cursor,entries);
    }
    private void save(int cursor,List<Entry> entries) throws IOException {
        var buf=new StringBuilder().append(cursor);
        for(var e:entries) buf.append('\n').append(e.encode());
        write("index",buf.toString());
    }
    void push(Entry e) throws IOException {
        synchronized(Journal.class) {
            var l=log();
            l.entries.subList(l.cursor,l.entries.size()).clear();
            l.entries.add(e);
            save(l.entries.size(),l.entries);
        }
    }
    Entry peek(boolean redo) throws IOException {
        var l=log();
        int i=redo?l.cursor:l.cursor-1;
        if(i<0||i>=l.entries.size()) throw new IllegalStateException("History empty in this direction");
        return l.entries.get(i);
    }
    void advance(boolean redo,Entry expected) throws IOException {
        synchronized(Journal.class) {
            var l=log();
            if(!expected.equals(peek(redo))) throw new IllegalStateException("History changed");
            save(l.cursor+(redo?1:-1),l.entries);
        }
    }
    void checkpoint(String id,String mode,long placed,long total) throws IOException {
        write("progress",mode+" "+id+" changed="+placed+" of "+total);
    }
    String report() throws IOException {
        var l=log();
        return "undo="+l.cursor+" redo="+(l.entries.size()-l.cursor)+
            (l.cursor==0?"":" previous="+l.entries.get(l.cursor-1).encode())+
            (l.cursor==l.entries.size()?"":" next="+l.entries.get(l.cursor).encode())+
            "\n"+read("progress","No recorded work");
    }
}
