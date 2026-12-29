package bridge;

import com.dwinovo.numen.api.agent.llm.ToolOutcome;
import com.dwinovo.numen.api.agent.tool.*;
import com.google.gson.JsonObject;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicBoolean;

/** Numen's native picture channel. No screenshot files or base64 text in agent messages. */
final class CameraTool implements NumenTool {
    private static final String NAME="LittleTilesCamera";
    private static final Images IMAGES=Images.detect();
    private final Capture backend;

    record Shot(byte[] jpeg,String text) {}
    @FunctionalInterface
    interface Capture {
        CompletableFuture<Shot> capture(UUID companion,JsonObject args,AtomicBoolean cancelled);
    }

    private CameraTool(Capture backend) { this.backend=backend; }
    static void register(Capture backend) { ToolRegistry.register(new CameraTool(backend)); }

    public String name() {return NAME;}
    public String description() {
        return "Photograph the loaded Minecraft world from XYZ. Use yaw/pitch or all three target coordinates. Max 2073600 pixels. See littletiles-building camera.md.";
    }
    public ToolHints hints() {return ToolHints.reads("LittleTiles world camera");}
    // The interface gained this method in 0.1.6.
    public boolean returnsPictures() {return true;}
    public Map<String,Object> parameterSchema() {
        var schema=Schema.object();
        for(String axis:List.of("x","y","z"))schema.number(axis,"World blocks",-30000000,30000000);
        for(String axis:List.of("targetX","targetY","targetZ"))
            schema.optionalNumber(axis,"Target blocks",-30000000,30000000);
        return schema.optionalNumber("yaw","Degrees, 0 = south",-Double.MAX_VALUE,Double.MAX_VALUE)
            .optionalNumber("pitch","Degrees, positive down",-90,90)
            .optionalNumber("roll","Degrees",-Double.MAX_VALUE,Double.MAX_VALUE)
            .optionalNumber("fov","Vertical degrees, default 70",20,120)
            .optionalInteger("width","Pixels, default 960",160,1920)
            .optionalInteger("height","Pixels, default 540",90,1920)
            .optionalInteger("chunks","Radius in chunks, defaults to configuration",1,32)
            .build();
    }

    public void invoke(ToolCall call) {
        if(IMAGES==null) {
            call.complete(ToolOutcome.failure("World photos require Numen 0.1.6 or later with MCP picture support."));
            return;
        }
        var cancelled=new AtomicBoolean();
        call.onAbandon(()->cancelled.set(true));
        try {
            backend.capture(call.ctx().entityUuid(),call.args(),cancelled)
                .thenCompose(shot->{
                    if(cancelled.get())return CompletableFuture.<String>completedFuture(null);
                    if(shot==null||shot.jpeg()==null||shot.jpeg().length==0)
                        throw new IllegalStateException("The camera returned an empty frame");
                    return IMAGES.deliver(call.ctx(),shot);
                }).whenComplete((outcome,error)->{
                    if(!cancelled.get())call.complete(error==null?outcome:failure(error));
                });
        } catch(RuntimeException error) {
            if(!cancelled.get())call.complete(failure(error));
        }
    }

    private static String failure(Throwable error) {
        while((error instanceof CompletionException || error instanceof InvocationTargetException)
            && error.getCause()!=null) error=error.getCause();
        String text=error.getMessage();
        return ToolOutcome.failure("World camera failed: "+
            (text==null||text.isBlank()?error.getClass().getSimpleName():text));
    }

    // 0.1.5 lacks all three entry points. Resolve against Numen's own loader just once,
    // without referencing newer-only types from bytecode loaded by older clients.
    private record Images(Constructor<?> picture,Method keep,Method success) {
        static Images detect() {
            try {
                Class<?> type=Class.forName("com.dwinovo.numen.api.agent.provider.Picture",false,ToolAnchor.class.getClassLoader());
                return new Images(type.getConstructor(String.class,byte[].class),
                    ToolAnchor.class.getMethod("keepPicture",type),
                    ToolOutcome.class.getMethod("success",String.class,List.class));
            } catch(ReflectiveOperationException | LinkageError unsupported) {return null;}
        }

        CompletableFuture<String> deliver(ToolAnchor anchor,Shot shot) {
            try {
                Object frame=picture.newInstance("image/jpeg",shot.jpeg());
                var store=(CompletableFuture<?>)keep.invoke(anchor,frame);
                return store.thenApply(kept->{
                    if(kept==null)throw new IllegalStateException("Numen did not store the picture");
                    try {return (String)success.invoke(null,shot.text(),List.of(kept));}
                    catch(ReflectiveOperationException e) {throw new CompletionException(e);}
                });
            } catch(ReflectiveOperationException e) {return CompletableFuture.failedFuture(e);}
        }
    }
}
