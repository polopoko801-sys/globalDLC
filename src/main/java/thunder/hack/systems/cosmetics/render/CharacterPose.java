package thunder.hack.systems.cosmetics.render;

import org.joml.Matrix4f;

import java.util.Map;
import java.util.Set;

/**
 * BK Client's character fitting and authored idle/walk/attack poses, ported 1:1; independent of the player hitbox.
 *
 * <p>The rig is scaled so the model is at most 1.8 blocks tall, then floored on the feet, and its head bone takes
 * the player's look - which is what makes someone else's cosmetic read as "that person looking around" rather
 * than a statue sliding over the ground.
 */
public final class CharacterPose {
    public record Fit(float scale, float floor) {
    }

    public static Fit fit(BedrockModel model) {
        float[] b = model.bounds(model.pose((BedrockAnimation.Clip) null, 0, null), Set.of());
        float scale = Math.min(1.8f / Math.max(.1f, b[4] - b[1]),
                2.4f / Math.max(.1f, Math.max(b[3] - b[0], b[5] - b[2])));
        return new Fit(scale, b[1]);
    }

    public static Matrix4f[] sample(BedrockModel model, Map<String, BedrockAnimation.Clip> clips,
                                    float seconds, float movement, float swing, float yaw, float pitch) {
        BedrockAnimation.Clip idle = clips.get("idle");
        BedrockAnimation.Clip walk = clips.get("walk");
        BedrockAnimation.Clip attack = clips.get("attack");
        float weight = Math.clamp(movement * 4, 0, 1);
        return model.pose(bone -> {
            BedrockAnimation.Pose a = idle == null ? BedrockAnimation.Pose.IDENTITY : idle.sample(bone, seconds);
            BedrockAnimation.Pose b = walk == null ? a : walk.sample(bone, seconds);
            float[] p = blend(a.position(), b.position(), weight);
            float[] r = blend(a.rotation(), b.rotation(), weight);
            float[] s = blend(a.scale(), b.scale(), weight);
            if (swing > 0 && attack != null && attack.bones().containsKey(bone)) {
                BedrockAnimation.Pose hit = attack.sample(bone, Math.min(.9999f, swing) * attack.duration());
                BedrockAnimation.Tracks tracks = attack.bones().get(bone);
                if (tracks.position().defined()) p = hit.position();
                if (tracks.rotation().defined()) r = hit.rotation();
                if (tracks.scale().defined()) s = hit.scale();
            }
            if (bone.equals("head")) {
                r[0] += Math.clamp(pitch, -60, 60);
                r[1] += Math.clamp(yaw, -75, 75);
            }
            return new BedrockAnimation.Pose(p, r, s);
        }, seconds, null, 0, 0);
    }

    private static float[] blend(float[] a, float[] b, float weight) {
        return new float[]{a[0] + (b[0] - a[0]) * weight, a[1] + (b[1] - a[1]) * weight,
                a[2] + (b[2] - a[2]) * weight};
    }

    private CharacterPose() {
    }
}
