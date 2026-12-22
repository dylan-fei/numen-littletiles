package bridge;

import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CancellationException;

final class MeshTest {
    private static Models.Design load(Studio s,String file) throws Exception {
        return MeshIO.read(s,file,-3,75,8,2,8,"stone",()->false);
    }
    private static void reject(Studio s,String file) throws Exception {
        try { load(s,file); throw new AssertionError("Accepted "+file); }
        catch(IllegalArgumentException expected) {}
    }
    static void run() throws Exception {
        Path base=Files.createTempDirectory(Path.of("build"),"mesh-");
        var studio=new Studio(base,UUID.randomUUID(),UUID.randomUUID(),"test");
        var dir=Files.createDirectories(studio.root.resolve("imports"));
        String obj="v 0 0 0\nv 2 0 0\nv 0 1 0\nf -3/1 -2/2 -1/3\n";
        Files.writeString(dir.resolve("a.obj"),obj);
        var expected=load(studio,"a.obj");
        assert expected.spec().sx()==2 && expected.spec().sy()==1 && expected.spec().sz()==1;
        assert expected.plan().cells().size()==2 && expected.plan().voxels()>=64 && expected.plan().voxels()<128;
        for(var cell:expected.plan().cells()) {
            assert cell.y()==75 && cell.z()==8 && cell.x()>=-3 && cell.x()<=-2;
            assert cell.parts().get("minecraft:stone").stream().allMatch(b->b.z()==0 && b.w()==1);
        }
        Files.writeString(dir.resolve("flat.obj"),"v 0 0 0\nv 1 0 0\nv 1 1 0\nv 0 1 0\nf 1 2 3 4");
        var plane=load(studio,"flat.obj").plan();
        assert plane.voxels()==256 && plane.boxes()==4;
        Files.writeString(dir.resolve("slope.obj"),"v 0 0 0\nv 1 1 0\nv 1 1 1\nv 0 0 1\nf 1 2 3 4");
        var slope=load(studio,"slope.obj").plan();
        // Blender's Z-up / Y-up conversion can shift the endpoints by a few float ulps.
        Files.writeString(dir.resolve("noisy.obj"),
            "v 0 0 0\nv 1 1 -7.55e-8\nv 1 1.000000119 0.99999994\nv 0 7.55e-8 1\nf 1 2 3 4");
        assert slope.equals(load(studio,"noisy.obj").plan());
        for(int extent:List.of(2,16,256,2048,32768)) {
            assert MeshIO.snap(1+Math.min(.0009,Math.ulp((float)extent)),extent)==1;
            assert MeshIO.snap(1.002,extent)==1.002;
        }
        assert MeshIO.snap(1.00001,16)==1.00001;
        // A closed triangle-box test includes both rows touching the diagonal at their corners.
        assert slope.voxels()==(16+15*2)*16;
        Files.writeString(dir.resolve("a.stl"),"solid triangle\nfacet normal 0 -1 0\nouter loop\nvertex 0 0 0\nvertex 2 0 0\nvertex 0 0 1\nendloop\nendfacet\nendsolid\n");
        assert expected.equals(load(studio,"a.stl"));
        var stl=ByteBuffer.allocate(134).order(ByteOrder.LITTLE_ENDIAN);
        stl.putInt(80,1).putFloat(108,2).putFloat(128,1);
        Files.write(dir.resolve("binary.stl"),stl.array());
        assert expected.equals(load(studio,"binary.stl"));
        var raw=ByteBuffer.allocate(56).order(ByteOrder.LITTLE_ENDIAN);
        raw.putFloat(16,1).putFloat(36,1).putShort(50,(short)1).putShort(52,(short)2);
        String json="""
            {"asset":{"version":"2.0"},"buffers":[{"byteLength":56}],
            "bufferViews":[{"buffer":0,"byteLength":48,"byteStride":16},{"buffer":0,"byteOffset":48,"byteLength":6}],
            "accessors":[{"bufferView":0,"componentType":5126,"count":3,"type":"VEC3"},
                         {"bufferView":1,"componentType":5123,"count":3,"type":"SCALAR"}],
            "meshes":[{"primitives":[{"attributes":{"POSITION":0},"indices":1}]}],
            "nodes":[{"translation":[1,2,3],"children":[1]},{"mesh":0,"scale":[2,1,1]}],
            "scenes":[{"nodes":[0]}],"scene":0}
            """;
        String embedded=json.replace("{\"byteLength\":56","{\"uri\":\"data:application/octet-stream;base64,"+
            Base64.getEncoder().encodeToString(raw.array())+"\",\"byteLength\":56");
        Files.writeString(dir.resolve("a.gltf"),embedded);
        assert expected.equals(load(studio,"a.gltf"));
        var rotated=embedded.replace("\"scale\":[2,1,1]","\"scale\":[2,1,1],\"rotation\":[0.7071068286895752,0,0,0.7071068286895752]");
        Files.writeString(dir.resolve("rotated.gltf"),rotated);
        Files.writeString(dir.resolve("rotated.obj"),"v 0 0 0\nv 2 0 0\nv 0 0 1\nf 1 2 3");
        assert load(studio,"rotated.obj").equals(load(studio,"rotated.gltf"));
        byte[] text=(json+" ".repeat((4-json.length()%4)%4)).getBytes(StandardCharsets.UTF_8);
        var glb=ByteBuffer.allocate(28+text.length+56).order(ByteOrder.LITTLE_ENDIAN);
        glb.putInt(0x46546c67).putInt(2).putInt(glb.capacity()).putInt(text.length).putInt(0x4e4f534a).put(text)
            .putInt(56).putInt(0x004e4942).put(raw.array());
        Files.write(dir.resolve("a.glb"),glb.array());
        assert expected.equals(load(studio,"a.glb"));
        Files.writeString(dir.resolve("remote.gltf"),embedded.replace("data:application/octet-stream;base64,","external/"));
        reject(studio,"remote.gltf");
        Files.writeString(dir.resolve("broken.obj"),obj.replace("2 0 0","NaN 0 0"));
        reject(studio,"broken.obj");
        reject(studio,"../a.obj");
        Files.writeString(dir.resolve("invalid.gltf"),embedded.replace("\"count\":3","\"count\":99999999"));
        reject(studio,"invalid.gltf");
        try { MeshIO.read(studio,"a.obj",0,0,0,2,8,"glass",()->true); throw new AssertionError(); }
        catch(CancellationException expectedCancel) {}
        System.out.println("Mesh surfaces: OBJ, ASCII and binary STL, glTF and GLB agree.");
    }
}
