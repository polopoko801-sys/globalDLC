package thunder.hack.features.modules.render;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix3x2f;
import thunder.hack.features.modules.Module;
import thunder.hack.features.modules.client.HudEditor;
import thunder.hack.setting.Setting;
import thunder.hack.utility.render.GuiRender;
import thunder.hack.utility.render.Render2DEngine;
import thunder.hack.utility.render.Render3DEngine;
import thunder.hack.utility.render.TextureStorage;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Fog left behind the player, in the client's own colour.
 *
 * <p>A puff is dropped every few centimetres of movement and lives about a second: it starts as a small dense
 * cloud at hip height, spreads and thins as it ages, and the oldest ones are gone first - so what is on screen is
 * always the last second of your path, not a rope that keeps growing.
 *
 * <p>Drawn as camera-facing sprites in world space (projected to the screen, like the Trails ribbon), with the
 * soft {@code ghostGlow} texture: a hard-edged disc would read as a string of dots, and the fog has to overlap
 * itself to look like fog rather than beads. Each puff also gets a small random offset and size, because a line of
 * identical circles reads as a chain.
 */
public class TrailFog extends Module {
    public TrailFog() {
        super("TrailFog", Category.RENDER);
    }

    /** How long one puff lasts, in ms - the whole trail is therefore this long. */
    private final Setting<Float> life = new Setting<>("Life", 1000f, 200f, 3000f);
    /** Diameter of one puff, in blocks, at the moment it is dropped. */
    private final Setting<Float> size = new Setting<>("Size", 1.3f, 0.3f, 5f);
    /** How far you have to walk before the next puff is dropped - the density of the trail. */
    private final Setting<Float> spacing = new Setting<>("Spacing", 0.28f, 0.05f, 1.5f);
    private final Setting<Float> opacity = new Setting<>("Opacity", 0.6f, 0.05f, 1f);
    /** How far a puff is thrown to the side of the path, so the trail has width instead of being a line. */
    private final Setting<Float> spread = new Setting<>("Spread", 0.35f, 0f, 1.5f);
    /** How far a puff drifts upwards over its life, like smoke lifting off the ground. */
    private final Setting<Float> rise = new Setting<>("Rise", 0.25f, 0f, 1.5f);
    /** Off: fog is dropped even while you stand still (it then piles up around your feet). */
    private final Setting<Boolean> onlyMoving = new Setting<>("OnlyWhenMoving", true);
    private final Setting<Boolean> hideFirstPerson = new Setting<>("HideInFirstPerson", false);

    private record Puff(Vec3d pos, double ox, double oy, double oz, float scale, long born) {
    }

    private record Sprite(float x, float y, float half, int argb) {
    }

    private final List<Puff> puffs = new ArrayList<>();
    private final Random random = new Random();
    /** Where the last puff was dropped, so the next one waits until you have moved far enough. */
    private Vec3d last;

    @Override
    public void onDisable() {
        puffs.clear();
        last = null;
    }

    @Override
    public void onLogout() {
        puffs.clear();
        last = null;
    }

    @Override
    public void onRenderUnderHud(DrawContext context) {
        if (fullNullCheck()) return;
        if (hideFirstPerson.getValue() && mc.options.getPerspective().isFirstPerson()) return;

        long now = System.currentTimeMillis();
        puffs.removeIf(p -> now - p.born() >= life.getValue());

        Vec3d at = mc.player.getLerpedPos(Render3DEngine.getTickDelta()).add(0, 0.95, 0);
        boolean moving = mc.player.getVelocity().horizontalLengthSquared() > 1.0E-4;

        if (!onlyMoving.getValue() || moving) {
            if (last == null || at.squaredDistanceTo(last) >= spacing.getValue() * spacing.getValue()) {
                drop(at, now);
                last = at;
            }
        } else {
            // standing still: the next step starts a fresh puff instead of one appearing behind you at once
            last = null;
        }

        if (puffs.isEmpty()) return;

        var camera = mc.gameRenderer.getCamera();
        Vec3d forward = Vec3d.fromPolar(camera.getPitch(), camera.getYaw());
        Vec3d up = forward.crossProduct(new Vec3d(0, 1, 0)).normalize().crossProduct(forward).normalize();

        Color accent = HudEditor.getColor(0);
        int rgb = accent.getRGB() & 0xFFFFFF;
        float lifeMs = Math.max(1f, life.getValue());

        List<Sprite> sprites = new ArrayList<>();
        for (Puff p : puffs) {
            float age = Math.clamp((now - p.born()) / lifeMs, 0f, 1f);
            // fog that has been in the air longer is thinner and wider - it dissipates instead of popping out
            float alpha = opacity.getValue() * (float) Math.pow(1f - age, 1.4);
            if (alpha <= 0.004f) continue;

            Vec3d centre = p.pos().add(p.ox(), p.oy() + rise.getValue() * age, p.oz());
            float radius = size.getValue() * p.scale() * 0.5f * (0.65f + 0.55f * age);

            Vec3d sc = Render3DEngine.worldSpaceToScreenSpace(centre);
            Vec3d se = Render3DEngine.worldSpaceToScreenSpace(centre.add(up.multiply(radius)));
            if (!(sc.z > 0 && sc.z < 1) || !(se.z > 0 && se.z < 1)) continue;

            float half = (float) Math.hypot(se.x - sc.x, se.y - sc.y);
            if (half < 0.7f) continue;
            // a puff right in your face is not worth covering the screen for
            half = Math.min(half, 220f);

            int argb = (Math.round(MathHelper.clamp(alpha, 0f, 1f) * 255) << 24) | rgb;
            sprites.add(new Sprite((float) sc.x, (float) sc.y, half, argb));
        }
        if (sprites.isEmpty()) return;

        // oldest first: the newest puff (by your feet) is the one that must be on top of the trail
        Matrix3x2f pose = GuiRender.pose(context);
        GuiRender.textured(context, TextureStorage.ghostGlow, Render2DEngine.currentClip(), vc -> {
            for (Sprite s : sprites) {
                float x = s.x(), y = s.y(), h = s.half();
                int c = s.argb();
                GuiRender.vertexTex(vc, pose, x - h, y - h, 0f, 0f, c);
                GuiRender.vertexTex(vc, pose, x - h, y + h, 0f, 1f, c);
                GuiRender.vertexTex(vc, pose, x + h, y + h, 1f, 1f, c);
                GuiRender.vertexTex(vc, pose, x + h, y - h, 1f, 0f, c);
            }
        });
    }

    /** One puff at the player's position, thrown a little to the side so the trail has a body. */
    private void drop(Vec3d at, long now) {
        double angle = random.nextDouble() * Math.PI * 2;
        double away = random.nextDouble() * spread.getValue();
        double drift = spread.getValue() * 0.25;
        float scale = 0.75f + random.nextFloat() * 0.5f;
        puffs.add(new Puff(at,
                Math.cos(angle) * away, random.nextGaussian() * drift, Math.sin(angle) * away,
                scale, now));
    }
}
