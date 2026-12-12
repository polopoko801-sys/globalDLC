package thunder.hack.features.hud;

import java.util.List;

/**
 * Edge snapping and glue for the HUD.
 *
 * <p>Two behaviours, both of them edges rather than centres, because a HUD is read as a stack of plates:
 * a dragged element is pulled onto a neighbour's edge (and the two side edges line up) instead of being
 * dropped in the general area, and everything that already touches the dragged element is moved with it,
 * so a column of cards that was built once behaves as one piece afterwards.
 *
 * <p>The glue is derived from the layout every frame, not stored: a saved position that is flush is a
 * connection, and pulling an element away (or holding Shift while dragging it) is how a connection is
 * undone. That means a config carries no group bookkeeping, and a layout that was stacked yesterday is
 * still one block today.
 *
 * <p>All rectangles are in scaled screen pixels. A negative width means the element grows to the LEFT of
 * its anchor - the right-half cards do that - so the sign is honoured here rather than at every call site.
 */
public final class HudSnap {
    private HudSnap() {
    }

    /**
     * How close, in pixels, an edge has to come before it jumps onto a neighbour's.
     *
     * <p>Small on purpose: a HUD joins up when you bring two elements together, not when they happen to pass
     * within a finger's width of each other. At nine pixels the cards were grabbing each other across a gap
     * you could see, which read as the drag being fought rather than helped.
     */
    public static final float THRESHOLD = 4f;
    /** How flush two elements have to be to count as stuck together - a saved layout can drift this much. */
    public static final float FLUSH = 3f;
    /** The smallest overlap along the shared side for two edges to belong to each other at all. */
    private static final float OVERLAP = 3f;

    public record Rect(float left, float top, float right, float bottom) {
        public float width() {
            return right - left;
        }

        public float height() {
            return bottom - top;
        }
    }

    /**
     * Where a dragged rectangle should be put, and which of the two edges it landed on.
     *
     * <p>{@code x}/{@code y} are the rectangle's own left/top after the snap, so a caller converts back to
     * its anchor by adding its width where the sign is negative.
     */
    public record Snap(float x, float y, boolean xSnapped, boolean ySnapped, float guideX, float guideY) {
    }

    /** The rectangle of an element anchored at {@code anchorX}/{@code anchorY}, with the sign of the size honoured. */
    public static Rect rectAt(float anchorX, float anchorY, float width, float height) {
        float w = Math.abs(width), h = Math.abs(height);
        float left = width < 0f ? anchorX - w : anchorX;
        float top = height < 0f ? anchorY - h : anchorY;
        return new Rect(left, top, left + w, top + h);
    }

    /**
     * The nearest edge of any neighbour that the moving rectangle is close enough to take.
     *
     * <p>Only sensible pairs are offered: horizontal moves are considered when the two elements are
     * beside each other (their heights overlap), vertical ones when they are stacked. Without that test a
     * card at the top of the screen snapped to one at the bottom, which looked like the element jumping
     * at nothing.
     *
     * <p>Four candidates per axis, so touching edges win over mere alignment when both are in range: our
     * left onto their right (and the reverse), then left-on-left and right-on-right.
     */
    public static Snap resolve(Rect moving, List<Rect> neighbours) {
        float[] bestX = {0f, Float.MAX_VALUE, 0f};   // delta, distance, the edge to draw the guide on
        float[] bestY = {0f, Float.MAX_VALUE, 0f};

        for (Rect other : neighbours) {
            // Only the two candidates that put an edge against an edge. Aligning our left with their left (and
            // right with right, top with top, bottom with bottom) moved an element onto a neighbour it was
            // nowhere near touching - that is the snapping "from a kilometre away" this used to do.
            if (overlap(moving.top(), moving.bottom(), other.top(), other.bottom()) > OVERLAP) {
                offer(bestX, other.right() - moving.left(), other.right());
                offer(bestX, other.left() - moving.right(), other.left());
            }
            if (overlap(moving.left(), moving.right(), other.left(), other.right()) > OVERLAP) {
                offer(bestY, other.bottom() - moving.top(), other.bottom());
                offer(bestY, other.top() - moving.bottom(), other.top());
            }
        }

        boolean snappedX = bestX[1] <= THRESHOLD;
        boolean snappedY = bestY[1] <= THRESHOLD;
        return new Snap(moving.left() + (snappedX ? bestX[0] : 0f),
                moving.top() + (snappedY ? bestY[0] : 0f),
                snappedX, snappedY, bestX[2], bestY[2]);
    }

    private static void offer(float[] best, float delta, float edge) {
        float distance = Math.abs(delta);
        if (distance < best[1]) {
            best[0] = delta;
            best[1] = distance;
            best[2] = edge;
        }
    }

    /**
     * Whether the two rectangles are stuck together: flush along one axis, with a real overlap along the
     * other, and not overlapping each other (two cards lying on top of each other are a mistake, not glue).
     */
    public static boolean touching(Rect a, Rect b) {
        boolean sideBySide = overlap(a.top(), a.bottom(), b.top(), b.bottom()) > OVERLAP;
        boolean stacked = overlap(a.left(), a.right(), b.left(), b.right()) > OVERLAP;

        if (sideBySide && (Math.abs(a.right() - b.left()) <= FLUSH || Math.abs(b.right() - a.left()) <= FLUSH))
            return true;
        return stacked && (Math.abs(a.bottom() - b.top()) <= FLUSH || Math.abs(b.bottom() - a.top()) <= FLUSH);
    }

    /** The rectangle that encloses all of these - what a block must be kept inside the screen by. */
    public static Rect union(List<Rect> rects) {
        float left = Float.MAX_VALUE, top = Float.MAX_VALUE;
        float right = -Float.MAX_VALUE, bottom = -Float.MAX_VALUE;

        for (Rect r : rects) {
            left = Math.min(left, r.left());
            top = Math.min(top, r.top());
            right = Math.max(right, r.right());
            bottom = Math.max(bottom, r.bottom());
        }
        return new Rect(left, top, right, bottom);
    }

    private static float overlap(float aMin, float aMax, float bMin, float bMax) {
        return Math.min(aMax, bMax) - Math.max(aMin, bMin);
    }
}
