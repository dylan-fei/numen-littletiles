package bridge;

import java.util.*;

final class ProjectionTest {
    static void run() {
        var tinted=Plan.cell(-1,1,2,16,Map.of("minecraft:stone#00ff22",List.of(new Plan.Box(1,2,3,8,9,10))));
        var sample=new Plan(List.of(tinted),tinted.voxels(),1);
        var piece=ProjectionData.build(sample,0,1,2).getFirst();
        assert piece.id().equals("minecraft:stone") && piece.color()==0xff22;
        assert Arrays.equals(piece.coords(),new byte[]{1,2,3,8,2,3,8,2,10,1,2,10,1,9,3,8,9,3,8,9,10,1,9,10});
        assert ProjectionData.build(sample,100,1,2).isEmpty();
        var plan=Plan.sample(-8,-8,-8,16,16,16,1,"stone=1",id->{});
        var pieces=ProjectionData.build(plan,0,0,0);
        assert pieces.size()==ProjectionData.MAX;
        double previous=-1;
        for(var p:pieces) {
            assert p.distance(0,0,0)>=previous;
            previous=p.distance(0,0,0);
        }
        assert ProjectionData.CHUNK*(12+1+2+192+4+24)<32768;
        BridgeTest.rejects(()->new ProjectionData.Piece(0,0,0,3,"minecraft:stone",0,new byte[24]));
        System.out.println("Projection extraction, tint, ordering and distance cap OK");
    }
}
