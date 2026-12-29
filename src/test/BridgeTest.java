package bridge;
import java.util.*;
import com.dwinovo.numen.api.sdk.*;
import com.dwinovo.numen.api.NumenPlugins;
import com.dwinovo.numen.api.plugin.*;
import com.dwinovo.numen.api.store.*;

public class BridgeTest {
    static Plan sample(int grid, String rules) {
        return Plan.sample(-3,70,4,1,1,1,grid,rules,id -> {});
    }
    static void rejects(Runnable f) {
        try { f.run(); throw new AssertionError("Expected rejection"); }
        catch (IllegalArgumentException expected) {}
    }
    public static void main(String[] args) throws Exception {
        for (int g : new int[]{2,4,8,16,32,64}) {
            Plan p = sample(g,"gold_block=y>0;glass=1");
            assert p.boxes()==2 && p.voxels()==g*g*g;
            assert p.cells().getFirst().commandLength()==p.cells().getFirst().command().length();
            assert p.cells().getFirst().command().contains("[I;0,0,"+g/2+",0,"+g+","+g+","+g+"]");
        }
        assert sample(16,"stone=r<0").cells().isEmpty();
        var sphere = sample(16,"gold_block=r<0.2;glass=r<0.48");
        assert sphere.cells().getFirst().commandLength()==sphere.cells().getFirst().command().length();
        // Verify CSG, axis/abs, coarse @grid, and transform classify equivalence
        assert Plan.sample(0,0,0,3,3,3,8,"stone=box(2.5,2.5,2.5) && !cylinder(0.6,3)",id->{}).voxels()
            == Plan.sample(0,0,0,3,3,3,8,"stone=abs(x)<=1.25 && abs(y)<=1.25 && abs(z)<=1.25 && !(sqrt(x^2+z^2)<=0.6 && abs(y)<=1.5)",id->{}).voxels();
        assert Plan.sample(0,0,0,3,1,1,1,"stone=abs(x)<=0",id->{}).voxels()==1;
        assert Plan.sample(0,0,0,3,1,1,1,"stone=abs(x)>0",id->{}).voxels()==2;
        assert Plan.sample(0,0,0,3,3,3,16,"stone@4=sphere(1.2);glass@8=box(2.5,2.5,2.5)",id->{}).voxels()
            == Plan.sample(0,0,0,3,3,3,8,"stone@4=sphere(1.2);glass=box(2.5,2.5,2.5)",id->{}).voxels() * 8L;
        String command = sphere.cells().getFirst().command();
        assert command.startsWith("setblock -3 70 4 littletiles:tiles{") && command.endsWith(" keep");
        var tag = net.minecraft.nbt.TagParser.parseTag(command.substring(command.indexOf('{'),command.lastIndexOf('}')+1));
        assert tag.getInt("grid")==16;
        var tiles = tag.getCompound("content").getCompound("tiles");
        assert tiles.getAllKeys().equals(Set.of("minecraft:gold_block","minecraft:glass"));
        int total = 0;
        for (String key : tiles.getAllKeys()) {
            var list = tiles.getList(key,11);
            assert Arrays.equals(list.getIntArray(0), new int[]{-1});
            for (int i=1; i<list.size(); i++) {
                int[] data = list.getIntArray(i);
                assert data.length == 7;
                var box = team.creative.littletiles.common.math.box.LittleBox.createExtended(data);
                total += (box.maxX-box.minX)*(box.maxY-box.minY)*(box.maxZ-box.minZ);
            }
        }
        assert total == sphere.voxels() && total == 1904;
        System.out.println(sphere.voxels()+" sphere samples, "+sphere.boxes()+" cuboids");
        assert sphere.voxels()==sample(16,"stone=x^2+y^2+z^2<0.48^2").voxels();
        assert Plan.sample(0,0,0,2,1,1,8,"stone=x<0",id->{}).cells().size()==1;
        assert Expression.compile("-2^2+2^3^2").at(0,0,0)==508;
        assert Expression.compile("x>0 && sqrt(x)>0 || sin(pi/2)==1").at(-1,0,0)==1;
        for (String s : List.of("stone=1/0","stone=x+","stone=unknown()","stone} keep=1","stone=1;","stone="+"-".repeat(200)+"1"))
            rejects(()->sample(8,s));
        rejects(()->sample(65,"stone=1"));
        rejects(()->sample(64,"stone=floor(x*64+y*64+z*64)%2"));
        Random random = new Random(27);
        for (int n=0; n<100; n++) {
            String[] a = new String[512], out = new String[512];
            for (int i=0;i<a.length;i++) a[i]=new String[]{null,"a","b"}[random.nextInt(3)];
            Plan.merge(a.clone(),8).forEach((id,boxes)->{
                for (var b:boxes) for(int y=b.y();y<b.v();y++) for(int z=b.z();z<b.w();z++)
                    for(int x=b.x();x<b.u();x++) {
                        int i=(y*8+z)*8+x;
                        assert out[i]==null;
                        out[i]=id;
                    }
            });
            assert Arrays.equals(a,out);
        }
        var switches = new PluginSwitches(new JsonDoc(java.nio.file.Path.of("build/test-switches.json"),
            JsonDoc.Format.of(1), Io.direct(e -> { throw new AssertionError(e); })));
        NumenPlugins.useRoster(new PluginRoster(() -> switches, id -> PluginRoster.Meta.NONE));
        var skill = Bridge.register(java.nio.file.Path.of("src/main/resources/numen"));
        String scene=ApiSearch.search("select:littletiles.scene",5,null);
        for(String name:List.of("find","revise","audit","patch","camera","project","history","diff","update","undo","redo","import_mesh","export_obj"))
            assert scene.contains("field "+name+" fun"):scene;
        var functions=ApiRegistry.functions().stream().filter(f -> f.fullName().startsWith("littletiles.formula.")).toList();
        assert functions.size()==4;
        String docs = ApiSearch.search("select:littletiles.formula",5,null);
        assert docs.contains("field build fun") && docs.contains("field preview fun") && docs.contains("field grids fun");
        String guide = ApiSearch.search("select:littletiles",5,null);
        List<String> messages = new ArrayList<>();
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        var settings=Limits.DEFAULT.settings(List.of(8,16,32));
        skill.deliver(a,1,1,settings,true,messages::add);
        skill.deliver(a,1,2,settings,false,messages::add);
        assert messages.size()==1;
        skill.deliver(b,1,3,settings,true,messages::add);
        skill.deliver(a,1,4,settings,false,messages::add);
        assert messages.size()==2 && messages.getFirst().equals(messages.getLast());
        DeliveryTest.run();
        String body = DisclosureTest.run(messages.getFirst(),guide);
        assert body.contains("f.preview");
        var parts = java.util.regex.Pattern.compile("\"([^\"]+)\"").matcher(body);
        StringBuilder example = new StringBuilder();
        while (parts.find()) example.append(parts.group(1));
        var pavilion = Plan.sample(0,80,0,3,3,3,16,example.toString(),id -> {});
        assert pavilion.cells().size()==22;
        assert pavilion.cells().stream().filter(c -> c.y()==81).allMatch(c -> c.x()!=1 && c.z()!=1);
        assert com.dwinovo.numen.api.agent.inbox.EventTypes.isRegistered(BuildingSkill.EVENT);
        assert com.dwinovo.numen.api.library.Shipped.bundles().stream()
            .anyMatch(v -> v.source().equals("littletiles") && java.nio.file.Files.isRegularFile(
                v.root().resolve("skills/littletiles/littletiles-building/SKILL.md")));
        System.out.println("Skill delivered once per session and companion. Pavilion boxes: "+pavilion.boxes());
        assert ApiSearch.search("select:littletiles.formula.build",5,null).contains("littletiles.formula.build");
        assert sample(32,"gold_block=abs(y)<0.035 && abs(sqrt(x^2+z^2)-0.33)<0.1;warped_planks=(sqrt(x^2+z^2)-0.33)^2+y^2<0.1^2").boxes()>0;
        functions.forEach(f->System.out.println(ApiDocs.usage(f)));
        StudioTest.run();
        RepairTest.run();
        SlopeTest.run();
        TemplateTest.run();
        FocusTest.run();
        SchedulingTest.run();
        CurvesTest.run();
        DeepEditTest.run();
        MeshTest.run();
        MeshMaterialsTest.run();
        ProjectionTest.run();
        TintTest.run();
        ExportTest.run();
        RawExportTest.run();
        ModelTest.run();
        PaletteTest.run();
        StudioWorkflowTest.run();
        CameraSpecTest.run();
        CameraToolTest.run();
        RegionTest.run();
        QualityTest.run();
        JournalTest.run();
        DeltaTest.run();
        NativePathsTest.run();
        NativeExamplesTest.run();
        ProjectTest.run();
    }
}
