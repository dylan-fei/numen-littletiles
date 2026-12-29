package bridge;

import java.util.UUID;
import com.dwinovo.numen.api.entity.NumenPlayer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.core.BlockPos;

/** The server authenticates the requesting companion. No pixels traverse this channel. */
final class CameraAccess {
    record Request(UUID token,UUID companion,double x,double y,double z,int chunks) {
        static void write(FriendlyByteBuf b,Request r) {
            b.writeUUID(r.token);b.writeUUID(r.companion);b.writeDouble(r.x);b.writeDouble(r.y);b.writeDouble(r.z);b.writeVarInt(r.chunks);
        }
        static Request read(FriendlyByteBuf b) { return new Request(b.readUUID(),b.readUUID(),b.readDouble(),b.readDouble(),b.readDouble(),b.readVarInt()); }
    }
    record Reply(UUID token,ResourceLocation dimension,int requested,int allowed,String error) {
        static void write(FriendlyByteBuf b,Reply r) {
            b.writeUUID(r.token);b.writeResourceLocation(r.dimension);b.writeVarInt(r.requested);b.writeVarInt(r.allowed);b.writeUtf(r.error,240);
        }
        static Reply read(FriendlyByteBuf b) { return new Reply(b.readUUID(),b.readResourceLocation(),b.readVarInt(),b.readVarInt(),b.readUtf(240)); }
    }
    static void authorize(ServerPlayer owner,Request r) {
        var level=owner.serverLevel();
        var server=level.getServer();
        var dim=level.dimension().location();
        var pos=BlockPos.containing(r.x,r.y,r.z);
        if(!CameraSpec.valid(r.x,r.y,r.z)||r.chunks<0||r.chunks>32||
            !(level.getEntity(r.companion) instanceof NumenPlayer agent)||agent.resolveOwnerPlayer()!=owner||!agent.isAlive()||
            !(server.isSingleplayerOwner(owner.getGameProfile())||owner.hasPermissions(2))) {
            Network.sendToPlayer(owner,new Reply(r.token,dim,0,0,"Requires the companion owner in the same dimension and host or operator permission"));
            return;
        }
        if(!level.getWorldBorder().isWithinBounds(pos)||level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4)==null) {
            Network.sendToPlayer(owner,new Reply(r.token,dim,0,0,"Camera outside loaded world or border"));
            return;
        }
        var path=Platform.config().resolve("numen-littletiles.properties");
        Workers.async(()->Studio.io(()->Limits.read(path))).whenCompleteAsync((l,error)->{
            if(owner.isRemoved()||owner.serverLevel()!=level||agent.resolveOwnerPlayer()!=owner)return;
            int wanted=error!=null?0:r.chunks==0?l.cameraChunks:r.chunks;
            Network.sendToPlayer(owner,new Reply(r.token,dim,wanted,error==null?Math.min(wanted,l.cameraMaxChunks):0,
                error==null?"":"Cannot read camera settings"));
        },server);
    }
}
