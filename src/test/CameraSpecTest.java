package bridge;

import com.google.gson.JsonParser;

final class CameraSpecTest {
    private static CameraSpec parse(String extras) {
        return CameraSpec.parse(JsonParser.parseString("{\"x\":-0.25,\"y\":65.5,\"z\":-16.25"+extras+"}").getAsJsonObject());
    }
    static void run(){
        var a=parse("");
        assert a.chunkX()==-1 && a.chunkZ()==-2 && a.width()==960 && a.height()==540 && a.chunks()==0;
        var b=parse(",\"targetX\":9.75,\"targetY\":75.5,\"targetZ\":-16.25,\"roll\":390,\"chunks\":7");
        assert b.yaw()==-90 && b.pitch()==-45 && b.roll()==30 && b.chunks()==7;
        var aimed=b.viewRotation().transformDirection(new org.joml.Vector3f(10,10,0).normalize());
        assert aimed.distance(0,0,-1)<1e-5:aimed;
        assert a.viewRotation().transformDirection(new org.joml.Vector3f(0,0,1)).distance(0,0,-1)<1e-5;
        var north=parse(",\"yaw\":180,\"pitch\":30,\"roll\":-20");
        var target=new org.joml.Vector3f(0,-1,-(float)Math.sqrt(3)).normalize();
        assert north.viewRotation().transformDirection(target).distance(0,0,-1)<1e-5;
        assert b.radius(7,4,(x,z)->true)==4;
        assert b.radius(7,7,(x,z)->x!=2||z!=1)==2;
        BridgeTest.rejects(()->a.radius(3,4,(x,z)->false));
        BridgeTest.rejects(()->a.radius(3,4,(x,z)->x==-1));
        BridgeTest.rejects(()->parse(",\"targetY\":1"));
        BridgeTest.rejects(()->parse(",\"targetX\":1,\"targetY\":2,\"targetZ\":3,\"yaw\":4"));
        BridgeTest.rejects(()->parse(",\"height\":1920,\"width\":1920"));
        BridgeTest.rejects(()->parse(",\"chunks\":0"));
        BridgeTest.rejects(()->parse(",\"roll\":\"NaN\""));
        BridgeTest.rejects(()->parse(",\"width\":560.2"));
        BridgeTest.rejects(()->parse(",\"pitch\":95"));
        BridgeTest.rejects(()->parse(",\"foo\":1"));
        var limits=ProjectTest.settings("cameraMaxChunks","3","cameraChunks","10");
        assert limits.cameraChunks==3 && limits.cameraMaxChunks==3;
        BridgeTest.rejects(()->ProjectTest.settings("cameraMaxChunks","33"));
        System.out.println("Camera position, aim, orientation and loaded radius OK");
    }
}
