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
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.CompletableFuture;
import net.neoforged.fml.loading.FMLPaths;
import java.util.function.Consumer;

/** The first event uses only the safety and discovery preamble of the bundled skill. */
final class BuildingSkill {
    static final String NAME = "littletiles-building";
    static final String EVENT = "littletiles_building_skill";
    private final NumenApi api;
    private final String introduction;
    // ServerCall exposes a companion, not a transport session ID. Use the companion's
    // lifetime and its owner's current login, without retaining disconnected players.
    private record Receipt(int login, long sequence, String fingerprint) {}
    private final Map<Object,Receipt> receipts = new WeakHashMap<>();
    private final AtomicLong counter = new AtomicLong();

    BuildingSkill(NumenApi api, Path root) {
        this.api = api;
        var id = new EntryId("littletiles", NAME);
        Path dir = root.resolve("skills/littletiles/" + NAME);
        try {
            var item = new Shelf.Item(id, dir, Files.readString(dir.resolve("SKILL.md")));
            SkillInfo skill = SkillRegistry.read(new Library.Entry(id, NAME, item, true, Provenance.NONE));
            if (skill == null || !NAME.equals(skill.name()) || skill.content().isBlank())
                throw new IllegalStateException("Invalid LittleTiles skill");
            introduction = skill.content().strip().split("(?m)^## ", 2)[0].strip();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        api.bundleContent(root);
        // ApiSearch already appends the names of every group and function.
        api.guide("LittleTiles · Skill littletiles-building 按任务查示例。只查参数用 select:littletiles.design.curve 等精确名称。先预览，获准后再写入。");
        api.registerEventType(EVENT, false);
    }

    static String problem(Throwable cause) {
        while(cause instanceof java.util.concurrent.CompletionException && cause.getCause()!=null) cause=cause.getCause();
        return cause instanceof IllegalArgumentException ? cause.getMessage() : "Cannot load numen-littletiles.properties";
    }

    CompletableFuture<Limits> deliver(ServerCall call) {
        var player=call.her();
        var server=player.serverLevel().getServer();
        var owner=player.resolveOwnerPlayer();
        int login=owner==null ? -1 : owner.getId();
        long sequence=counter.incrementAndGet();
        var path=FMLPaths.CONFIGDIR.get().resolve("numen-littletiles.properties");
        var read=Workers.async(()->Studio.io(()->{
            var config=Limits.read(path);
            Workers.configure(config.workers);
            return config;
        }));
        read.whenCompleteAsync((limits,error)->{
            if(player.isRemoved() || Bridge.skill!=this || player.resolveOwnerPlayer()!=owner) return;
            String status=error==null?limits.describe(Bridge.availableGrids()):problem(error);
            deliver(player,login,sequence,status,text->
                api.emit(player,EVENT,Map.of("skill",NAME),text,false));
        },server);
        return read;
    }

    synchronized void deliver(Object companion,int login,long sequence,String status,Consumer<String> send) {
        Receipt previous=receipts.get(companion);
        if(previous!=null && previous.sequence>=sequence) return;
        // Worker availability fluctuates with load, even if every setting stays unchanged.
        String fingerprint=status.replaceFirst(" 当前线程预算=[0-9]+", "");
        if(previous==null || previous.login!=login)
            send.accept(status.isEmpty()?introduction:status+"\n"+introduction);
        else if(!previous.fingerprint.equals(fingerprint)) {
            // Keep grid maps together even when the capacity list contains spaces.
            String boundary=" (?=[^0-9 =,{}][^ =,{}]*=)";
            var fields=new java.util.LinkedHashSet<>(java.util.List.of(fingerprint.split(boundary)));
            fields.removeAll(java.util.List.of(previous.fingerprint.split(boundary)));
            String delta=String.join(" ",fields);
            send.accept(delta.isBlank()?status:delta);
        }
        receipts.put(companion,new Receipt(login,sequence,fingerprint));
    }
}
