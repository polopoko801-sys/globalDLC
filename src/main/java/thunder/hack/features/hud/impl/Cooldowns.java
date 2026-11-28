package thunder.hack.features.hud.impl;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.math.MathHelper;
import thunder.hack.features.hud.HudElement;
import thunder.hack.gui.font.FontRenderers;
import thunder.hack.setting.Setting;
import thunder.hack.utility.math.FrameRateCounter;
import thunder.hack.utility.render.Render2DEngine;

import java.awt.Color;

/**
 * Indicators pane: a rounded 118x45 pane (liquid glass or matt) with an "Indicators" title and two bars -
 * attack Cooldown and HurtTime - easing to their values.
 */
public class Cooldowns extends HudElement {
    public Cooldowns() {
        super("Cooldowns", 100, 100);
    }

    /** LiquidGlass: a rounded pane of liquid glass. Matt: the same pane, solid dark. */
    public enum Style {LiquidGlass, Matt}

    private final Setting<Style> style = new Setting<>("Style", Style.LiquidGlass);
    private final Setting<Boolean> glow = new Setting<>("Glow", true);

    private float cooldownAnim = Float.NaN, hurtAnim = Float.NaN;

    public void onRender2D(DrawContext context) {
        super.onRender2D(context);
        if (fullNullCheck() || mc.getDebugHud().shouldShowDebugHud()) return;
        renderPane(context, style.is(Style.LiquidGlass));
    }

    private void updateAnims() {
        int fps = Math.max(1, FrameRateCounter.INSTANCE.getFps());
        if (Float.isNaN(cooldownAnim) || Float.isNaN(hurtAnim)) {
            hurtAnim = mc.player.hurtTime;
            cooldownAnim = mc.player.getAttackCooldownProgress(0.0f);
        }
        float value = fps < 10 ? 0.25f : 6.0f / (float) fps;
        cooldownAnim = MathHelper.clamp((float) MathHelper.lerp(value, cooldownAnim, mc.player.getAttackCooldownProgress(-1.0f)), 0.01f, 1.0f);
        double endValue = MathHelper.clamp((double) ((float) mc.player.hurtTime / 7.0f), 0.1, 1.0);
        hurtAnim = (float) MathHelper.lerp(Math.min(1f, 6.0f / (float) fps), hurtAnim, (float) endValue);
    }

    /** The rounded pane: liquid glass or matt, title, then two rounded bars that ease to their values. */
    private void renderPane(DrawContext context, boolean liquid) {
        float x = getPosX(), y = getPosY(), w = 118f, h = 45f, r = 7f;
        Color client = thunder.hack.features.modules.client.HudEditor.getColor(0);
        updateAnims();

        if (liquid) {
            thunder.hack.utility.render.BkLiquidGlass.panel(context, x, y, w, h, r, 1f);
        } else {
            Render2DEngine.drawRoundSmooth(context, x - 0.5f, y - 0.5f, w + 1f, h + 1f, r + 0.5f, new Color(32, 32, 32));
            Render2DEngine.drawRoundSmooth(context, x, y, w, h, r, new Color(12, 12, 12, 217));
        }

        var title = FontRenderers.sf_bold_mini;
        title.drawString(context, "Indicators", x + (w - title.getStringWidth("Indicators")) / 2f, y + 5.5f, -1);
        Render2DEngine.drawRect(context, x + 8f, y + 14.5f, w - 16f, 0.5f, new Color(255, 255, 255, 30));

        bar(context, "Cooldown", cooldownAnim, x, y + 19f, w, client);
        bar(context, "HurtTime", hurtAnim, x, y + 31f, w, client);
        setBounds(x, y, w, h);
    }

    private void bar(DrawContext context, String label, float v, float x, float y, float w, Color client) {
        var font = FontRenderers.sf_medium_mini;
        font.drawString(context, label, x + 7f, y + 1.5f, new Color(220, 222, 232).getRGB());
        float bx = x + 52f, bw = w - 52f - 8f, bh = 3f, by = y + 2.5f;
        Render2DEngine.drawRoundSmooth(context, bx, by, bw, bh, bh / 2f, new Color(255, 255, 255, 28));
        float fw = Math.max(bh, bw * MathHelper.clamp(v, 0f, 1f));
        if (glow.getValue())
            Render2DEngine.drawRoundSmooth(context, bx - 1f, by - 1f, fw + 2f, bh + 2f, (bh + 2f) / 2f, Render2DEngine.injectAlpha(client, 60));
        Render2DEngine.drawRoundSmooth(context, bx, by, fw, bh, bh / 2f, client);
    }
}
