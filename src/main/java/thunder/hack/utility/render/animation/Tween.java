package thunder.hack.utility.render.animation;

/**
 * A number that chases a target over a fixed time, shaped by an {@link Easing}, optionally after a delay.
 *
 * <p>{@link Animation} is the on/off version - it always runs towards 0 or 1 and back. This one takes any
 * target and any starting value, which is what a list row needs: a row's fade is retargeted the moment its
 * module is switched on or off, often while it is still moving the other way.
 *
 * <p>Retargeting starts from wherever the value is right now, so a reversal never snaps; calling {@link #to}
 * again with the same target is a no-op, which makes it safe to call every frame and lets a delay be given
 * once, on the frame the target actually changed.
 */
public final class Tween {
    private final Easing easing;
    private float duration;
    private float delay;
    private float from, to, value, elapsed;
    private boolean running;

    public Tween(float initial) {
        this(initial, 0.24f, Easing.CubicOut);
    }

    public Tween(float initial, float durationSeconds, Easing easing) {
        this.value = initial;
        this.from = initial;
        this.to = initial;
        this.duration = Math.max(0.001f, durationSeconds);
        this.easing = easing;
    }

    /** Length of the next run. */
    public Tween duration(float seconds) {
        this.duration = Math.max(0.001f, seconds);
        return this;
    }

    public Tween to(float target) {
        return to(target, 0f);
    }

    /**
     * Starts moving towards {@code target}; {@code delaySeconds} only matters when the target really changes.
     */
    public Tween to(float target, float delaySeconds) {
        boolean same = Math.abs(target - to) < 1e-4f;
        if (same && (running || Math.abs(value - target) < 1e-4f)) return this;

        from = value;
        to = target;
        elapsed = 0f;
        delay = Math.max(0f, delaySeconds);
        running = true;
        if (Math.abs(to - from) < 1e-4f && delay <= 0f) {
            value = to;
            running = false;
        }
        return this;
    }

    /** Jumps to a value, cancelling anything in flight. */
    public Tween snap(float v) {
        value = v;
        from = v;
        to = v;
        elapsed = 0f;
        delay = 0f;
        running = false;
        return this;
    }

    /** Advances by the real frame time and returns the eased value (which may overshoot with a spring curve). */
    public float update() {
        if (!running) return value;

        float dt = AnimationUtility.deltaTime();
        if (delay > 0f) {
            delay -= dt;
            if (delay > 0f) return value;
            // whatever is left of this frame after the delay still moves the value
            dt = -delay;
            delay = 0f;
        }

        elapsed += dt;
        float t = Math.min(1f, elapsed / duration);
        value = from + (to - from) * easing.apply(t);
        if (t >= 1f) {
            value = to;
            running = false;
        }
        return value;
    }

    public float value() {
        return value;
    }

    public boolean isRunning() {
        return running;
    }

    /** True when the value has arrived at {@code target} and is not moving. */
    public boolean isAt(float target) {
        return !running && Math.abs(value - target) < 1e-3f;
    }
}
