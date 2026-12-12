package thunder.hack.gui.mainmenu;

import net.minecraft.client.gui.DrawContext;
import org.jetbrains.annotations.NotNull;
import thunder.hack.gui.font.FontRenderers;
import thunder.hack.utility.render.Render2DEngine;
import thunder.hack.utility.render.core.CloudanAnimationEngine;

import java.awt.Color;

/**
 * One circular glass button in the menu's navigation row.
 *
 * <p>Each button owns its own hover value and nothing else - position and size are passed in every frame, so
 * the row can re-centre and re-scale for the window without any button holding a stale layout. That is what
 * makes the row work unchanged from 1280x720 up to 4K and across GUI scales.
 *
 * <p><b>The glass.</b> A translucent dark disc, a hairline rim that is brighter along the top than the bottom,
 * and a soft shadow underneath. The rim is the part that sells it: a flat disc with a uniform border reads as
 * a sticker, while a rim that catches light on one edge reads as a curved surface.
 *
 * <p>Hover grows the button, lifts its fill, brightens the icon and fades a label in underneath. The growth is
 * eased through {@link CloudanAnimationEngine#approach} on real elapsed time, so it feels the same at 60fps
 * and at 240 - a per-frame lerp would make the animation speed depend on the framerate.
 */
public final class CircleButton {

    /** What the button does, which also picks its glyph. */
    public enum Kind {
        SINGLEPLAYER, MULTIPLAYER, SETTINGS, EXIT, PROFILE
    }

    private final Kind kind;
    private final String label;
    private final Runnable action;

    /** 0 idle, 1 fully hovered. Eased, not snapped. */
    private float hover;
    private long lastFrame;

    /** Where it was drawn last, for hit testing. */
    private float x, y, radius;

    public CircleButton(Kind kind, @NotNull String label, @NotNull Runnable action) {
        this.kind = kind;
        this.label = label;
        this.action = action;
    }

    public String label() {
        return label;
    }

    /**
     * Draws the button centred on ({@code cx}, {@code cy}).
     *
     * @param progress this button's own staggered 0..1 - it enters from the left as this runs up
     * @param alpha    the row's overall opacity
     */
    public void render(DrawContext context, float cx, float cy, float size, int mouseX, int mouseY,
                       float progress, float alpha) {
        long now = System.currentTimeMillis();
        float delta = lastFrame == 0L ? 16f : Math.min(250f, now - lastFrame);
        lastFrame = now;

        // The entry: slides in from the left and fades up. The offset is proportional to the button size so
        // the motion looks the same however large the row has been scaled.
        float entry = 1f - progress;
        float slide = -entry * size * 2.2f;
        float shown = Math.clamp(alpha * progress, 0f, 1f);
        if (shown <= 0.01f) {
            radius = 0f;
            return;
        }

        float drawX = cx + slide;

        boolean over = progress > 0.75f && inside(mouseX, mouseY, drawX, cy, size / 2f + 3f);
        hover = CloudanAnimationEngine.approach(hover, over ? 1f : 0f, 90f, delta);

        // Grows only slightly: a glass control should feel like it leans towards the cursor, not jump.
        float radiusNow = (size / 2f) * (1f + hover * 0.06f);

        this.x = drawX;
        this.y = cy;
        this.radius = radiusNow;

        float diameter = radiusNow * 2f;
        float left = drawX - radiusNow, top = cy - radiusNow;

        /* The same pane as every other panel in the menu: the wallpaper blurred under a neutral smoky veil. */
        MenuGlass.draw(context, left, top, diameter, diameter, radiusNow, shown, hover);

        float glyph = diameter * 0.58f;
        Color icon = new Color(255, 255, 255, Math.round((228 + 27 * hover) * shown));
        drawGlyph(context, drawX, cy, glyph, icon);

        /* The label fades in under the button only while hovered - a row of five permanent captions is
         * clutter, and the icons are recognisable enough to not need them at rest. */
        if (hover > 0.02f) {
            float labelAlpha = hover * shown;
            float width = FontRenderers.sf_medium_mini.getStringWidth(label);
            FontRenderers.sf_medium_mini.drawString(context, label,
                    drawX - width / 2f, cy + radiusNow + 7f,
                    new Color(255, 255, 255, Math.round(230 * labelAlpha)).getRGB());
        }
    }

    /* ------------------------------------------------------------------ */
    /* Glyphs                                                              */
    /* ------------------------------------------------------------------ */

    /* ------------------------------------------------------------------ */
    /* Icon grid                                                           */
    /* ------------------------------------------------------------------ */

    /**
     * Every glyph is drawn on the same 24x24 grid and with the same stroke weight.
     *
     * <p>That is the whole reason they look like a set rather than five drawings. The previous versions each
     * picked their own proportions - a filled torso here, an eighth of the size for a tooth there - so the
     * person was heavy, the gear was spiky and nothing shared a line weight. Now a coordinate means the same
     * thing in all five, the stroke is one number, and anything built from {@link #stroke} and {@link #at}
     * automatically matches everything else.
     *
     * <p>Outlines rather than solid shapes: a thin even line is what reads as a modern icon at this size, and
     * it keeps the middle of the button open so the glass behind shows through.
     */
    private static final float GRID = 24f;

    /** Grid coordinate to screen coordinate. */
    private static float at(float centre, float size, float grid) {
        return centre + (grid - GRID / 2f) / GRID * size;
    }

    /** One line weight for every glyph, scaled with the button and never thinner than a pixel. */
    private static float stroke(float size) {
        return Math.max(1f, size * (1.7f / GRID));
    }

    /** A straight stroke between two grid points. */
    private static void line(DrawContext context, float cx, float cy, float size,
                             float x1, float y1, float x2, float y2, Color color) {
        Render2DEngine.thickLine(context,
                at(cx, size, x1), at(cy, size, y1),
                at(cx, size, x2), at(cy, size, y2),
                stroke(size), color);
    }

    /** A filled disc centred on a grid point. */
    private static void disc(DrawContext context, float cx, float cy, float size,
                             float gx, float gy, float radius, Color color) {
        float r = radius / GRID * size;
        float x = at(cx, size, gx), y = at(cy, size, gy);
        Render2DEngine.drawRound(context, x - r, y - r, r * 2f, r * 2f, r, color);
    }

    /**
     * A ring, stamped out of small discs along its centreline.
     *
     * <p>This is the only way to get a ring with an open middle out of filled primitives. Drawing a disc and
     * painting its centre back over works only when the colour behind is known, and here it is not: the
     * button is glass over the wallpaper, so that "hole" always came out as a black dot in the middle of the
     * icon. A chain of overlapping discs follows the circle and leaves the middle alone, so the glass shows
     * straight through - a real hole, not a dark one.
     *
     * @param radius  centreline radius, in grid units
     * @param from    start of the sweep in degrees, 0 = three o'clock (screen y is down)
     * @param to      end of the sweep in degrees; 360 sweeps the full circle
     */
    private static void band(DrawContext context, float cx, float cy, float size,
                             float gx, float gy, float radius, float thickness,
                             float from, float to, Color color) {
        float r = radius / GRID * size;
        float width = Math.max(1f, thickness / GRID * size);
        float dot = width / 2f;
        float centreX = at(cx, size, gx), centreY = at(cy, size, gy);
        float sweep = to - from;
        // one stamp every 0.6 of a disc: spaced further apart and the ring turns into a dotted line
        float stepDegrees = (float) Math.toDegrees(dot * 0.6 / Math.max(0.5f, r));
        int stamps = Math.max(3, Math.round(Math.abs(sweep) / Math.max(2f, stepDegrees)));
        for (int i = 0; i <= stamps; i++) {
            double a = Math.toRadians(from + sweep * i / (float) stamps);
            float x = centreX + (float) Math.cos(a) * r;
            float y = centreY + (float) Math.sin(a) * r;
            Render2DEngine.drawRound(context, x - dot, y - dot, dot * 2f, dot * 2f, dot, color);
        }
    }

    /** A filled rounded bar between two grid points, used for limbs and stems. */
    private static void bar(DrawContext context, float cx, float cy, float size,
                            float gx, float gy, float w, float h, float round, Color color) {
        float x = at(cx, size, gx), y = at(cy, size, gy);
        float ww = w / GRID * size, hh = h / GRID * size;
        Render2DEngine.drawRound(context, x - ww / 2f, y - hh / 2f, ww, hh, round / GRID * size, color);
    }

    /* ------------------------------------------------------------------ */
    /* Glyphs                                                              */
    /* ------------------------------------------------------------------ */

    /**
     * The glyphs, as SOLID shapes.
     *
     * <p>Outlines were the first attempt and they simply do not survive at this scale - see {@link #ring}. The
     * reference these are modelled on uses filled white symbols for the same reason: at forty pixels a glyph
     * is read by its silhouette, not by its line work.
     */
    private void drawGlyph(DrawContext context, float cx, float cy, float size, Color color) {
        switch (kind) {
            case SINGLEPLAYER -> person(context, cx, cy, size, color);
            case MULTIPLAYER -> {
                // The back figure is offset, smaller and dimmer. Two identical copies side by side read as a
                // pair of unrelated icons; one tucked behind the other reads as a group.
                person(context, cx - size * 0.17f, cy + size * 0.02f, size * 0.74f,
                        Render2DEngine.injectAlpha(color, Math.round(color.getAlpha() * 0.6f)));
                person(context, cx + size * 0.15f, cy, size * 0.9f, color);
            }
            case SETTINGS -> gear(context, cx, cy, size, color);
            case EXIT -> power(context, cx, cy, size, color);
            case PROFILE -> badge(context, cx, cy, size, color);
        }
    }

    /** A filled head over filled shoulders. */
    private static void person(DrawContext context, float cx, float cy, float size, Color color) {
        disc(context, cx, cy, size, 12f, 8f, 4.1f, color);
        // The shoulders are wide, low and rounded at the top - a tall pill would read as a bottle.
        bar(context, cx, cy, size, 12f, 17.5f, 13f, 8f, 3.6f, color);
    }

    /** A cog: a band with an open middle, plus eight teeth. */
    private static void gear(DrawContext context, float cx, float cy, float size, Color color) {
        for (int i = 0; i < 8; i++) {
            double angle = Math.toRadians(i * 45.0);
            float dx = (float) Math.sin(angle), dy = -(float) Math.cos(angle);
            bar(context, cx, cy, size, 12f + dx * 8.6f, 12f + dy * 8.6f, 4.2f, 4.2f, 1.2f, color);
        }

        // 7.4 outer, 3.1 thick -> a centreline of 5.85, so the band spans 4.3 .. 7.4 and the middle stays open
        band(context, cx, cy, size, 12f, 12f, 5.85f, 3.1f, 0f, 360f, color);
    }

    /** The power symbol: a thick broken ring with a stem standing in the gap. */
    private static void power(DrawContext context, float cx, float cy, float size, Color color) {
        // 7.6 outer, 2.9 thick -> centreline 6.15; the sweep skips the top 50 degrees where the stem sits
        band(context, cx, cy, size, 12f, 13f, 6.15f, 2.9f, -65f, 245f, color);
        bar(context, cx, cy, size, 12f, 7.4f, 2.9f, 9f, 1.4f, color);
    }

    /** A person inside a ring - a profile picture, which is what distinguishes it from Singleplayer. */
    private static void badge(DrawContext context, float cx, float cy, float size, Color color) {
        // 11 outer, 2.4 thick -> centreline 9.8
        band(context, cx, cy, size, 12f, 12f, 9.8f, 2.4f, 0f, 360f, color);
        disc(context, cx, cy, size, 12f, 9.4f, 3f, color);
        bar(context, cx, cy, size, 12f, 16.6f, 9.4f, 5.8f, 2.6f, color);
    }

    /* ------------------------------------------------------------------ */
    /* Input                                                               */
    /* ------------------------------------------------------------------ */

    private static boolean inside(double mx, double my, float cx, float cy, float radius) {
        double dx = mx - cx, dy = my - cy;
        return dx * dx + dy * dy <= radius * radius;
    }

    public boolean covers(double mx, double my) {
        return radius > 0f && inside(mx, my, x, y, radius + 2f);
    }

    public boolean click(double mx, double my) {
        if (!covers(mx, my)) return false;
        action.run();
        return true;
    }

    /** Clears the hover so the button does not animate from a stale state when the menu reopens. */
    public void reset() {
        hover = 0f;
        lastFrame = 0L;
        radius = 0f;
    }
}
