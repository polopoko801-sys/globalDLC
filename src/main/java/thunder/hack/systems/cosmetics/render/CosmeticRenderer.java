package thunder.hack.systems.cosmetics.render;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.util.Identifier;
import org.joml.Matrix4f;
import thunder.hack.systems.cosmetics.CosmeticEntry;
import thunder.hack.systems.cosmetics.CosmeticSlot;
import thunder.hack.utility.render.Render3DUtil;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Loads and draws the Bedrock cosmetics - BK Client's {@code CosmeticRenderer}, ported onto this client's
 * world render path.
 *
 * <p>Assets are parsed once per {@code model|texture|animation} key and cached; a broken asset is remembered as
 * failed so the log is not flooded with the same parse error every frame.
 *
 * <p><b>Why not a FeatureRenderer.</b> BK attaches itself to the player renderer through
 * {@code FeatureRenderer}, which on 1.21.11 submits geometry through an {@code OrderedRenderCommandQueue}. This
 * client already draws custom world geometry through {@link Render3DUtil} layers, so the models are emitted
 * there instead: the same vertices from the same {@link BedrockModel} pose, on the same camera-relative matrix,
 * without a second render pipeline to keep aligned.
 */
public final class CosmeticRenderer {
    private record Asset(BedrockModel model, Map<String, BedrockAnimation.Clip> animations, Identifier texture,
                         BedrockModel.Bone torso) {
    }

    private static final Map<String, Asset> ASSETS = new HashMap<>();
    private static final Set<String> FAILED = new HashSet<>();
    /** Melee metadata, keyed by cosmetic id: transforms, variants, holy and emissive bones. */
    private static final Map<String, JsonObject> MELEE = new HashMap<>();
    private static final Map<String, Emission> EMISSIONS = new HashMap<>();
    private static boolean metadataLoaded;

    /** Bones authored as fullbright, with the colour they are tinted by. */
    record Emission(Set<String> bones, int color) {
        static final Emission NONE = new Emission(Set.of(), 0xFFFFFF);
    }

    private CosmeticRenderer() {
    }

    /** Drops every cached asset, so the next frame re-reads them - call after a resource reload. */
    public static void clear() {
        ASSETS.clear();
        FAILED.clear();
        MELEE.clear();
        EMISSIONS.clear();
        metadataLoaded = false;
    }

    private static JsonObject json(String path) throws Exception {
        try (InputStreamReader reader = new InputStreamReader(MinecraftClient.getInstance().getResourceManager()
                .getResourceOrThrow(Identifier.of("gombal", path)).getInputStream(), StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }

    private static Asset asset(CosmeticEntry entry) {
        if (entry == null) return null;
        String key = entry.model() + "|" + entry.texture() + "|" + entry.animation();
        if (FAILED.contains(key)) return null;

        Asset known = ASSETS.get(key);
        if (known != null) return known;

        try {
            BedrockModel model = BedrockModel.parse(json(entry.model()));
            Map<String, BedrockAnimation.Clip> animations = entry.animation() == null
                    ? Map.of() : BedrockAnimation.parse(json(entry.animation()));

            // The rig's own root, when the asset names one - otherwise the attachment is the model origin.
            BedrockModel.Bone torso = null;
            for (BedrockModel.Bone bone : model.bones)
                if (bone.name().equals("body") || bone.name().equals("torso")) {
                    torso = bone;
                    break;
                }

            known = new Asset(model, animations, Identifier.of("gombal", entry.texture()), torso);
            ASSETS.put(key, known);
            return known;
        } catch (Exception failure) {
            FAILED.add(key);
            System.err.println("[Cosmetics] Cannot load cosmetic " + entry.id() + ": " + failure);
            return null;
        }
    }

    public static BedrockModel model(CosmeticEntry entry) {
        Asset asset = asset(entry);
        return asset == null ? null : asset.model();
    }

    public static boolean available(CosmeticEntry entry) {
        return asset(entry) != null;
    }

    public static BedrockAnimation.Clip clip(CosmeticEntry entry, String... names) {
        Asset asset = asset(entry);
        if (asset == null) return null;
        for (String name : names) {
            BedrockAnimation.Clip exact = asset.animations().get(name);
            if (exact != null) return exact;
            for (var candidate : asset.animations().entrySet())
                if (candidate.getKey().endsWith("." + name)) return candidate.getValue();
        }
        return null;
    }

    public static BedrockAnimation.Clip idle(CosmeticEntry entry) {
        BedrockAnimation.Clip idle = clip(entry, "static_idle", "idle", "animation", "sway");
        Asset asset = asset(entry);
        return idle != null ? idle : asset == null || asset.animations().isEmpty()
                ? null : asset.animations().values().iterator().next();
    }

    /** Bones that must never be drawn: the attachment guides of the original animated arms. */
    private static Set<String> hidden(CosmeticEntry entry) {
        Set<String> result = new HashSet<>();
        if (entry.slot() == CosmeticSlot.MELEE)
            result.addAll(List.of("righthand", "lefthand", "righthand_pos", "lefthand_pos"));
        return result;
    }

    /**
     * Draws one cosmetic through the given model-space transform.
     *
     * @param transform everything up to and including the torso anchor and the entry's own offset/scale
     * @param clip      the idle animation, or null for none
     * @param seconds   the animation clock (state age in seconds)
     * @param alpha     0..255
     */
    public static void render(CosmeticEntry entry, Matrix4f transform, BedrockAnimation.Clip clip,
                              float seconds, int alpha) {
        Asset asset = asset(entry);
        if (asset == null) return;

        String procedural = entry.slot() == CosmeticSlot.WINGS && entry.animation() == null ? entry.model() : null;
        Matrix4f[] pose = asset.model().pose(clip, seconds, procedural);
        emit(entry, asset, transform, pose, alpha, null);
    }

    /** As {@link #render}, with an already composed pose - melee blends its own clips per bone. */
    public static void renderPose(CosmeticEntry entry, Matrix4f transform, Matrix4f[] pose, float seconds,
                                  Set<String> extraHidden) {
        Asset asset = asset(entry);
        if (asset != null) emit(entry, asset, transform, pose, 255, extraHidden);
    }

    /** The posed rig for an entry at this moment - the same pose {@link #render} composes. */
    public static Matrix4f[] poseFor(CosmeticEntry entry, float seconds) {
        Asset asset = asset(entry);
        if (asset == null) return new Matrix4f[0];
        BedrockAnimation.Clip clip = idle(entry);
        return asset.model().pose(clip, seconds,
                entry.slot() == CosmeticSlot.WINGS && entry.animation() == null ? entry.model() : null);
    }

    /**
     * The placed rig's vertical extent in blocks: {minY, maxY}. This is what puts a backpack on the back and a
     * character on the floor, instead of a constant that only fits the one asset it was tuned against.
     */
    public static float[] verticalBounds(CosmeticEntry entry, Matrix4f transform, Matrix4f[] pose) {
        Asset asset = asset(entry);
        if (asset == null || pose == null || pose.length == 0) return new float[]{0f, 0f};
        float[] b = asset.model().bounds(pose, hidden(entry));
        float min = Float.POSITIVE_INFINITY, max = Float.NEGATIVE_INFINITY;
        org.joml.Vector3f p = new org.joml.Vector3f();
        for (int i = 0; i < 8; i++) {
            float x = (i & 1) == 0 ? b[0] : b[3];
            float y = (i & 2) == 0 ? b[1] : b[4];
            float z = (i & 4) == 0 ? b[2] : b[5];
            transform.transformPosition(x, y, z, p);
            min = Math.min(min, p.y);
            max = Math.max(max, p.y);
        }
        return Float.isFinite(min) ? new float[]{min, max} : new float[]{0f, 0f};
    }

    /** A full-body character: the pose is already composed and the colour carries its alpha. */
    public static void renderCharacter(CosmeticEntry entry, Matrix4f transform, Matrix4f[] pose, int color) {
        Asset asset = asset(entry);
        if (asset == null) return;
        emit(entry, asset, transform, pose, (color >>> 24) & 255, null);
    }

    /**
     * BK's wardrobe preview: the actual rig, posed, scaled into the card and turning slowly.
     *
     * <p>The card is a rectangle in GUI pixels, so the model is placed in the same space BK places theirs -
     * centred in the card, pushed far back in Z, flipped on Y because Bedrock's axes point up, and shifted by the
     * posed bounds so whatever the asset's origin is, it sits in the middle of its frame. Nothing here touches
     * the game state; an asset that cannot be parsed simply leaves the card empty, as it does in BK.
     */
    public static void renderPreview(net.minecraft.client.gui.DrawContext context,
                                     CosmeticEntry entry, float x, float y, float width, float height) {
        if (entry == null || width <= 0 || height <= 0) return;
        Asset asset = asset(entry);
        if (asset == null) return;

        float seconds = (System.nanoTime() % 3_600_000_000_000L) / 1_000_000_000f;
        Matrix4f[] pose;
        if (entry.slot() == CosmeticSlot.MELEE) {
            // A weapon is previewed as it hangs at rest, so the whole blade is inside the card.
            pose = asset.model().pose(null, 0, null);
        } else {
            BedrockAnimation.Clip clip = idle(entry);
            pose = asset.model().pose(clip, seconds,
                    entry.slot() == CosmeticSlot.WINGS && entry.animation() == null ? entry.model() : null);
        }

        float[] bounds = asset.model().bounds(pose, hidden(entry));
        float span = Math.max(bounds[3] - bounds[0], Math.max(bounds[4] - bounds[1], bounds[5] - bounds[2]));
        float scale = Math.min(width, height) * .70f / Math.max(.1f, span);

        Matrix4f matrix = new Matrix4f()
                .translate(x + width / 2f, y + height / 2f, 100f)
                .scale(scale, -scale, scale)
                .rotateX(.12f)
                .rotateY(entry.slot() == CosmeticSlot.CHARACTER ? (float) Math.PI
                        : .45f + (float) Math.sin(seconds * .45f) * .28f)
                .translate(-(bounds[0] + bounds[3]) / 2f, -(bounds[1] + bounds[4]) / 2f,
                        -(bounds[2] + bounds[5]) / 2f);

        // The GUI's own pose has to be baked in: these vertices are emitted straight into a pipeline, not
        // through GuiRender, so without it the rig is placed at raw 0..width coordinates and lands off the
        // card (or off the screen entirely) - which is why the cards looked empty.
        org.joml.Matrix3x2f g = context.getMatrices();
        Matrix4f gui = new Matrix4f(
                g.m00, g.m10, 0f, 0f,
                g.m01, g.m11, 0f, 0f,
                0f, 0f, 1f, 0f,
                g.m20, g.m21, 0f, 1f);
        Matrix4f screen = new Matrix4f(gui).mul(matrix);
        RenderLayer layer = Render3DUtil.skinLayerNoDepth(asset.texture());
        emit(entry, asset, screen, pose, 255, null, layer);
        // The rig only lives in the shared immediate buffer until someone draws that layer. World passes flush it
        // at the end of the frame; a GUI frame does not, so the wardrobe was building every model and then
        // throwing it away - which is exactly why the cards were empty no matter where the model was placed.
        Render3DUtil.flush(layer);
    }

    /** The rig's animation clips, for the melee controller and the character poses. */
    public static Map<String, BedrockAnimation.Clip> animations(CosmeticEntry entry) {
        Asset asset = asset(entry);
        return asset == null ? Map.of() : asset.animations();
    }

    /** BK's {@code cosmetics/melee/index.json} entry: authored transforms, variants, holy and emission bones. */
    public static JsonObject metadata(CosmeticEntry entry) {
        if (!metadataLoaded) {
            metadataLoaded = true;
            try {
                JsonObject root = json("cosmetics/melee/index.json");
                for (var item : root.getAsJsonArray("melee")) {
                    JsonObject object = item.getAsJsonObject();
                    MELEE.put(object.get("key").getAsString(), object);
                }
            } catch (Exception failure) {
                System.err.println("[Cosmetics] Cannot read melee transforms: " + failure);
            }
        }
        return entry == null ? null : MELEE.get(entry.id());
    }

    /**
     * BK's first-person anchor: the animated {@code camera}/{@code idle_view} bone of the rig, in hand space.
     * The authored position is divided by 16, the Y and Z axes are flipped, and the camera pose is applied first.
     */
    public static Matrix4f firstPersonAnchor(CosmeticEntry entry, BedrockAnimation.Pose camera) {
        Matrix4f matrix = new Matrix4f();
        Asset asset = asset(entry);
        if (asset == null) return matrix;

        BedrockModel.Bone anchor = null;
        for (BedrockModel.Bone bone : asset.model().bones)
            if (bone.name().equals("idle_view")) {
                anchor = bone;
                break;
            }
        if (anchor == null) for (BedrockModel.Bone bone : asset.model().bones)
            if (bone.name().equals("camera")) {
                anchor = bone;
                break;
            }

        float[] p = camera.position(), r = camera.rotation();
        matrix.translate(p[0] / 16, -p[1] / 16, -p[2] / 16)
                .rotateZ((float) Math.toRadians(-r[2]))
                .rotateY((float) Math.toRadians(r[1]))
                .rotateX((float) Math.toRadians(r[0]));
        if (anchor != null)
            matrix.translate(anchor.pivot()[0] / 16, -anchor.pivot()[1] / 16, -anchor.pivot()[2] / 16);
        return matrix;
    }

    /** BK's third-person hand placement: the authored item transform, then the hand bone's pivot. */
    public static Matrix4f thirdPersonTransform(CosmeticEntry entry, boolean left) {
        Matrix4f matrix = new Matrix4f();
        JsonObject meta = metadata(entry);
        if (meta != null && meta.has("transforms")) {
            JsonObject transform = meta.getAsJsonObject("transforms")
                    .getAsJsonObject(left ? "thirdperson_lefthand" : "thirdperson_righthand");
            if (transform != null) {
                float[] p = BedrockModel.vector(transform.get("translation"), 0);
                float[] r = BedrockModel.vector(transform.get("rotation"), 0);
                float[] s = BedrockModel.vector(transform.get("scale"), 1);
                matrix.translate(p[0] / 16, p[1] / 16, p[2] / 16)
                        .rotateX((float) Math.toRadians(r[0]))
                        .rotateY((float) Math.toRadians(r[1]))
                        .rotateZ((float) Math.toRadians(r[2]))
                        .scale(s[0], s[1], s[2]);
            }
        }
        matrix.rotateZ((float) Math.PI);
        Asset asset = asset(entry);
        if (asset != null) for (BedrockModel.Bone bone : asset.model().bones)
            if (bone.name().equals("thirdperson_hand")) {
                matrix.translate(bone.pivot()[0] / 16, -bone.pivot()[1] / 16, -bone.pivot()[2] / 16);
                break;
            }
        return matrix;
    }

    /** Bones the source data marks as holy - the ones that glow. */
    static Set<String> holyBones(CosmeticEntry entry) {
        JsonObject meta = metadata(entry);
        if (meta == null || !meta.has("holyBones")) return Set.of();
        Set<String> bones = new HashSet<>();
        for (var bone : meta.getAsJsonArray("holyBones")) bones.add(bone.getAsString());
        return bones;
    }

    /**
     * BK's holy material, without their custom shader: the holy bones are drawn a second time on an additive,
     * non depth-writing layer. Bright texels add to what is already there, so the blade's glow reads on top of
     * its own texture, and the depth pass that already ran keeps it from bleeding through walls.
     */
    public static void renderGlow(CosmeticEntry entry, Matrix4f transform, Matrix4f[] pose, Set<String> extraHidden) {
        Asset asset = asset(entry);
        if (asset == null) return;
        Set<String> holy = holyBones(entry);
        if (holy.isEmpty()) return;

        Set<String> hidden = extraHidden == null ? hidden(entry) : new HashSet<>(extraHidden);
        RenderLayer layer = Render3DUtil.glowLayer(asset.texture());
        VertexConsumer vertices = Render3DUtil.buffer(layer);
        int color = 0x8CFFFFFF;

        for (int i = 0; i < asset.model().bones.size(); i++) {
            BedrockModel.Bone bone = asset.model().bones.get(i);
            if (!asset.model().hidden(bone, holy) || asset.model().hidden(bone, hidden)) continue;
            for (BedrockModel.Cube cube : bone.cubes()) {
                Matrix4f matrix = new Matrix4f(transform).mul(pose[i]);
                BedrockModel.transform(matrix, cube.pivot(), cube.rotation(), null);
                if (!finite(matrix)) continue;
                float determinant = matrix.determinant();
                if (Math.abs(determinant) < 1.0e-12f) continue;
                for (BedrockModel.Face face : cube.faces()) {
                    for (int corner = 0; corner < 4; corner++) {
                        int ordered = determinant < 0 ? 3 - corner : corner;
                        int p = ordered * 3, t = ordered * 2;
                        Render3DUtil.vertexTex(vertices, matrix,
                                -face.vertices()[p] / 16f, face.vertices()[p + 1] / 16f, face.vertices()[p + 2] / 16f,
                                face.uv()[t], face.uv()[t + 1], color);
                    }
                }
            }
        }
        Render3DUtil.flush(layer);
    }

    /** BK's emissive bones for this weapon, or an empty set. */
    static Emission emission(CosmeticEntry entry) {
        if (entry == null || entry.slot() != CosmeticSlot.MELEE) return Emission.NONE;
        return EMISSIONS.computeIfAbsent(entry.id(), key -> {
            JsonObject meta = metadata(entry);
            if (meta == null || !meta.has("emissionBones")) return Emission.NONE;
            Set<String> bones = new HashSet<>();
            for (var bone : meta.getAsJsonArray("emissionBones")) bones.add(bone.getAsString());
            if (bones.isEmpty()) return Emission.NONE;
            float[] tint = BedrockModel.vector(meta.get("emissionColor"), 1);
            int color = channel(tint[0]) << 16 | channel(tint[1]) << 8 | channel(tint[2]);
            return new Emission(Set.copyOf(bones), color);
        });
    }

    private static int channel(float value) {
        return Math.round((Float.isFinite(value) ? Math.clamp(value, 0, 1) : 1) * 255);
    }

    private static void emit(CosmeticEntry entry, Asset asset, Matrix4f transform, Matrix4f[] pose,
                             int alpha, Set<String> extraHidden) {
        // Depth-tested and depth-writing, with the texture's own sampler: these are solid rigs, not sprites -
        // a translucent no-depth layer would show the far side of every box through the near one.
        emit(entry, asset, transform, pose, alpha, extraHidden, Render3DUtil.skinLayer(asset.texture()));
    }

    /** As {@link #emit}, on a caller-chosen layer - the wardrobe previews draw into a screen, without depth. */
    private static void emit(CosmeticEntry entry, Asset asset, Matrix4f transform, Matrix4f[] pose,
                             int alpha, Set<String> extraHidden, RenderLayer layer) {
        VertexConsumer vertices = Render3DUtil.buffer(layer);

        Set<String> hidden = extraHidden == null ? hidden(entry) : new HashSet<>(extraHidden);
        if (extraHidden != null) hidden.addAll(List.of("righthand", "lefthand", "righthand_pos", "lefthand_pos"));

        Emission emission = emission(entry);
        int color = (Math.max(0, Math.min(255, alpha)) << 24) | 0xFFFFFF;

        for (int i = 0; i < asset.model().bones.size(); i++) {
            BedrockModel.Bone bone = asset.model().bones.get(i);
            if (asset.model().hidden(bone, hidden)) continue;
            // Authored emissive parts are tinted with their own colour - "glowing blade" in the source data.
            int boneColor = asset.model().hidden(bone, emission.bones())
                    ? (color & 0xFF000000) | emission.color() : color;

            for (BedrockModel.Cube cube : bone.cubes()) {
                Matrix4f matrix = new Matrix4f(transform).mul(pose[i]);
                BedrockModel.transform(matrix, cube.pivot(), cube.rotation(), null);
                // A degenerate or non-finite transform (an asset with a zero-size bone, an animation whose
                // channel divides by a zero length) collapses every cube onto a line, and a line across the
                // world is what a stretched, sliced-looking rig is made of. Skip those instead of drawing them.
                if (!finite(matrix)) continue;
                float determinant = matrix.determinant();
                if (Math.abs(determinant) < 1.0e-12f) continue;

                for (BedrockModel.Face face : cube.faces()) {
                    for (int corner = 0; corner < 4; corner++) {
                        // A mirrored transform flips the winding; the vertices are re-ordered to keep the
                        // outward face outward instead of drawing it inside-out.
                        int ordered = determinant < 0 ? 3 - corner : corner;
                        int p = ordered * 3, t = ordered * 2;
                        Render3DUtil.vertexTex(vertices, matrix,
                                -face.vertices()[p] / 16f, face.vertices()[p + 1] / 16f, face.vertices()[p + 2] / 16f,
                                face.uv()[t], face.uv()[t + 1], boneColor);
                    }
                }
            }
        }

        Render3DUtil.flush(layer);
    }

    /** True when every element of the transform is a real, reasonably scaled number. */
    private static boolean finite(Matrix4f m) {
        for (int column = 0; column < 4; column++)
            for (int row = 0; row < 4; row++) {
                float value = m.get(column, row);
                if (!Float.isFinite(value) || Math.abs(value) > 64f) return false;
            }
        return true;
    }

    /** The rig's torso bone, if the asset names one; used to place the attachment. */
    public static BedrockModel.Bone torso(CosmeticEntry entry) {
        Asset asset = asset(entry);
        return asset == null ? null : asset.torso();
    }
}
