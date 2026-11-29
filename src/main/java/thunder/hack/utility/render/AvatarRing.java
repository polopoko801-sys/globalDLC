package thunder.hack.utility.render;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.Identifier;
import org.joml.Matrix3x2f;

import java.awt.Color;

/** Draws a circular avatar from a registered texture, with a soft glass rim. */
public final class AvatarRing {

    private AvatarRing() {}

    /**
     * Draws an avatar disc centred on {@code (cx, cy)} with the given diameter.
     *
     * @param context the draw context
     * @param texture a registered {@code Identifier} for the avatar PNG, or null for no picture
     * @param cx       centre x
     * @param cy       centre y
     * @param diameter full width and height of the square the disc sits in
     * @param tint     colour to multiply the texture by; pass WHITE for the texture's own colours
     */
    public static void draw(DrawContext context, Identifier texture, float cx, float cy, float diameter, Color tint) {
        if (texture == null || diameter <= 0f) return;

        float half = diameter / 2f;
        float left = cx - half, top = cy - half;

        Matrix3x2f pose = GuiRender.pose(context);
        Render2DEngine.renderTexture(context, texture, left, top, diameter, diameter,
                0f, 0f, diameter, diameter, diameter, diameter, tint);
    }

    /** A soft light-catching rim around an avatar disc. Draws AFTER the texture. */
    public static void drawRim(DrawContext context, float cx, float cy, float diameter, float rimWidth, Color rim, float rimStrength) {
        if (diameter <= 0f) return;
        float half = diameter / 2f;
        float x = cx - half - rimWidth, y = cy - half - rimWidth;
        float w = diameter + rimWidth * 2f, h = diameter + rimWidth * 2f;
        Render2DEngine.drawRound(context, x, y, w, h, half + rimWidth, Render2DEngine.injectAlpha(rim, Math.round(255 * Math.clamp(rimStrength, 0f, 1f))));
    }
}
