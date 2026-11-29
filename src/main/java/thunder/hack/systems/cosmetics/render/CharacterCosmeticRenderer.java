package thunder.hack.systems.cosmetics.render;

import net.minecraft.entity.player.PlayerEntity;
import org.joml.Matrix4f;
import thunder.hack.systems.cosmetics.CosmeticEntry;
import thunder.hack.systems.cosmetics.CosmeticManager;
import thunder.hack.systems.cosmetics.CosmeticSlot;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * BK Client's full-body character cosmetics, on this client's render path.
 *
 * <p>The fit and the pose are theirs: the rig is scaled to at most 1.8 blocks, floored on its feet, and then posed
 * from its authored idle/walk/attack clips, with the head bone taking the player's look. The placement below is
 * BK's own character transform - lift to the eyes, undo the model's upward axis, apply the fit and drop it onto
 * the floor - written against the world pass instead of a render-state matrix.
 *
 * <p>BK replaces the vanilla skin with this rig. Here the module hides the player model through
 * {@link thunder.hack.injection.MixinLivingEntityRenderer} while a character is equipped, so the two never draw
 * on top of each other.
 */
public final class CharacterCosmeticRenderer {
    private static final Map<BedrockModel, CharacterPose.Fit> FITS = new IdentityHashMap<>();

    private CharacterCosmeticRenderer() {
    }

    public static void reset() {
        FITS.clear();
    }

    /** The character worn by this player, or null when they keep their own skin. */
    public static CosmeticEntry selected(PlayerEntity player) {
        if (player == null || player.isInvisible() || player.isSpectator()) return null;
        CosmeticEntry entry = CosmeticManager.getInstance().equipped(CosmeticSlot.CHARACTER);
        return entry != null && CosmeticRenderer.available(entry) ? entry : null;
    }

    public static void render(CosmeticEntry entry, Matrix4f baseTransform, PlayerEntity player, float tickDelta) {
        BedrockModel model = CosmeticRenderer.model(entry);
        if (model == null) return;

        CharacterPose.Fit fit = FITS.computeIfAbsent(model, CharacterPose::fit);
        float seconds = player.age / 20f;
        float movement = player.limbAnimator.getSpeed();
        Matrix4f[] pose = CharacterPose.sample(model, CosmeticRenderer.animations(entry), seconds, movement,
                player.getHandSwingProgress(tickDelta),
                player.getHeadYaw() - player.bodyYaw, player.getPitch());

        // BK: undo the vanilla feet offset and convert the model's upward Y axis; body yaw is already in the
        // caller's matrix, so swimming, gliding and death rotations land exactly as they do in their client.
        // A half turn around Y keeps the character on its feet: the Z rotation the wardrobe assets need would
        // flip Y as well, which is what drew every character upside down in the world.
        Matrix4f transform = new Matrix4f(baseTransform)
                .translate(0, 1.501f - (player.isSneaking() ? .15f : 0), 0)
                .rotateY((float) Math.PI)
                .scale(fit.scale())
                .translate(0, -fit.floor(), 0);
        // On the floor, from the posed model itself: the fit is an estimate, and a character floating a few
        // pixels above the ground is exactly what an estimate looks like. The lowest vertex decides instead.
        float[] vertical = CosmeticRenderer.verticalBounds(entry, transform, pose);
        Matrix4f grounded = new Matrix4f().translate(0, -vertical[0], 0).mul(transform);
        CosmeticRenderer.renderCharacter(entry, grounded, pose, 0xFFFFFFFF);
    }
}
