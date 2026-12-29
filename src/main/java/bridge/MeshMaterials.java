package bridge;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

/** Imported mesh triangles share one coordinate frame; materials use local m0, m1, ... keys. */
record MeshMaterials(List<RawMesh.Tri> faces,Map<String,Integer> colors,List<String> warnings) {
    static MeshMaterials read(Studio studio,String file,BooleanSupplier stop) throws IOException {
        return MeshIO.readMaterials(studio,file,stop);
    }
}
