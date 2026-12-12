package thunder.hack.utility.render;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.Identifier;
import java.awt.Color;

/** Site logo shown in the main menu footer next to the wallpaper uploader. */
public final class CloudanLogo {

    private CloudanLogo() {}

    /** Identifier for the small logo disc. Registered on first use. */
    public static Identifier texture() {
        return Identifier.of("gombal", "textures/gui/elements/th");
    }

    /**
     * Draws the site logo as a small rounded square with a faint glass rim.
     *
     * @param context  draw context
     * @param cx       centre x
     * @param cy       centre y
     * @param size     side length of the square the disc sits in
     * @param tint     colour to multiply the logo by; pass WHITE for the logo's own colours
     * @param rimColor rim colour
     * @param rim      rim strength 0..1
     * @param alpha    overall alpha
     */
    public static void draw(DrawContext context, float cx, float cy, float size, Color tint, Color rimColor, float rim, float alpha) {
        if (size <= 0f || alpha <= 0.01f) return;
        Identifier tex = texture();
        Color t = Render2DEngine.injectAlpha(tint, Math.round(255 * alpha));
        AvatarRing.draw(context, tex, cx, cy, size, t);
        AvatarRing.drawRim(context, cx, cy, size, size * 0.06f, Render2DEngine.injectAlpha(rimColor, Math.round(255 * alpha * rim)), rim);
    }
}
