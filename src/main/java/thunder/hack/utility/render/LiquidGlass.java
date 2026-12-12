package thunder.hack.utility.render;

import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gl.UniformType;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import org.joml.Matrix3x2f;

/**
 * BKClient's liquid glass, drawn through a GUI pipeline.
 *
 * <p>The shader is BK's own ({@code core/glass_pane}): a superellipse SDF for the pane, refraction through a
 * fake IOR, a Fresnel rim, the chromatic split and the two diagonal glares. What changed is how it gets on screen.
 * BK runs it with raw GL calls from inside the GUI frame, which 1.21.6+ does not allow - that path took this
 * client's process down, which is why the glass was a flat approximation for a while. Here the pane is an
 * ordinary recorded GUI quad ({@link GuiRender#texturedView}) whose fragment shader samples the frame snapshot
 * ({@link ScreenCapture}): it is drawn in order with every other GUI element, and it works at any GUI scale or
 * pose because the pane's size is recovered from the derivative of its local coordinate.
 *
 * <p>Per-pane scalars ride in the vertex colour: r = radius / short side, g = opacity, b = distortion (or
 * -glare on the glare pass), a = chromatic. BK's constant parts (FresnelPower 2, Fresnel colour white,
 * BaseAlpha 0.16, FresnelAlpha 0.78, FresnelMix 1, CornerSmoothness 2) are the shader's literals.
 */
public final class LiquidGlass {
    private static final RenderPipeline PANE = build("glass_pane");

    private LiquidGlass() {
    }

    private static RenderPipeline build(String shader) {
        RenderPipeline base = RenderPipelines.GUI_TEXTURED;
        RenderPipeline.Builder b = RenderPipeline.builder()
                .withLocation(Identifier.of("gombal", "pipeline/" + shader))
                .withVertexShader(base.getVertexShader())
                .withFragmentShader(Identifier.of("gombal", "core/" + shader))
                .withVertexFormat(base.getVertexFormat(), base.getVertexFormatMode())
                .withDepthTestFunction(base.getDepthTestFunction())
                .withCull(false)
                .withDepthWrite(false)
                .withBlend(BlendFunction.TRANSLUCENT);
        base.getSamplers().forEach(b::withSampler);
        boolean globals = false;
        for (RenderPipeline.UniformDescription u : base.getUniforms()) {
            if (u.name().equals("Globals")) globals = true;
            if (u.textureFormat() != null) b.withUniform(u.name(), u.type(), u.textureFormat());
            else b.withUniform(u.name(), u.type());
        }
        if (!globals) b.withUniform("Globals", UniformType.UNIFORM_BUFFER);
        return b.build();
    }

    /** False once the GPU has refused this once, so every later pane draws the flat fallback instead. */
    private static boolean broken;

    public static boolean draw(DrawContext context, float x, float y, float w, float h, float radius, float alpha) {
        if (broken || alpha <= 0.01f || w <= 0f || h <= 0f) return false;
        // BK samples BlurProgram's texture, which is the frame after its kawase chain. That chain now runs once per
        // frame in GlassBlur; the raw snapshot is only the fallback when it could not be built.
        com.mojang.blaze3d.textures.GpuTextureView source;
        net.minecraft.client.gl.GpuSampler sourceSampler;
        if (GlassBlur.ready()) {
            source = GlassBlur.view();
            sourceSampler = GlassBlur.sampler();
        } else {
            ScreenCapture.capture();
            if (!ScreenCapture.available()) return false;
            source = ScreenCapture.view();
            sourceSampler = ScreenCapture.sampler();
        }
        try {
            var cg = thunder.hack.core.manager.client.ModuleManager.clickGui;
            // BK's defaults, straight from its Interface module: distortion 0.3, glare 0.2.
            float distort = cg == null ? 0.3f : MathHelper.clamp(cg.glassDistortion.getValue(), 0f, 1f);
            float glare = cg == null ? 0.2f : MathHelper.clamp(cg.glassGlare.getValue(), 0f, 1f);
            float radiusFrac = MathHelper.clamp(radius / Math.max(1f, Math.min(w, h)), 0f, 0.5f);
            alpha = MathHelper.clamp(alpha, 0f, 1f);

            // One quad: BK's glare is part of the same fragment (finalColor += waterGlare, finalAlpha = max(...)),
            // so the second pass this used to submit is gone and the pane is one draw call again.
            Matrix3x2f pose = GuiRender.pose(context);
            quad(context, source, sourceSampler, pose, x, y, w, h, pack(radiusFrac, alpha, distort, glare));
            return true;
        } catch (Throwable error) {
            broken = true;
            thunder.hack.ThunderHack.LOGGER.warn("[Glass] Liquid glass shader failed - panes fall back to a flat fill: {}", error.toString());
            return false;
        }
    }

    /** One recorded pane: local 0..1 coordinates in the uv, the scalars in a constant vertex colour. */
    private static void quad(DrawContext context, com.mojang.blaze3d.textures.GpuTextureView source,
                             net.minecraft.client.gl.GpuSampler sourceSampler,
                             Matrix3x2f pose, float x, float y, float w, float h, int argb) {
        GuiRender.texturedView(context, PANE, source, sourceSampler,
                Render2DEngine.currentClip(), vc -> {
            GuiRender.vertexTex(vc, pose, x, y, 0f, 0f, argb);
            GuiRender.vertexTex(vc, pose, x, y + h, 0f, 1f, argb);
            GuiRender.vertexTex(vc, pose, x + w, y + h, 1f, 1f, argb);
            GuiRender.vertexTex(vc, pose, x + w, y, 1f, 0f, argb);
        });
    }

    /** r = radius / short side, g = GlobalAlpha, b = DistortStrength, a = GlareStrength - BK's uniform set. */
    private static int pack(float radiusFrac, float alpha, float distort, float glare) {
        int r = Math.round(MathHelper.clamp(radiusFrac, 0f, 1f) * 255f);
        int g = Math.round(MathHelper.clamp(alpha, 0f, 1f) * 255f);
        int b = Math.round(MathHelper.clamp(distort, 0f, 1f) * 255f);
        int a = Math.round(MathHelper.clamp(glare, 0f, 1f) * 255f);
        return (a << 24) | (b << 16) | (g << 8) | r;
    }
}
