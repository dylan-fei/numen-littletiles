package bridge;

import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import static bridge.ModelSource.require;

/** Search and tint estimates use only one immutable, in-memory resource generation. */
final class Palette {
    record Choice(String material,int predicted,double score,Textures.Entry entry) {}
    static String hex(int c){return String.format(Locale.ROOT,"#%06x",c&0xffffff);}
    static int parse(String s) {
        require(s.matches("#?[0-9a-fA-F]{6}"),"Use #rrggbb");
        return Integer.parseInt(s.replace("#",""),16);
    }
    private static int ratio(int t,int a){return a==0?255:Math.min(255,(t*255+a/2)/a);}
    private static int channel(int v,int shift){return v>>shift&255;}
    private static int distance(int a,int b) {
        int dr=channel(a,16)-channel(b,16),dg=channel(a,8)-channel(b,8),db=channel(a,0)-channel(b,0);
        return 2*dr*dr+4*dg*dg+db*db;
    }
    static Choice fit(Textures.Entry e,Textures.Stats s,int target) {
        int multiplier=0;
        for(int k=0;k<=16;k+=8)multiplier|=ratio(channel(target,k),channel(s.raw(),k))<<k;
        int result=Textures.multiply(s.raw(),multiplier)&0xffffff;
        // Untinted quads may already carry a biome multiplier.
        double tintCost=distance(target,result)+.004*distance(multiplier,0xffffff);
        int nativeCost=distance(target,s.rgb());
        boolean plain=multiplier==0xffffff || nativeCost<=tintCost;
        String key=plain?e.id():Tint.key(e.id(),0xff000000|multiplier);
        int predicted=plain?s.rgb():result;
        double error=plain?nativeCost:tintCost;
        return new Choice(key,predicted,error+(6-s.faces())*2000+.08*s.contrast()*s.contrast(),e);
    }
    private static boolean accepts(Textures.Entry e,Textures.Stats s,String[] filters) {
        for(String f:filters) {
            if(f.isEmpty())continue;
            boolean ok=switch(f) {
                case "smooth" -> s.faces()>0&&s.contrast()<18;
                case "rough" -> s.faces()>0&&s.contrast()>=18;
                case "opaque" -> s.faces()>0&&s.alpha()>=250;
                case "transparent" -> s.faces()>0&&s.alpha()<250;
                case "light","glowing" -> e.light()>0;
                default -> e.tags().contains(f)||e.id().contains(f);
            };
            if(!ok)return false;
        }
        return true;
    }
    static List<Choice> select(Textures.View view,String query,Integer target,int page) {
        require(page>0 && page<=100000 && query.length()<=100,"Use a short filter and a positive page");
        String[] tokens=query.toLowerCase(Locale.ROOT).strip().split("\\s+");
        var candidates=new ArrayList<Choice>();
        for(var e:view.entries){
            var s=view.stats.get(e.id());
            if(!accepts(e,s,tokens))continue;
            if(target==null)candidates.add(new Choice(e.id(),s.rgb(),0,e));
            else if(s.alpha()>0) {
                var choice=fit(e,s,target);
                double penalty=query.isBlank()?4.*(255-s.alpha())+e.light()*7:0;
                candidates.add(new Choice(choice.material,choice.predicted,choice.score+penalty,e));
            }
        }
        candidates.sort(Comparator.comparingDouble(Choice::score).thenComparing(v->v.entry.id()));
        return candidates.subList(Math.min(candidates.size(),(page-1)*5),Math.min(candidates.size(),page*5+1));
    }
    static String auto(Textures.View view,int target,String filter) {
        var fits=select(view,filter,target,1);
        require(!fits.isEmpty(),view.entries.isEmpty()?"Material catalog still loading":"No material matches this filter");
        return fits.getFirst().material();
    }
    static String page(Textures.View view,String query,Integer target,int page) {
        var list=select(view,query,target,page);
        StringJoiner text=new StringJoiner("\n");
        text.add(view.source()+" · page="+page+(list.size()>5?" next="+(page+1):""));
        if(list.isEmpty())text.add(view.entries.isEmpty()?"Catalog loading":"No matches");
        for(var choice:list.stream().limit(5).toList()) {
            var e=choice.entry;
            text.add(choice.material+" ~"+hex(choice.predicted)+" "+e.tags()+
                (view.stats.get(e.id()).faces()<6?" ["+view.describe(e.id())+"]":""));
        }
        return text.toString();
    }
    static String detail(Textures.View view,String material) {
        var key=Tint.base(material);
        var stats=view.stats.get(key);
        require(stats!=null,"Unknown or unsupported material");
        var e=view.entries.stream().filter(v->v.id().equals(key)).findFirst().orElseThrow();
        int rgb=Tint.color(material)==-1?stats.rgb():Textures.multiply(stats.raw(),Tint.color(material));
        return material+" "+view.describe(key)+" tags="+e.tags()+" light="+e.light()+
            " average="+hex(rgb)+" base="+hex(stats.raw())+" alpha="+stats.alpha()+" contrast="+stats.contrast();
    }
    static String sample(Studio s,Textures.View view,String material) throws IOException {
        String info=detail(view,material);
        var surf=view.get(material);
        var img=new BufferedImage(384,256,BufferedImage.TYPE_INT_RGB);
        for(int y=0;y<256;y++) for(int x=0;x<384;x++) {
            int c=surf.argb(y/128*3+x/128,(x%128+.5)/128,(y%128+.5)/128);
            int bg=((x/8+y/8)&1)==0?0xa8a8a8:0xe6e6e6;
            int alpha=c>>>24;
            int out=0;
            for(int i=0;i<=16;i+=8)out|=(channel(c,i)*alpha+channel(bg,i)*(255-alpha))/255<<i;
            img.setRGB(x,y,out);
        }
        var dir=s.root.resolve("samples");
        Files.createDirectories(dir);
        require(dir.toRealPath().equals(s.base.toRealPath().resolve(s.relative(dir))),"Unexpected sample directory");
        var dest=dir.resolve(Studio.hash(material).substring(0,32)+".png");
        Path tmp=Files.createTempFile(dir,".sample-",".png");
        try {
            if(!ImageIO.write(img,"png",tmp.toFile()))throw new IOException("PNG unavailable");
            ModelSource.publish(tmp,dest);
        } finally {Files.deleteIfExists(tmp);}
        return info+"\ndown up north / south west east\n"+s.relative(dest);
    }
}
