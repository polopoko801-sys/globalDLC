package thunder.hack.features.modules.render;

import net.minecraft.client.render.Camera;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.util.Hand;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;
import thunder.hack.features.modules.Module;
import thunder.hack.setting.Setting;
import thunder.hack.systems.cosmetics.CosmeticEntry;
import thunder.hack.systems.cosmetics.CosmeticManager;
import thunder.hack.systems.cosmetics.CosmeticSlot;
import thunder.hack.systems.cosmetics.render.BedrockAnimation;
import thunder.hack.systems.cosmetics.render.CharacterCosmeticRenderer;
import thunder.hack.systems.cosmetics.render.CosmeticRenderer;
import thunder.hack.systems.cosmetics.render.MeleeCosmeticRenderer;
import thunder.hack.utility.render.Render3DEngine;

import java.util.List;

/**
 * Cosmetics - BK Client's wardrobe.
 *
 * <p>BK hangs its cosmetic system off the client's sidebar and draws it as a feature renderer on the player's
 * model; here it is a module with the same catalog, the same saved selections and the same wardrobe window, and
 * the rigs are drawn from the world pass through {@link CosmeticRenderer} - the same Bedrock geometry, the same
 * per-entry offsets and scales, on a camera-relative matrix.
 *
 * <p><b>The anchor is BK's.</b> The model is attached to the torso, not to the feet: the matrix lifts by the
 * torso pivot (24 px), turns 180 degrees around Z because the authored assets have their X/Y axes inverted,
 * then applies the entry's own {@code offsetY}/{@code offsetZ}, a nudge further back when wings are worn under
 * the backpack, and the entry's scale.
 */
public class Cosmetics extends Module {
    public Cosmetics() {
        super("Cosmetics", Category.HUD);
    }

    /**
     * The wardrobe is a page of the client, not a feature to switch on: BK has no Cosmetics module either, the
     * cosmetics are simply worn. The instance stays for the render hooks, but it is never a toggle.
     */
    @Override
    public boolean isToggleable() {
        return false;
    }

    /** Always on: the paints are drawn whenever something is equipped. */
    @Override
    public boolean isEnabled() {
        return true;
    }

    @Override
    public void setEnabled(boolean enabled) {
        // not a switch - see isToggleable()
    }

    private final Setting<Boolean> draw = new Setting<>("Draw", true);
    private final Setting<Boolean> onlySelf = new Setting<>("OnlySelf", true);
    private final Setting<Float> renderDistance = new Setting<>("RenderDistance", 48f, 8f, 128f,
            v -> !onlySelf.getValue());
    private final Setting<Boolean> hideWithElytra = new Setting<>("HideBackpackWithElytra", true);
    /** BK's melee weapons: the rig in the hand, with their animation controller behind it. */
    private final Setting<Boolean> melee = new Setting<>("MeleeWeapons", true);
    /** BK's full-body characters. */
    private final Setting<Boolean> characters = new Setting<>("Characters", true);

    private boolean attackWasDown;

    /** The held-item hook asks this before it hands the draw over to the rig. */
    public boolean drawsMelee() {
        return melee.getValue();
    }

    public boolean drawsCharacters() {
        return characters.getValue();
    }

    /** BK starts a swing animation from the attack input, never from the interaction itself. */
    @Override
    public void onUpdate() {
        if (!fullNullCheck() && mc.currentScreen == null && drawsMelee()) {
            boolean down = mc.options.attackKey.isPressed();
            if (down && !attackWasDown) MeleeCosmeticRenderer.attack(true);
            attackWasDown = down;
        }
    }

    @Override
    public void onRender3D(MatrixStack matrices) {
        if (fullNullCheck() || !draw.getValue()) return;

        MeleeCosmeticRenderer.beginVisualFrame();
        if (melee.getValue()) MeleeCosmeticRenderer.tick(mc.player);

        List<PlayerEntity> players;
        if (onlySelf.getValue()) {
            players = List.<PlayerEntity>of(mc.player);
        } else {
            players = mc.world.getPlayers().stream()
                    .filter(player -> mc.player.distanceTo(player) <= renderDistance.getValue())
                    .map(player -> (PlayerEntity) player)
                    .toList();
        }

        for (PlayerEntity player : players) {
            drawPlayer(player);
            if (characters.getValue()) drawCharacter(player);
            if (melee.getValue()) drawMeleeThirdPerson(player);
        }

        if (melee.getValue()) drawMeleeFirstPerson();
    }

    /** Camera space with the player's body yaw applied: their feet are the origin. */
    private MatrixStack playerSpace(PlayerEntity player) {
        float delta = Render3DEngine.getTickDelta();
        Vec3d pos = new Vec3d(
                player.lastRenderX + (player.getX() - player.lastRenderX) * delta,
                player.lastRenderY + (player.getY() - player.lastRenderY) * delta,
                player.lastRenderZ + (player.getZ() - player.lastRenderZ) * delta);
        Camera camera = mc.gameRenderer.getCamera();
        Vec3d cam = camera.getCameraPos();

        MatrixStack stack = new MatrixStack();
        stack.multiply(RotationAxis.POSITIVE_X.rotationDegrees(camera.getPitch()));
        stack.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(camera.getYaw() + 180f));
        stack.translate(pos.x - cam.x, pos.y - cam.y, pos.z - cam.z);
        stack.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-player.bodyYaw));
        return stack;
    }

    /** BK's full-body character, standing exactly where the player is. */
    private void drawCharacter(PlayerEntity player) {
        CosmeticEntry entry = CharacterCosmeticRenderer.selected(player);
        if (entry == null) return;
        Matrix4f base = new Matrix4f(playerSpace(player).peek().getPositionMatrix());
        CharacterCosmeticRenderer.render(entry, base, player, Render3DEngine.getTickDelta());
    }

    /** The cosmetic weapon in someone else's hand. */
    private void drawMeleeThirdPerson(PlayerEntity player) {
        CosmeticEntry entry = MeleeCosmeticRenderer.equipped();
        if (entry == null || !CosmeticRenderer.available(entry)) return;
        if (player == mc.player && mc.options.getPerspective().isFirstPerson()) return;

        ItemStack held = player.getMainHandStack();
        boolean left = false;
        if (!MeleeCosmeticRenderer.eligible(held)) {
            held = player.getOffHandStack();
            left = true;
            if (!MeleeCosmeticRenderer.eligible(held)) return;
        }

        MatrixStack stack = playerSpace(player);
        // BK's third-person placement puts the rig on the hand bone; the anchor below is that hand's origin.
        stack.translate(left ? -0.36f : 0.36f, 1.05f, 0.25f);
        MeleeCosmeticRenderer.renderThirdPerson(entry, new Matrix4f(stack.peek().getPositionMatrix()), left,
                player, held);
    }

    /** The cosmetic weapon in our own hand: camera space, where the vanilla held item would be. */
    private void drawMeleeFirstPerson() {
        if (!mc.options.getPerspective().isFirstPerson() || mc.player == null || mc.player.isUsingItem()) return;
        CosmeticEntry entry = MeleeCosmeticRenderer.equipped();
        if (entry == null || !CosmeticRenderer.available(entry)) return;

        // Both hands: BK draws a rig per hand, and the vanilla passes are cancelled per hand too.
        ItemStack main = mc.player.getMainHandStack();
        if (MeleeCosmeticRenderer.eligible(main))
            drawMeleeHand(entry, main, true);

        ItemStack off = mc.player.getOffHandStack();
        if (MeleeCosmeticRenderer.eligible(off))
            drawMeleeHand(entry, off, false);
    }

    /** One hand's rig at the vanilla item origin, mirrored exactly when the hand is a left one. */
    private void drawMeleeHand(CosmeticEntry entry, ItemStack held, boolean mainHand) {
        boolean left = (mainHand ? mc.player.getMainArm()
                : mc.player.getMainArm().getOpposite()) == net.minecraft.util.Arm.LEFT;

        // No guesswork here any more: the held-item hook hands over the exact matrix vanilla would have drawn
        // this hand with, after the view-model, swing and equip transforms.
        MeleeCosmeticRenderer.renderHand(entry, null, null, left, mc.player, held, mainHand);
    }

    private void drawPlayer(PlayerEntity player) {
        CosmeticManager manager = CosmeticManager.getInstance();
        CosmeticEntry backpack = manager.equipped(CosmeticSlot.BACKPACK);
        CosmeticEntry wings = manager.equipped(CosmeticSlot.WINGS);
        if (backpack == null && wings == null) return;

        boolean elytra = player.getEquippedStack(EquipmentSlot.CHEST).isOf(Items.ELYTRA);
        float seconds = player.age / 20f;

        if (backpack != null && !(elytra && hideWithElytra.getValue()))
            drawRig(player, backpack, wings != null, seconds, elytra);

        if (wings != null)
            drawRig(player, wings, false, seconds, elytra);
    }

    /** One entry, on the torso anchor BK uses. */
    private void drawRig(PlayerEntity player, CosmeticEntry entry, boolean wingsWorn, float seconds, boolean elytra) {
        float delta = Render3DEngine.getTickDelta();
        Vec3d pos = new Vec3d(
                player.lastRenderX + (player.getX() - player.lastRenderX) * delta,
                player.lastRenderY + (player.getY() - player.lastRenderY) * delta,
                player.lastRenderZ + (player.getZ() - player.lastRenderZ) * delta);

        Camera camera = mc.gameRenderer.getCamera();
        Vec3d cam = camera.getCameraPos();

        MatrixStack stack = new MatrixStack();
        stack.multiply(RotationAxis.POSITIVE_X.rotationDegrees(camera.getPitch()));
        stack.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(camera.getYaw() + 180f));
        stack.translate(pos.x - cam.x, pos.y - cam.y, pos.z - cam.z);
        stack.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-player.bodyYaw));

        // The torso pivot: the player model's body sits 24 px above the feet.
        stack.translate(0f, 1.5f, 0f);

        // BK's attachment: inverted X/Y for the authored assets, then the entry's own offset and scale.
        stack.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(180f));
        float backOffset = entry.slot() == CosmeticSlot.BACKPACK && wingsWorn ? .1375f : 0f;
        if (entry.slot() == CosmeticSlot.BACKPACK && !player.getEquippedStack(EquipmentSlot.CHEST).isEmpty())
            backOffset = Math.max(backOffset, .078125f);
        stack.translate(0f, entry.offsetY() - .3f, entry.offsetZ() + backOffset);
        stack.scale(entry.scale(), entry.scale(), entry.scale());
        if (entry.slot() == CosmeticSlot.BACKPACK && entry.id().equals("mage_staff"))
            stack.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(180f));

        Matrix4f matrix = new Matrix4f(stack.peek().getPositionMatrix());
        // Centre the placed rig on the chest. The 1.5 torso pivot is the shoulder line, so a backpack hangs
        // from it straight onto the head; the posed model's own bounds decide where the chest actually is.
        Matrix4f[] pose = CosmeticRenderer.poseFor(entry, seconds);
        float[] vertical = CosmeticRenderer.verticalBounds(entry, matrix, pose);
        Matrix4f placed = new Matrix4f()
                .translate(0, 1.12f - (vertical[0] + vertical[1]) / 2f, 0)
                .mul(matrix);
        CosmeticRenderer.renderPose(entry, placed, pose, seconds, java.util.Set.of());
    }

    /** Shown in the wardrobe footer, like BK's "8 cosmetics in this collection". */
    public static String selectionSummary() {
        String error = CosmeticManager.getInstance().persistenceError();
        return error == null ? "" : error;
    }
}
