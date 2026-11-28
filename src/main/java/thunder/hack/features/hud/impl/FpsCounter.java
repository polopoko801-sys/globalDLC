package thunder.hack.features.hud.impl;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.Formatting;
import thunder.hack.features.hud.HudElement;
import thunder.hack.gui.font.FontRenderers;
import thunder.hack.setting.Setting;
import thunder.hack.utility.math.FrameRateCounter;
import thunder.hack.utility.render.BkLiquidGlass;
import thunder.hack.utility.render.Render2DEngine;

import java.awt.Color;

/**
 * FPS counter. Pill mode: a small rounded pane (liquid glass, or solid in the Matt style) with a status dot coloured
 * by the frame rate, an "FPS" label and the value; the pane eases its width so it does not twitch when the digit
 * count changes. Text mode is the old single "FPS: x" line.
 */
public class FpsCounter extends HudElement {
    public FpsCounter() {
        super("Fps", 3, 345);
    }

    public enum Mode {Pill, Text}

    private final Setting<Mode> mode = new Setting<>("Mode", Mode.Pill);
    private final Setting<Boolean> liquidGlass = new Setting<>("LiquidGlass", true, v -> mode.is(Mode.Pill));
    private final Setting<Boolean> minecraftFont = new Setting<>("Minecraft Font", false, v -> mode.is(Mode.Text));

    private static final float H = 16f, PAD = 6f, RADIUS = 5f, DOT = 4f;

    private float shownFps = Float.NaN;
    private float width = Float.NaN;

    public void onRender2D(DrawContext context) {
        super.onRender2D(context);
        if (fullNullCheck()) return;
        int fps = FrameRateCounter.INSTANCE.getFps();

        if (mode.is(Mode.Text)) {
            String s = "FPS: " + Formatting.WHITE + fps;
            CelestialText.drawStringWithShadow(context, s, getPosX(), getPosY(), thunder.hack.features.modules.client.HudEditor.getColor(0).getRGB(), minecraftFont.getValue());
            setBounds(getPosX(), getPosY(), CelestialText.getStringWidth(s, minecraftFont.getValue()), 9);
            return;
        }

        // ease the shown number so it rolls instead of flickering
        if (Float.isNaN(shownFps)) shownFps = fps;
        shownFps += (fps - shownFps) * 0.15f;
        String val = String.valueOf(Math.round(shownFps));

        var labelFont = FontRenderers.sf_medium_mini;
        var valueFont = FontRenderers.sf_bold_mini;
        float labelW = labelFont.getStringWidth("FPS");
        float valW = valueFont.getStringWidth(val);
        float target = PAD + DOT + 5f + labelW + 5f + valW + PAD;
        if (Float.isNaN(width)) width = target;
        width += (target - width) * 0.2f;

        float x = getPosX(), y = getPosY(), w = width;
        if (liquidGlass.getValue()) {
            BkLiquidGlass.panel(context, x, y, w, H, RADIUS, 1f);
        } else {
            Render2DEngine.drawRoundSmooth(context, x - 0.5f, y - 0.5f, w + 1f, H + 1f, RADIUS + 0.5f, new Color(32, 32, 32));
            Render2DEngine.drawRoundSmooth(context, x, y, w, H, RADIUS, new Color(12, 12, 12, 217));
        }

        // status dot with a soft halo: green / amber / red by frame rate
        Color dot = fps >= 100 ? new Color(90, 225, 140) : fps >= 50 ? new Color(245, 195, 80) : new Color(240, 90, 90);
        float dx = x + PAD, dy = y + (H - DOT) / 2f;
        Render2DEngine.drawRoundSmooth(context, dx - 1.5f, dy - 1.5f, DOT + 3f, DOT + 3f, (DOT + 3f) / 2f, Render2DEngine.injectAlpha(dot, 55));
        Render2DEngine.drawRoundSmooth(context, dx, dy, DOT, DOT, DOT / 2f, dot);

        float tx = dx + DOT + 5f;
        labelFont.drawString(context, "FPS", tx, y + 5.5f, new Color(172, 175, 192).getRGB());
        valueFont.drawString(context, val, x + w - PAD - valW, y + 5.5f, Color.WHITE.getRGB());

        setBounds(x, y, w, H);
    }
}
