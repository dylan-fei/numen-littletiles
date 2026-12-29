package bridge;

import java.nio.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CancellationException;

final class MeshMaterialsTest {
    static void run() throws Exception {
        var studio=new Studio(Files.createTempDirectory(Path.of("build"),"mesh-materials-"),
            UUID.randomUUID(),UUID.randomUUID(),"test");
        Path imports=Files.createDirectories(studio.root.resolve("imports"));
        var a=new RawMesh.V(3,4,5);
        var b=new RawMesh.V(5,4,5);
        var c=new RawMesh.V(3,7,5);
        var d=new RawMesh.V(7,4,8);
        var original=new RawMesh(List.of(
            new RawMesh.Tri(a,b,c,"minecraft:stone#ff8000","gate.arch"),
            new RawMesh.Tri(a,c,d,"minecraft:gold_block#336699","gate.roof")));
        RawExport.write(original,imports,()->false);
        var obj=MeshMaterials.read(studio,"original.obj",()->false);
        var glb=MeshMaterials.read(studio,"original.glb",()->false);
        for(var model:List.of(obj,glb)) {
            assert model.faces().size()==2 && model.colors().size()==2;
            assert new HashSet<>(model.colors().values()).equals(Set.of(0xff8000,0x336699)):model.colors();
            assert model.faces().get(0).a().equals(a) && model.faces().get(0).b().equals(b) &&
                model.faces().get(0).c().equals(c);
            assert model.faces().get(model.faces().size()-1).a().equals(a) && model.faces().get(model.faces().size()-1).c().equals(d);
            assert !model.faces().get(0).material().equals(model.faces().get(model.faces().size()-1).material());
            assert model.warnings().stream().anyMatch(s->s.startsWith("m0: "));
            assert model.warnings().stream().anyMatch(s->s.startsWith("m1: "));
        }
        assert glb.faces().get(0).node().contains(".");
        assert obj.warnings().stream().anyMatch(s->s.contains("material_0"));
        assert glb.warnings().stream().anyMatch(s->s.contains("minecraft:stone#ff8000"));
        assert !obj.faces().get(0).node().equals(obj.faces().get(obj.faces().size()-1).node());

        var positions=ByteBuffer.allocate(36).order(ByteOrder.LITTLE_ENDIAN);
        for(float v:new float[]{0,0,0,1,0,0,0,1,0}) positions.putFloat(v);
        String data=Base64.getEncoder().encodeToString(positions.array());
        String embedded="""
            {"asset":{"version":"2.0"},"buffers":[{"uri":"data:application/octet-stream;base64,%s","byteLength":36}],
            "bufferViews":[{"buffer":0,"byteLength":36}],
            "accessors":[{"bufferView":0,"componentType":5126,"count":3,"type":"VEC3"}],
            "images":[{"uri":"data:image/png;base64,AA=="}],
            "materials":[{"name":"glass","alphaMode":"BLEND","pbrMetallicRoughness":
                {"baseColorFactor":[0.2,0.4,0.6,0.5],"baseColorTexture":{"index":0}}}],
            "meshes":[{"primitives":[{"attributes":{"POSITION":0},"material":0}]}],
            "nodes":[{"translation":[1,2,3],"children":[1]},{"mesh":0,"scale":[2,1,1]}],
            "scenes":[{"nodes":[0]}],"scene":0}
            """.formatted(data);
        Files.writeString(imports.resolve("embedded.gltf"),embedded);
        var inline=MeshMaterials.read(studio,"embedded.gltf",()->false);
        assert inline.colors().get("m0")==0x7caacb:inline.colors();
        assert inline.faces().get(0).a().equals(new RawMesh.V(1,2,3));
        assert inline.faces().get(0).b().equals(new RawMesh.V(3,2,3));
        assert inline.faces().get(0).c().equals(new RawMesh.V(1,3,3));
        assert inline.faces().get(0).node().equals("node0.node1");
        assert inline.warnings().stream().anyMatch(s->s.contains("textures ignored"));
        assert inline.warnings().stream().anyMatch(s->s.contains("transparency ignored"));
        Files.writeString(imports.resolve("external-buffer.gltf"),
            embedded.replace("data:application/octet-stream;base64,"+data,"outside.bin"));
        try { MeshMaterials.read(studio,"external-buffer.gltf",()->false); throw new AssertionError("External buffer"); }
        catch(IllegalArgumentException expected) {}

        Files.writeString(imports.resolve("missing.obj"),"mtllib absent.mtl\nv 0 0 0\nv 1 0 0\nv 0 1 0\nusemtl gone\nf 1 2 3\n");
        var missing=MeshMaterials.read(studio,"missing.obj",()->false);
        assert missing.colors().get("m0")==0xc0c0c0;
        assert missing.warnings().stream().anyMatch(s->s.contains("absent.mtl"));
        assert missing.warnings().stream().anyMatch(s->s.contains("missing material gone"));
        Files.writeString(imports.resolve("textures.mtl"),"newmtl paint\nKd 0.2 0.4 0.6\nd 0.5\nmap_Kd https://example.invalid/image.png\n");
        Files.writeString(imports.resolve("textures.obj"),"mtllib textures.mtl\nv 0 0 0\nv 1 0 0\nv 0 1 0\nusemtl paint\nf 1 2 3\n");
        var texture=MeshMaterials.read(studio,"textures.obj",()->false);
        assert texture.colors().get("m0")==0x336699;
        assert texture.warnings().stream().anyMatch(s->s.contains("external texture references ignored"));
        assert texture.warnings().stream().anyMatch(s->s.contains("transparency ignored"));
        Files.writeString(imports.resolve("escape.obj"),"mtllib ../unsafe.mtl\nv 0 0 0\nv 1 0 0\nv 0 1 0\nf 1 2 3\n");
        try { MeshMaterials.read(studio,"escape.obj",()->false); throw new AssertionError("Unsafe MTL"); }
        catch(IllegalArgumentException expected) {}
        Files.writeString(imports.resolve("external.gltf"),"{\"asset\":{\"version\":\"2.0\"},\"images\":[{\"uri\":\"https://example.invalid/x.png\"}]}");
        try { MeshMaterials.read(studio,"external.gltf",()->false); throw new AssertionError("External image"); }
        catch(IllegalArgumentException expected) {}
        try { MeshMaterials.read(studio,"original.glb",()->true); throw new AssertionError("Cancellation"); }
        catch(CancellationException expected) {}
        System.out.println("OBJ/MTL and GLB multi-material colors, unified coordinates and external URI checks OK");
    }
}
