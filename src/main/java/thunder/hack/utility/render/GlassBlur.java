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
 * BKClient's blur chain for the liquid glass: the frame is copied once, then run through kawase down twice and up
 * twice, exactly as their {@code MipmapCapture}/{@code BlurProgram} does, and the result is what the glass panes
 * sample.
 *
 * <p>The panes used to approximate this inside the pane shader (a hand-rolled three-octave splat per pixel). Doing
 * it here is both closer to BK - one texture() tap per pane pixel, their fragment verbatim - and cheaper: four
 * full-screen passes per frame instead of a dozen taps per glass pixel.
 *
 * <p>Must run while the world is the only thing in the framebuffer, which is where BK blurs too: the HUD and its
 * own panels must never end up in the frost.
 */
public final class GlassBlur {
    private static final RenderPipeline DOWN = pipeline("glass_kawase_down");
    private static final RenderPipeline UP = pipeline("glass_kawase_up");

    private static GpuTexture half, quarter, halfUp, full;
    private static GpuTextureView halfView, quarterView, halfUpView, fullView;
    private static GpuSampler sampler;
    private static int width, height;
    private static boolean broken;

    private GlassBlur() {
    }

    private static RenderPipeline pipeline(String shader) {
        return RenderPipeline.builder()
                .withLocation(Identifier.of("gombal", "pipeline/" + shader))
                .withVertexShader("core/screenquad")
                .withFragmentShader(Identifier.of("gombal", "core/" + shader))
                .withSampler("Scene")
                .withUniform("Blur", UniformType.UNIFORM_BUFFER)
                .withDepthTestFunction(DepthTestFunction.NO_DEPTH_TEST)
                .withDepthWrite(false)
                .withVertexFormat(VertexFormats.EMPTY, VertexFormat.DrawMode.TRIANGLES)
                .build();
    }

    /** False while the chain has never run or has refused to; panes then sample the raw snapshot. */
    public static boolean ready() {
        return !broken && fullView != null;
    }

    public static GpuTextureView view() {
        return fullView;
    }

    public static GpuSampler sampler() {
        return sampler;
    }

    /** One chain per frame. Cheap when nothing changed: the copy plus four quarter/half-screen passes. */
    public static void update() {
        if (broken) return;
        try {
            MinecraftClient mc = MinecraftClient.getInstance();
            Framebuffer fb = mc.getFramebuffer();
            if (fb == null || fb.getColorAttachment() == null) return;
            GpuTexture src = fb.getColorAttachment();
            int w = src.getWidth(0), h = src.getHeight(0);
            if (w <= 0 || h <= 0) return;
            // The frame is already in ScreenCapture's snapshot: use that copy instead of taking a second one, and
            // skip the frame entirely when the snapshot itself failed (panes then sample nothing anyway).
            if (!ScreenCapture.available()) return;
            var source = ScreenCapture.view();
            if (source == null) return;
            if (half == null || width != w || height != h) ensure(w, h);

            var device = RenderSystem.getDevice();
            var enc = device.createCommandEncoder();

            // down: full -> half -> quarter, then up: quarter -> half -> full. BK offsets each pass by a texel of
            // the level it reads, which is what makes the coarser level smear instead of pixelating.
            run(enc, DOWN, source, halfView, 1f / halfW(), 1f / halfH(), 1f, "down 1");
            run(enc, DOWN, halfView, quarterView, 1f / quarterW(), 1f / quarterH(), 1f, "down 2");
            run(enc, UP, quarterView, halfUpView, 1f / halfW(), 1f / halfH(), 1f, "up 1");
            run(enc, UP, halfUpView, fullView, 1f / w, 1f / h, 1f, "up 2");
        } catch (Throwable t) {
            broken = true;
            thunder.hack.ThunderHack.LOGGER.error("[Glass] kawase blur chain disabled, panes fall back to the "
                    + "single-tap snapshot: {}", t.toString());
        }
    }

    private static int halfW() {
        return Math.max(1, width / 2);
    }

    private static int halfH() {
        return Math.max(1, height / 2);
    }

    private static int quarterW() {
        return Math.max(1, width / 4);
    }

    private static int quarterH() {
        return Math.max(1, height / 4);
    }

    private static void run(com.mojang.blaze3d.systems.CommandEncoder enc, RenderPipeline pipeline,
                            GpuTextureView source, GpuTextureView target,
                            float texelX, float texelY, float offset, String label) {
        GpuBuffer ubo;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            var builder = Std140Builder.onStack(stack, 16);
            builder.putVec4(texelX, texelY, offset, 0f);
            ubo = RenderSystem.getDevice().createBuffer(() -> "gombal glass blur " + label,
                    GpuBuffer.USAGE_UNIFORM, builder.get());
        }
        try (RenderPass pass = enc.createRenderPass(() -> "gombal glass blur " + label, target, OptionalInt.empty())) {
            pass.setPipeline(pipeline);
            pass.bindTexture("Scene", source, sampler);
            pass.setUniform("Blur", ubo);
            pass.draw(0, 3);
        } finally {
            ubo.close();
        }
    }

    private static void ensure(int w, int h) {
        close();
        var device = RenderSystem.getDevice();
        int copy = GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING;
        int target = GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING;
        half = device.createTexture("gombal_glass_half", target, TextureFormat.RGBA8,
                Math.max(1, w / 2), Math.max(1, h / 2), 1, 1);
        quarter = device.createTexture("gombal_glass_quarter", target, TextureFormat.RGBA8,
                Math.max(1, w / 4), Math.max(1, h / 4), 1, 1);
        halfUp = device.createTexture("gombal_glass_half_up", target, TextureFormat.RGBA8,
                Math.max(1, w / 2), Math.max(1, h / 2), 1, 1);
        full = device.createTexture("gombal_glass_full", target, TextureFormat.RGBA8, w, h, 1, 1);

        halfView = device.createTextureView(half);
        quarterView = device.createTextureView(quarter);
        halfUpView = device.createTextureView(halfUp);
        fullView = device.createTextureView(full);

        if (sampler == null)
            sampler = device.createSampler(AddressMode.CLAMP_TO_EDGE, AddressMode.CLAMP_TO_EDGE,
                    FilterMode.LINEAR, FilterMode.LINEAR, 0, OptionalDouble.empty());

        width = w;
        height = h;
    }

    private static void close() {
        for (GpuTextureView v : new GpuTextureView[]{halfView, quarterView, halfUpView, fullView})
            try {
                if (v != null) v.close();
            } catch (Throwable ignored) {
            }
        for (GpuTexture t : new GpuTexture[]{half, quarter, halfUp, full})
            try {
                if (t != null) t.close();
            } catch (Throwable ignored) {
            }
        half = quarter = halfUp = full = null;
        halfView = quarterView = halfUpView = fullView = null;
        width = height = 0;
    }
}
