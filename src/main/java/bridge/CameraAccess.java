package bridge;

import java.util.UUID;
import com.dwinovo.numen.api.entity.NumenPlayer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.core.BlockPos;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** The server authenticates the requesting companion. No pixels traverse this channel. */
final class CameraAccess {
    static void register(IEventBus bus) {
        bus.addListener(CameraAccess::network);
        if(FMLEnvironment.dist==Dist.CLIENT) CameraClient.register(bus);
    }
    private static void network(RegisterPayloadHandlersEvent event) {
        var registrar=event.registrar("1");
        registrar.playToServer(Request.TYPE,Request.CODEC,(request,context)->context.enqueueWork(()->{
            if(context.player() instanceof ServerPlayer owner) authorize(owner,request);
        }));
        registrar.playToClient(Reply.TYPE,Reply.CODEC,(reply,context)->context.enqueueWork(()->CameraClient.accept(reply)));
    }
    record Request(UUID token,UUID companion,double x,double y,double z,int chunks) implements CustomPacketPayload {
        static final Type<Request> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("numen_littletiles","camera_request"));
        static final StreamCodec<FriendlyByteBuf,Request> CODEC=StreamCodec.of((b,r)->{
            b.writeUUID(r.token);b.writeUUID(r.companion);b.writeDouble(r.x);b.writeDouble(r.y);b.writeDouble(r.z);b.writeVarInt(r.chunks);
        },b->new Request(b.readUUID(),b.readUUID(),b.readDouble(),b.readDouble(),b.readDouble(),b.readVarInt()));
        public Type<Request> type(){return TYPE;}
    }
    record Reply(UUID token,ResourceLocation dimension,int requested,int allowed,String error) implements CustomPacketPayload {
        static final Type<Reply> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("numen_littletiles","camera_reply"));
        static final StreamCodec<FriendlyByteBuf,Reply> CODEC=StreamCodec.of((b,r)->{
            b.writeUUID(r.token);b.writeResourceLocation(r.dimension);b.writeVarInt(r.requested);b.writeVarInt(r.allowed);b.writeUtf(r.error,240);
        },b->new Reply(b.readUUID(),b.readResourceLocation(),b.readVarInt(),b.readVarInt(),b.readUtf(240)));
        public Type<Reply> type(){return TYPE;}
    }
    private static void authorize(ServerPlayer owner,Request r) {
        var level=owner.serverLevel();
        var server=level.getServer();
        var dim=level.dimension().location();
        var pos=BlockPos.containing(r.x,r.y,r.z);
        if(!CameraSpec.valid(r.x,r.y,r.z)||r.chunks<0||r.chunks>32||
            !(level.getEntity(r.companion) instanceof NumenPlayer agent)||agent.resolveOwnerPlayer()!=owner||!agent.isAlive()||
            !(server.isSingleplayerOwner(owner.getGameProfile())||owner.hasPermissions(2))) {
            PacketDistributor.sendToPlayer(owner,new Reply(r.token,dim,0,0,"Requires the companion owner in the same dimension and host or operator permission"));
            return;
        }
        if(!level.getWorldBorder().isWithinBounds(pos)||level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4)==null) {
            PacketDistributor.sendToPlayer(owner,new Reply(r.token,dim,0,0,"Camera outside loaded world or border"));
            return;
        }
        var path=FMLPaths.CONFIGDIR.get().resolve("numen-littletiles.properties");
        Workers.async(()->Studio.io(()->Limits.read(path))).whenCompleteAsync((l,error)->{
            if(owner.isRemoved()||owner.serverLevel()!=level||agent.resolveOwnerPlayer()!=owner)return;
            int wanted=error!=null?0:r.chunks==0?l.cameraChunks:r.chunks;
            PacketDistributor.sendToPlayer(owner,new Reply(r.token,dim,wanted,error==null?Math.min(wanted,l.cameraMaxChunks):0,
                error==null?"":"Cannot read camera settings"));
        },server);
    }
}
