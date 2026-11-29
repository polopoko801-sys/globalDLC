package thunder.hack.features.modules.render;

import net.minecraft.client.gui.DrawContext;
import thunder.hack.features.modules.Module;
import thunder.hack.setting.Setting;
import thunder.hack.setting.impl.ColorSetting;
import thunder.hack.utility.render.HandShaderRenderer;

import java.awt.Color;

/**
 * BKClient's "Hands Shader" module: a shader laid over the first-person hand.
 *
 * <p>Ported 1:1 - the same five modes (None, Solid, Smoke, Glow, Glass), the same two colours, the same speed
 * range and the same glass constant set. The hand is masked by the depth buffer of the finished frame, which is
 * how BK finds it too, so the effect covers the arm and the held item and never the world.
 *
 * @see HandShaderRenderer
 */
public class HandsShader extends Module {
    public HandsShader() {
        super("HandsShader", Category.RENDER);
    }

    public enum Mode {None, Solid, Smoke, Glow, Glass}

    private final Setting<Mode> shader = new Setting<>("Shader", Mode.Solid);
    /** BK's colour 1 (the pink) - the gradient, smoke, glow or glass tint. */
    private final Setting<ColorSetting> color1 = new Setting<>("Color", new ColorSetting(0xFFE91E63), v -> !shader.is(Mode.None));
    private final Setting<ColorSetting> color2 = new Setting<>("Color2", new ColorSetting(0xFF9B59B6),
            v -> !shader.is(Mode.None) && !shader.is(Mode.Solid));
    /** BK's 0.1 - 2.0, 0.5 by default. */
    private final Setting<Float> speed = new Setting<>("Speed", 0.5f, 0.1f, 2f,
            v -> shader.is(Mode.Smoke) || shader.is(Mode.Glow) || shader.is(Mode.Glass));
    /** Glass only: the hand itself is hidden and the glass shows what is behind it. */
    private final Setting<Boolean> glassHideHand = new Setting<>("GlassHideHand", true, v -> shader.is(Mode.Glass));

    /** The pre-hand frame is only needed (and only captured) when the glass mode hides the hand. */
    public boolean wantsBackground() {
        return isEnabled() && shader.is(Mode.Glass) && glassHideHand.getValue()
                && !HandShaderRenderer.isBroken();
    }

    @Override
    public void onRender2D(DrawContext context) {
        if (!isEnabled() || shader.is(Mode.None)) return;
        if (mc.player == null || mc.options.hudHidden) return;
        if (HandShaderRenderer.isBroken()) return;

        int mode = switch (shader.getValue()) {
            case Solid -> HandShaderRenderer.SOLID;
            case Smoke -> HandShaderRenderer.SMOKE;
            case Glow -> HandShaderRenderer.GLOW;
            case Glass -> HandShaderRenderer.GLASS;
            case None -> -1;
        };
        if (mode < 0) return;

        Color c1 = color1.getValue().getColorObject();
        Color c2 = color2.getValue().getColorObject();
        float time = (System.nanoTime() % 100_000_000_000L) / 1.0E9f * speed.getValue();
        // BK: effectAlpha of the solid fill is the stronger of the two alphas
        float effectAlpha = Math.max(c1.getAlpha(), c2.getAlpha()) / 255f;

        HandShaderRenderer.render(mode, time, c1, c2, effectAlpha,
                // hiding the hand needs the pre-hand frame; without one, frost the hand instead of blacking it out
                shader.is(Mode.Glass) && glassHideHand.getValue() && HandShaderRenderer.hasBefore(),
                shader.is(Mode.Glow), shader.is(Mode.Glass), false);
    }
}
