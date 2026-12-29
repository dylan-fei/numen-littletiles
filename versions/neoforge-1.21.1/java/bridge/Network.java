package bridge;

import bridge.CameraAccess.*;
import bridge.Projection.Frame;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

final class Network {
    static void register(IEventBus bus) { bus.addListener(Network::payloads); }
    private static void payloads(RegisterPayloadHandlersEvent event) {
        var registrar=event.registrar("1");
        registrar.playToServer(Aim.TYPE,Aim.CODEC,(r,context)->context.enqueueWork(()->{
            if(context.player() instanceof ServerPlayer owner) CameraAccess.authorize(owner,r.value());
        }));
        registrar.playToClient(Permit.TYPE,Permit.CODEC,(r,c)->c.enqueueWork(()->CameraClient.accept(r.value())));
        registrar.playToClient(Preview.TYPE,Preview.CODEC,(f,c)->c.enqueueWork(()->ProjectionClient.receive(f.value())));
    }
    static void sendToServer(Request request) { PacketDistributor.sendToServer(new Aim(request)); }
    static void sendToPlayer(ServerPlayer p,Reply reply) { PacketDistributor.sendToPlayer(p,new Permit(reply)); }
    static void sendToPlayer(ServerPlayer p,Frame frame) { PacketDistributor.sendToPlayer(p,new Preview(frame)); }
    private record Aim(Request value) implements CustomPacketPayload {
        static final Type<Aim> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("numen_littletiles","camera_request"));
        static final StreamCodec<FriendlyByteBuf,Aim> CODEC=StreamCodec.of(
            (buf,r)->Request.write(buf,r.value()),buf->new Aim(Request.read(buf)));
        public Type<Aim> type() { return TYPE; }
    }
    private record Permit(Reply value) implements CustomPacketPayload {
        static final Type<Permit> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("numen_littletiles","camera_reply"));
        static final StreamCodec<FriendlyByteBuf,Permit> CODEC=StreamCodec.of(
            (buf,r)->Reply.write(buf,r.value()),buf->new Permit(Reply.read(buf)));
        public Type<Permit> type() { return TYPE; }
    }
    private record Preview(Frame value) implements CustomPacketPayload {
        static final Type<Preview> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("numen_littletiles","preview"));
        static final StreamCodec<FriendlyByteBuf,Preview> CODEC=StreamCodec.of(
            (buf,r)->Frame.write(buf,r.value()),buf->new Preview(Frame.read(buf)));
        public Type<Preview> type() { return TYPE; }
    }
}
