package thunder.hack.systems.cosmetics.render;

import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.Identifier;
import org.joml.Matrix4f;
import thunder.hack.utility.render.HeadTextures;
import thunder.hack.utility.render.Render3DUtil;

/**
 * BK Client's {@code MeleeArmRenderer}: the player's own skin, drawn as the hand that holds the weapon.
 *
 * <p>BK asks {@code PlayerEntityRenderer} to draw its arm model at the authored attachment. That entry point
 * submits through the entity command queue on 1.21.11, which this client's rigs do not go through, so the arm is
 * built here instead: the same 4 x 12 x 4 px box vanilla uses, with the same atlas regions for the right and the
 * left arm, on the player's own skin texture. The attachment is BK's exactly - the weapon transform, the hand
 * bone, and the half-pixel nudge that centres the arm on the grip - so the arm and the blade always agree.
 *
 * <p>Only the arm itself is drawn: the sleeve overlay layer is not, because the authored melee hands in these
 * rigs are bare and a sleeve would have to be inflate-matched to the cosmetic.
 */
public final class MeleeArmRenderer {
    private static final String RIGHT_HAND = "righthand_pos";
    private static final String LEFT_HAND = "lefthand_pos";
    private static final float TEX = 64f;
    private static final int WHITE = 0xFFFFFFFF;

    private MeleeArmRenderer() {
    }

    public static void render(PlayerEntity player, BedrockModel model, Matrix4f[] pose, Matrix4f shared,
                              boolean rightHand, boolean leftHand, boolean mirrored) {
        if (!rightHand && !leftHand) return;
        Identifier skin = HeadTextures.ofPlayer(player);
        if (skin == null) return;
        if (rightHand) drawArm(model, pose, shared, skin, true, mirrored);
        if (leftHand) drawArm(model, pose, shared, skin, false, mirrored);
    }

    /**
     * BK's attachment transform: the shared weapon transform, the fully composed hand bone, then the nudge that
     * puts the arm's centre on the grip. A pose already rotates around the authored pivot, so translating to the
     * pivot again would displace the hand and break its alignment with the weapon.
     */
    private static Matrix4f attachment(BedrockModel model, Matrix4f[] pose, Matrix4f shared, boolean right) {
        String name = right ? RIGHT_HAND : LEFT_HAND;
        for (int index = 0; index < model.bones.size(); index++) {
            if (!model.bones.get(index).name().equals(name)) continue;
            if (index >= pose.length || pose[index] == null) return null;
            Matrix4f transform = new Matrix4f(shared).mul(pose[index])
                    .translate(right ? -1f / 16 : 1f / 16, .5f, 0);
            float determinant = transform.determinant();
            return Float.isFinite(determinant) && Math.abs(determinant) >= 1e-12f ? transform : null;
        }
        return null;
    }

    private static void drawArm(BedrockModel model, Matrix4f[] pose, Matrix4f shared, Identifier skin,
                                boolean right, boolean mirrored) {
        Matrix4f transform = attachment(model, pose, shared, right);
        if (transform == null) return;
        // Mirror the attachment, never the skin: the mirrored hand still wears the same skin.
        if (mirrored) transform.scale(-1, 1, 1);

        RenderLayer layer = Render3DUtil.skinLayer(skin);
        VertexConsumer vertices = Render3DUtil.buffer(layer);

        // Vanilla's atlas offsets for each arm, and the vanilla arm box: 4 wide, 12 long, 4 deep.
        float u = right ? 40f : 32f, v = right ? 16f : 48f;
        float w = 4f, h = 12f, d = 4f;
        float x0 = -w / 2f / 16f, x1 = w / 2f / 16f;
        float y0 = 0f, y1 = -h / 16f;
        float z0 = -d / 2f / 16f, z1 = d / 2f / 16f;

        // The six faces in the order a ModelPart's box lays them out on the skin atlas.
        quad(vertices, transform, u + d, v + d, w, h, x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0);
        quad(vertices, transform, u + 2 * d + w, v + d, w, h, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1);
        quad(vertices, transform, u + d + w, v + d, d, h, x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1);
        quad(vertices, transform, u, v + d, d, h, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0);
        quad(vertices, transform, u + d, v, w, d, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1);
        quad(vertices, transform, u + d + w, v, w, d, x1, y1, z0, x0, y1, z0, x0, y1, z1, x1, y1, z1);

        Render3DUtil.flush(layer);
    }

    /** One face: four corners in model space and a rectangle of the skin atlas, both in pixels. */
    private static void quad(VertexConsumer vertices, Matrix4f m, float u, float v, float w, float h,
                             float x0, float y0, float z0, float x1, float y1, float z1,
                             float x2, float y2, float z2, float x3, float y3, float z3) {
        Render3DUtil.vertexTex(vertices, m, x0, y0, z0, u / TEX, v / TEX, WHITE);
        Render3DUtil.vertexTex(vertices, m, x1, y1, z1, (u + w) / TEX, v / TEX, WHITE);
        Render3DUtil.vertexTex(vertices, m, x2, y2, z2, (u + w) / TEX, (v + h) / TEX, WHITE);
        Render3DUtil.vertexTex(vertices, m, x3, y3, z3, u / TEX, (v + h) / TEX, WHITE);
    }
}
