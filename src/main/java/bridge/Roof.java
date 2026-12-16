package bridge;

import java.util.Arrays;
import team.creative.creativecore.common.util.math.base.Axis;
import team.creative.creativecore.common.util.math.box.BoxCorner;
import team.creative.littletiles.common.math.box.*;

/** Four top Y coordinates, clockwise from northwest. One plane avoids ambiguous face triangulation. */
record Roof(int nw,int ne,int se,int sw) {
    Roof {
        if(nw+se!=ne+sw || Math.min(Math.min(nw,ne),Math.min(se,sw))<0 ||
            Math.max(Math.max(nw,ne),Math.max(se,sw))>64)
            throw new IllegalArgumentException("Expected coplanar corner heights: NW + SE = NE + SW");
    }
    int max() { return Math.max(Math.max(nw,ne),Math.max(se,sw)); }
    Roof scale(int d) { return new Roof(nw*d,ne*d,se*d,sw*d); }
    Roof rotate(String op) {
        return switch(op) {
            case "mirror_x" -> new Roof(ne,nw,sw,se);
            case "mirror_z" -> new Roof(sw,se,ne,nw);
            case "right" -> new Roof(sw,nw,ne,se);
            case "left" -> new Roof(ne,se,sw,nw);
            default -> this;
        };
    }
    LittleTransformableBox nativeBox(int g) {
        if(max()>g||max()==0) throw new IllegalArgumentException("Heights outside grid");
        var box=new LittleTransformableBox(new LittleBox(0,0,0,g,max(),g),new int[1]);
        var cache=box.new CornerCache(false);
        cache.setAbsolute(BoxCorner.WUN,Axis.Y,nw);
        cache.setAbsolute(BoxCorner.EUN,Axis.Y,ne);
        cache.setAbsolute(BoxCorner.EUS,Axis.Y,se);
        cache.setAbsolute(BoxCorner.WUS,Axis.Y,sw);
        box.setData(cache.getData());
        return box;
    }
    String suffix(int g) {
        var data=nativeBox(g).getArray();
        var text=new StringBuilder();
        for(int i=6;i<data.length;i++) text.append(',').append(data[i]);
        return text.toString();
    }
    static Plan.Box decode(int[] a,int g) {
        if(a.length<8||a.length>9||a[0]!=0||a[1]!=0||a[2]!=0||a[3]!=g||a[5]!=g||a[4]<1||a[4]>g)
            throw new IllegalArgumentException("Expected one full-footprint planar slope");
        int[] h={a[4],a[4],a[4],a[4]};
        int count=0;
        int[] bits={1,4,13,16}; // EUN, EUS, WUN, WUS in CreativeCore
        for(int i=0;i<4;i++) if((a[6]&(1<<bits[i]))!=0) {
            if(7+count/2>=a.length) throw new IllegalArgumentException("Missing corner offset");
            h[i]+=(short)(a[7+count/2] >>> (count%2==0?16:0));
            count++;
        }
        Roof roof=new Roof(h[2],h[0],h[1],h[3]);
        if(!Arrays.equals(a,roof.nativeBox(g).getArray())) throw new IllegalArgumentException("Unsupported corner encoding");
        return roof.box(g);
    }
    Plan.Box box(int g) {
        if(max()<=0||max()>g) throw new IllegalArgumentException("Heights outside grid");
        return new Plan.Box(0,0,0,g,max(),g,nw==ne&&ne==se&&se==sw?null:this);
    }
}
