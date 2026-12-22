package bridge;

import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import java.util.regex.Pattern;

/** Paths name edges of the immutable component graph. Editing one occurrence preserves its siblings. */
final class DeepEdit {
    private static final int MAX_DEPTH=32, MAX_VISITS=2048, MAX_OUTPUT=8192;
    private static final Pattern NAME=Pattern.compile("[a-z][a-z0-9_-]{0,47}");
    private static final Pattern ID=Pattern.compile("[a-f0-9]{32}");
    private record Edge(Map<String,String> siblings,String name) {}

    private static Map<String,String> children(String rules) {
        if(!rules.startsWith("tree ")) return Map.of();
        var entries=new LinkedHashMap<String,String>();
        for(String item:rules.substring(5).split(",",-1)) {
            int eq=item.indexOf('=');
            if(eq<1) throw new IllegalArgumentException("Invalid saved component tree");
            String key=item.substring(0,eq),id=item.substring(eq+1);
            if(!NAME.matcher(key).matches()||!ID.matcher(id).matches()||entries.put(key,id)!=null)
                throw new IllegalArgumentException("Invalid saved component reference");
        }
        return entries;
    }

    private static void check(BooleanSupplier stop) {
        if(stop.getAsBoolean()) throw new CancellationException();
    }

    static CompletableFuture<Studio.Draft> revise(Studio studio,String id,String path,String replacement,BooleanSupplier stop) {
        return Workers.async(()->Studio.io(()->{
            check(stop);
            if(path.length()>MAX_DEPTH*49) throw new IllegalArgumentException("Component path too long");
            String[] names=path.split("\\.",-1);
            if(names.length>MAX_DEPTH) throw new IllegalArgumentException("Component path exceeds 32 levels");
            var parents=new ArrayDeque<Edge>();
            String root=Design.resolve(studio,id), current=root;
            String target=Design.resolve(studio,replacement);
            for(String name:names) {
                check(stop);
                if(!NAME.matcher(name).matches()) throw new IllegalArgumentException("Use dot-separated component names");
                Map<String,String> siblings=children(studio.load(current).spec().rules());
                String next=siblings.get(name);
                if(next==null) throw new IllegalArgumentException("Unknown component "+name+" in "+path);
                parents.push(new Edge(siblings,name));
                current=next;
            }
            check(stop);
            if(target.equals(current)) return CompletableFuture.completedFuture(studio.load(root));
            return rebuild(studio,parents,target,stop);
        })).thenCompose(f->f);
    }

    private static CompletableFuture<Studio.Draft> rebuild(Studio studio,Deque<Edge> parents,String replacement,
                                                           BooleanSupplier stop) {
        Edge edge=parents.pop();
        return Workers.async(()->Studio.io(()->{
            check(stop);
            var nodes=new StringJoiner(",");
            edge.siblings.forEach((name,id)->nodes.add(name+"="+(name.equals(edge.name)?replacement:id)));
            return Design.edit(studio,new Design.Nodes(nodes.toString()),stop);
        })).thenCompose(design->{
            check(stop);
            return studio.save(design.spec(),design.plan());
        }).thenCompose(draft->{
            check(stop);
            return parents.isEmpty()?CompletableFuture.completedFuture(draft):rebuild(studio,parents,draft.id(),stop);
        });
    }

    /** Called from a worker. An empty query lists descendants in the saved composition order. */
    static String query(Studio studio,String id,String query,int limit) throws Exception {
        if(limit<1||limit>100) throw new IllegalArgumentException("Expected a limit of 1..100");
        if(query.length()>MAX_DEPTH*49) throw new IllegalArgumentException("Query too long");
        String needle=query.strip().toLowerCase(Locale.ROOT);
        var search=new Search(studio,needle.equals("*")?"":needle,limit);
        search.visit(Design.resolve(studio,id),"",0);
        return search.result.toString().stripTrailing();
    }

    private record Node(int x,int y,int z,int w,int h,int d,Map<String,String> children) {}

    private static final class Search {
        final Studio studio;
        final String needle;
        final int limit;
        // Share only metadata across repeated references. The same ID may have several different paths.
        final Map<String,Node> seen=new HashMap<>();
        final StringBuilder result=new StringBuilder();
        int visits,matches,edges;

        Search(Studio studio,String needle,int limit) {
            this.studio=studio;
            this.needle=needle;
            this.limit=limit;
        }

        boolean visit(String id,String path,int depth) throws Exception {
            if(matches==limit) return false;
            if(++visits>MAX_VISITS || result.length()>=MAX_OUTPUT) {
                result.append("[search truncated]");
                return false;
            }
            Node node=seen.get(id);
            if(node==null) {
                var s=studio.load(id).spec();
                node=new Node(s.ox(),s.oy(),s.oz(),s.sx(),s.sy(),s.sz(),children(s.rules()));
                if((edges+=node.children.size())>MAX_VISITS*4) {
                    result.append("[search truncated]");
                    return false;
                }
                seen.put(id,node);
            }
            if(depth>0 && (path.contains(needle)||id.startsWith(needle))) {
                String row=path+" "+id+" @"+node.x+","+node.y+","+node.z+" "+node.w+"x"+node.h+"x"+node.d+"\n";
                if(result.length()+row.length()>MAX_OUTPUT-32) {
                    result.append("[search truncated]");
                    return false;
                }
                result.append(row);
                if(++matches==limit) return false;
            }
            if(depth<MAX_DEPTH) for(var child:node.children.entrySet()) {
                String sub=depth==0?child.getKey():path+"."+child.getKey();
                if(!visit(child.getValue(),sub,depth+1)) return false;
            }
            return true;
        }
    }
}
