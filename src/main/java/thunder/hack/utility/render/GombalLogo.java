package thunder.hack.utility.render;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.Identifier;
import org.joml.Matrix3x2f;

/**
 * The brand logo - one place so the watermark, the ClickGUI and anything else that shows the brand all draw the
 * same thing.
 *
 * <p>Sharp at any size: the logo ships in 32, 64, 128, 256 and 512 px, each scaled down with high-quality
 * filtering, and the one closest above the size it lands at on screen is drawn. A single 128 px picture shrunk to
 * ~48 px by the GPU (no mipmaps) dropped most of its pixels and came out jagged; blown up for the intro it was soft.
 */
public final class GombalLogo {
    private GombalLogo() {
    }

    private static final int[] SIZES = {32, 64, 128, 256, 512};
    private static final Identifier[] TEXTURES = new Identifier[SIZES.length];

    static {
        for (int i = 0; i < SIZES.length; i++)
            TEXTURES[i] = Identifier.of("gombal", "textures/hud/icons/" + (SIZES[i] == 128 ? "mini_logo.png" : "mini_logo_" + SIZES[i] + ".png"));
    }

    /** How many real screen pixels {@code size} GUI units are in the current pose. */
    public static float screenPixels(DrawContext context, float size) {
        Matrix3x2f m = GuiRender.pose(context);
        float poseScale = (float) Math.sqrt(Math.abs(m.m00() * m.m11() - m.m01() * m.m10()));
        return size * poseScale * (float) MinecraftClient.getInstance().getWindow().getScaleFactor();
    }

    /** The smallest version at least {@code pixels} wide (the largest if none is). */
    public static Identifier texture(float pixels) {
        for (int i = 0; i < SIZES.length; i++) if (SIZES[i] >= pixels) return TEXTURES[i];
        return TEXTURES[TEXTURES.length - 1];
    }

    public static Identifier texture(DrawContext context, float size) {
        return texture(screenPixels(context, size));
    }

    /**
     * @param glow kept for call-site compatibility; the logo no longer draws a glow
     */
    public static void draw(DrawContext context, float x, float y, float size, float glow) {
        Render2DEngine.renderTexture(context, texture(context, size), x, y, size, size, 0, 0, 1, 1, 1, 1);
    }
}
