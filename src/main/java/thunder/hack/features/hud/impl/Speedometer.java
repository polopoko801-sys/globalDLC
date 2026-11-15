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
    private static final long SAMPLE_MS = 50;
    private static final float W = 120f, H = 52f, PAD = 6f, RADIUS = 6f;

    private final float[] history = new float[SAMPLES];
    private int head;
    private long lastSample;
    /** The chart's top, eased so the line does not jump when the peak changes. */
    private float scaleMax = 10f;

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

        long now = System.currentTimeMillis();
        if (now - lastSample >= SAMPLE_MS) {
            lastSample = now;
            history[head] = speed;
            head = (head + 1) % SAMPLES;
        }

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

        float step = gw / (SAMPLES - 1);
        float prevX = 0, prevY = 0;
        Color fill = Render2DEngine.injectAlpha(acc, 40);
        for (int i = 0; i < SAMPLES; i++) {
            float v = history[(head + i) % SAMPLES];
            float px = gx + i * step;
            float py = gy + gh - Math.min(1f, v / scaleMax) * gh;
            // area under the line
            Render2DEngine.drawRect(context, px, py, Math.max(0.6f, step), gy + gh - py, fill);
            if (i > 0) Render2DEngine.drawThickLine(context, prevX, prevY, px, py, acc.getRGB(), 1.2f);
            prevX = px;
            prevY = py;
        }

        setBounds(x, y, W, H);
    }
}
