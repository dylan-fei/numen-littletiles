package bridge;

import com.dwinovo.numen.api.NumenApi;
import com.dwinovo.numen.api.agent.skill.SkillInfo;
import com.dwinovo.numen.api.agent.skill.SkillRegistry;
import com.dwinovo.numen.api.library.*;
import com.dwinovo.numen.api.sdk.ServerCall;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.neoforged.fml.loading.FMLPaths;
import java.util.function.Consumer;

/** Share one bundled document between the skill library, API guide and Lua receipts. */
final class BuildingSkill {
    static final String NAME = "littletiles-building";
    static final String EVENT = "littletiles_building_skill";
    private final NumenApi api;
    private final String body;
    private record Program(UUID companion, String id) {}
    private final LinkedHashSet<Program> sent = new LinkedHashSet<>();

    BuildingSkill(NumenApi api, Path root) {
        this.api = api;
        var id = new EntryId("littletiles", NAME);
        Path dir = root.resolve("skills/littletiles/" + NAME);
        try {
            var item = new Shelf.Item(id, dir, Files.readString(dir.resolve("SKILL.md")));
            SkillInfo skill = SkillRegistry.read(new Library.Entry(id, NAME, item, true, Provenance.NONE));
            if (skill == null || !NAME.equals(skill.name()) || skill.content().isBlank())
                throw new IllegalStateException("Invalid LittleTiles skill");
            body = skill.content().strip();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        api.bundleContent(root);
        api.guide(body);
        api.registerEventType(EVENT, false);
    }

    static String problem(Throwable cause) {
        while(cause instanceof java.util.concurrent.CompletionException && cause.getCause()!=null) cause=cause.getCause();
        return cause instanceof IllegalArgumentException ? cause.getMessage() : "Cannot load numen-littletiles.properties";
    }

    CompletableFuture<Limits> deliver(ServerCall call) {
        var player=call.her();
        var server=player.serverLevel().getServer();
        var path=FMLPaths.CONFIGDIR.get().resolve("numen-littletiles.properties");
        var read=Workers.async(()->Studio.io(()->{
            var config=Limits.read(path);
            Workers.configure(config.workers);
            return config;
        }));
        read.whenCompleteAsync((limits,error)->{
            if(player.isRemoved() || Bridge.skill!=this) return;
            String status=error==null?limits.describe(Bridge.availableGrids()):problem(error);
            deliver(call.companion(),call.callId(),text->
                api.emit(player,EVENT,java.util.Map.of("skill",NAME),status+"\n"+text,false));
        },server);
        return read;
    }

    // Numen 0.1.5 numbers SDK calls as programId#sequence.
    synchronized void deliver(UUID companion, String callId, Consumer<String> send) {
        var key = new Program(companion, callId.replaceFirst("#[0-9]+$", ""));
        if (sent.contains(key)) return;
        send.accept(body);
        sent.add(key);
        if (sent.size() > 256) sent.removeFirst();
    }
}
