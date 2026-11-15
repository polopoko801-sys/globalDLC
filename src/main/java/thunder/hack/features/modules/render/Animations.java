package thunder.hack.features.modules.render;

import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.item.consume.UseAction;
import net.minecraft.util.Arm;
import net.minecraft.util.Hand;
import net.minecraft.util.math.MathHelper;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import thunder.hack.core.manager.client.ModuleManager;
import thunder.hack.features.modules.Module;
import thunder.hack.features.modules.combat.Aura;
import thunder.hack.features.modules.combat.Kilaura;
import thunder.hack.setting.Setting;
import thunder.hack.setting.impl.SettingGroup;

/**
 * BKClient's Swing Animation ({@code systems/modules/modules/visuals/SwingAnimation} with
 * {@code constructions/swinganim/SwingManager}, MIT, bkubiakdev), ported 1:1.
 *
 * <p>The main hand's vanilla swing and equip transforms are replaced by one pose interpolated between a start
 * and an end phase (anchor, move, rotate on three axes) along a cubic Bézier, optionally swinging back, and the
 * swing itself is slowed by the speed factor. BK's four built-in presets are here; "Custom" uses the sliders.
 */
public class Animations extends Module {
    public Animations() {
        super("Animations", Category.RENDER);
    }

    public enum Preset {BlockHit, Bonk, Rotate360, FromMe, Custom}

    private final Setting<Boolean> onlyAura = new Setting<>("OnlyAura", false);
    private final Setting<Preset> preset = new Setting<>("Preset", Preset.BlockHit);
    private final Setting<Float> speed = new Setting<>("SwingSpeed", 2.0f, 1.0f, 5.0f, v -> preset.is(Preset.Custom));
    private final Setting<Boolean> back = new Setting<>("SwingBack", true, v -> preset.is(Preset.Custom));

    // Bézier control points, as BK's BezierSetting stores them (y measured from the top of the editor)
    private final Setting<SettingGroup> curve = new Setting<>("Curve", new SettingGroup(false, 0), v -> preset.is(Preset.Custom));
    private final Setting<Float> bezStartX = new Setting<>("StartX", 0.5f, 0f, 1f).addToGroup(curve);
    private final Setting<Float> bezStartY = new Setting<>("StartY", 1.0f, -1f, 2f).addToGroup(curve);
    private final Setting<Float> bezEndX = new Setting<>("EndX", 0.5f, 0f, 1f).addToGroup(curve);
    private final Setting<Float> bezEndY = new Setting<>("EndY", 0.0f, -1f, 2f).addToGroup(curve);

    private final Setting<SettingGroup> startGroup = new Setting<>("StartPhase", new SettingGroup(false, 0), v -> preset.is(Preset.Custom));
    private final Setting<Float> sAnchorX = new Setting<>("S AnchorX", 0f, -5f, 5f).addToGroup(startGroup);
    private final Setting<Float> sAnchorY = new Setting<>("S AnchorY", -0.05f, -5f, 5f).addToGroup(startGroup);
    private final Setting<Float> sAnchorZ = new Setting<>("S AnchorZ", -0.7f, -5f, 5f).addToGroup(startGroup);
    private final Setting<Float> sMoveX = new Setting<>("S MoveX", 1.05f, -5f, 5f).addToGroup(startGroup);
    private final Setting<Float> sMoveY = new Setting<>("S MoveY", -0.7f, -5f, 5f).addToGroup(startGroup);
    private final Setting<Float> sMoveZ = new Setting<>("S MoveZ", -1.1f, -3f, 3f).addToGroup(startGroup);
    private final Setting<Float> sRotX = new Setting<>("S RotateX", -120f, -360f, 360f).addToGroup(startGroup);
    private final Setting<Float> sRotY = new Setting<>("S RotateY", -135f, -360f, 360f).addToGroup(startGroup);
    private final Setting<Float> sRotZ = new Setting<>("S RotateZ", -60f, -360f, 360f).addToGroup(startGroup);

    private final Setting<SettingGroup> endGroup = new Setting<>("EndPhase", new SettingGroup(false, 0), v -> preset.is(Preset.Custom));
    private final Setting<Float> eAnchorX = new Setting<>("E AnchorX", 0f, -5f, 5f).addToGroup(endGroup);
    private final Setting<Float> eAnchorY = new Setting<>("E AnchorY", -0.05f, -5f, 5f).addToGroup(endGroup);
    private final Setting<Float> eAnchorZ = new Setting<>("E AnchorZ", -0.7f, -5f, 5f).addToGroup(endGroup);
    private final Setting<Float> eMoveX = new Setting<>("E MoveX", 1.05f, -5f, 5f).addToGroup(endGroup);
    private final Setting<Float> eMoveY = new Setting<>("E MoveY", -0.7f, -5f, 5f).addToGroup(endGroup);
    private final Setting<Float> eMoveZ = new Setting<>("E MoveZ", -1.1f, -3f, 3f).addToGroup(endGroup);
    private final Setting<Float> eRotX = new Setting<>("E RotateX", -120f, -360f, 360f).addToGroup(endGroup);
    private final Setting<Float> eRotY = new Setting<>("E RotateY", -180f, -360f, 360f).addToGroup(endGroup);
    private final Setting<Float> eRotZ = new Setting<>("E RotateZ", -60f, -360f, 360f).addToGroup(endGroup);

    /** One of BK's presets: Bézier start/end, swing back, speed, and the two phases (9 values each). */
    private record PresetData(float bsx, float bsy, float bex, float bey, boolean back, float speed, float[] from, float[] to) {
    }

    private static final PresetData BLOCK_HIT = new PresetData(0.5F, 1.0F, 0.5F, 0.0F, true, 2.0F,
            new float[]{0.0F, -0.05F, -0.7F, 1.0500001F, -0.7F, -1.1F, -120.0F, -135.0F, -60.0F},
            new float[]{0.0F, -0.05F, -0.7F, 1.0500001F, -0.7F, -1.1F, -120.0F, -180.0F, -60.0F});
    private static final PresetData BONK = new PresetData(0.40131578F, 0.53543305F, 0.0F, -0.24409449F, true, 2.0F,
            new float[]{0.0F, -0.4F, -0.65000004F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F},
            new float[]{0.0F, -0.4F, -0.65000004F, 0.0F, 0.0F, 0.0F, -45.0F, 0.0F, 0.0F});
    private static final PresetData ROTATE_360 = new PresetData(0.43421054F, 0.61417323F, 0.04605263F, -0.26771653F, false, 2.0F,
            new float[]{0.0F, -0.4F, -0.65000004F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F},
            new float[]{0.0F, -0.4F, -0.65000004F, 0.0F, 0.0F, 0.0F, -360.0F, 0.0F, 0.0F});
    private static final PresetData FROM_ME = new PresetData(0.42105263F, 0.87401575F, 0.3881579F, -0.4566929F, true, 2.0F,
            new float[]{0.0F, 0.0F, -1.1F, 0.2F, 0.0F, -0.1F, -135.0F, 45.0F, 60.0F},
            new float[]{0.0F, 0.0F, -1.1F, 0.2F, 0.0F, -0.3F, -180.0F, 45.0F, 60.0F});

    private PresetData data() {
        return switch (preset.getValue()) {
            case Bonk -> BONK;
            case Rotate360 -> ROTATE_360;
            case FromMe -> FROM_ME;
            case BlockHit -> BLOCK_HIT;
            case Custom -> new PresetData(bezStartX.getValue(), bezStartY.getValue(), bezEndX.getValue(), bezEndY.getValue(),
                    back.getValue(), speed.getValue(),
                    new float[]{sAnchorX.getValue(), sAnchorY.getValue(), sAnchorZ.getValue(), sMoveX.getValue(), sMoveY.getValue(), sMoveZ.getValue(), sRotX.getValue(), sRotY.getValue(), sRotZ.getValue()},
                    new float[]{eAnchorX.getValue(), eAnchorY.getValue(), eAnchorZ.getValue(), eMoveX.getValue(), eMoveY.getValue(), eMoveZ.getValue(), eRotX.getValue(), eRotY.getValue(), eRotZ.getValue()});
        };
    }

    /* ------------------------------------------------------------------ */
    /* Gating (BK's shouldApplyAnimation)                                  */
    /* ------------------------------------------------------------------ */

    public boolean shouldApplyAnimation(ItemStack itemStack) {
        if (!isEnabled() || mc.player == null) return false;
        if (onlyAura.getValue()) {
            boolean aura = (thunder.hack.features.modules.combat.Kilaura.active().isEnabled() && Kilaura.target != null)
                    || (ModuleManager.aura.isEnabled() && Aura.target != null);
            if (!aura) return false;
        }
        Item item = itemStack.getItem();
        if (item == Items.AIR || item == Items.FILLED_MAP || item == Items.CROSSBOW || item == Items.BOW || item == Items.TRIDENT)
            return false;
        UseAction action = item.getUseAction(itemStack);
        return action != UseAction.DRINK && action != UseAction.EAT;
    }

    /** BK: the swing lasts {@code original * speed} ticks while the animation applies (vanilla is 6). */
    public int swingDuration(int original) {
        if (mc.player == null || !shouldApplyAnimation(mc.player.getMainHandStack())) return original;
        return Math.max(1, (int) (original * data().speed()));
    }

    /* ------------------------------------------------------------------ */
    /* Rendering                                                           */
    /* ------------------------------------------------------------------ */

    private final Matrix4f savedPos = new Matrix4f();
    private final Matrix3f savedNormal = new Matrix3f();

    /** HEAD of renderFirstPersonItem: the matrix BK's HandRenderEvent works on. */
    public void saveHandMatrix(MatrixStack matrices) {
        savedPos.set(matrices.peek().getPositionMatrix());
        savedNormal.set(matrices.peek().getNormalMatrix());
    }

    /**
     * Right before the item is drawn: throw away vanilla's swing/equip transforms (back to the HEAD matrix), then
     * BK's pose for this swing progress and BK's fixed hand offset.
     */
    public void beforeItemDraw(Hand hand, ItemStack item, float swingProgress, MatrixStack matrices) {
        if (mc.player == null || item.isEmpty()) return;
        Arm arm = hand == Hand.MAIN_HAND ? mc.player.getMainArm() : mc.player.getMainArm().getOpposite();
        if (arm != mc.options.getMainArm().getValue() || !shouldApplyAnimation(item)) return;
        if (mc.player.isUsingItem() && mc.player.getActiveHand() == hand) return;

        matrices.peek().getPositionMatrix().set(savedPos);
        matrices.peek().getNormalMatrix().set(savedNormal);

        apply(matrices, transformations(swingProgress), arm == Arm.LEFT);
        int i = arm == Arm.RIGHT ? 1 : -1;
        matrices.translate(i * 0.56F, -0.52F, -0.72F);
    }

    /** SwingManager.transformations: Bézier-eased progress, optional swing back, phases interpolated. */
    private float[] transformations(float progress) {
        PresetData d = data();
        progress = bezier(progress, d.bsx(), 1.0F - d.bsy(), d.bex(), 1.0F - d.bey());
        if (d.back()) progress = MathHelper.sin(MathHelper.sqrt(Math.max(0.0F, progress)) * (float) Math.PI);
        float[] out = new float[9];
        for (int k = 0; k < 9; k++) out[k] = d.from()[k] + (d.to()[k] - d.from()[k]) * progress;
        return out;
    }

    /** SwingTransformations.apply. */
    private static void apply(MatrixStack matrices, float[] t, boolean leftHand) {
        float side = leftHand ? -1 : 1;
        matrices.translate(t[0] * side, t[1], t[2]);
        matrices.translate(t[3] * side, t[4], t[5]);
        matrices.multiply(new Quaternionf().rotationXYZ((float) Math.toRadians(t[6]),
                (float) Math.toRadians(t[7] * side), (float) Math.toRadians(t[8] * side)));
        matrices.translate(-t[0] * side, -t[1], -t[2]);
    }

    /** BK's Easing.generate(x1, y1, x2, y2).ease(t, 0, 1, 1): a CSS-style cubic Bézier solved by Newton steps. */
    private static float bezier(float progress, float x1, float y1, float x2, float y2) {
        if (progress <= 0.0F) return 0.0F;
        if (progress >= 1.0F) return 1.0F;
        float t = progress;
        for (int i = 0; i < 8; i++) {
            float x = bez(t, x1, x2);
            float dx = 3.0F * ((1.0F - t) * (1.0F - 3.0F * t) * x1 + (2.0F * t - 3.0F * t * t) * x2) + 3.0F * t * t;
            if (Math.abs(x - progress) < 1.0E-5F || Math.abs(dx) < 1.0E-6F) break;
            t -= (x - progress) / dx;
            t = Math.max(0.0F, Math.min(1.0F, t));
        }
        return bez(t, y1, y2);
    }

    private static float bez(float t, float p1, float p2) {
        return 3.0F * (1.0F - t) * (1.0F - t) * t * p1 + 3.0F * (1.0F - t) * t * t * p2 + t * t * t;
    }
}
