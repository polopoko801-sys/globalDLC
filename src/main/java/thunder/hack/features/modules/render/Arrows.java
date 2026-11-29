package thunder.hack.features.modules.render;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.Camera;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.Monster;
import net.minecraft.entity.passive.PassiveEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix3x2f;
import thunder.hack.core.Managers;
import thunder.hack.features.modules.Module;
import thunder.hack.features.modules.client.HudEditor;
import thunder.hack.setting.Setting;
import thunder.hack.setting.impl.ColorSetting;
import thunder.hack.utility.render.GuiRender;
import thunder.hack.utility.render.Render2DEngine;

import java.awt.Color;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * BKClient's arrows ({@code systems/modules/modules/visuals/Tracers}, arrow mode, MIT, bkubiakdev): BK's arrow
 * texture around the crosshair, one per target, pointing where it is, in the theme accent (friends green), blended
 * SRC_ALPHA / ONE so it glows. Each arrow springs in from twice its distance with BK's BAKEK overshoot and fades
 * away the same way when its target leaves.
 */
public final class Arrows extends Module {
    public enum ColorMode {Theme, Custom, Distance}

    private final Setting<Boolean> players = new Setting<>("Players", true);
    private final Setting<Boolean> mobs = new Setting<>("Mobs", false);
    private final Setting<Boolean> animals = new Setting<>("Animals", false);
    private final Setting<Boolean> invisibles = new Setting<>("Invisibles", true);
    private final Setting<Boolean> friends = new Setting<>("Friends", true);
    private final Setting<Float> range = new Setting<>("Range", 100f, 5f, 256f);
    private final Setting<Float> radius = new Setting<>("Radius", 50f, 15f, 150f);
    private final Setting<Float> scale = new Setting<>("Scale", 1f, 0.5f, 5f);
    private final Setting<ColorMode> colorMode = new Setting<>("ColorMode", ColorMode.Theme);
    private final Setting<ColorSetting> color = new Setting<>("Color", new ColorSetting(new Color(255, 255, 255)),
            v -> colorMode.is(ColorMode.Custom));
    private final Setting<ColorSetting> friendColor = new Setting<>("FriendColor", new ColorSetting(new Color(0, 255, 0)));

    private static final Identifier ARROW = Identifier.of("bkclient", "textures/arrow.png");
    private static final long SHOW_MS = 500L;

    /** BK's Animation(500, BAKEK) per entity. */
    private static final class Show {
        float value, start, target;
        long startTime;

        float update(boolean on) {
            float t = on ? 1f : 0f;
            long now = System.currentTimeMillis();
            if (t != target) {
                start = value;
                target = t;
                startTime = now;
            }
            float p = Math.min(1f, (now - startTime) / (float) SHOW_MS);
            value = p >= 1f ? target : start + (target - start) * bakek(p);
            return value;
        }
    }

    private final Map<Entity, Show> arrows = new HashMap<>();

    public Arrows() {
        super("Arrows", Category.RENDER);
    }

    @Override
    public void onDisable() {
        arrows.clear();
    }

    public void onRender2D(DrawContext context) {
        if (mc.world == null || mc.player == null) {
            arrows.clear();
            return;
        }
        float tickDelta = mc.getRenderTickCounter().getTickProgress(false);
        Camera camera = mc.gameRenderer.getCamera();

        // targets that left fade out, new ones are picked up
        Set<Entity> remove = new HashSet<>();
        for (Map.Entry<Entity, Show> e : arrows.entrySet()) {
            boolean show = valid(e.getKey());
            if (e.getValue().update(show) <= 0f && !show) remove.add(e.getKey());
        }
        remove.forEach(arrows::remove);
        for (Entity entity : mc.world.getEntities())
            if (valid(entity) && !arrows.containsKey(entity)) arrows.put(entity, new Show());

        float cx = mc.getWindow().getScaledWidth() / 2f, cy = mc.getWindow().getScaledHeight() / 2f;
        float size = 20f * scale.getValue();
        float dist = radius.getValue();
        // two passes: everyone else first, friends last - so a friend's arrow is always drawn on top
        for (int pass = 0; pass < 2; pass++)
        for (Map.Entry<Entity, Show> e : arrows.entrySet()) {
            float show = e.getValue().value;
            if (show <= 0f) continue;
            Entity entity = e.getKey();
            boolean friend = entity instanceof PlayerEntity p && Managers.FRIEND.isFriend(p);
            if (friend != (pass == 1)) continue;
            float angle = angle(entity, tickDelta, camera);
            // BK: rotate about the crosshair, then scale by (2 - show) so the arrow flies in from twice as far
            float k = 2f - show;
            Matrix3x2f pose = new Matrix3x2f(GuiRender.pose(context))
                    .translate(cx, cy)
                    .rotate((float) Math.toRadians(angle))
                    .scale(k, k);
            int argb = Render2DEngine.injectAlpha(colorOf(entity), Math.round(255 * MathHelper.clamp(show, 0f, 1f))).getRGB();
            float x0 = -size / 2f, x1 = size / 2f, y0 = dist - size / 2f, y1 = dist + size / 2f;
            GuiRender.texturedGlow(context, ARROW, Render2DEngine.currentClip(), vc -> {
                GuiRender.vertexTex(vc, pose, x0, y1, 0f, 1f, argb);
                GuiRender.vertexTex(vc, pose, x1, y1, 1f, 1f, argb);
                GuiRender.vertexTex(vc, pose, x1, y0, 1f, 0f, argb);
                GuiRender.vertexTex(vc, pose, x0, y0, 0f, 0f, argb);
            });
        }
    }

    private boolean valid(Entity entity) {
        if (!(entity instanceof LivingEntity living) || entity == mc.player || !living.isAlive() || entity.isRemoved()) return false;
        if (mc.world == null || mc.world.getEntityById(entity.getId()) != entity) return false;
        if (mc.player.distanceTo(entity) > range.getValue()) return false;
        if (entity.isInvisible() && !invisibles.getValue()) return false;
        if (entity instanceof PlayerEntity player) {
            if (thunder.hack.features.modules.render.Pets.isPet(player) || player.getId() == -1337420) return false;
            if (Managers.FRIEND.isFriend(player)) return friends.getValue();
            return players.getValue();
        }
        if (entity instanceof Monster) return mobs.getValue();
        if (entity instanceof PassiveEntity) return animals.getValue();
        return false;
    }

    private Color colorOf(Entity entity) {
        if (entity instanceof PlayerEntity p && Managers.FRIEND.isFriend(p)) return friendColor.getValue().getColorObject();
        return switch (colorMode.getValue()) {
            case Custom -> color.getValue().getColorObject();
            case Distance -> {
                float t = (float) MathHelper.clamp(mc.player.distanceTo(entity) / range.getValue(), 0f, 1f);
                yield Color.getHSBColor(t * 0.33f, 0.85f, 1f);
            }
            default -> HudEditor.getColor(0);
        };
    }

    /** BK's calculateAngle: the target's direction in the camera's yaw frame, 0 = straight ahead (up). */
    private static float angle(Entity entity, float tickDelta, Camera camera) {
        Vec3d cam = camera.getCameraPos();
        double px = MathHelper.lerp(tickDelta, entity.lastRenderX, entity.getX()) - cam.x;
        double pz = MathHelper.lerp(tickDelta, entity.lastRenderZ, entity.getZ()) - cam.z;
        double yaw = Math.toRadians(camera.getYaw());
        double cos = Math.cos(yaw), sin = Math.sin(yaw);
        double rotY = -(pz * cos - px * sin);
        double rotX = -(px * cos + pz * sin);
        return (float) (Math.atan2(rotY, rotX) * 180.0 / Math.PI - 90.0);
    }

    /** BK's Easing.BAKEK: cubic-bezier(0.45, 1.45, 0.49, 1.15) - a springy overshoot. */
    private static float bakek(float p) {
        float x1 = 0.45f, y1 = 1.45f, x2 = 0.49f, y2 = 1.15f;
        float t = p;
        for (int i = 0; i < 8; i++) {
            float x = 3f * (1f - t) * (1f - t) * t * x1 + 3f * (1f - t) * t * t * x2 + t * t * t;
            float dx = 3f * ((1f - t) * (1f - 3f * t) * x1 + (2f * t - 3f * t * t) * x2) + 3f * t * t;
            if (Math.abs(x - p) < 1e-5f || Math.abs(dx) < 1e-6f) break;
            t = MathHelper.clamp(t - (x - p) / dx, 0f, 1f);
        }
        return 3f * (1f - t) * (1f - t) * t * y1 + 3f * (1f - t) * t * t * y2 + t * t * t;
    }
}
