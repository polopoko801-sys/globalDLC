package thunder.hack.systems.cosmetics.render;

import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.util.Hand;
import org.joml.Matrix4f;
import thunder.hack.systems.cosmetics.CosmeticEntry;
import thunder.hack.systems.cosmetics.CosmeticManager;
import thunder.hack.systems.cosmetics.CosmeticSlot;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * BK Client's melee cosmetics: the cosmetic-only weapon state behind {@code MeleeCosmeticRenderer}.
 *
 * <p>Everything here is visual. The held stack, its item, the inventory slot and the interaction timing are all
 * read and never written; swapping the weapon, the slot or disabling the module stops the animation instead of
 * leaving a ghost blade behind.
 *
 * <p><b>What differs from BK.</b> BK draws its rig inside the held-item render, replacing the vanilla item on
 * the spot. This client draws custom world geometry through {@code Render3DUtil}, so the same composed pose is
 * emitted from the module's world pass, in camera space for the first person and on the player's hand for the
 * third - the models, clips, transforms and blending are theirs, the draw call is ours. Their skin-arm renderer
 * is not ported: our pipeline draws the rig, the arms underneath stay vanilla's, and the vanilla item is hidden
 * while a cosmetic is worn (see {@code MixinHeldItemRenderer}).
 */
public final class MeleeCosmeticRenderer {
    private record Variant(String suffix, Set<String> hidden) {
        static final Variant NONE = new Variant("", Set.of());
    }

    private static final class State {
        CosmeticEntry entry;
        BedrockModel model;
        MeleeAnimationController animation;
        Item item;
        int slot;
        float distance;
        Variant variant = Variant.NONE;
        final CosmeticAnimationClock clock = new CosmeticAnimationClock();
        long advancedFrame = Long.MIN_VALUE;

        void stop() {
            if (animation != null) animation.close();
            animation = null;
            entry = null;
            item = null;
            clock.reset();
            advancedFrame = Long.MIN_VALUE;
        }
    }

    private static final State MAIN = new State();
    private static final State OFF = new State();
    /** The vanilla hand matrix per hand, captured by the held-item hook on the way to cancelling the draw. */
    private static final Map<Hand, Matrix4f> HAND_MATRICES = new java.util.EnumMap<>(Hand.class);

    /** Called by the held-item hook: the only place in the frame that knows where the hand really is. */
    public static void captureHand(Hand hand, Matrix4f matrix) {
        if (matrix != null) HAND_MATRICES.put(hand, matrix);
    }
    private static final Map<String, Variant> VARIANTS = new HashMap<>();
    private static String variantSelection;
    private static long visualFrame;

    private MeleeCosmeticRenderer() {
    }

    public static CosmeticEntry equipped() {
        return CosmeticManager.getInstance().equipped(CosmeticSlot.MELEE);
    }

    /** BK's eligibility: a sword or an axe, nothing else. */
    public static boolean eligible(ItemStack stack) {
        return stack != null && !stack.isEmpty()
                && (stack.isIn(ItemTags.SWORDS) || stack.isIn(ItemTags.AXES));
    }

    /**
     * True when the rig replaces the vanilla held item this frame: first person, nothing being used, a weapon in
     * hand and a loaded cosmetic. The held-item hook returns instead of drawing the item when this says so.
     */
    public static boolean replacesVanillaHand(ItemStack stack) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null || client.currentScreen != null) return false;
        if (!client.options.getPerspective().isFirstPerson() || client.player.isUsingItem()) return false;
        CosmeticEntry entry = equipped();
        return entry != null && eligible(stack) && CosmeticRenderer.available(entry);
    }

    /** One visual frame per rendered frame; replay passes must reuse the frozen pose. */
    public static void beginVisualFrame() {
        visualFrame++;
    }

    public static void reset() {
        MAIN.stop();
        OFF.stop();
        VARIANTS.clear();
        variantSelection = null;
    }

    private static State state(boolean mainHand) {
        return mainHand ? MAIN : OFF;
    }

    /** BK picks one authored variant per equip and hides the other variant's bones. */
    private static Variant variant(CosmeticEntry entry) {
        if (!Objects.equals(variantSelection, entry.id())) {
            VARIANTS.clear();
            variantSelection = entry.id();
        }
        return VARIANTS.computeIfAbsent(entry.id(), key -> {
            var meta = CosmeticRenderer.metadata(entry);
            if (meta == null || !meta.has("variants") || meta.getAsJsonArray("variants").isEmpty()) return Variant.NONE;
            var choices = meta.getAsJsonArray("variants");
            var chosen = choices.get(ThreadLocalRandom.current().nextInt(choices.size())).getAsJsonObject();
            Set<String> hidden = new HashSet<>();
            if (chosen.has("hidden"))
                for (var bone : chosen.getAsJsonArray("hidden")) hidden.add(bone.getAsString());
            String suffix = chosen.has("suffix") ? chosen.get("suffix").getAsString() : "";
            return new Variant(suffix, Set.copyOf(hidden));
        });
    }

    private static State prepare(PlayerEntity player, boolean mainHand, ItemStack stack, CosmeticEntry entry) {
        State state = state(mainHand);
        int slot = mainHand ? player.getInventory().getSelectedSlot() : 40;

        if (state.animation == null || state.entry != entry || state.item != stack.getItem() || state.slot != slot) {
            state.stop();
            state.entry = entry;
            state.item = stack.getItem();
            state.slot = slot;
            state.variant = variant(entry);
            state.distance = 0;
            state.model = CosmeticRenderer.model(entry);
            if (state.model == null) return state;

            var meta = CosmeticRenderer.metadata(entry);
            float actionBlend = meta != null && meta.has("actionBlend") ? meta.get("actionBlend").getAsFloat() : .2f;
            CosmeticSoundPlayer[] sounds = {
                    new CosmeticSoundPlayer(), new CosmeticSoundPlayer(), new CosmeticSoundPlayer()};
            state.animation = new MeleeAnimationController(CosmeticRenderer.animations(entry),
                    state.model.bones.stream().map(BedrockModel.Bone::name).toList(), state.variant.suffix(),
                    ThreadLocalRandom.current(), new MeleeAnimationController.Audio() {
                @Override
                public void start(int track, BedrockAnimation.Clip clip, boolean loop) {
                    sounds[track].start(clip, loop);
                }

                @Override
                public void update(int track, float seconds) {
                    sounds[track].update(seconds);
                }

                @Override
                public void stop(int track) {
                    sounds[track].stop();
                }
            }, actionBlend);
            state.advancedFrame = Long.MIN_VALUE;
        }
        return state;
    }

    /** Advances both hands once per visual frame. */
    public static void tick(PlayerEntity player) {
        if (player == null) return;
        tickHand(player, true);
        tickHand(player, false);
    }

    private static void tickHand(PlayerEntity player, boolean mainHand) {
        State state = state(mainHand);
        if (state.animation == null) return;
        ItemStack stack = player.getStackInHand(mainHand ? Hand.MAIN_HAND : Hand.OFF_HAND);
        if (!eligible(stack) || stack.getItem() != state.item) {
            state.stop();
            return;
        }
        if (state.advancedFrame == visualFrame) return;

        MinecraftClient client = MinecraftClient.getInstance();
        float delta = state.clock.advance(visualFrame, System.nanoTime(), client.isPaused());
        state.distance += (float) player.getVelocity().horizontalLength() * delta * 20;
        state.animation.tick(delta, player.isSprinting(), player.isOnGround(), state.distance);
        state.advancedFrame = visualFrame;
    }

    private static State controlled() {
        return MAIN.animation != null ? MAIN : OFF;
    }

    public static void inspect() {
        State state = controlled();
        if (state.animation != null) state.animation.inspect();
    }

    public static void attack(boolean primary) {
        State state = controlled();
        if (state.animation != null) state.animation.attack(primary);
    }

    public static String actionName() {
        State state = controlled();
        return state.animation == null ? "" : state.animation.actionName();
    }

    /**
     * Draws one hand's rig on top of an already positioned hand matrix.
     *
     * @param base     camera-space (first person) hand origin, mirroring included
     * @param mirrored true when this is the player's left hand
     */
    public static void renderHand(CosmeticEntry entry, Matrix4f base, Matrix4f[] poseHolder, boolean mirrored,
                                  PlayerEntity player, ItemStack stack, boolean mainHand) {
        State state = prepare(player, mainHand, stack, entry);
        if (state.animation == null || state.model == null) return;

        // The rig hangs off the matrix vanilla drew with; a made-up camera-space origin is what put it in the
        // wrong place. The caller's base is only the fallback for the very first frame.
        Matrix4f captured = HAND_MATRICES.get(mainHand ? Hand.MAIN_HAND : Hand.OFF_HAND);
        Matrix4f origin = captured != null ? captured : base;
        if (origin == null) return;

        Matrix4f transform = new Matrix4f(origin);
        transform.mul(CosmeticRenderer.firstPersonAnchor(entry, state.animation.pose("camera")));
        Matrix4f[] pose = state.model.pose(state.animation::pose, 0, null, 0, 0);
        CosmeticRenderer.renderPose(entry, transform, pose, 0, state.variant.hidden());
        // BK's holy material: the authored glowing bones, added on top of the blade.
        CosmeticRenderer.renderGlow(entry, transform, pose, state.variant.hidden());
        // ...and the player's own skin at the authored hand attachments, in place of the vanilla arm.
        MeleeArmRenderer.render(player, state.model, pose, transform, !mirrored, mirrored, mirrored);
        if (poseHolder != null) System.arraycopy(pose, 0, poseHolder, 0, Math.min(pose.length, poseHolder.length));
    }

    /** Third person: the authored item placement on the hand the weapon is actually in. */
    public static void renderThirdPerson(CosmeticEntry entry, Matrix4f handMatrix, boolean left,
                                         PlayerEntity player, ItemStack stack) {
        BedrockModel model = CosmeticRenderer.model(entry);
        if (model == null) return;
        Variant variant = variant(entry);
        Matrix4f transform = new Matrix4f(handMatrix).mul(CosmeticRenderer.thirdPersonTransform(entry, left));
        Matrix4f[] pose = model.pose(null, 0, null);
        CosmeticRenderer.renderPose(entry, transform, pose, 0, variant.hidden());
        CosmeticRenderer.renderGlow(entry, transform, pose, variant.hidden());
    }
}
