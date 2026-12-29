package bridge;

import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/** CPU-only snapshots. No Minecraft model, atlas or live level is retained by a worker. */
final class Textures {
    record Tile(int width,int height,int[] argb,int nativeTint,boolean animated) {
        Tile {
            if(width<1 || height<1 || (long)width*height!=argb.length) throw new IllegalArgumentException("Invalid texture");
            argb=argb.clone();
        }
        int sample(double u,double v) {
            int x=Math.min(width-1,(int)((u-Math.floor(u))*width));
            int y=Math.min(height-1,(int)((v-Math.floor(v))*height));
            return argb[y*width+x];
        }
    }
    static int multiply(int color,int tint) {
        int r=((color>>16)&255)*((tint>>16)&255),g=((color>>8)&255)*((tint>>8)&255),b=(color&255)*(tint&255);
        return color&0xff000000 | (r+127)/255<<16 | (g+127)/255<<8 | (b+127)/255;
    }
    static final class Surface {
        private final Tile[] tiles;
        private final int fallback,tint;
        Surface(Tile[] tiles,String material) {
            this.tiles=tiles;
            fallback=0xff000000|Preview.color(material);
            tint=Tint.color(material);
        }
        boolean textured(){return tiles!=null;}
        int argb(int face,double u,double v) {
            Tile tile=tiles==null?null:tiles[face];
            if(tile==null) return fallback;
            return multiply(tile.sample(u,v),tint==-1?tile.nativeTint:tint);
        }
    }
    record Entry(String id,String tags,int light) {}
    record Stats(int rgb,int raw,int contrast,int alpha,int faces,boolean animated) {}
    private static Stats measure(String id,Tile[] tiles) {
        long count=0,r=0,g=0,b=0,rr=0,gg=0,bb=0,a=0;
        double sum=0,squares=0;
        int n=0;
        boolean moving=false;
        if(tiles!=null)for(Tile tile:tiles) if(tile!=null) {
            n++;moving|=tile.animated;
            for(int px:tile.argb) {
                count++;
                int alpha=px>>>24;
                if(alpha==0) continue;
                int c=multiply(px,tile.nativeTint);
                a+=alpha;
                rr+=(px>>16&255)*alpha;gg+=(px>>8&255)*alpha;bb+=(px&255)*alpha;
                r+=(c>>16&255)*alpha;g+=(c>>8&255)*alpha;b+=(c&255)*alpha;
                double l=.2126*(c>>16&255)+.7152*(c>>8&255)+.0722*(c&255);
                sum+=l*alpha;squares+=l*l*alpha;
            }
        }
        if(a==0) return new Stats(Preview.color(id),Preview.color(id),0,n==0?255:0,n,moving);
        return new Stats(rgb(r,g,b,a),rgb(rr,gg,bb,a),(int)Math.sqrt(Math.max(0,squares/a-sum/a*sum/a)),(int)(a/count),n,moving);
    }
    private static int rgb(long r,long g,long b,long a) {return (int)(((r+a/2)/a<<16)|((g+a/2)/a<<8)|((b+a/2)/a));}

    static final class View {
        final List<Entry> entries;
        final Map<String,Tile[]> table;
        final Map<String,Stats> stats;
        final String key;
        View(List<Entry> ids,Map<String,Tile[]> source) {
            entries=List.copyOf(ids);
            var copy=new HashMap<String,Tile[]>();
            var colors=new HashMap<String,Stats>();
            for(var e:entries) {
                Tile[] tiles=source.get(e.id);
                Stats s=measure(e.id,tiles);
                if(s.faces>0) copy.put(e.id,tiles.clone());
                colors.put(e.id,s);
            }
            table=Map.copyOf(copy);
            stats=Map.copyOf(colors);
            key=copy.isEmpty()?"fallback-v2":"pack-"+UUID.randomUUID();
        }
        Surface get(String material){return new Surface(table.get(Tint.base(material)),material);}
        String source(){
            return table.isEmpty()?"Fallback colors · no client textures":"Client pack · missing faces use fallback colors";
        }
        String describe(String material) {
            var s=stats.get(Tint.base(material));
            return s==null||s.faces==0?"fallback colors":s.faces+"/6 pack faces"+(s.animated?", static frame":"");
        }
    }
    private static final AtomicReference<View> ACTIVE=new AtomicReference<>(new View(List.of(),Map.of()));
    private static final AtomicLong GENERATION=new AtomicLong();
    private static long registryVersion;
    private static volatile List<String> registered=List.of();
    private static volatile View fallback=ACTIVE.get();
    static View current(){return ACTIVE.get();}
    static List<String> registered(){return registered;}
    static synchronized void invalidate() {
        GENERATION.incrementAndGet();
        ACTIVE.set(fallback);
    }
    static synchronized void registry(List<Entry> entries) {
        long version=++registryVersion;
        GENERATION.incrementAndGet();
        registered=List.of();
        fallback=new View(List.of(),Map.of());
        ACTIVE.set(fallback);
        if(entries.isEmpty())return;
        Workers.async(()->{
            var view=new View(entries,Map.of());
            var ids=entries.stream().map(Entry::id).toList();
            synchronized(Textures.class) {
                if(version==registryVersion){
                    fallback=view; ACTIVE.set(view);registered=ids;
                }
            }
            return true;
        });
    }
    static void publish(List<String> ids,Map<String,Tile[]> captured) {
        long version=GENERATION.get();
        var entries=fallback.entries;
        if(ids!=registered || ids.isEmpty())return;
        // The client relinquishes ownership of captured at publication.
        Workers.async(()->{
            var view=new View(entries,captured);
            synchronized(Textures.class) {
                if(ids==registered && version==GENERATION.get()) ACTIVE.set(view);
            }
            return true;
        });
    }
}
