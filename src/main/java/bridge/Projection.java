package bridge;

import java.util.*;
import java.util.concurrent.*;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import static bridge.ProjectionData.*;

/** One pending stream per viewer. No live server or player objects escape to workers. */
final class Projection {
    private static final LinkedHashMap<UUID,Stream> streams=new LinkedHashMap<>();
    private static long sequence;
    private record Stream(long token,ServerPlayer viewer,ResourceLocation dimension,
                          CompletableFuture<List<Piece>> pieces,int offset) {}

    static void register(IEventBus bus) {
        bus.addListener(Projection::registerPayload);
        NeoForge.EVENT_BUS.addListener(Projection::tick);
        NeoForge.EVENT_BUS.addListener(Projection::stop);
        if(FMLEnvironment.dist==Dist.CLIENT) ProjectionClient.register();
    }
    private static void stop(ServerStoppedEvent event) {
        streams.clear();
    }
    private static void registerPayload(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(Frame.TYPE,Frame.CODEC,
            (frame,context)->context.enqueueWork(()->ProjectionClient.receive(frame)));
    }

    static String start(ServerPlayer viewer,Plan plan,ProjectFiles projects,ProjectFiles.Index index) {
        UUID id=viewer.getUUID();
        if(!streams.containsKey(id) && streams.size()>=16) throw new IllegalStateException("Projection queue full");
        if(streams.containsKey(id)) throw new IllegalStateException("A projection is still streaming to this viewer");
        double x=viewer.getX(),y=viewer.getY(),z=viewer.getZ();
        var future=Workers.async(()->ProjectionData.collect(plan,projects,index,x,y,z));
        if(future.isCompletedExceptionally()) throw new IllegalStateException("Projection worker unavailable");
        streams.put(id,new Stream(++sequence,viewer,viewer.level().dimension().location(),future,0));
        return "Queued textured preview within "+RANGE+" blocks, up to "+MAX+" pieces for "+DURATION+" ticks.";
    }

    private static void tick(ServerTickEvent.Post event) {
        int packets=0;
        for(int i=streams.size();i>0 && packets<4;i--) {
            var entry=streams.pollFirstEntry();
            Stream s=entry.getValue();
            var p=s.viewer;
            if(p.isRemoved()||event.getServer().getPlayerList().getPlayer(entry.getKey())!=p||
                !p.level().dimension().location().equals(s.dimension)) continue;
            if(!s.pieces.isDone()) { streams.put(entry.getKey(),s); continue; }
            if(s.pieces.isCompletedExceptionally()) continue;
            var pieces=s.pieces.getNow(List.of());
            int end=Math.min(pieces.size(),s.offset+CHUNK);
            PacketDistributor.sendToPlayer(p,new Frame(s.token,s.dimension,s.offset,List.copyOf(pieces.subList(s.offset,end))));
            packets++;
            if(end<pieces.size()) streams.put(entry.getKey(),new Stream(s.token,p,s.dimension,s.pieces,end));
        }
    }

    record Frame(long token,ResourceLocation dimension,int offset,List<Piece> pieces) implements CustomPacketPayload {
        static final Type<Frame> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("numen_littletiles","preview"));
        static final StreamCodec<FriendlyByteBuf,Frame> CODEC=StreamCodec.of(Frame::write,Frame::read);
        public Type<Frame> type() { return TYPE; }
        private static void write(FriendlyByteBuf buf,Frame f) {
            buf.writeLong(f.token);
            buf.writeResourceLocation(f.dimension);
            buf.writeVarInt(f.offset);
            buf.writeVarInt(f.pieces.size());
            for(var b:f.pieces) {
                buf.writeInt(b.x()); buf.writeInt(b.y()); buf.writeInt(b.z());
                buf.writeByte(b.grid()); buf.writeUtf(b.id(),192);
                buf.writeInt(b.color()); buf.writeBytes(b.coords());
            }
        }
        private static Frame read(FriendlyByteBuf buf) {
            long token=buf.readLong();
            var dim=buf.readResourceLocation();
            int offset=buf.readVarInt(),size=buf.readVarInt();
            if(size<0||size>CHUNK||offset<0||offset>MAX-size) throw new IllegalArgumentException("Invalid projection length");
            var list=new ArrayList<Piece>(size);
            for(int i=0;i<size;i++) {
                int x=buf.readInt(),y=buf.readInt(),z=buf.readInt(),grid=buf.readUnsignedByte();
                String id=buf.readUtf(192);
                int tint=buf.readInt();
                byte[] coords=new byte[24];
                buf.readBytes(coords);
                list.add(new Piece(x,y,z,grid,id,tint,coords));
            }
            return new Frame(token,dim,offset,List.copyOf(list));
        }
    }
}
