package bridge;

import com.dwinovo.numen.api.agent.skill.SkillRegistry;
import com.dwinovo.numen.api.home.Home;
import com.dwinovo.numen.api.library.*;
import com.dwinovo.numen.api.sdk.ApiSearch;
import com.dwinovo.numen.api.store.Io;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Pattern;

final class DisclosureTest {
    static String run(String intro,String guide) throws Exception {
        // An unmounted skill must not be the only source of safety or usage guidance.
        assert intro.startsWith("# LittleTiles") && intro.contains("workspace.commit") && intro.contains("获准");
        assert intro.contains("select:littletiles.workspace.stage") && intro.contains("formula.limits()");
        assert intro.length()<260 && !intro.contains("```") && !intro.contains("paths.md"):intro;
        assert guide.contains(BuildingSkill.NAME) && !guide.contains("```") && !guide.contains("paths.md");
        assert !guide.contains(intro) && guide.length()<1400:guide;

        var root=Files.createTempDirectory(Path.of("build"),"disclosure-");
        var home=new Home(root,Io.direct(e->{throw new AssertionError(e);}));
        var hub=LibraryHub.local(home,Switches.inMemory(),Shipped.bundles(),Set.of("skills"));
        var id=new EntryId("littletiles",BuildingSkill.NAME);
        var skills=SkillRegistry.of(hub.library(SkillRegistry.KIND),()->List.of(id));
        var index=skills.get(BuildingSkill.NAME).orElseThrow().content().strip();
        assert index.startsWith(intro) && index.length()<1000 && !index.contains("```"):index;
        var pages=new HashMap<String,String>();
        var links=Pattern.compile("(?m)^- `([a-z]+\\.md)`").matcher(index);
        while(links.find()) {
            String path=links.group(1);
            String page=skills.readSupportFile(BuildingSkill.NAME,path);
            assert page.startsWith("# ") && page.length()<1000:path;
            assert !pages.containsKey(path);
            pages.put(path,page);
        }
        assert pages.size()==12:pages.keySet();
        assert pages.get("camera.md").contains("LittleTilesCamera");
        assert pages.get("model.md").contains("convert(") && pages.get("material.md").contains("match(");
        assert pages.get("paths.md").contains("design.catenary") && !pages.get("paths.md").contains("import_mesh");
        assert pages.get("build.md").contains("获准") && pages.get("build.md").contains("scene.update");

        // Check each registered Lua signature remains independently discoverable.
        int count=0;
        for(String group:List.of("formula","design","builder","workspace","scene","project","material","model")) {
            String prefix="littletiles."+group;
            String docs=ApiSearch.search("select:"+prefix,5,null);
            var fields=Pattern.compile("(?m)^---@field (\\w+) fun\\(").matcher(docs);
            while(fields.find()) {
                String name=fields.group(1);
                String detail=ApiSearch.search("select:"+prefix+"."+name,1,null);
                assert !detail.contains("No match") && detail.contains(name+"("):detail;
                assert !detail.contains("---@class "+prefix+"\n") && !detail.contains("paths.md"):detail;
                count++;
            }
        }
        assert count==77:count;
        String stage=ApiSearch.search("select:littletiles.workspace.stage",1,null);
        assert stage.contains("field blocked integer") && stage.contains("-1 if unchecked") && stage.contains("field placed integer");
        assert stage.length()<1100:stage;
        System.out.println("Disclosure: "+count+" exact lookups, "+pages.size()+" pages. Characters: intro="
            +intro.length()+" index="+index.length()+" namespace="+guide.length()+" stage="+stage.length());
        return pages.get("formula.md");
    }
}
