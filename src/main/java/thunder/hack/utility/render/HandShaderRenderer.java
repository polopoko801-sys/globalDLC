package thunder.hack.utility.render;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.Std140Builder;
import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.DepthTestFunction;
import com.mojang.blaze3d.systems.CommandEncoder;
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

import java.awt.Color;
import java.util.OptionalDouble;
import java.util.OptionalInt;

/**
 * BKClient's Hands Shader, drawn as one full-screen pass over the finished frame.
 *
 * <p>BK does it exactly this way: copy the frame, then run a fragment shader whose mask comes from the depth
 * buffer - every pixel nearer than the sky is the first-person hand - and blend the result back. This port keeps
 * the shaders and their uniforms, and swaps the raw GL program for a {@link RenderPipeline}, which is the only
 * route custom fragment shaders have on 1.21.11 (see {@link ItemOutlineRenderer}).
 *
 * <p>The one addition: {@code hideHand} in the glass mode needs the frame as it looked BEFORE the hand, because
 * BK's hand writes depth only while ours writes colour too. {@link #captureBefore()} is called from the same
 * hook that snapshots the frame for the item outline, and the glass shader samples that copy.
 */
public final class HandShaderRenderer {
    public static final int SOLID = 0, SMOKE = 1, GLOW = 2, GLASS = 3;

    private HandShaderRenderer() {
    }

    private static final int UBO_SIZE = 112; // 7 x vec4, the HandConfig block all four shaders declare

    private static RenderPipeline[] pipelines;
    private static GpuTexture colorTex, bgTex;
    private static GpuTextureView colorView, bgView;
    private static GpuSampler sampler;
    private static int width, height;
    private static boolean haveBefore;
    private static boolean broken;

    private static RenderPipeline pipeline(int mode) {
        boolean blend = mode != GLASS;
        String name = switch (mode) {
            case SMOKE -> "smoke";
            case GLOW -> "glow";
            case GLASS -> "glass";
            default -> "solid";
        };
        RenderPipeline.Builder builder = RenderPipeline.builder()
                .withLocation(Identifier.of("gombal", "pipeline/hand_" + name))
                .withVertexShader("core/screenquad")
                .withFragmentShader(Identifier.of("gombal", "core/hand_" + name))
                .withSampler("ColorTexture")
                .withSampler("DepthTexture")
                .withUniform("HandConfig", UniformType.UNIFORM_BUFFER)
                .withDepthTestFunction(DepthTestFunction.NO_DEPTH_TEST)
                .withDepthWrite(false)
                .withVertexFormat(VertexFormats.EMPTY, VertexFormat.DrawMode.TRIANGLES);
        if (mode == GLASS) builder = builder.withSampler("BgTexture");
        return (blend ? builder.withBlend(BlendFunction.TRANSLUCENT) : builder.withoutBlend()).build();
    }

    private static void pipelines() {
        if (pipelines != null) return;
        RenderPipeline[] built = new RenderPipeline[4];
        built[SOLID] = pipeline(SOLID);
        built[SMOKE] = pipeline(SMOKE);
        built[GLOW] = pipeline(GLOW);
        built[GLASS] = pipeline(GLASS);
        pipelines = built;
    }

    /** Called from the 3D hook right before renderHand: the frame without the hand, for the glass mode. */
    public static void captureBefore() {
        haveBefore = false;
        if (broken) return;
        try {
            GpuTexture src = fb().getColorAttachment();
            ensure(src.getWidth(0), src.getHeight(0));
            if (width <= 0 || height <= 0) return;
            RenderSystem.getDevice().createCommandEncoder()
                    .copyTextureToTexture(src, bgTex, 0, 0, 0, 0, 0, width, height);
            haveBefore = true;
        } catch (Throwable t) {
            fail(t);
        }
    }

    /**
     * One pass over the frame. The shaders do their own masking, so nothing outside the hand is touched.
     *
     * @param mode       {@link #SOLID}, {@link #SMOKE}, {@link #GLOW} or {@link #GLASS}
     * @param time       the shader clock in seconds (already multiplied by the speed setting)
     * @param effectAlpha solid only: how far the gradient replaces the hand's own colour
     */
    public static void render(int mode, float time, Color c1, Color c2, float effectAlpha,
                              boolean hideHand, boolean fillGlow, boolean chromatic, boolean distortion) {
        if (broken || mode < 0 || mode > GLASS) return;
        try {
            pipelines();
            Framebuffer fb = fb();
            GpuTextureView depth = fb.getDepthAttachmentView();
            GpuTexture src = fb.getColorAttachment();
            if (depth == null) return;
            ensure(src.getWidth(0), src.getHeight(0));
            if (src.getWidth(0) != width || src.getHeight(0) != height) return; // resized mid-frame

            var device = RenderSystem.getDevice();
            CommandEncoder enc = device.createCommandEncoder();
            enc.copyTextureToTexture(src, colorTex, 0, 0, 0, 0, 0, width, height);

            GpuBuffer ubo;
            try (MemoryStack stack = MemoryStack.stackPush()) {
                var buf = Std140Builder.onStack(stack, UBO_SIZE)
                        // BK's constants, as its module passes them: blurSize 24, quality 4, direction 6,
                        // refraction 1, brightness 1.1, backgroundBlur 28; glow radius .04, power .75, dispersion 5
                        .putVec4(time, effectAlpha, 1f, 0f)
                        .putVec4(c1.getRed() / 255f, c1.getGreen() / 255f, c1.getBlue() / 255f, c1.getAlpha() / 255f)
                        .putVec4(c2.getRed() / 255f, c2.getGreen() / 255f, c2.getBlue() / 255f, c2.getAlpha() / 255f)
                        .putVec4(width, height, 24f, 4f)
                        .putVec4(6f, 1f, 1.1f, 28f)
                        .putVec4(chromatic ? 1f : 0f, distortion ? 1f : 0f, hideHand ? 1f : 0f, fillGlow ? 1f : 0f)
                        .putVec4(0.04f, 0.75f, 5f, 0f)
                        .get();
                ubo = device.createBuffer(() -> "gombal hand shader config", GpuBuffer.USAGE_UNIFORM, buf);
            }

            try (RenderPass pass = enc.createRenderPass(() -> "gombal hand shader",
                    fb.getColorAttachmentView(), OptionalInt.empty())) {
                pass.setPipeline(pipelines[mode]);
                pass.bindTexture("ColorTexture", colorView, sampler);
                pass.bindTexture("DepthTexture", depth, sampler);
                if (mode == GLASS) pass.bindTexture("BgTexture", bgView, sampler);
                pass.setUniform("HandConfig", ubo);
                pass.draw(0, 3);
            }
            ubo.close();
        } catch (Throwable t) {
            fail(t);
        }
    }

    /** True once a pre-hand frame is available for the glass mode's hidden hand. */
    public static boolean hasBefore() {
        return haveBefore;
    }

    public static boolean isBroken() {
        return broken;
    }

    private static Framebuffer fb() {
        return MinecraftClient.getInstance().getFramebuffer();
    }

    private static void ensure(int w, int h) {
        if (colorTex != null && w == width && h == height) return;
        close();
        if (w <= 0 || h <= 0) return;
        var device = RenderSystem.getDevice();
        int usage = GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING;
        colorTex = device.createTexture("gombal_hand_color", usage, TextureFormat.RGBA8, w, h, 1, 1);
        bgTex = device.createTexture("gombal_hand_bg", usage, TextureFormat.RGBA8, w, h, 1, 1);
        colorView = device.createTextureView(colorTex);
        bgView = device.createTextureView(bgTex);
        device.createCommandEncoder().clearColorTexture(bgTex, 0);
        if (sampler == null)
            sampler = device.createSampler(AddressMode.CLAMP_TO_EDGE, AddressMode.CLAMP_TO_EDGE,
                    FilterMode.NEAREST, FilterMode.NEAREST, 1, OptionalDouble.empty());
        width = w;
        height = h;
    }

    private static void fail(Throwable t) {
        broken = true;
        haveBefore = false;
        thunder.hack.ThunderHack.LOGGER.error("[Gombal] HandsShader disabled: {}", t.toString());
    }

    private static void close() {
        for (GpuTextureView v : new GpuTextureView[]{colorView, bgView})
            try {
                if (v != null) v.close();
            } catch (Throwable ignored) {
            }
        for (GpuTexture t : new GpuTexture[]{colorTex, bgTex})
            try {
                if (t != null) t.close();
            } catch (Throwable ignored) {
            }
        colorTex = bgTex = null;
        colorView = bgView = null;
        width = height = 0;
    }
}
