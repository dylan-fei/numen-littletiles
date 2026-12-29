package bridge;
import java.util.*;
import java.nio.file.*;
import java.io.*;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import net.minecraft.client.renderer.texture.*;
import net.minecraft.client.resources.metadata.animation.FrameSize;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.network.chat.Component;
import net.minecraft.server.packs.*;
import net.minecraft.server.packs.resources.*;
import net.minecraft.server.packs.repository.PackSource;
import com.mojang.blaze3d.platform.NativeImage;
/** Optional integration probe. Requires the game native libraries, with no running client. */
public class PackReloadTest {
 static final String id="minecraft:quartz_block";
 static final ResourceLocation png=ResourceLocation.withDefaultNamespace("textures/block/quartz_block_side.png");
 static final class Sprite extends TextureAtlasSprite { Sprite(SpriteContents s){super(ResourceLocation.withDefaultNamespace("test"),s,64,64,0,0);} }
 static PackResources pack(Path base,String key,int a,int b)throws Exception {
  Path file=base.resolve(key).resolve("assets/minecraft").resolve(png.getPath());
  Files.createDirectories(file.getParent());
  var img=new BufferedImage(16,16,BufferedImage.TYPE_INT_ARGB);
  for(int y=0;y<16;y++)for(int x=0;x<16;x++)img.setRGB(x,y,((x/4+y/4)&1)==0?a:b);
  ImageIO.write(img,"png",file.toFile());
  return new PathPackResources(new PackLocationInfo(key,Component.literal(key),PackSource.DEFAULT,Optional.empty()),base.resolve(key));
 }
 static Textures.Tile tile(List<PackResources> packs,String expected)throws Exception {
  try(var manager=new MultiPackResourceManager(PackType.CLIENT_RESOURCES,packs)) {
   var file=manager.getResource(png).orElseThrow();
   if(!expected.equals(file.sourcePackId()))throw new AssertionError("wrong pack");
   try(var in=file.open();var img=NativeImage.read(in)){
    var content=new SpriteContents(png,new FrameSize(16,16),img,ResourceMetadata.EMPTY);
    var sprite=new Sprite(content);
    int[] vertices=new int[32];
    for(int i=0;i<4;i++){
     float u=(i==1||i==2)?1:0,v=i>=2?1:0;
     float[] values={u,1-v,1,0,sprite.getU(u),sprite.getV(v)};
     for(int j=0;j<6;j++)vertices[i*8+j]=Float.floatToRawIntBits(values[j]);
    }
    var quad=new BakedQuad(vertices,-1,Direction.SOUTH,sprite,true);
    var factory=Class.forName("bridge.TextureClient$Layer").getDeclaredMethod("of",BakedQuad.class,int.class);
    factory.setAccessible(true);
    var bake=TextureClient.class.getDeclaredMethod("bake",List.class);
    bake.setAccessible(true);
    return (Textures.Tile)bake.invoke(new TextureClient(),List.of(factory.invoke(null,quad,0xffffff)));
   }
  }
 }
 public static void main(String[] args)throws Exception{
  var root=Files.createTempDirectory(Path.of("build"),"pack-swap-");
  Files.createDirectories(Path.of("build","sail-demo"));
  var s=new Studio(root,UUID.randomUUID(),UUID.randomUUID(),"demo");
  var a=pack(root,"teal",0xff127e82,0xff36a5a4);
  var b=pack(root,"ochre",0xffbc5a23,0xffeeb359);
  Textures.registry(List.of(new Textures.Entry(id,"stone",0)));
  for(int i=0;i<500&&Textures.registered().isEmpty();i++)Thread.sleep(10);
  var spec=new Plan.Spec(0,0,0,2,2,2,8,"quartz_block=1");
  var plan=Plan.sample(0,0,0,2,2,2,8,"quartz_block=1",ignored->{});
  var d=s.save(spec,plan).get();
  var design=ModelTest.build("{\"nodes\":{\"cube\":{\"type\":\"box\",\"size\":[2,2,2],\"material\":\"quartz_block\"}}}");
  String[] keys={"teal","ochre","teal"};
  byte[] before=null;
  int initial=0;
  for(int step=0;step<3;step++){
   var reset=TextureClient.class.getDeclaredMethod("reset");reset.setAccessible(true);reset.invoke(null);
   if(!Textures.current().table.isEmpty())throw new AssertionError("stale");
   var sheet=tile(step==0?List.of(a):step==1?List.of(a,b):List.of(b,a),keys[step]);
   Textures.Tile[] faces=new Textures.Tile[6];Arrays.fill(faces,sheet);
   Textures.publish(Textures.registered(),Map.of(id,faces));
   for(int i=0;i<500 && Textures.current().table.isEmpty();i++)Thread.sleep(10);
   var current=Textures.current();
   int expect=step==1?0xffbc5a23:0xff127e82;
   if(current.get(id).argb(3,.1,.1)!=expect)throw new AssertionError("Expected new face pixels");
   var model=s.load(d.id());
   var bytes=Files.readAllBytes(model.dir().resolve("front.png"));
   if(step==0)before=bytes;else if(Arrays.equals(before,bytes)!=(step==2))throw new AssertionError("cache invalidation");
   var frame=design.mesh().bounds();
   var img=RawRender.render(design.mesh(),frame.lo(),frame.hi(),36,27,480,()->false);
   int pixel=img.getRGB(240,192);
   if(step==0)initial=pixel;
   else if((pixel==initial)!=(step==2))throw new AssertionError("stale perspective texture");
   if(step<2) ModelViews.png(img,Path.of("build/sail-demo/test-pack-"+keys[step]+".png"));
   System.out.println("Verified resource pack "+keys[step]+" "+Palette.detail(current,id));
  }
  Textures.registry(List.of());
  System.out.println("PASS MultiPackResourceManager -> NativeImage -> BakedQuad -> existing draft and scene");
 }
}
