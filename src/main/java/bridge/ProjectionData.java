package bridge;

import java.util.*;

/** Worker-only projection extraction. Coordinates stay integral until camera subtraction. */
final class ProjectionData {
    static final int RANGE=48, MAX=2048, CHUNK=96, DURATION=400;
    private record Nearby(Plan.Cell cell,double distance) {}
    record Piece(int x,int y,int z,int grid,String id,int color,byte[] coords) {
        Piece {
            if(grid<1||grid>64||Integer.bitCount(grid)!=1||coords.length!=24||id.length()>192||
               !Plan.BLOCK_ID.matcher(id).matches() || color<0 || color>0xffffff)
                throw new IllegalArgumentException("Invalid projection piece");
            for(byte coord:coords) if(coord<0||coord>grid) throw new IllegalArgumentException("Invalid projection vertex");
        }
        double distance(double px,double py,double pz) {
            return squared(x+.5-px,y+.5-py,z+.5-pz);
        }
    }
    private static double squared(double x,double y,double z) { return x*x+y*y+z*z; }

    static List<Piece> build(Plan plan,double x,double y,double z) {
        return collect(plan,null,null,x,y,z);
    }
    static List<Piece> collect(Plan plan,ProjectFiles projects,ProjectFiles.Index index,double x,double y,double z) {
        Comparator<Nearby> order=Comparator.comparingDouble(Nearby::distance)
            .thenComparingInt(a->a.cell.y()).thenComparingInt(a->a.cell.z()).thenComparingInt(a->a.cell.x());
        var nearest=new PriorityQueue<>(order.reversed());
        for(int part=0;part<(index==null?1:index.ids().size());part++) {
            String ref=index==null?null:index.ids().get(part);
            Plan current=index==null?plan:Studio.io(()->projects.parts.load(ref).plan());
            nearest(current,nearest,order,x,y,z);
        }
        return pieces(nearest,order);
    }
    private static void nearest(Plan plan,PriorityQueue<Nearby> nearest,Comparator<Nearby> order,double x,double y,double z) {
        for(var c:plan.cells()) {
            double d=squared(c.x()+.5-x,c.y()+.5-y,c.z()+.5-z);
            if(d>RANGE*RANGE || (nearest.size()==MAX && d>nearest.peek().distance)) continue;
            nearest.add(new Nearby(c,d));
            if(nearest.size()>MAX) nearest.remove();
        }
    }
    private static List<Piece> pieces(PriorityQueue<Nearby> nearest,Comparator<Nearby> order) {
        var sorted=new ArrayList<>(nearest);
        sorted.sort(order);
        var pieces=new ArrayList<Piece>();
        for(var entry:sorted) {
            Plan.Cell c=entry.cell;
            for(var part:c.parts().entrySet()) {
                String key=part.getKey();
                int hash=key.lastIndexOf('#');
                String id=hash<0?key:key.substring(0,hash);
                int color=hash<0?0xffffff:Integer.parseInt(key.substring(hash+1),16);
                for(var b:part.getValue()) {
                    int[] vertices=b.vertices();
                    byte[] coords=new byte[24];
                    for(int i=0;i<24;i++) coords[i]=(byte)vertices[i];
                    pieces.add(new Piece(c.x(),c.y(),c.z(),c.grid(),id,color,coords));
                    if(pieces.size()==MAX) return pieces;
                }
            }
        }
        return pieces;
    }
}
