package thunder.hack.features.modules.render;

import net.minecraft.client.util.InputUtil;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.LivingEntity;
import net.minecraft.item.ItemDisplayContext;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.util.Arm;
import net.minecraft.util.Hand;
import net.minecraft.util.math.RotationAxis;
import org.lwjgl.glfw.GLFW;
import thunder.hack.features.modules.Module;
import thunder.hack.setting.Setting;
import thunder.hack.setting.impl.Bind;
import thunder.hack.utility.render.InspectAnimation;

import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;

/**
 * BKClient's "Item Inspect", ported 1:1.
 *
 * <p>Pressing the bind (G by default) plays a short, purely local choreography on the item in your hand - the same
 * twelve BK styles with the same curves, the same duration/intensity/auto rules and the same second-press return.
 * Nothing about the item, the inventory or the server changes: it is only how the held model is drawn.
 *
 * <p>The pose lands where BK puts it too: around the single {@code renderItem} call of the first-person render, so
 * View Model placement and resource-pack transforms still apply first (see {@code MixinHeldItemRenderer}).
 */
public final class ItemInspect extends Module {
    public ItemInspect() {
        super("ItemInspect", Category.RENDER);
    }

    /** BK's mode list: Automatic, Cycle, Random, then one entry per style. */
    public enum Anim {
        Automatic, Cycle, Random, Examine, Spin, Flip, Roll, Orbit, Balance, FigureEight, Helix, Present,
        ReverseSpin, DoubleFlip, Pulse
    }

    public enum WhichHand {MainHand, OffHand}

    /** BK's BindSetting: G by default, and a mouse button works just as well. */
    private final Setting<Bind> inspectKey = new Setting<>("Key", new Bind(GLFW.GLFW_KEY_G, false, false));
    private final Setting<Anim> animation = new Setting<>("Animation", Anim.Automatic);
    /** BK: 0.6 - 8.0 s, 2.8 s, 0.1 steps. */
    private final Setting<Float> duration = new Setting<>("Duration", 2.8f, 0.6f, 8f);
    /** BK: 25 - 150 %, 100 %. */
    private final Setting<Integer> intensity = new Setting<>("Intensity", 100, 25, 150);
    private final Setting<WhichHand> hand = new Setting<>("Hand", WhichHand.MainHand);

    private final InspectAnimation timeline = new InspectAnimation();
    private ItemStack inspected = ItemStack.EMPTY;
    private Hand activeHand = Hand.MAIN_HAND;
    private int slot, nextStyle;
    private InspectAnimation.Style lastStyle;
    private boolean keyWasDown;

    public static ItemInspect instance() {
        return thunder.hack.core.manager.client.ModuleManager.itemInspect;
    }

    @Override
    public void onDisable() {
        reset();
    }

    private void reset() {
        timeline.reset();
        inspected = ItemStack.EMPTY;
    }

    @Override
    public void onUpdate() {
        if (fullNullCheck()) return;

        boolean down = isDown(inspectKey.getValue());
        if (down && !keyWasDown) inspect();
        keyWasDown = down;

        refresh();
    }

    private static boolean isDown(Bind bind) {
        if (bind == null || bind.getKey() <= 0) return false;
        long handle = mc.getWindow().getHandle();
        return bind.isMouse()
                ? GLFW.glfwGetMouseButton(handle, bind.getKey()) == GLFW.GLFW_PRESS
                : InputUtil.isKeyPressed(mc.getWindow(), bind.getKey());
    }

    private boolean canInspect() {
        return isEnabled() && mc.player != null && mc.world != null && mc.currentScreen == null
                && mc.player.isAlive() && !mc.player.isSpectator()
                && mc.options.getPerspective().isFirstPerson()
                && mc.getCameraEntity() == mc.player;
    }

    private boolean interacting() {
        return mc.player.isUsingItem() || mc.player.handSwinging || mc.options.attackKey.isPressed()
                || mc.options.useKey.isPressed()
                || mc.interactionManager != null && mc.interactionManager.isBreakingBlock();
    }

    /** Starts only a local render animation; never changes inventory or sends an action packet. */
    public boolean inspect() {
        refresh();
        if (!canInspect() || mc.isPaused() || interacting()) return false;
        if (timeline.isActive()) {
            timeline.finish(System.nanoTime());
            return false;
        }

        activeHand = hand.is(WhichHand.OffHand) ? Hand.OFF_HAND : Hand.MAIN_HAND;
        ItemStack stack = mc.player.getStackInHand(activeHand);
        // Maps have their own two-handed renderer and do not pass through the item hook.
        if (stack.isEmpty() || stack.isOf(Items.FILLED_MAP)) return false;

        inspected = stack.copy();
        slot = mc.player.getInventory().getSelectedSlot();
        timeline.start(System.nanoTime(), styleFor(stack), duration.getValue(), intensity.getValue() / 100f);
        return true;
    }

    /** BK's automatic/cycle/random picker, including "never repeat the same style twice in a row" for Random. */
    private InspectAnimation.Style styleFor(ItemStack stack) {
        InspectAnimation.Style style;
        Anim mode = animation.getValue();
        if (mode == Anim.Cycle) {
            style = InspectAnimation.Style.values()[nextStyle];
            nextStyle = (nextStyle + 1) % InspectAnimation.Style.values().length;
        } else if (mode == Anim.Random) {
            InspectAnimation.Style[] choices = InspectAnimation.Style.values();
            int index = ThreadLocalRandom.current().nextInt(choices.length - (lastStyle == null ? 0 : 1));
            if (lastStyle != null && index >= lastStyle.ordinal()) index++;
            style = choices[index];
        } else if (mode == Anim.Automatic && stack.isIn(ItemTags.SWORDS)) {
            style = InspectAnimation.Style.SPIN;
        } else if (mode == Anim.Automatic && isMiningTool(stack)) {
            style = InspectAnimation.Style.FLIP;
        } else if (mode == Anim.Automatic) {
            style = InspectAnimation.Style.EXAMINE;
        } else {
            style = fixed(mode);
        }
        lastStyle = style;
        return style;
    }

    /**
     * BK uses {@code MiningToolItem} for this branch. That class is gone in 1.21 - items are data-driven now - so
     * the vanilla tool tags that back the same items stand in for it: a pickaxe, axe, shovel or hoe still flips.
     */
    private static boolean isMiningTool(ItemStack stack) {
        return stack.isIn(ItemTags.PICKAXES) || stack.isIn(ItemTags.AXES)
                || stack.isIn(ItemTags.SHOVELS) || stack.isIn(ItemTags.HOES);
    }

    private static InspectAnimation.Style fixed(Anim mode) {
        return switch (mode) {
            case Examine -> InspectAnimation.Style.EXAMINE;
            case Spin -> InspectAnimation.Style.SPIN;
            case Flip -> InspectAnimation.Style.FLIP;
            case Roll -> InspectAnimation.Style.ROLL;
            case Orbit -> InspectAnimation.Style.ORBIT;
            case Balance -> InspectAnimation.Style.BALANCE;
            case FigureEight -> InspectAnimation.Style.FIGURE_EIGHT;
            case Helix -> InspectAnimation.Style.HELIX;
            case Present -> InspectAnimation.Style.PRESENT;
            case ReverseSpin -> InspectAnimation.Style.REVERSE_SPIN;
            case DoubleFlip -> InspectAnimation.Style.DOUBLE_FLIP;
            case Pulse -> InspectAnimation.Style.PULSE;
            default -> InspectAnimation.Style.EXAMINE;
        };
    }

    /**
     * BK cancels the animation the moment anything about the situation changes: the world or the player, an
     * interaction, another hotbar slot, or the held stack itself.
     */
    private void refresh() {
        if (!timeline.isActive()) return;
        if (!canInspect() || interacting()
                || (activeHand == Hand.MAIN_HAND && slot != mc.player.getInventory().getSelectedSlot())
                || !ItemStack.areItemsAndComponentsEqual(inspected, mc.player.getStackInHand(activeHand))) {
            reset();
            return;
        }
        timeline.advance(System.nanoTime(), mc.isPaused());
        if (!timeline.isActive()) reset();
    }

    public boolean activeFor(Arm arm) {
        refresh();
        if (!timeline.isActive() || mc.player == null) return false;
        Arm handArm = activeHand == Hand.MAIN_HAND ? mc.player.getMainArm() : mc.player.getMainArm().getOpposite();
        return arm == handArm;
    }

    /** The pose for this draw call, or null when the item is not the one being inspected. */
    public InspectAnimation.Pose renderPose(LivingEntity entity, ItemStack stack, ItemDisplayContext context) {
        if (context != ItemDisplayContext.FIRST_PERSON_RIGHT_HAND
                && context != ItemDisplayContext.FIRST_PERSON_LEFT_HAND) return null;

        Arm arm = context == ItemDisplayContext.FIRST_PERSON_RIGHT_HAND ? Arm.RIGHT : Arm.LEFT;
        if (!activeFor(arm) || entity != mc.player
                || !ItemStack.areItemsAndComponentsEqual(stack, inspected)) return null;

        return timeline.pose(arm == Arm.LEFT);
    }

    public static void apply(MatrixStack matrices, InspectAnimation.Pose pose) {
        matrices.translate(pose.x(), pose.y(), pose.z());
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(pose.yaw()));
        matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(pose.pitch()));
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(pose.roll()));
    }
}
