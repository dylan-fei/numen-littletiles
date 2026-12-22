package bridge;

import java.nio.file.*;
import java.util.*;

final class ExportTest {
    static void run() throws Exception {
        Path base=Files.createTempDirectory(Path.of("build"),"export-");
        var s=new Studio(base,UUID.randomUUID(),UUID.randomUUID(),"test");
        var spec=new Plan.Spec(-23,80,100,2,1,1,16,"export");
        var a=Plan.solid(-23,80,100,16,"minecraft:stone");
        var b=Plan.solid(-22,80,100,16,"minecraft:gold_block");
        var d=s.save(spec,new Plan(List.of(a,b),8192,2)).get();
        var path=Path.of(Export.obj(s,d.id()));
        assert !path.isAbsolute();
        var lines=Files.readAllLines(base.resolve(path));
        assert lines.contains("mtllib model.mtl");
        assert lines.stream().filter(l->l.startsWith("usemtl ")).count()==2;
        assert lines.stream().filter(l->l.startsWith("v ")).count()==12;
        assert lines.stream().filter(l->l.startsWith("f ")).count()==10;
        assert lines.contains("v 0.0 0.0 0.0") && lines.contains("v 2.0 1.0 1.0");
        assert Math.abs(volume(lines)-2)<1e-6;
        assert Files.readString(d.dir().resolve("model.mtl")).contains("minecraft:gold_block");
        assert Export.obj(s,d.id()).equals(path.toString().replace('\\','/'));
        var colored=Plan.solid(-23,80,100,16,"minecraft:stone#ff0000");
        var tinted=s.save(spec,new Plan(List.of(colored),4096,1)).get();
        Export.obj(s,tinted.id());
        assert Files.readString(tinted.dir().resolve("model.mtl")).contains("Kd 1.0 0.0 0.0");
        for(Roof r:List.of(new Roof(0,16,16,0),new Roof(16,0,0,16),new Roof(0,0,16,16),new Roof(16,16,0,0))) {
            var cell=Plan.cell(-23,80,100,16,Map.of("minecraft:stone",List.of(r.box(16))));
            var slope=s.save(spec,new Plan(List.of(cell),cell.voxels(),1)).get();
            var obj=base.resolve(Export.obj(s,slope.id()));
            assert Math.abs(volume(Files.readAllLines(obj))-.5)<1e-6;
        }
        System.out.println("OBJ/MTL export, face culling, local coordinates, winding and native slopes OK");
    }

    private static double volume(List<String> lines) {
        List<double[]> points=new ArrayList<>();
        double sum=0;
        for(String line:lines) {
            if(line.startsWith("v ")) points.add(Arrays.stream(line.substring(2).split(" ")).mapToDouble(Double::parseDouble).toArray());
            if(line.startsWith("f ")) {
                int[] ids=Arrays.stream(line.substring(2).split(" ")).mapToInt(Integer::parseInt).toArray();
                for(int i=2;i<ids.length;i++) {
                    double[] a=points.get(ids[0]-1), b=points.get(ids[i-1]-1), c=points.get(ids[i]-1);
                    sum+=a[0]*(b[1]*c[2]-b[2]*c[1])+a[1]*(b[2]*c[0]-b[0]*c[2])+a[2]*(b[0]*c[1]-b[1]*c[0]);
                }
            }
        }
        return sum/6;
    }
}
