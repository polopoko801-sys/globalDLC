package thunder.hack.utility.render;

import net.minecraft.client.gui.DrawContext;
import thunder.hack.features.modules.client.HudEditor;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;

/**
 * The glue between HUD panes: where two panes of glass stand close enough, a neck of the same glass is
 * drawn between them, so a stack reads as one liquid surface instead of a pile of separate cards.
 *
 * <p>Every pane of HUD glass registers the rectangle it filled - {@link Render2DEngine#drawRoundedBlur} does
 * that on its own, so an element does not have to know this class exists. At the end of the HUD pass the
 * registered rectangles are paired up: two panes that are within {@link #CONNECT} pixels of each other and
 * share at least {@link #MIN_EDGE} pixels of edge get a neck.
 *
 * <p>The neck is a capsule of the SAME glass (real backdrop blur, the same tint, the same rim), reaching a
 * few pixels into both panes. That is what removes the double border: the parts of each pane's rim that sit
 * inside the join are covered by the neck's body, and only the neck's own outline remains - one continuous
 * edge through the waist.
 *
 * <p>Nothing is animated with state. The neck's strength is a function of the gap itself, so pulling two
 * panes apart thins the join out and lets it go on its own, over the same distance every time, without a
 * jump when a pair stops counting as a pair.
 */
public final class HudGlass {
    private HudGlass() {
    }

    /** A pane of glass: where it was filled, how round its corners are, and how opaque it ended up. */
    private record Pane(float x, float y, float w, float h, float radius, float alpha) {
        float right() {
            return x + w;
        }

        float bottom() {
            return y + h;
        }
    }

    /** How far apart two panes can be and still flow into one another. */
    private static final float CONNECT = 8f;
    /** The least shared edge a join needs - two panes that merely brush a corner should not grow a neck. */
    private static final float MIN_EDGE = 9f;
    /** How far a neck reaches into each pane, so their own rounded corners are swallowed by it. */
    private static final float REACH = 6f;
    /** Most necks in one frame: a crowded HUD must not turn into a hundred extra glass passes. */
    private static final int MAX_NECKS = 16;
    /** Softest a neck gets before it is thin enough to stop drawing. */
    private static final float MIN_STRENGTH = 0.16f;

    private static final List<Pane> panes = new ArrayList<>();
    /** Set while the necks themselves are drawn, so the glass they use does not register as a new pane. */
    private static boolean drawing;

    /** Starts a frame: the panes of the previous frame are forgotten. */
    public static void begin() {
        panes.clear();
    }

    /**
     * A pane of glass was just drawn. Called from the glass renderer itself - a caller never has to decide
     * whether it wants to be part of a joined surface.
     */
    public static void note(float x, float y, float w, float h, float radius, float alpha) {
        if (drawing || w <= 1f || h <= 1f || alpha <= 0.02f) return;
        if (panes.size() >= 96) return;
        panes.add(new Pane(x, y, w, h, radius, alpha));
    }

    /** Closes the frame: draws the necks between the panes collected since {@link #begin()}. */
    public static void end(DrawContext context) {
        try {
            if (panes.size() < 2) return;
            drawing = true;
            connect(context);
        } finally {
            drawing = false;
            panes.clear();
        }
    }

    private static void connect(DrawContext context) {
        int drawn = 0;
        for (int i = 0; i < panes.size() && drawn < MAX_NECKS; i++) {
            Pane a = panes.get(i);
            for (int j = i + 1; j < panes.size() && drawn < MAX_NECKS; j++) {
                Pane b = panes.get(j);
                if (above(context, a, b) || above(context, b, a)
                        || beside(context, a, b) || beside(context, b, a)) drawn++;
            }
        }
    }

    /** {@code top} sits over {@code bottom}: a vertical neck between them. */
    private static boolean above(DrawContext context, Pane top, Pane bottom) {
        float gap = bottom.y() - top.bottom();
        if (gap < -1.5f || gap > CONNECT) return false;

        float x0 = Math.max(top.x(), bottom.x());
        float x1 = Math.min(top.right(), bottom.right());
        if (x1 - x0 < MIN_EDGE) return false;

        float strength = strength(gap);
        if (strength < MIN_STRENGTH) return false;

        // narrower than the shared edge, so the join reads as a waist rather than as a plug
        float width = Math.clamp((x1 - x0) * 0.62f, 12f, 44f);
        bridge(context, (x0 + x1) / 2f - width / 2f, top.bottom() - REACH,
                width, Math.max(1f, gap) + REACH * 2f, strength);
        return true;
    }

    /** {@code left} sits beside {@code right}: the same neck, turned. */
    private static boolean beside(DrawContext context, Pane left, Pane right) {
        float gap = right.x() - left.right();
        if (gap < -1.5f || gap > CONNECT) return false;

        float y0 = Math.max(left.y(), right.y());
        float y1 = Math.min(left.bottom(), right.bottom());
        if (y1 - y0 < MIN_EDGE) return false;

        float strength = strength(gap);
        if (strength < MIN_STRENGTH) return false;

        float height = Math.clamp((y1 - y0) * 0.62f, 12f, 44f);
        bridge(context, left.right() - REACH, (y0 + y1) / 2f - height / 2f,
                Math.max(1f, gap) + REACH * 2f, height, strength);
        return true;
    }

    /** How solid the join is at this gap: full while the panes touch, thinning out as they part. */
    private static float strength(float gap) {
        return Math.clamp(1f - Math.max(0f, gap) / CONNECT * 0.8f, 0f, 1f);
    }

    /**
     * One neck, in the same glass as the panes either side of it.
     *
     * <p>No drop shadow: a shadow inside the join would draw a dark seam exactly where the two surfaces are
     * supposed to be one. The capsule's rounded ends are hidden inside the panes, so the only editable part is
     * the smooth waist across the gap - which is the whole effect.
     */
    private static void bridge(DrawContext context, float x, float y, float w, float h, float strength) {
        float radius = Math.max(2f, Math.min(w, h) / 2f * 0.92f);
        Render2DEngine.drawRoundedBlurNoShadow(context, x, y, w, h, radius, strength);

        // the joined surface answers the cursor: a faint wash of the HUD accent over the waist
        if (hovered(x, y, w, h))
            Render2DEngine.drawRound(context, x, y, w, h, radius,
                    Render2DEngine.injectAlpha(HudEditor.getColor(0), Math.round(30 * strength)));
    }

    /** True when the cursor is inside this neck and the game is not grabbing the mouse for the camera. */
    private static boolean hovered(float x, float y, float w, float h) {
        var client = net.minecraft.client.MinecraftClient.getInstance();
        if (client.currentScreen == null && !client.mouse.isCursorLocked()) {
            // the HUD editor and chat unlock the cursor; in play the camera has it and nothing can hover
            return false;
        }
        double mx = client.mouse.getX() / Render3DEngine.getScaleFactor();
        double my = client.mouse.getY() / Render3DEngine.getScaleFactor();
        return mx >= x && mx <= x + w && my >= y && my <= y + h;
    }
}
