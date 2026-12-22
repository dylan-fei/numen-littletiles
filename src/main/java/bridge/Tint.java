package bridge;

import java.util.*;

/** CreativeCore uses ARGB. Opaque white is the native neutral multiplier. */
final class Tint {
    static String base(String id) {
        int p=id.indexOf('#');
        return p<0?id:id.substring(0,p);
    }

    static int color(String id) {
        int p=id.indexOf('#');
        if(p<0) return -1;
        if(p==0 || id.length()!=p+7) throw new IllegalArgumentException("Expected #RRGGBB");
        int rgb=0;
        for(int i=p+1;i<id.length();i++) {
            int digit=Character.digit(id.charAt(i),16);
            if(digit<0 || id.charAt(i)>127) throw new IllegalArgumentException("Expected #RRGGBB");
            rgb=(rgb<<4)|digit;
        }
        return 0xff000000|rgb;
    }

    static String key(String id,int color) {
        if((color>>>24)!=255) throw new IllegalArgumentException("Only opaque RGB tints are supported");
        return color==-1?base(id):base(id)+"#"+Integer.toHexString(color).substring(2);
    }

    // LittleCollection stores one list per base ID with a new one-int prefix per color.
    static Map<String,List<String>> groups(Collection<String> ids) {
        var grouped=new LinkedHashMap<String,List<String>>();
        for(String id:ids) grouped.computeIfAbsent(base(id),k->new ArrayList<>()).add(id);
        return grouped;
    }

    static String command(Map<String,List<Plan.Box>> parts,int grid) {
        var out=new StringBuilder();
        for(var group:groups(parts.keySet()).entrySet()) {
            if(!out.isEmpty()) out.append(',');
            out.append('"').append(group.getKey()).append("\":[");
            boolean first=true;
            for(String id:group.getValue()) {
                if(!first) out.append(',');
                first=false;
                out.append("[I;").append(color(id)).append(']');
                for(var box:parts.get(id)) {
                    out.append(",[I;0,").append(box.x()).append(',').append(box.y()).append(',').append(box.z())
                       .append(',').append(box.u()).append(',').append(box.v()).append(',').append(box.w());
                    if(box.roof()!=null) out.append(box.roof().suffix(grid));
                    out.append(']');
                }
            }
            out.append(']');
        }
        return out.toString();
    }
}
