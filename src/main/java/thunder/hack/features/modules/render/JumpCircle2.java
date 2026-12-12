package thunder.hack.features.modules.render;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import thunder.hack.features.modules.Module;
import thunder.hack.features.modules.client.HudEditor;
import thunder.hack.setting.Setting;
import thunder.hack.setting.impl.ColorSetting;
import thunder.hack.utility.render.FxSurface;
import thunder.hack.utility.render.Render3DEngine;
import thunder.hack.utility.render.core.CloudanBatchRenderer;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * BKClient's "Jump Circles", ported 1:1 as a second module so our own {@link JumpCircle} keeps its behaviour.
 *
 * <p>Everything a ring does is BK's: it is spawned once per jump (leaving the ground while not climbing and not
 * swimming), lives for Live Time, grows with the chosen easing, spins at Spin Speed but slows down as it ages
 * (BK multiplies the angular velocity by the remaining lifetime), and fades with Fade Out. The four textured
 * styles are BK's own PNGs, drawn flat on the ground with a 90 degree X rotation and a spin around Z.
 *
 * <p>The Liquid style is the one part that cannot be identical: BK runs a screen-space distortion shader over the
 * whole framebuffer. This client renders it with the per-pixel water/refraction surface it already has (the same
 * one its own water ripple uses), so the ring still bends what is under it instead of being a flat texture, and
 * every Liquid setting maps onto that pass.
 */
public class JumpCircle2 extends Module {
    public JumpCircle2() {
        super("JumpCircle2", Category.RENDER);
    }

    public enum Style {Liquid, Circle, Bold, Hexagon, Portal, SciFi, Soup}

    public enum Easing {Elastic, BackOut, Linear}

    public enum ColorMode {Custom, Client, Rainbow}

    // ---- BK's settings, same names, ranges, defaults and steps ----
    private final Setting<Style> style = new Setting<>("Style", Style.Liquid);
    /** BK keeps this as a UI-density switch over the same saved settings - declared first, its lambdas use it. */
    private final Setting<Boolean> advancedLiquid = new Setting<>("AdvancedLiquid", false, v -> style.is(Style.Liquid));
    private final Setting<Easing> easing = new Setting<>("Easing", Easing.Elastic,
            v -> style.is(Style.Liquid) && !advancedLiquid.getValue());
    private final Setting<ColorMode> colorMode = new Setting<>("ColorMode", ColorMode.Custom);

    /** BK: Live Time 0.5 - 5.0 s, 2.5 s. */
    private final Setting<Float> liveTime = new Setting<>("LiveTime", 2.5f, 0.5f, 5f);
    /** BK: Scale 10 - 300 %, 75 %. */
    private final Setting<Float> scale = new Setting<>("Scale", 75f, 10f, 300f);
    /**
     * How wide the ring itself is, 1 = BK's band. It is the one thing BK keeps hidden (its Distort Width sits
     * behind Advanced Liquid); here it is always reachable, because the thickness is what you tune first when the
     * ring is either a hairline you cannot see or a donut that swallows the player.
     */
    private final Setting<Float> thickness = new Setting<>("Thickness", 1f, 0.2f, 5f);
    /** BK: Spin Speed 0 - 360 deg/s, 180; Liquid only. */
    private final Setting<Float> spinSpeed = new Setting<>("SpinSpeed", 180f, 0f, 360f, v -> style.is(Style.Liquid));
    /** BK: Alpha 0 - 255, 128; Liquid only. */
    private final Setting<Integer> alpha = new Setting<>("Alpha", 128, 0, 255, v -> style.is(Style.Liquid));
    private final Setting<Boolean> fadeOut = new Setting<>("FadeOut", true, v -> style.is(Style.Liquid));

    private final Setting<ColorSetting> color = new Setting<>("Color",
            new ColorSetting(new Color(100, 180, 255)), v -> !hideColors() && !colorMode.is(ColorMode.Custom));
    private final Setting<Boolean> useSecondColor = new Setting<>("SecondColor", false,
            v -> !hideColors() && colorMode.is(ColorMode.Custom) && style.is(Style.Liquid) && !advancedLiquid.getValue());
    private final Setting<ColorSetting> secondColor = new Setting<>("SecondColorPicker",
            new ColorSetting(new Color(220, 100, 255)),
            v -> !hideColors() && colorMode.is(ColorMode.Custom) && useSecondColor.getValue()
                    && style.is(Style.Liquid) && !advancedLiquid.getValue());

    // ---- Liquid / distortion ----
    private final Setting<Float> distortStrength = new Setting<>("DistortStrength", 1.5f, 0.1f, 3f,
            v -> style.is(Style.Liquid));
    private final Setting<Float> distortThickness = new Setting<>("DistortWidth", 1f, 0.1f, 2f,
            v -> !hideLiquidDetails());
    private final Setting<Boolean> distortWarp = new Setting<>("Turbulence", true, v -> !hideLiquidDetails());
    private final Setting<Float> distortWarpStrength = new Setting<>("TurbulenceStrength", 1f, 0.1f, 2f,
            v -> !hideLiquidDetails() && distortWarp.getValue());

    // ---- Liquid smoke ----
    private final Setting<Boolean> distortGlow = new Setting<>("LiquidSmoke", false, v -> style.is(Style.Liquid));
    private final Setting<Float> distortGlowHeight = new Setting<>("SmokeHeight", 30f, 10f, 50f,
            v -> !hideLiquidDetails() && distortGlow.getValue());
    private final Setting<Float> distortGlowWidth = new Setting<>("SmokeWidth", 18f, 5f, 30f,
            v -> !hideLiquidDetails() && distortGlow.getValue());
    private final Setting<Float> distortGlowTint = new Setting<>("SmokeTint", 50f, 0f, 100f,
            v -> !hideLiquidDetails() && distortGlow.getValue());
    private final Setting<Float> distortGlowAlpha = new Setting<>("SmokeAlpha", 50f, 0f, 100f,
            v -> !hideLiquidDetails() && distortGlow.getValue());

    private final Setting<Boolean> distortTint = new Setting<>("WaveTint", true, v -> style.is(Style.Liquid));
    private final Setting<Float> distortTintStrength = new Setting<>("TintStrength", 55f, 0f, 100f,
            v -> !hideLiquidDetails() && distortTint.getValue());
    private final Setting<Float> distortSaturation = new Setting<>("Saturation", 0f, -1f, 1f,
            v -> !hideLiquidDetails());

    private boolean hideLiquidDetails() {
        return !style.is(Style.Liquid) || !advancedLiquid.getValue();
    }

    private boolean hideColors() {
        return style.is(Style.Liquid) && !distortTint.getValue() && !distortGlow.getValue();
    }

    private final List<Ring> rings = new CopyOnWriteArrayList<>();
    private boolean wasJumping;

    @Override
    public void onDisable() {
        rings.clear();
        wasJumping = false;
    }

    /** BK spawns on the rising edge of "in the air", and only for the local player. */
    @Override
    public void onUpdate() {
        if (fullNullCheck()) return;

        boolean jumping = !mc.player.isOnGround() && !mc.player.isClimbing() && !mc.player.isSubmergedInWater();

        if (jumping && !wasJumping) rings.add(new Ring(mc.player.getEntityPos().add(0, 0.01, 0)));
        wasJumping = jumping;
        rings.removeIf(r -> r.expired(liveTime.getValue()));
    }

    @Override
    public void onRender3D(MatrixStack matrices) {
        if (rings.isEmpty() || fullNullCheck() || style.is(Style.Liquid)) return;

        Identifier texture = texture();
        if (texture == null) return;

        for (Ring ring : rings) {
            float t = ring.progress(liveTime.getValue());
            if (t < 0f || t >= 1f) continue;

            float eased = ease(t);
            float radius = eased * (scale.getValue() / 100f) * 2f;
            float a = alpha.getValue() / 255f;
            if (fadeOut.getValue()) a *= 1f - MathHelper.clamp(t, 0f, 1f);

            // Thickness on a textured style: the ring is a flat PNG, so its band cannot be widened in place. It is
            // drawn as a few copies at slightly different radii instead, which thickens the visible band the same
            // way the Liquid style's Thickness widens its refraction strip. One copy at 1.0 is exactly BK.
            int copies = Math.max(1, Math.round(thickness.getValue()));
            float spread = 0.075f * (thickness.getValue() / Math.max(1, copies));
            for (int c = 0; c < copies; c++) {
                float offset = (c - (copies - 1) / 2f) * spread;
                CloudanBatchRenderer.groundSprite(texture, ring.position, radius * (1f + offset),
                        ring.rotation(liveTime.getValue(), spinSpeed.getValue()),
                        new Color(getColorAt(0, a / copies * Math.min(copies, 2f)), true), true);
            }
        }
    }

    /**
     * Liquid: the ring as a per-pixel refraction band on the ground. The projected ring is a strip between an
     * inner and an outer radius - the band thickness is BK's Distort Width, the tint and its strength are BK's
     * Wave Tint, and the smoke settings thicken the band's opacity the way BK's smoke pass does.
     */
    @Override
    public void onRender2D(DrawContext context) {
        if (!style.is(Style.Liquid) || rings.isEmpty() || fullNullCheck()) return;

        final int segments = 72;
        // Thickness is the slider you reach for; DistortWidth stays as the fine control for BK's advanced set.
        float band = Math.max(0.05f, distortThickness.getValue() * thickness.getValue());
        float strength = MathHelper.clamp(distortStrength.getValue() / 3f, 0f, 1f);

        for (Ring ring : rings) {
            float t = ring.progress(liveTime.getValue());
            if (t < 0f || t >= 1f) continue;

            float eased = ease(t);
            float r = Math.max(0.05f, eased * (scale.getValue() / 100f) * 2f + 0.15f);
            // Thickness has to be felt: at 0.25 the band barely changed between the slider's ends.
            float w = Math.max(0.02f, band * 0.45f * (1f - eased * 0.4f));

            float a = alpha.getValue() / 255f;
            if (fadeOut.getValue()) a *= 1f - MathHelper.clamp(t, 0f, 1f);
            if (distortGlow.getValue()) a = Math.min(1f, a + distortGlowAlpha.getValue() / 100f * 0.5f);

            float inner = Math.max(0.01f, r - w), outer = r + w;
            float lift = 0.05f + (distortGlow.getValue() ? distortGlowHeight.getValue() / 100f * 0.2f : 0f);
            Vec3d centre = ring.position.add(0, lift, 0);

            float[][] in = new float[segments + 1][];
            float[][] out = new float[segments + 1][];
            for (int i = 0; i <= segments; i++) {
                double angle = Math.PI * 2 * i / segments;
                in[i] = project(centre, Math.cos(angle) * inner, Math.sin(angle) * inner);
                out[i] = project(centre, Math.cos(angle) * outer, Math.sin(angle) * outer);
            }

            List<FxSurface.V> verts = new ArrayList<>();
            for (int i = 0; i < segments; i++) {
                if (in[i] == null || in[i + 1] == null || out[i] == null || out[i + 1] == null) continue;
                float u0 = (float) (Math.PI * 2 * i / segments * r);
                float u1 = (float) (Math.PI * 2 * (i + 1) / segments * r);
                verts.add(new FxSurface.V(in[i][0], in[i][1], u0, 0f));
                verts.add(new FxSurface.V(out[i][0], out[i][1], u0, 1f));
                verts.add(new FxSurface.V(out[i + 1][0], out[i + 1][1], u1, 1f));
                verts.add(new FxSurface.V(in[i + 1][0], in[i + 1][1], u1, 0f));
            }
            if (verts.isEmpty()) continue;

            float[] opacity = new float[verts.size()];
            Arrays.fill(opacity, MathHelper.clamp(a * (0.4f + strength * 0.6f), 0f, 1f));
            int rgb = getColorAt(0, 1f) & 0xFFFFFF;
            float tint = distortTint.getValue() ? MathHelper.clamp(distortTintStrength.getValue() / 100f, 0f, 1f)
                    + distortSaturation.getValue() * 0.2f : 0f;
            FxSurface.draw(context, FxSurface.Kind.Water, verts, opacity, rgb, MathHelper.clamp(tint, 0f, 1f), true);
        }
    }

    private static float[] project(Vec3d centre, double dx, double dz) {
        Vec3d s = Render3DEngine.worldSpaceToScreenSpace(centre.add(dx, 0, dz));
        return s.z > 0 && s.z < 1 ? new float[]{(float) s.x, (float) s.y} : null;
    }

    /** BK's four textures, plus Soup (its unblackened circle). */
    private Identifier texture() {
        String name = switch (style.getValue()) {
            case Bold -> "circle_bold_unblack.png";
            case Hexagon -> "hexagon_unblack.png";
            case Portal -> "portal_unblack.png";
            case SciFi -> "scifi.png";
            case Soup -> "circle_unblack.png";
            default -> "circle.png";
        };
        return Identifier.of("gombal", "textures/jump_circles2/" + name);
    }

    /** BK's easing picker: Elastic (its exact curve), Back Out, or Linear. */
    private float ease(float t) {
        float clamped = MathHelper.clamp(t, 0f, 1f);
        return switch (easing.getValue()) {
            case Elastic -> elasticOut(clamped);
            case BackOut -> backOut(clamped);
            case Linear -> clamped;
        };
    }

    private static float backOut(float f) {
        return (float) (1.0 + 2.70158 * Math.pow(f - 1.0, 3.0) + 1.70158 * Math.pow(f - 1.0, 2.0));
    }

    private static float elasticOut(float f) {
        if (f <= 0f) return 0f;
        if (f >= 1f) return 1f;
        return (float) (Math.pow(2.0, -10.0 * f) * Math.sin((f * 10.0 - 0.75) * 2.0943951023931953) + 1.0);
    }

    /** BK's colour resolution: rainbow, client accent with its pink blend, two-colour sine blend, or the flat colour. */
    public int getColorAt(int offsetDeg, float alphaMultiplier) {
        int a = Math.round(MathHelper.clamp(alphaMultiplier, 0f, 1f) * 255f);

        if (colorMode.is(ColorMode.Rainbow)) {
            int hue = (int) ((System.currentTimeMillis() / 8L + offsetDeg) % 360L);
            return (a << 24) | (Color.HSBtoRGB(hue / 360f, 1f, 1f) & 0x00FFFFFF);
        }

        if (colorMode.is(ColorMode.Client)) {
            Color accent = HudEditor.getColor(0);
            Color pink = new Color(255, 120, 220);
            float blend = (float) (Math.sin((System.currentTimeMillis() + offsetDeg * 10L) / 400.0) + 1.0) / 2f;
            int rgb = new Color(
                    Math.round(accent.getRed() + (pink.getRed() - accent.getRed()) * blend),
                    Math.round(accent.getGreen() + (pink.getGreen() - accent.getGreen()) * blend),
                    Math.round(accent.getBlue() + (pink.getBlue() - accent.getBlue()) * blend)).getRGB();
            return (a << 24) | (rgb & 0x00FFFFFF);
        }

        Color c1 = color.getValue().getColorObject();
        if (useSecondColor.getValue()) {
            Color c2 = secondColor.getValue().getColorObject();
            float blend = (float) (Math.sin((System.currentTimeMillis() + offsetDeg * 10L) / 400.0) + 1.0) / 2f;
            int rgb = new Color(
                    Math.round(c1.getRed() + (c2.getRed() - c1.getRed()) * blend),
                    Math.round(c1.getGreen() + (c2.getGreen() - c1.getGreen()) * blend),
                    Math.round(c1.getBlue() + (c2.getBlue() - c1.getBlue()) * blend)).getRGB();
            return (a << 24) | (rgb & 0x00FFFFFF);
        }

        return (a << 24) | (c1.getRGB() & 0x00FFFFFF);
    }

    /** One live ring: where it started, when, and how far it has spun. */
    private static final class Ring {
        private final Vec3d position;
        private final long start;
        private float rotation;
        private long lastSpin;

        private Ring(Vec3d position) {
            this.position = position;
            this.start = System.currentTimeMillis();
            this.lastSpin = this.start;
        }

        float progress(float lifetimeSeconds) {
            return (System.currentTimeMillis() - start) / 1000f / Math.max(0.1f, lifetimeSeconds);
        }

        boolean expired(float lifetimeSeconds) {
            return (System.currentTimeMillis() - start) / 1000f > lifetimeSeconds;
        }

        /**
         * BK's spin: angular velocity × frame time × the remaining fraction of the ring's life, so a ring slows
         * down as it dies instead of spinning at a constant rate.
         */
        float rotation(float lifetimeSeconds, float degreesPerSecond) {
            float life = Math.max(0.1f, lifetimeSeconds);
            long now = System.currentTimeMillis();
            float elapsed = (now - start) / 1000f;
            // BK clamps its frame delta to 100 ms so a lag spike cannot spin a ring round
            float dt = Math.min(0.1f, Math.max(0f, (now - lastSpin) / 1000f));
            lastSpin = now;
            float remaining = MathHelper.clamp((life - elapsed) / life, 0f, 1f);
            rotation += (float) Math.toRadians(degreesPerSecond) * dt * remaining;
            return rotation;
        }
    }
}
