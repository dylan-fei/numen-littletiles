package bridge;

import com.google.gson.JsonParser;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.List;
import java.util.concurrent.CancellationException;

/** Verify the binary format, hierarchy, transformed coordinates and mapped colors. */
final class RawExportTest {
    static void run() throws Exception {
        var a=new RawMesh.V(3,4,5);
        var b=new RawMesh.V(5,4,5);
        var c=new RawMesh.V(3,7,5);
        var faces=List.of(new RawMesh.Tri(a,b,c,"minecraft:stone#ff8000","gate.arch"),
            new RawMesh.Tri(a,c,b,"minecraft:gold_block#336699","gate.roof"));
        var mesh=new RawMesh(faces);
        Path dir=Files.createTempDirectory(Path.of("build"),"raw-export-");
        RawExport.write(mesh,dir,()->false);
        byte[] bytes=Files.readAllBytes(dir.resolve("original.glb"));
        var in=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        assert in.getInt()==0x46546c67 && in.getInt()==2 && in.getInt()==bytes.length;
        int jsonBytes=in.getInt(); assert jsonBytes%4==0 && in.getInt()==0x4e4f534a;
        byte[] json=new byte[jsonBytes]; in.get(json);
        var root=JsonParser.parseString(new String(json,StandardCharsets.UTF_8)).getAsJsonObject();
        int binarySize=in.getInt(); assert in.getInt()==0x004e4942 && binarySize==in.remaining();
        assert root.getAsJsonArray("nodes").size()==3;
        assert root.getAsJsonArray("nodes").get(0).getAsJsonObject().get("name").getAsString().equals("gate");
        assert root.getAsJsonArray("nodes").get(0).getAsJsonObject().getAsJsonArray("children").size()==2;
        assert root.getAsJsonArray("meshes").size()==2 && root.getAsJsonArray("materials").size()==2;
        var material=root.getAsJsonArray("materials").get(0).getAsJsonObject();
        assert material.get("name").getAsString().equals("minecraft:stone#ff8000") && material.get("doubleSided").getAsBoolean();
        var pbr=material.getAsJsonObject("pbrMetallicRoughness");
        assert pbr.get("metallicFactor").getAsFloat()==0;
        float green=pbr.getAsJsonArray("baseColorFactor").get(1).getAsFloat();
        assert green>0.215f && green<0.217f:green;
        var accessor=root.getAsJsonArray("accessors").get(0).getAsJsonObject();
        assert accessor.get("count").getAsInt()==3 && accessor.getAsJsonArray("min").get(0).getAsInt()==3;
        assert accessor.getAsJsonArray("max").get(1).getAsInt()==7;
        assert in.getFloat()==3 && in.getFloat()==4 && in.getFloat()==5;
        assert in.getFloat()==0 && in.getFloat()==0 && in.getFloat()==1;
        String obj=Files.readString(dir.resolve("original.obj"));
        String mtl=Files.readString(dir.resolve("original.mtl"));
        assert obj.contains("g gate.arch") && obj.contains("v 3.0 4.0 5.0") && obj.contains("vn 0.0 0.0 1.0");
        assert obj.contains("f 1//1 2//1 3//1") && obj.contains("usemtl material_1");
        assert mtl.contains("# minecraft:stone#ff8000") && mtl.contains("newmtl material_1");
        try { RawExport.write(mesh,Files.createTempDirectory(Path.of("build"),"raw-cancel-"),()->true); throw new AssertionError("Expected cancellation"); }
        catch(CancellationException expected) { }
        System.out.println("Raw GLB and OBJ hierarchy, color, normals and cancellation OK");
    }
}
