package bridge;

import java.io.*;
import java.util.*;

/** Sparse sorted runs of whole blocks in X/Z/Y order. One run can cover the entire scene. */
final class Packed {
    static void write(DataOutputStream out,Plan.Spec s,Plan plan) throws IOException {
        var cells=plan.cells();
        for(int i=0;i<cells.size();) {
            Plan.Cell first=cells.get(i);
            int start=Plan.index(s,first),end=i+1;
            while(end<cells.size() && Plan.index(s,cells.get(end))==start+end-i &&
                first.parts().equals(cells.get(end).parts())) end++;
            out.writeInt(start); out.writeInt(end-i); out.writeUTF(first.parts().keySet().iterator().next());
            i=end;
        }
    }
    static Plan read(DataInputStream in,Plan.Spec s,int count,Limits limits) throws IOException {
        limits.checkCounts(count,96L*count);
        var cells=new ArrayList<Plan.Cell>(count);
        Set<String> palette=new HashSet<>();
        int g=s.grid(),prev=0;
        while(cells.size()<count) {
            int start=in.readInt(),len=in.readInt();
            String id=in.readUTF();
            if(start<prev || len<=0 || len>count-cells.size() || start>s.volume()-len ||
                id.length()>192 || !Plan.BLOCK_ID.matcher(id).matches() ||
                (palette.add(id)&&palette.size()>limits.materials)) throw new IOException("Invalid packed run");
            prev=start+len;
            for(int i=start;i<prev;i++)
                cells.add(Plan.solid(s.ox()+i%s.sx(),s.oy()+i/s.sx()/s.sz(),s.oz()+i/s.sx()%s.sz(),g,id));
        }
        return new Plan(Collections.unmodifiableList(cells),(long)count*g*g*g,count);
    }
}
