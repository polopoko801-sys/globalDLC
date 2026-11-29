package thunder.hack.features.hud.impl;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.Formatting;
import thunder.hack.features.hud.HudElement;
import thunder.hack.gui.font.FontRenderers;
import thunder.hack.setting.Setting;
import thunder.hack.utility.render.BkLiquidGlass;
import thunder.hack.utility.render.Render2DEngine;

import java.awt.Color;

/**
 * Speed in b/s (Celestial Premium 6.0 {@code InfoComponent}'s formula: the tick's horizontal move x 15.5).
 * Graph mode draws the last few seconds as a line chart on a panel (liquid glass, or solid in the Matt GUI style);
 * Text mode is the old single "Speed: x.xx b/s" line.
 */
public class Speedometer extends HudElement {
    public Speedometer() {
        super("Speedometer", 3, 354);
    }

    public enum Mode {Graph, Text}

    private final Setting<Mode> mode = new Setting<>("Mode", Mode.Graph);
    private final Setting<Boolean> liquidGlass = new Setting<>("LiquidGlass", true, v -> mode.is(Mode.Graph));
    private final Setting<Boolean> minecraftFont = new Setting<>("Minecraft Font", false, v -> mode.is(Mode.Text));

    private static final int SAMPLES = 80;
    private static final float W = 120f, H = 52f, PAD = 6f, RADIUS = 6f;

    private final float[] history = new float[SAMPLES];
    private int head;
    /** The player's age (ticks) at the last sample. */
    private int lastAge = Integer.MIN_VALUE;
    /** The chart's top, eased so the line does not jump when the peak changes. */
    private float scaleMax = 10f;

    /**
     * The chart: the samples are smoothed and turned into a Catmull-Rom curve (6 points per sample), the area under
     * it is one gradient strip (no overlapping bars, so no stripes), and the line is one joined strip with a soft
     * 0.7 px feather on both sides - an anti-aliased curve instead of jagged separate segments. It also slides by
     * the time since the last sample, so it scrolls smoothly instead of jumping every 50 ms.
     */
    private void drawChart(DrawContext context, float gx, float gy, float gw, float gh, Color acc, float frac) {
        float[] v = new float[SAMPLES];
        for (int i = 0; i < SAMPLES; i++) v[i] = history[(head + i) % SAMPLES];
        for (int pass = 0; pass < 2; pass++) {
            float[] s = new float[SAMPLES];
            for (int i = 0; i < SAMPLES; i++) {
                float a = v[Math.max(0, i - 1)], b = v[i], c = v[Math.min(SAMPLES - 1, i + 1)];
                s[i] = a * 0.25f + b * 0.5f + c * 0.25f;
            }
            v = s;
        }
        int sub = 6, n = (SAMPLES - 1) * sub + 1;
        float step = gw / (SAMPLES - 2);
        float shift = Math.min(1f, Math.max(0f, frac)) * step;
        float[] xs = new float[n], ys = new float[n];
        for (int i = 0; i < SAMPLES - 1; i++) {
            float p0 = v[Math.max(0, i - 1)], p1 = v[i], p2 = v[i + 1], p3 = v[Math.min(SAMPLES - 1, i + 2)];
            for (int k = 0; k < sub || (i == SAMPLES - 2 && k == sub); k++) {
                float t = k / (float) sub, t2 = t * t, t3 = t2 * t;
                float val = 0.5f * (2f * p1 + (-p0 + p2) * t + (2f * p0 - 5f * p1 + 4f * p2 - p3) * t2 + (-p0 + 3f * p1 - 3f * p2 + p3) * t3);
                int idx = i * sub + k;
                xs[idx] = gx + gw - (SAMPLES - 1 - i - t) * step - shift;
                ys[idx] = gy + gh - Math.max(0f, Math.min(1f, val / scaleMax)) * gh;
            }
        }
        // keep the curve inside the chart: the first point slid off the left edge is clamped back to it
        for (int i = 0; i < n; i++) if (xs[i] < gx) xs[i] = gx;

        org.joml.Matrix3x2f pose = thunder.hack.utility.render.GuiRender.pose(context);
        int fillTop = Render2DEngine.injectAlpha(acc, 75).getRGB(), fillBot = Render2DEngine.injectAlpha(acc, 0).getRGB();
        int core = acc.getRGB(), clear = Render2DEngine.injectAlpha(acc, 0).getRGB();
        int glow = Render2DEngine.injectAlpha(acc, 40).getRGB();
        float bottom = gy + gh;
        final float[] X = xs, Y = ys;
        thunder.hack.utility.render.GuiRender.quads(context, Render2DEngine.currentClip(), vc -> {
            for (int i = 0; i < n - 1; i++) {
                if (X[i + 1] - X[i] < 0.001f) continue;
                // area: from the curve down to the bottom, fading out
                quad2(vc, pose, X[i], Y[i], X[i + 1], Y[i + 1], X[i + 1], bottom, X[i], bottom, fillTop, fillTop, fillBot, fillBot);
            }
            // the line: per-point normals (averaged over both neighbours) so the segments join without gaps
            float half = 0.65f, feather = 0.75f, glowW = 2.6f;
            float[] nx = new float[n], ny = new float[n];
            for (int i = 0; i < n; i++) {
                float dx = X[Math.min(n - 1, i + 1)] - X[Math.max(0, i - 1)], dy = Y[Math.min(n - 1, i + 1)] - Y[Math.max(0, i - 1)];
                float len = (float) Math.sqrt(dx * dx + dy * dy);
                if (len < 1e-4f) { nx[i] = 0; ny[i] = -1; } else { nx[i] = -dy / len; ny[i] = dx / len; }
            }
            for (int i = 0; i < n - 1; i++) {
                int j = i + 1;
                if (X[j] - X[i] < 0.001f) continue;
                // soft glow under the line
                band(vc, pose, X, Y, nx, ny, i, j, half, glowW, glow, clear);
                band(vc, pose, X, Y, nx, ny, i, j, -half, -glowW, glow, clear);
                // solid core
                quad2(vc, pose, X[i] + nx[i] * half, Y[i] + ny[i] * half, X[j] + nx[j] * half, Y[j] + ny[j] * half,
                        X[j] - nx[j] * half, Y[j] - ny[j] * half, X[i] - nx[i] * half, Y[i] - ny[i] * half, core, core, core, core);
                // anti-aliased edges
                band(vc, pose, X, Y, nx, ny, i, j, half, half + feather, core, clear);
                band(vc, pose, X, Y, nx, ny, i, j, -half, -(half + feather), core, clear);
            }
        });
    }

    /** A strip along segment i-j between offsets a and b from the curve, colour ca at a fading to cb at b. */
    private static void band(net.minecraft.client.render.VertexConsumer vc, org.joml.Matrix3x2f pose, float[] X, float[] Y,
                             float[] nx, float[] ny, int i, int j, float a, float b, int ca, int cb) {
        quad2(vc, pose, X[i] + nx[i] * a, Y[i] + ny[i] * a, X[j] + nx[j] * a, Y[j] + ny[j] * a,
                X[j] + nx[j] * b, Y[j] + ny[j] * b, X[i] + nx[i] * b, Y[i] + ny[i] * b, ca, ca, cb, cb);
    }

    /** Both windings, so the quad shows whichever way it turns. */
    private static void quad2(net.minecraft.client.render.VertexConsumer vc, org.joml.Matrix3x2f pose, float ax, float ay, float bx, float by,
                              float cx, float cy, float dx, float dy, int ca, int cb, int cc, int cd) {
        thunder.hack.utility.render.GuiRender.quad(vc, pose, ax, ay, bx, by, cx, cy, dx, dy, ca, cb, cc, cd);
        thunder.hack.utility.render.GuiRender.quad(vc, pose, dx, dy, cx, cy, bx, by, ax, ay, cd, cc, cb, ca);
    }

    private float currentSpeed() {
        double dx = mc.player.getX() - mc.player.lastX;
        double dz = mc.player.getZ() - mc.player.lastZ;
        return (float) Math.sqrt(dx * dx + dz * dz) * 15.5f;
    }

    public void onRender2D(DrawContext context) {
        super.onRender2D(context);
        if (fullNullCheck()) return;
        float speed = currentSpeed();

        if (mode.is(Mode.Text)) {
            String s = "Speed: " + Formatting.WHITE + String.format("%.2f b/s", speed);
            CelestialText.drawStringWithShadow(context, s, getPosX(), getPosY(), thunder.hack.features.modules.client.HudEditor.getColor(0).getRGB(), minecraftFont.getValue());
            setBounds(getPosX(), getPosY(), CelestialText.getStringWidth(s, minecraftFont.getValue()), 9);
            return;
        }

        // one sample per game tick (the speed itself changes once a tick), and the slide between samples follows
        // the tick's progress - a wall-clock 50 ms timer drifted against the ticks, so every sample landed a bit
        // early or late and the chart jerked back each time, most visibly when standing still
        int age = mc.player.age;
        if (lastAge == Integer.MIN_VALUE || age < lastAge) lastAge = age;
        int ticks = Math.min(SAMPLES, age - lastAge);
        for (int i = 0; i < ticks; i++) {
            history[head] = speed;
            head = (head + 1) % SAMPLES;
        }
        lastAge = age;
        float frac = Math.clamp(thunder.hack.utility.render.Render3DEngine.getTickDelta(), 0f, 1f);

        float x = getPosX(), y = getPosY();
        Color acc = thunder.hack.features.modules.client.HudEditor.getColor(0);

        if (liquidGlass.getValue()) {
            BkLiquidGlass.panel(context, x, y, W, H, RADIUS, 1f);
        } else {
            Render2DEngine.drawRoundSmooth(context, x - 0.5f, y - 0.5f, W + 1f, H + 1f, RADIUS + 0.5f, new Color(32, 32, 32));
            Render2DEngine.drawRoundSmooth(context, x, y, W, H, RADIUS, new Color(12, 12, 12, 217));
        }

        // header: label left, current value right
        FontRenderers.sf_medium_mini.drawString(context, "Speed", x + PAD, y + PAD, new Color(172, 175, 192).getRGB());
        String val = String.format("%.2f b/s", speed);
        FontRenderers.sf_medium_mini.drawString(context, val, x + W - PAD - FontRenderers.sf_medium_mini.getStringWidth(val),
                y + PAD, Color.WHITE.getRGB());

        // chart area
        float gx = x + PAD, gy = y + PAD + 11f, gw = W - PAD * 2f, gh = H - PAD * 2f - 11f;
        float peak = 0f;
        for (float v : history) peak = Math.max(peak, v);
        float target = Math.max(10f, peak * 1.15f);
        scaleMax += (target - scaleMax) * 0.08f;

        // faint mid gridline
        Render2DEngine.drawRect(context, gx, gy + gh / 2f, gw, 0.5f, new Color(255, 255, 255, 18));

        drawChart(context, gx, gy, gw, gh, acc, frac);

        setBounds(x, y, W, H);
    }
}
