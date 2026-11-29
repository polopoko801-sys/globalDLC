package thunder.hack.utility.render;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.Identifier;

import java.awt.Color;

/**
 * The brand mark: the client's liquid-glass G.
 *
 * <p>Every earlier version drew the letter - first a hand-made arc with a crossbar, then the glyph of the
 * wordmark's own typeface. Neither could be the real mark: the brand is the rendered glass G, and no font has
 * it. It is drawn from {@link TextureStorage#miniLogo} (128x128, the same sprite the intro animation uses), so
 * the watermark, the ClickGUI sidebar and the menu all show the one logo instead of three approximations of it.
 */
public final class GombalLogo {
    private GombalLogo() {
    }

    /** The texture's own pixel size - the source rect every draw is expressed in. */
    private static final float SOURCE = 128f;

    /** The logo on its own, at whatever size is asked for. */
    public static void draw(DrawContext context, float x, float y, float size, float glow) {
        texture(context, TextureStorage.miniLogo, x, y, size, new Color(255, 255, 255, 255));
    }

    /**
     * The mark on the watermark's glass bar.
     *
     * <p>Additive, because the sprite carries a dark plate behind the glow: drawn normally on a light bar that
     * plate is a grey square, and adding it makes the black backdrop vanish and leaves only the lit glass G.
     */
    public static void drawAdditive(DrawContext context, float x, float y, float size) {
        Color glow = new Color(255, 255, 255, 235);
        Render2DEngine.renderGradientTexture(context, TextureStorage.miniLogo, x, y, size, size,
                0, 0, SOURCE, SOURCE, SOURCE, SOURCE, glow, glow, glow, glow, true);
    }

    /**
     * The mark as a client icon, exactly as the app icon reads: the dark rounded plate with the glass G in it.
     *
     * <p>The plate is drawn here rather than being part of the sprite, so its radius follows the size and the
     * icon stays a rounded square at 16 px and at 64.
     */
    public static void drawIcon(DrawContext context, float x, float y, float size) {
        Render2DEngine.drawRound(context, x, y, size, size, size * 0.28f, new Color(12, 9, 16, 255));
        texture(context, TextureStorage.miniLogo, x + size * 0.04f, y + size * 0.04f, size * 0.92f,
                new Color(255, 255, 255, 255));
    }

    /** How many physical pixels a logo of this size covers, so an icon can pick the closest pre-scaled sprite. */
    public static float screenPixels(DrawContext context, float size) {
        return size * (float) Math.max(1.0, net.minecraft.client.MinecraftClient.getInstance()
                .getWindow().getScaleFactor());
    }

    /** The logo texture itself, for callers that need to feed it to a gradient/textured draw. */
    public static Identifier texture(DrawContext context, float size) {
        return TextureStorage.miniLogo;
    }

    /** One textured quad, aspect kept, alpha carried through. */
    private static void texture(DrawContext context, Identifier id, float x, float y, float size, Color color) {
        if (size <= 0f) return;
        Render2DEngine.renderTexture(context, id, x, y, size, size,
                0, 0, SOURCE, SOURCE, SOURCE, SOURCE, color);
    }
}
