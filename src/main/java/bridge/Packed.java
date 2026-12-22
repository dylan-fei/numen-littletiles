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
}
