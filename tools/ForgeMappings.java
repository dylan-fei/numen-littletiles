import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.jar.*;
import net.minecraftforge.srgutils.IMappingFile;
import net.minecraftforge.fart.api.*;

/** Local development only. Map Forge runtime jars to Mojang names and reverse the mod at packaging. */
public class ForgeMappings {
    public static void main(String[] args) throws Exception {
        var srg=IMappingFile.load(new File(args[1]));
        var official=IMappingFile.load(new File(args[2]));
        var dependencies=Files.readAllLines(Path.of(args[3]));
        // Installer caches can contain identity entries for some class names.
        // SRG uses official class names even where the installer omits them.
        var names=official.reverse();
        var runtime=srg.rename(new net.minecraftforge.srgutils.IRenamer() {
            public String rename(IMappingFile.IClass c) {
                return names.getClass(c.getOriginal())==null?c.getMapped():names.remapClass(c.getOriginal());
            }
        });
        var mapping=runtime.reverse().chain(names);
        boolean production=switch(args[0]) {
            case "runtime" -> true;
            case "compile" -> false;
            default -> throw new IllegalArgumentException("Expected compile or runtime");
        };
        var builder=Renamer.builder().withJvmClasspath().threads(Math.min(8,Runtime.getRuntime().availableProcessors()))
            .add(Transformer.renamerFactory(production?mapping.reverse():mapping));
        if(production) for(String jar:dependencies) builder.lib(new File(jar));
        else combine(dependencies,Path.of(args[4]));
        try(var renamer=builder.build()) {
            renamer.run(new File(args[4]),new File(args[5]));
        }
    }

    // Patched Forge classes must take priority over the unpatched base game.
    private static void combine(List<String> jars,Path destination) throws IOException {
        var seen=new HashSet<String>();
        try(var out=new JarOutputStream(Files.newOutputStream(destination))) {
            for(String file:jars) try(var jar=new JarFile(file,false)) {
                for(var e:Collections.list(jar.entries())) {
                    var n=e.getName();
                    if(!n.endsWith(".class")||n.startsWith("META-INF/")||n.equals("module-info.class")||!seen.add(n)) continue;
                    out.putNextEntry(new JarEntry(n));
                    try(var in=jar.getInputStream(e)) { in.transferTo(out); }
                    out.closeEntry();
                }
            }
        }
    }
}
