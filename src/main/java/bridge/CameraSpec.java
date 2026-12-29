package bridge;

import com.google.gson.*;
import java.util.*;
import java.util.function.BiPredicate;
import static java.lang.Math.*;

/** Minecraft angles in degrees. Render radius is in horizontal chunks, not blocks. */
record CameraSpec(double x,double y,double z,float yaw,float pitch,float roll,float fov,
                  int width,int height,int chunks) {
    private static final Set<String> KEYS=Set.of("companion","x","y","z","yaw","pitch","roll",
        "targetX","targetY","targetZ","width","height","chunks","fov");
    CameraSpec {
        check(valid(x,y,z),"Camera position outside supported coordinates");
        check(Float.isFinite(yaw)&&Float.isFinite(roll)&&pitch>=-90&&pitch<=90,"Pitch must be -90..90");
        check(fov>=20 && fov<=120,"Use vertical FOV 20..120 degrees");
        check(width>=160 && width<=1920 && height>=90 && height<=1920 && width*height<=2073600,
            "Use 160..1920 by 90..1920, at most 2073600 pixels");
        check(chunks>=0 && chunks<=32,"Use 1..32 chunks");
    }
    static boolean valid(double x,double y,double z) {
        return abs(x)<30_000_000 && abs(z)<30_000_000 && abs(y)<=30_000_000;
    }
    private static void check(boolean ok,String message) {if(!ok)throw new IllegalArgumentException(message);}
    static CameraSpec parse(JsonObject a) {
        for(String key:a.keySet())check(KEYS.contains(key),"Unknown camera option: "+key);
        double x=num(a,"x"),y=num(a,"y"),z=num(a,"z");
        double yaw=optional(a,"yaw",0),pitch=optional(a,"pitch",0);
        if(a.has("targetX")||a.has("targetY")||a.has("targetZ")) {
            check(!a.has("yaw")&&!a.has("pitch"),"Choose target or yaw/pitch, not both");
            double tx=num(a,"targetX"),ty=num(a,"targetY"),tz=num(a,"targetZ");
            check(valid(tx,ty,tz),"Invalid target");
            double dx=tx-x,dy=ty-y,dz=tz-z,h=StrictMath.hypot(dx,dz);
            check(h>0||dy!=0,"Target coincides with camera");
            yaw=h==0?0:toDegrees(atan2(-dx,dz));
            pitch=toDegrees(atan2(-dy,h));
        }
        int chunks=whole(a,"chunks",0);
        check(!a.has("chunks")||chunks>0,"Use 1..32 chunks or omit chunks");
        return new CameraSpec(x,y,z,(float)IEEEremainder(yaw,360),(float)pitch,
            (float)IEEEremainder(optional(a,"roll",0),360),(float)optional(a,"fov",70),
            whole(a,"width",960),whole(a,"height",540),chunks);
    }
    private static double num(JsonObject a,String key) {
        var raw=a.get(key);
        check(raw!=null&&raw.isJsonPrimitive()&&raw.getAsJsonPrimitive().isNumber(),"Expected number for "+key);
        double n=raw.getAsDouble();
        check(Double.isFinite(n),"Non-finite "+key);
        return n;
    }
    private static double optional(JsonObject a,String key,double fallback){return a.has(key)?num(a,key):fallback;}
    private static int whole(JsonObject a,String key,int fallback) {
        double n=optional(a,key,fallback);
        check(n==(int)n,"Expected integer for "+key);
        return (int)n;
    }
    // Minecraft 1.20 looks along +Z in Camera, while 1.21 uses -Z. Construct the
    // world-to-view matrix explicitly so the renderer and frustum always agree.
    org.joml.Matrix4f viewRotation() {
        return new org.joml.Matrix4f().rotationZ((float)toRadians(roll))
            .rotateX((float)toRadians(pitch)).rotateY((float)toRadians(yaw-180));
    }
    int chunkX(){return (int)floor(x/16);}
    int chunkZ(){return (int)floor(z/16);}

    // Do not load chunks, change the player's chunk center, or silently substitute an empty scene.
    int radius(int requested,int client,BiPredicate<Integer,Integer> loaded) {
        int cx=chunkX(),cz=chunkZ();
        check(loaded.test(cx,cz),"Camera chunk not loaded on the client");
        int n=min(requested,client);
        for(int i=1;i<=n;i++)for(int j=-i;j<=i;j++) {
            if(!loaded.test(cx+j,cz-i)||!loaded.test(cx+j,cz+i)||
                !loaded.test(cx-i,cz+j)||!loaded.test(cx+i,cz+j)) {
                check(i>1,"No complete one-chunk ring around camera");
                return i-1;
            }
        }
        check(n>0,"No available render distance");
        return n;
    }
}
