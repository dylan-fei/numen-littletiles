package bridge;

import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.shaders.FogShape;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.lwjgl.system.MemoryStack;
import static org.lwjgl.opengl.GL33C.*;

/** A render-thread scope for one slice. Do not use RenderSystem's global projection backup slot. */
final class CameraGl implements AutoCloseable {
    private final int draw=glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING),read=glGetInteger(GL_READ_FRAMEBUFFER_BINDING);
    private final int program=glGetInteger(GL_CURRENT_PROGRAM),vao=glGetInteger(GL_VERTEX_ARRAY_BINDING);
    private final int array=glGetInteger(GL_ARRAY_BUFFER_BINDING);
    private final int active=glGetInteger(GL_ACTIVE_TEXTURE),pack=glGetInteger(GL_PACK_ALIGNMENT);
    private final int unpack=glGetInteger(GL_UNPACK_ALIGNMENT);
    private final int src=glGetInteger(GL_BLEND_SRC_RGB),dest=glGetInteger(GL_BLEND_DST_RGB),
        srcA=glGetInteger(GL_BLEND_SRC_ALPHA),destA=glGetInteger(GL_BLEND_DST_ALPHA);
    private final int depthFunc=glGetInteger(GL_DEPTH_FUNC);
    private final boolean depth=glIsEnabled(GL_DEPTH_TEST),mask=glGetBoolean(GL_DEPTH_WRITEMASK),
        blend=glIsEnabled(GL_BLEND),cull=glIsEnabled(GL_CULL_FACE),scissor=glIsEnabled(GL_SCISSOR_TEST);
    private final int[] viewport=new int[4],clip=new int[4],textures=new int[12],bound=new int[12];
    private final boolean[] writes=new boolean[4];
    private final float[] clearColor=new float[4],color=RenderSystem.getShaderColor().clone(),
        fog=RenderSystem.getShaderFogColor().clone();
    private final float nearFog=RenderSystem.getShaderFogStart(),farFog=RenderSystem.getShaderFogEnd();
    private final FogShape shape=RenderSystem.getShaderFogShape();
    private final Matrix4f projection=new Matrix4f(RenderSystem.getProjectionMatrix());
    private final Matrix4f texture=new Matrix4f(RenderSystem.getTextureMatrix());
    private final VertexSorting sorting=RenderSystem.getVertexSorting();
    private final ShaderInstance shader=RenderSystem.getShader();

    CameraGl() {
        glGetIntegerv(GL_VIEWPORT,viewport);
        glGetIntegerv(GL_SCISSOR_BOX,clip);
        glGetFloatv(GL_COLOR_CLEAR_VALUE,clearColor);
        try(var stack=MemoryStack.stackPush()) {
            var data=stack.malloc(4);
            glGetBooleanv(GL_COLOR_WRITEMASK,data);
            for(int i=0;i<4;i++)writes[i]=data.get(i)!=0;
        }
        for(int i=0;i<textures.length;i++) {
            textures[i]=RenderSystem.getShaderTexture(i);
            GlStateManager._activeTexture(GL_TEXTURE0+i);
            bound[i]=glGetInteger(GL_TEXTURE_BINDING_2D);
        }
        GlStateManager._activeTexture(active);
        RenderSystem.getModelViewStack().pushMatrix();
    }
    void prepare(Matrix4f perspective,float far,Vec3 sky) {
        RenderSystem.disableScissor();
        RenderSystem.colorMask(true,true,true,true);
        RenderSystem.depthMask(true);
        RenderSystem.enableDepthTest();
        RenderSystem.depthFunc(GL_LEQUAL);
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
        RenderSystem.setShaderColor(1,1,1,1);
        RenderSystem.setProjectionMatrix(perspective,VertexSorting.DISTANCE_TO_ORIGIN);
        RenderSystem.resetTextureMatrix();
        RenderSystem.setShaderFogColor((float)sky.x,(float)sky.y,(float)sky.z,1);
        RenderSystem.setShaderFogShape(FogShape.SPHERE);
        RenderSystem.setShaderFogStart(far*.82f);
        RenderSystem.setShaderFogEnd(far);
    }
    static void position(TextureTarget target,Matrix4f model) {
        target.bindWrite(true);
        RenderSystem.getModelViewStack().set(model);
        RenderSystem.applyModelViewMatrix();
    }
    @Override public void close() {
        GlStateManager._glBindFramebuffer(GL_DRAW_FRAMEBUFFER,draw);
        GlStateManager._glBindFramebuffer(GL_READ_FRAMEBUFFER,read);
        RenderSystem.viewport(viewport[0],viewport[1],viewport[2],viewport[3]);
        RenderSystem.getModelViewStack().popMatrix();
        RenderSystem.applyModelViewMatrix();
        RenderSystem.setProjectionMatrix(projection,sorting);
        RenderSystem.setTextureMatrix(texture);
        RenderSystem.setShader(()->shader);
        RenderSystem.setShaderColor(color[0],color[1],color[2],color[3]);
        RenderSystem.setShaderFogStart(nearFog);
        RenderSystem.setShaderFogEnd(farFog);
        RenderSystem.setShaderFogShape(shape);
        RenderSystem.setShaderFogColor(fog[0],fog[1],fog[2],fog[3]);
        RenderSystem.clearColor(clearColor[0],clearColor[1],clearColor[2],clearColor[3]);
        RenderSystem.colorMask(writes[0],writes[1],writes[2],writes[3]);
        RenderSystem.depthMask(mask);
        RenderSystem.depthFunc(depthFunc);
        RenderSystem.blendFuncSeparate(src,dest,srcA,destA);
        if(cull) RenderSystem.enableCull(); else RenderSystem.disableCull();
        if(blend) RenderSystem.enableBlend(); else RenderSystem.disableBlend();
        if(depth) RenderSystem.enableDepthTest(); else RenderSystem.disableDepthTest();
        if(scissor) RenderSystem.enableScissor(clip[0],clip[1],clip[2],clip[3]); else RenderSystem.disableScissor();
        for(int i=0;i<textures.length;i++) {
            RenderSystem.setShaderTexture(i,textures[i]);
            GlStateManager._activeTexture(GL_TEXTURE0+i);
            GlStateManager._bindTexture(bound[i]);
        }
        GlStateManager._activeTexture(active);
        glPixelStorei(GL_PACK_ALIGNMENT,pack);
        glPixelStorei(GL_UNPACK_ALIGNMENT,unpack);
        BufferUploader.invalidate();
        GlStateManager._glBindVertexArray(vao);
        GlStateManager._glBindBuffer(GL_ARRAY_BUFFER,array);
        GlStateManager._glUseProgram(program);
    }
}
