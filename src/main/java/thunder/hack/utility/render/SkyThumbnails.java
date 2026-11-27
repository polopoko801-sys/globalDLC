package thunder.hack.utility.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.AddressMode;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.textures.TextureFormat;
import net.minecraft.client.gl.GpuSampler;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gui.DrawContext;
import org.joml.Matrix3x2f;
import org.joml.Matrix4f;
import thunder.hack.core.manager.client.ModuleManager;
import thunder.hack.features.modules.render.CustomSky;

import java.util.HashMap;
import java.util.Map;
import java.util.OptionalDouble;

/**
 * Live thumbnails of the Custom Sky modes for the mode list in the click GUI: each one is the sky shader itself
 * (CustomSkyRenderer.renderTo, with the module's own settings for that mode) drawn into a small texture through a
 * camera looking up at the sky - so a thumbnail is exactly the sky you would get, moving like it does.
 *
 * <p>Only the thumbnails on screen are rendered, each at most ~25 times a second.
 */
public final class SkyThumbnails {
    private SkyThumbnails() {
    }

    private static final int W = 160, H = 90;
    private static final long REFRESH_MS = 40L;

    private record Thumb(GpuTexture texture, GpuTextureView view, long[] renderedAt) {
    }

    private static final Map<CustomSky.SkyMode, Thumb> THUMBS = new HashMap<>();
    private static GpuTexture white;
    private static GpuTextureView whiteView;
    private static GpuSampler sampler;
    private static boolean failed;

    /** Draws the thumbnail of {@code mode} at (x, y, w, h); returns false when there is none (Vanilla, no shader). */
    public static boolean draw(DrawContext ctx, CustomSky.SkyMode mode, float x, float y, float w, float h) {
        GpuTextureView view = get(mode);
        if (view == null) return false;
        Matrix3x2f pose = GuiRender.pose(ctx);
        // the render target's rows run bottom-up, so v is flipped
        GuiRender.texturedView(ctx, RenderPipelines.GUI_TEXTURED, view, sampler, Render2DEngine.currentClip(), vc -> {
            GuiRender.vertexTex(vc, pose, x, y, 0f, 1f, -1);
            GuiRender.vertexTex(vc, pose, x, y + h, 0f, 0f, -1);
            GuiRender.vertexTex(vc, pose, x + w, y + h, 1f, 0f, -1);
            GuiRender.vertexTex(vc, pose, x + w, y, 1f, 1f, -1);
        });
        return true;
    }

    private static GpuTextureView get(CustomSky.SkyMode mode) {
        CustomSky sky = ModuleManager.customSky;
        if (failed || sky == null || mode == CustomSky.SkyMode.Vanilla || CustomSkyRenderer.isBroken()) return null;
        try {
            var device = RenderSystem.getDevice();
            if (white == null) {
                white = device.createTexture("gombal_sky_thumb_white",
                        GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_RENDER_ATTACHMENT,
                        TextureFormat.RGBA8, 1, 1, 1, 1);
                whiteView = device.createTextureView(white);
                device.createCommandEncoder().clearColorTexture(white, 0xFFFFFFFF);
                sampler = device.createSampler(AddressMode.CLAMP_TO_EDGE, AddressMode.CLAMP_TO_EDGE,
                        FilterMode.LINEAR, FilterMode.LINEAR, 1, OptionalDouble.empty());
            }
            Thumb t = THUMBS.get(mode);
            if (t == null) {
                GpuTexture tex = device.createTexture("gombal_sky_thumb_" + mode.name(),
                        GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_COPY_DST,
                        TextureFormat.RGBA8, W, H, 1, 1);
                t = new Thumb(tex, device.createTextureView(tex), new long[]{0L});
                THUMBS.put(mode, t);
            }
            long now = System.currentTimeMillis();
            if (now - t.renderedAt()[0] >= REFRESH_MS) {
                t.renderedAt()[0] = now;
                device.createCommandEncoder().clearColorTexture(t.texture(), 0xFF000000);
                float phase = (now % 1_000_000L) / 1000f * sky.thumbnailSpeed();
                CustomSky.SkyMode drawn = mode == CustomSky.SkyMode.Custom ? sky.customAsSkyMode() : mode;
                // a camera looking 30 degrees up, 75 degrees wide: mostly sky, a little of the horizon
                Matrix4f proj = new Matrix4f().perspective((float) Math.toRadians(75), W / (float) H, 0.05f, 1000f);
                Matrix4f view = new Matrix4f().rotateX((float) Math.toRadians(-30)).rotateY((float) Math.toRadians(180));
                CustomSkyRenderer.renderTo(sky.params(drawn, phase), proj, view, t.view(), whiteView);
            }
            return t.view();
        } catch (Throwable e) {
            failed = true;
            thunder.hack.ThunderHack.LOGGER.error("[GlobalDLC] sky thumbnails disabled: {}", e.toString());
            return null;
        }
    }
}
