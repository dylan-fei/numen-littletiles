package bridge;

import com.dwinovo.numen.api.agent.llm.ToolOutcome;
import com.dwinovo.numen.api.agent.tool.*;
import com.dwinovo.numen.api.mcp.server.*;
import com.dwinovo.numen.mcp.server.*;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.awt.image.BufferedImage;
import java.io.*;
import java.lang.reflect.Proxy;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import javax.imageio.ImageIO;

/** Real Numen tool dispatch envelope and ExternalHost image output. No client GL context needed. */
final class CameraToolTest {
    private static final String NAME="LittleTilesCamera";
    private static final String ARGS="{\"companion\":\"test\",\"x\":1.25,\"y\":80.5,\"z\":-4.5,\"roll\":12.5}";
    private static final String AI="com.dwinovo.numen.api.agent.";
    private final UUID id=UUID.randomUUID();
    private final Map<String,Object> cache=new HashMap<>();
    private final AtomicInteger captures=new AtomicInteger();
    private final AtomicReference<AtomicBoolean> cancelled=new AtomicReference<>();
    private final CompletableFuture<CameraTool.Shot> pending=new CompletableFuture<>();
    private boolean rejectStorage;

    public static void main(String[] args) throws Exception {run();}
    static void run() throws Exception {
        try {new CameraToolTest().check();}
        finally {ToolRegistry.remove(NAME);}
    }

    private static byte[] fixture() throws IOException {
        var image=new BufferedImage(160,90,BufferedImage.TYPE_INT_RGB);
        for(int y=0;y<90;y++)for(int x=0;x<160;x++)image.setRGB(x,y,x<80?0xff2200:0x0044ff);
        var bytes=new ByteArrayOutputStream();
        if(!ImageIO.write(image,"jpeg",bytes))throw new IOException("No JPEG writer");
        return bytes.toByteArray();
    }
    private static Object field(Object obj,String name) throws ReflectiveOperationException {
        return obj.getClass().getMethod(name).invoke(obj);
    }
    private CompletableFuture<?> keep(Object picture) throws ReflectiveOperationException {
        if(rejectStorage)return CompletableFuture.failedFuture(new IllegalStateException("picture storage unavailable"));
        var gate=Class.forName(AI+"llm.PictureGate");
        var admission=gate.getMethod("admit",picture.getClass()).invoke(null,picture);
        var kept=field(admission,"picture");
        var key=UUID.randomUUID().toString();
        cache.put(key,kept);
        var ref=Class.forName(AI+"llm.PictureRef").getConstructor(String.class,String.class)
            .newInstance(key,field(kept,"mediaType"));
        return CompletableFuture.completedFuture(Class.forName(AI+"llm.KeptPicture")
            .getConstructor(ref.getClass(),String.class).newInstance(ref,field(admission,"note")));
    }
    private ToolAnchor anchor() {
        return (ToolAnchor)Proxy.newProxyInstance(ToolAnchor.class.getClassLoader(),new Class<?>[]{ToolAnchor.class},
            (proxy,method,args)->switch(method.getName()){
                case "entityUuid" -> id;
                case "keepPicture" -> keep(args[0]);
                default -> throw new AssertionError(method);
            });
    }
    private Object pictures() throws ReflectiveOperationException {
        Class<?> type=Class.forName(AI+"llm.Pictures");
        return Proxy.newProxyInstance(type.getClassLoader(),new Class<?>[]{type},(p,m,args)->cache.get(args[0]));
    }
    private ExternalHost host() throws Exception {
        var hands=(ExternalHands)Proxy.newProxyInstance(ExternalHands.class.getClassLoader(),new Class<?>[]{ExternalHands.class},
            (proxy,method,args)->switch(method.getName()){
                case "onMainThread" -> false;
                case "companions" -> CompletableFuture.completedFuture(List.of(new ExternalHands.Companion(id,"test")));
                case "tools" -> CompletableFuture.completedFuture(ToolRegistry.all());
                case "runtimeState","takeEvents" -> CompletableFuture.completedFuture("");
                case "pictures" -> {
                    assert id.equals(args[0]);
                    yield CompletableFuture.completedFuture(pictures());
                }
                case "invoke" -> {
                    assert id.equals(args[0]);
                    var reply=new CompletableFuture<String>();
                    ToolRegistry.get((String)args[1]).invoke(new ToolCall("test",NAME,(String)args[2],anchor(),reply::complete));
                    yield reply;
                }
                default -> throw new AssertionError(method);
            });
        var ctor=ExternalHost.class.getDeclaredConstructor(ExternalHands.class,McpChannels.class,String.class);
        ctor.setAccessible(true);
        return ctor.newInstance(hands,null,"test");
    }
    private void check() throws Exception {
        var bytes=fixture();
        CameraTool.register((companion,args,flag)->{
            assert companion.equals(id);
            assert !args.has("companion");
            captures.incrementAndGet();
            cancelled.set(flag);
            if(!args.has("x"))return pending;
            if(args.get("x").getAsDouble()<0)return CompletableFuture.failedFuture(new IllegalArgumentException("unloaded"));
            assert args.get("x").getAsDouble()==1.25 && args.get("roll").getAsDouble()==12.5;
            return CompletableFuture.completedFuture(new CameraTool.Shot(bytes,"camera test"));
        });
        var token=new McpToken("test","test",UUID.randomUUID(),McpToken.Role.BRAIN,McpToken.Scope.of(Set.of(id)),"test",0,0);
        var host=host();
        var listed=host.tools(token).stream().filter(t->t.name().equals(NAME)).findFirst().orElseThrow();
        var schema=JsonParser.parseString(listed.inputSchemaJson()).getAsJsonObject();
        assert schema.getAsJsonArray("required").size()==4;
        for(String key:List.of("companion","x","y","z","yaw","pitch","roll","targetX","targetY","targetZ","fov","width","height","chunks"))
            assert schema.getAsJsonObject("properties").has(key):key;
        var tool=ToolRegistry.get(NAME);
        assert tool.hints().readOnly();
        var reply=host.call(token,NAME,ARGS,5,McpHost.Progress.NONE);
        if(Arrays.stream(ToolAnchor.class.getMethods()).noneMatch(m->m.getName().equals("keepPicture"))) {
            assert reply.error() && reply.texts().getFirst().contains("0.1.6") && captures.get()==0;
            System.out.println("Camera: older Numen reports missing picture API before capture");
            return;
        }
        assert !reply.error() && reply.texts().getFirst().equals("camera test"):reply;
        var encode=Class.forName("com.dwinovo.numen.mcp.server.ServerMethods").getDeclaredMethod("encode",McpHost.Result.class);
        encode.setAccessible(true);
        var result=(JsonObject)encode.invoke(null,reply);
        var content=result.getAsJsonArray("content");
        assert !result.get("isError").getAsBoolean() && content.size()==reply.texts().size()+1;
        var image=content.get(content.size()-1).getAsJsonObject();
        assert image.get("type").getAsString().equals("image");
        assert image.get("mimeType").getAsString().equals("image/jpeg");
        byte[] jpeg=Base64.getDecoder().decode(image.get("data").getAsString());
        assert Arrays.equals(jpeg,bytes);
        var decoded=ImageIO.read(new ByteArrayInputStream(jpeg));
        assert decoded.getWidth()==160 && decoded.getHeight()==90;
        assert (decoded.getRGB(5,5)&0xff0000)>(decoded.getRGB(155,5)&0xff0000);
        rejectStorage=true;
        var refused=host.call(token,NAME,ARGS,5,McpHost.Progress.NONE);
        assert refused.error() && refused.texts().getFirst().contains("storage unavailable");
        var unloaded=host.call(token,NAME,ARGS.replace("1.25","-1"),5,McpHost.Progress.NONE);
        assert unloaded.error() && unloaded.texts().getFirst().contains("unloaded");
        var results=new ArrayList<String>();
        tool.invoke(new ToolCall("bad",NAME,"{",anchor(),results::add));
        assert results.size()==1 && ToolOutcome.failed(results.getFirst());
        results.clear();
        var call=new ToolCall("cancel",NAME,"{}",anchor(),results::add);
        tool.invoke(call);
        var abandon=ToolCall.class.getDeclaredMethod("abandon");
        abandon.setAccessible(true);
        abandon.invoke(call);
        pending.complete(new CameraTool.Shot(bytes,"late"));
        assert cancelled.get().get() && results.isEmpty() && cache.size()==1;
        System.out.println("Camera: Numen ExternalHost and MCP image content, scoped companion, storage failure and cancellation OK");
    }
}
