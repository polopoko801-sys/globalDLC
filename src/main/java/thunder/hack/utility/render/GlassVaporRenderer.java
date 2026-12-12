package thunder.hack.utility.render;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.Std140Builder;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.DepthTestFunction;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.AddressMode;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.textures.TextureFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.Framebuffer;
import net.minecraft.client.gl.GpuSampler;
import net.minecraft.client.gl.UniformType;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.util.Identifier;
import org.lwjgl.system.MemoryStack;

import java.util.OptionalDouble;
import java.util.OptionalInt;

/**
 * Glass Vapor's post pass - BK Client's {@code GlassVaporPost}, moved onto this client's render pipelines.
 *
 * <p>BK runs it as a full-screen shader with a std140 uniform block of the vapor nodes and the frame's depth.
 * The shape here is the same: the frame is copied to our own texture (sampling the framebuffer being written to
 * is undefined), the depth attachment is bound next to it, the node array goes up as one uniform buffer, and a
 * single triangle covers the screen. The shader is BK's, unchanged.
 *
 * <p>Called from the module while the world is still the only thing in the framebuffer, so the smoke refracts
 * the scene and not the HUD.
 */
public final class GlassVaporRenderer {
    private GlassVaporRenderer() {
    }

    private static final RenderPipeline PIPELINE = RenderPipeline.builder()
            .withLocation(Identifier.of("gombal", "pipeline/glass_vapor"))
            .withVertexShader("core/screenquad")
            .withFragmentShader(Identifier.of("gombal", "core/glass_vapor"))
            .withSampler("DepthSampler")
            .withSampler("Scene")
            .withUniform("Vapor", UniformType.UNIFORM_BUFFER)
            .withDepthTestFunction(DepthTestFunction.NO_DEPTH_TEST)
            .withDepthWrite(false)
            .withVertexFormat(VertexFormats.EMPTY, VertexFormat.DrawMode.TRIANGLES)
            .build();

    /** 4 header vec4s + 64 nodes x 4 vec4s, std140. */
    private static final int VEC4S = 4 + 64 * 4;
    private static final int UBO_SIZE = VEC4S * 16;

    private static GpuSampler depthSampler, sceneSampler;
    private static GpuTexture scene;
    private static GpuTextureView sceneView;
    private static int sceneW, sceneH;
    private static boolean checked, broken;

    public static boolean isBroken() {
        return broken;
    }

    /**
     * @param vapor BK's uniform scratch: header, header2, header3, header4, then 64 nodes of 4 vec4s
     */
    public static void render(float[] vapor) {
        if (broken || vapor == null || vapor.length < VEC4S * 4) return;
        try {
            var device = RenderSystem.getDevice();
            if (!checked) {
                checked = true;
                if (!device.precompilePipeline(PIPELINE).isValid())
                    throw new IllegalStateException("glass_vapor.fsh did not compile");
            }
            if (depthSampler == null) {
                depthSampler = device.createSampler(AddressMode.CLAMP_TO_EDGE, AddressMode.CLAMP_TO_EDGE,
                        FilterMode.NEAREST, FilterMode.NEAREST, 1, OptionalDouble.empty());
                sceneSampler = device.createSampler(AddressMode.CLAMP_TO_EDGE, AddressMode.CLAMP_TO_EDGE,
                        FilterMode.LINEAR, FilterMode.LINEAR, 1, OptionalDouble.empty());
            }

            MinecraftClient mc = MinecraftClient.getInstance();
            Framebuffer fb = mc.getFramebuffer();
            if (fb.getDepthAttachmentView() == null || fb.getColorAttachment() == null) return;

            GpuTexture src = fb.getColorAttachment();
            int w = src.getWidth(0), h = src.getHeight(0);
            if (scene == null || sceneW != w || sceneH != h) {
                if (scene != null) scene.close();
                scene = device.createTexture("gombal_glass_vapor_scene",
                        GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING, TextureFormat.RGBA8, w, h, 1, 1);
                sceneView = device.createTextureView(scene);
                sceneW = w;
                sceneH = h;
            }
            device.createCommandEncoder().copyTextureToTexture(src, scene, 0, 0, 0, 0, 0, w, h);

            GpuBuffer ubo;
            try (MemoryStack stack = MemoryStack.stackPush()) {
                var builder = Std140Builder.onStack(stack, UBO_SIZE);
                for (int i = 0; i < VEC4S; i++) {
                    int b = i * 4;
                    builder.putVec4(vapor[b], vapor[b + 1], vapor[b + 2], vapor[b + 3]);
                }
                ubo = device.createBuffer(() -> "gombal glass vapor", GpuBuffer.USAGE_UNIFORM, builder.get());
            }

            try (RenderPass pass = device.createCommandEncoder()
                    .createRenderPass(() -> "gombal glass vapor", fb.getColorAttachmentView(), OptionalInt.empty())) {
                pass.setPipeline(PIPELINE);
                pass.bindTexture("DepthSampler", fb.getDepthAttachmentView(), depthSampler);
                pass.bindTexture("Scene", sceneView, sceneSampler);
                pass.setUniform("Vapor", ubo);
                pass.draw(0, 3);
            } finally {
                ubo.close();
            }
        } catch (Throwable error) {
            broken = true;
            thunder.hack.ThunderHack.LOGGER.error("[GlobalDLC] Glass Vapor disabled: {}", error.toString());
        }
    }
}
