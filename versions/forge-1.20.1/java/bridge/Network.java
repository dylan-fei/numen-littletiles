package bridge;

import bridge.CameraAccess.*;
import bridge.Projection.Frame;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.*;
import net.minecraftforge.network.simple.SimpleChannel;
import static net.minecraftforge.network.NetworkDirection.*;

/** Direction-locked messages. All world and permission checks run on the main thread. */
final class Network {
    private static final String VERSION="1";
    private static final SimpleChannel CHANNEL=NetworkRegistry.newSimpleChannel(
        ResourceLocation.fromNamespaceAndPath("numen_littletiles","bridge"),()->VERSION,VERSION::equals,VERSION::equals);

    static void register() {
        CHANNEL.messageBuilder(Request.class,0,PLAY_TO_SERVER)
            .encoder((r,b)->Request.write(b,r)).decoder(Request::read)
            .consumerMainThread((r,c)->{
                var owner=c.get().getSender();
                if(owner!=null) CameraAccess.authorize(owner,r);
            }).add();
        CHANNEL.messageBuilder(Reply.class,1,PLAY_TO_CLIENT)
            .encoder((r,b)->Reply.write(b,r)).decoder(Reply::read)
            .consumerMainThread((r,c)->CameraClient.accept(r)).add();
        CHANNEL.messageBuilder(Frame.class,2,PLAY_TO_CLIENT)
            .encoder((f,b)->Frame.write(b,f)).decoder(Frame::read)
            .consumerMainThread((f,c)->ProjectionClient.receive(f)).add();
    }
    static void sendToServer(Request request) { CHANNEL.sendToServer(request); }
    static void sendToPlayer(ServerPlayer player,Object message) {
        CHANNEL.send(PacketDistributor.PLAYER.with(()->player),message);
    }
}
