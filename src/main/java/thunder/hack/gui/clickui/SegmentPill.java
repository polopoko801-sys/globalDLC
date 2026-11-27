package thunder.hack.gui.clickui;

import thunder.hack.utility.render.animation.AnimationUtility;

/**
 * The selection pill of a segmented switch (Liquid Glass | Matt, Rynek | Auto Sell, ...): when the choice changes
 * it glides to the new option, the leading edge running ahead and the trailing edge following, so it stretches
 * toward the new option in flight and settles back to its size - the same motion as the sidebar's tab pill.
 *
 * <p>Edges are kept relative to an origin (the switch's left edge), so a window sliding or scaling around the
 * switch does not make the pill chase it.
 */
final class SegmentPill {
    private float left = Float.NaN, right;

    /**
     * @param origin the switch's left edge this frame
     * @param tx     the selected option's left edge
     * @param tw     the selected option's width
     * @return the pill's {x, width} for this frame
     */
    float[] step(float origin, float tx, float tw) {
        float l = tx - origin, r = l + tw;
        if (Float.isNaN(left)) {
            left = l;
            right = r;
        }
        boolean toRight = r > right;
        left = AnimationUtility.fast(left, l, toRight ? 11f : 20f);
        right = AnimationUtility.fast(right, r, toRight ? 20f : 11f);
        float x = Math.min(left, right - tw * 0.6f);
        return new float[]{origin + x, Math.max(tw * 0.6f, right - x)};
    }

    /** How much of [x, x + w] the pill covers right now, 0..1 (for fading an option's label in and out). */
    float cover(float origin, float x, float w) {
        if (Float.isNaN(left)) return 0f;
        float c = Math.min(origin + right, x + w) - Math.max(origin + left, x);
        return Math.max(0f, Math.min(1f, c / w));
    }
}
