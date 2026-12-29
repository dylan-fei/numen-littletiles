package bridge;

import java.nio.file.Path;
import java.util.Optional;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.resources.metadata.animation.FrameSize;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.network.chat.Component;
import net.minecraft.server.packs.*;
import net.minecraft.server.packs.resources.ResourceMetadata;
import net.minecraft.server.packs.repository.PackSource;

final class PackApi {
    static PackResources pack(Path dir,String key) { return new PathPackResources(new PackLocationInfo(key,Component.literal(key),PackSource.DEFAULT,Optional.empty()),dir); }
    static SpriteContents sprite(ResourceLocation id,NativeImage img) {
        return new SpriteContents(id,new FrameSize(16,16),img,ResourceMetadata.EMPTY);
    }
}
