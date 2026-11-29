package thunder.hack.systems.cosmetics.render;

/**
 * BK Client's cosmetic clock: one delta per rendered frame, no matter how many passes ask for it.
 *
 * <p>A replay pass (for example the Hands Shader drawing the frame a second time) may render the same visual
 * frame more than once; it must reuse the frozen pose rather than advance the animation again, or the rig would
 * run at double speed in exactly the setups that replay.
 */
public final class CosmeticAnimationClock {
    private long frame = Long.MIN_VALUE;
    private long nanos;

    public float advance(long visualFrame, long now, boolean paused) {
        if (frame == visualFrame) return 0;
        if (visualFrame != frame + 1) nanos = 0;
        frame = visualFrame;
        float dt = nanos == 0 || paused ? 0 : Math.clamp((now - nanos) / 1_000_000_000f, 0, .25f);
        nanos = now;
        return dt;
    }

    public void reset() {
        frame = Long.MIN_VALUE;
        nanos = 0;
    }
}
