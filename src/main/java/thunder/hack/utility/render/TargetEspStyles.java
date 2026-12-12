package thunder.hack.utility.render;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.entity.LivingEntity;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix3x2f;
import thunder.hack.features.modules.client.HudEditor;

import java.util.ArrayList;
import java.util.List;

/**
 * Kilaura's target ESP shapes, re-drawn for 1.21.11 by projecting world points and emitting front-facing screen
 * quads ({@link ProjectedGlass}):
 * <ul>
 *     <li>NurikZapen - the capture marker spinning on the target;</li>
 *     <li>Jello / Sims - 1:1 Rockstar Free 2.0 {@code visuals.TargetESP}.</li>
 * </ul>
 * Celestial's target ESPs (Jello / Astolfo circle, Sims Mark) live in Kilaura itself, like in Celestial's KillAura.
 */
public final class TargetEspStyles {
    private TargetEspStyles() {
    }

    private static long lastNanos = System.nanoTime();
    // Rockstar TargetESP's height / animat
    private static double simsHeight;
    private static boolean simsAnimat;

    /** Call once per frame before drawing; returns the frame time in seconds (Feature.deltaTime()). */
    private static float frame() {
        long now = System.nanoTime();
        float dt = Math.min(0.1f, (now - lastNanos) / 1.0E9f);
        lastNanos = now;
        return dt;
    }

    // ------------------------------------------------------------------ Rockstar TargetESP "Jello"

    public static void rockstarJello(DrawContext ctx, LivingEntity t, Vec3d p, double circleSize) {
        frame();
        double everyTime = 1500;
        double drawTime = (System.currentTimeMillis() % everyTime);
        boolean drawMode = drawTime > (everyTime / 2);
        double drawPercent = drawTime / (everyTime / 2);
        // true when goes up
        if (!drawMode) {
            drawPercent = 1 - drawPercent;
        } else {
            drawPercent -= 1;
        }
        drawPercent = easeInOutQuad(drawPercent);

        double radius = circleSize;
        double height = t.getHeight() + 0.1;
        double x = p.x;
        double y = p.y + height * drawPercent;
        double z = p.z;
        double eased = (height / 3) * ((drawPercent > 0.5) ? 1 - drawPercent : drawPercent) * ((drawMode) ? -1 : 1);

        List<float[]> quads = new ArrayList<>();
        List<Integer> cols = new ArrayList<>();
        for (int lox = 0; lox < 360; lox += 5) {
            // ClientHelper.getClientColor(5, lox, 5)
            int color = HudEditor.getColor(lox).getRGB();
            double x1 = x - Math.sin(lox * Math.PI / 180F) * radius;
            double z1 = z + Math.cos(lox * Math.PI / 180F) * radius;
            double x2 = x - Math.sin((lox - 5) * Math.PI / 180F) * radius;
            double z2 = z + Math.cos((lox - 5) * Math.PI / 180F) * radius;
            float[] a = proj(x1, y + eased, z1), b = proj(x2, y + eased, z2), c = proj(x2, y, z2), d = proj(x1, y, z1);
            if (a == null || b == null || c == null || d == null) continue;
            quads.add(new float[]{a[0], a[1], b[0], b[1], c[0], c[1], d[0], d[1]});
            cols.add(color);
        }
        Matrix3x2f pose = GuiRender.pose(ctx);
        GuiRender.quads(ctx, Render2DEngine.currentClip(), vc -> {
            for (int i = 0; i < quads.size(); i++) {
                int c = cols.get(i);
                // glColor(color, 0) on the eased edge, glColor(color, 255) on the ring
                ProjectedGlass.quad(vc, pose, quads.get(i), ProjectedGlass.withAlpha(c, 0f), ProjectedGlass.withAlpha(c, 0f), c | 0xFF000000, c | 0xFF000000);
            }
        });
        // GL_LINE_LOOP of each segment's ring edge
        for (int i = 0; i < quads.size(); i++) {
            float[] q = quads.get(i);
            Render2DEngine.drawThickLine(ctx, q[4], q[5], q[6], q[7], cols.get(i) | 0xFF000000, 1f);
        }
    }

    // ------------------------------------------------------------------ Rockstar TargetESP "Sims"

    public static void rockstarSims(DrawContext ctx, LivingEntity t, Vec3d p) {
        double dt = frame();
        float radius = 0.2f;
        int side = 4;

        if (simsAnimat) {
            simsHeight = MathHelper.lerp(Math.min(1.0, 2 * dt), simsHeight, 0.4);
            if (simsHeight > 0.39) simsAnimat = false;
        } else {
            simsHeight = MathHelper.lerp(Math.min(1.0, 4 * dt), simsHeight, 0.1);
            if (simsHeight < 0.11) simsAnimat = true;
        }

        var mc = net.minecraft.client.MinecraftClient.getInstance();
        double spin = Math.toRadians((mc.player.age + Render3DEngine.getTickDelta()) * 10);
        double base = p.y + t.getHeight() + simsHeight;
        // GLU Cylinder, GLU_LINE: draw(0 -> radius, 0.3) then, 0.3 up, draw(radius -> 0, 0.3); 100 stacks
        wireCylinder(ctx, p.x, base, p.z, 0f, radius, 0.3, side, spin);
        wireCylinder(ctx, p.x, base + 0.3, p.z, radius, 0f, 0.3, side, spin);
    }

    /**
     * A GLU_LINE cylinder: the slice edges plus a ring at each of its 100 stacks - so dense the diamond reads as
     * solid. enableSmoothLine(0.5F): glLineWidth 0.5 with smoothing, i.e. about one framebuffer pixel, depth off.
     */
    private static void wireCylinder(DrawContext ctx, double x, double y, double z, float baseR, float topR, double h, int slices, double spin) {
        int stacks = 100;
        // a 0.5-wide smoothed line covers about half a pixel: white at half strength
        int color = 0x80FFFFFF;
        float px = (float) (1.0 / net.minecraft.client.MinecraftClient.getInstance().getWindow().getScaleFactor());
        for (int s = 0; s <= stacks; s++) {
            double f = (double) s / stacks;
            double r = baseR + (topR - baseR) * f;
            if (r <= 0) continue;
            float[] prev = null;
            for (int i = 0; i <= slices; i++) {
                double a = spin + Math.PI * 2 * i / slices;
                float[] pt = proj(x + Math.cos(a) * r, y + h * f, z + Math.sin(a) * r);
                if (pt != null && prev != null)
                    Render2DEngine.drawThickLine(ctx, prev[0], prev[1], pt[0], pt[1], color, px);
                prev = pt;
            }
        }
        for (int i = 0; i < slices; i++) {
            double a = spin + Math.PI * 2 * i / slices;
            float[] b = proj(x + Math.cos(a) * baseR, y, z + Math.sin(a) * baseR);
            float[] tp = proj(x + Math.cos(a) * topR, y + h, z + Math.sin(a) * topR);
            if (b != null && tp != null)
                Render2DEngine.drawThickLine(ctx, b[0], b[1], tp[0], tp[1], color, px);
        }
    }

    // ------------------------------------------------------------------ Ghosts ("Dusze")

    /**
     * Three glowing souls dragging ONE continuous, tapering ribbon each, moving around the target in one of
     * the {@link GhostStyle} shapes: tilted orbits, a rising corkscrew, a funnel vortex, a figure-eight weave
     * or a smooth pseudo-random wander.
     *
     * <p>The tail used to be a chain of round glow sprites: even overlapped, their round edges read as a string
     * of balls with visible pinches between them. Now it is one ribbon of quads sharing their edges, textured
     * with a painted band of light and tapered along its length, so it reads as a single streak from head to
     * tail. All shapes share that renderer - only {@link #soulAt} decides where the souls fly.
     */
    public static void ghosts(DrawContext ctx, LivingEntity t, Vec3d p, int color, GhostStyle style) {
        frame();
        double time = System.currentTimeMillis() / 1000.0;
        Vec3d up = cameraUp();
        double radius = t.getWidth() * 0.85 + 0.25;
        // A long tail, not a stub: 80 samples at 11 ms is most of a second of motion, which is what turns
        // each soul into a band that wraps around the body instead of a comma hanging off a dot. Shorter than
        // it used to be, because a thick band eats the path it covers - a longer one just smeared the body.
        int souls = 4, tail = 80;
        List<List<float[]>> trails = new ArrayList<>(souls);

        for (int s = 0; s < souls; s++) {
            List<float[]> pts = new ArrayList<>(tail + 1);
            Vec3d prev = null;
            for (int k = 0; k <= tail; k++) {
                Vec3d w = soulAt(style, s, souls, time - k * 0.011, t, p, radius);
                // A wrapping path (the corkscrew looping from the feet to the head) teleports the soul from
                // one end to the other; that jump must not become a straight streak through the body, so the
                // link across it is cut. The same goes for a point behind the camera - it simply has no screen
                // position. Either way only that one segment is skipped, the rest of the ribbon stays joined.
                if (prev != null && prev.distanceTo(w) > 0.6) pts.add(null);
                float[] sp = proj(w.x, w.y, w.z);
                if (sp == null && !pts.isEmpty() && pts.get(pts.size() - 1) != null) pts.add(null);
                pts.add(sp);
                prev = w;
            }
            trails.add(pts);
        }

        Matrix3x2f pose = GuiRender.pose(ctx);

        // One continuous ribbon per soul, built from quads that share their edges - not a sprite per segment.
        // Three passes over the same path: a wide bloom that spills light onto the scene, the body of the
        // band, and the hot core. The texture supplies the falloff across the band, the vertices supply the
        // taper along it, so there is no visible joint and no hard outline: the trail is a gradient from
        // beginning to end.
        //
        // The widths are the whole of the look and they are deliberately larger than a "trail": what the
        // user asked for are THICK lines wrapping the target, not thin wisps - the band has to read as a
        // ribbon of light laid over the body even through the vanilla nametag and hitbox.
        GuiRender.texturedAdditive(ctx, TextureStorage.ghostStreak, Render2DEngine.currentClip(), vc -> {
            for (List<float[]> pts : trails) {
                ribbon(vc, pose, pts, withAlphaInt(color, 32), 5.2f);
                ribbon(vc, pose, pts, withAlphaInt(color, 92), 3.4f);
                ribbon(vc, pose, pts, withAlphaInt(mixWhite(color, 0.58f), 178), 1.25f);
            }
        });

        // No head sprite. There used to be a round glow at the front of every trail, and it was doing the
        // opposite of what the effect is for: a bright dot with something hanging off it reads as a dot, no
        // matter how long the thing behind it is. The taper in ribbonRun ends the band in a point instead,
        // so what you see is a long streak of light moving around the player.
    }

    /**
     * Draws one trail as a ribbon: at every sample the band is offset sideways by a normal averaged from
     * both neighbouring segments, so consecutive quads share an edge exactly. Per-segment offsets (the old
     * sprite chain) left a pinch at every joint, which is what made the trail look like separate pieces.
     *
     * <p>A null sample is a break - the soul teleported or went behind the camera - and each continuous run
     * is drawn on its own rather than bridged.
     */
    private static void ribbon(net.minecraft.client.render.VertexConsumer vc, Matrix3x2f pose,
                               List<float[]> pts, int argb, float widthScale) {
        int n = pts.size();
        int start = 0;
        while (start < n) {
            if (pts.get(start) == null) {
                start++;
                continue;
            }
            int end = start;
            while (end + 1 < n && pts.get(end + 1) != null) end++;
            ribbonRun(vc, pose, pts, start, end, argb, widthScale);
            start = end + 1;
        }
    }

    private static void ribbonRun(net.minecraft.client.render.VertexConsumer vc, Matrix3x2f pose,
                                  List<float[]> pts, int from, int to, int argb, float widthScale) {
        int count = to - from;
        if (count < 1) return;

        int rings = count + 1;
        float[] x = new float[rings], y = new float[rings];
        float[] nx = new float[rings], ny = new float[rings];
        float[] half = new float[rings], fade = new float[rings];

        for (int i = 0; i < rings; i++) {
            float[] p = pts.get(from + i);
            float[] before = pts.get(from + Math.max(0, i - 1));
            float[] after = pts.get(from + Math.min(count, i + 1));
            float tx = after[0] - before[0], ty = after[1] - before[1];
            float len = (float) Math.hypot(tx, ty);
            if (len < 1e-3f) {
                tx = 1f;
                ty = 0f;
                len = 1f;
            }

            x[i] = p[0];
            y[i] = p[1];
            nx[i] = -ty / len;
            ny[i] = tx / len;

            float f = 1f - i / (float) count;                       // 1 at the head, 0 at the tail
            // The head narrows to a point over its first few samples and the band then holds its width for
            // most of its length, thinning only as it dies out. A profile that was widest at the head and
            // tapered the whole way read as a comet with a bulge on the front - the round head sprite that
            // used to sit there only made that worse.
            //
            // The held width is wide (9 px half-width, so an 18 px band before the multipliers) and it fades
            // late: a band that starts thinning immediately is a wisp again by the middle of its arc.
            float tip = (float) Math.min(1.0, i / 6.0);
            tip = tip * tip * (3f - 2f * tip);
            half[i] = (9.2f * (0.62f + 0.38f * f) + 2.6f * tip) * widthScale;
            fade[i] = (float) Math.pow(f, 0.85) * (0.45f + 0.55f * tip);
        }

        int baseAlpha = (argb >>> 24) & 0xFF;
        int rgb = argb & 0xFFFFFF;

        for (int i = 0; i < count; i++) {
            float u0 = i / (float) count, u1 = (i + 1) / (float) count;
            int c0 = (Math.round(baseAlpha * fade[i]) << 24) | rgb;
            int c1 = (Math.round(baseAlpha * fade[i + 1]) << 24) | rgb;

            GuiRender.vertexTex(vc, pose, x[i] - nx[i] * half[i], y[i] - ny[i] * half[i], u0, 0f, c0);
            GuiRender.vertexTex(vc, pose, x[i + 1] - nx[i + 1] * half[i + 1], y[i + 1] - ny[i + 1] * half[i + 1], u1, 0f, c1);
            GuiRender.vertexTex(vc, pose, x[i + 1] + nx[i + 1] * half[i + 1], y[i + 1] + ny[i + 1] * half[i + 1], u1, 1f, c1);
            GuiRender.vertexTex(vc, pose, x[i] + nx[i] * half[i], y[i] + ny[i] * half[i], u0, 1f, c0);
        }
    }

    /** How {@link #ghosts}' souls move around the target; the ribbon renderer is the same for all shapes. */
    public enum GhostStyle {
        /** Three tilted orbits at bobbing heights - the original shape. */
        Orbit,
        /** A corkscrew looping from the feet up past the head, three spirals out of phase. */
        Rise,
        /** A spinning funnel: tight low, wide at the top. */
        Vortex,
        /** A lemniskate weaving in front of and behind the body. */
        Figure8,
        /** Smooth pseudo-random wandering - incommensurate sines, deterministic, so it never flickers. */
        Wander
    }

    /** World position of soul {@code s} of {@code souls} at time {@code tt} on the given {@link GhostStyle}. */
    private static Vec3d soulAt(GhostStyle style, int s, int souls, double tt, LivingEntity t, Vec3d p, double radius) {
        double phase = s * Math.PI * 2 / souls;
        return switch (style) {
            case Orbit -> {
                double a = tt * 2.4 + phase;
                double y = p.y + t.getHeight() * (0.5 + 0.38 * Math.sin(tt * 1.7 + phase));
                yield new Vec3d(p.x + Math.cos(a) * radius, y, p.z + Math.sin(a) * radius);
            }
            case Rise -> {
                double a = tt * 3.2 + phase;
                double f = loop01(tt * 0.35 + phase / (Math.PI * 2));       // 0 at the feet, 1 above the head
                double r = radius * (0.55 + 0.45 * Math.sin(f * Math.PI));  // fattest in the middle
                yield new Vec3d(p.x + Math.cos(a) * r, p.y - 0.15 + (t.getHeight() + 0.6) * f, p.z + Math.sin(a) * r);
            }
            case Vortex -> {
                double a = -tt * 3.6 + phase * 2;
                double f = loop01(tt * 0.3 + phase / (Math.PI * 2));
                double r = radius * (0.45 + 1.25 * f);                     // tight at the feet, wide at the top
                yield new Vec3d(p.x + Math.cos(a) * r, p.y + (t.getHeight() + 0.9) * f, p.z + Math.sin(a) * r);
            }
            case Figure8 -> {
                double a = tt * 1.9 + phase;
                double x = Math.cos(a);
                double z = Math.sin(2 * a) * 0.6;
                double y = p.y + t.getHeight() * (0.5 + 0.32 * Math.sin(tt * 2.3 + phase));
                yield new Vec3d(p.x + x * radius * 1.15, y, p.z + z * radius * 1.15);
            }
            case Wander -> {
                double a = tt * 0.9 + phase;
                double x = Math.sin(a * 1.7 + phase) * Math.cos(a * 0.6);
                double z = Math.sin(a * 1.3 + phase * 2) * Math.cos(a * 0.8);
                double y = 0.5 + 0.3 * Math.sin(a * 1.1 + phase * 3);
                yield new Vec3d(p.x + x * radius * 1.1, p.y + t.getHeight() * y, p.z + z * radius * 1.1);
            }
        };
    }

    /** {@code x mod 1}, always positive - the loop phase of the corkscrew / vortex shapes. */
    private static double loop01(double x) {
        return x - Math.floor(x);
    }

    // ------------------------------------------------------------------ Crystals ("Kryształy")

    /**
     * Small flat crystal shards floating around the target - the diamonds from the reference, not the
     * oversized 3D bipyramids this used to draw.
     *
     * <p>Each shard gets its own orbit radius, height, speed, phase and size from a stable hash, so the
     * cluster looks scattered instead of like a machined ring, yet never flickers: the same index always
     * lands in the same place at the same time. They are billboards ({@link TextureStorage#fxShard}) with a
     * light-to-dark vertex gradient, slowly spinning, over a faint dust glow.
     */
    /**
     * Crystals ("Kryształy"): one end-crystal sprite floating over the target, turning on the spot, lit from
     * behind.
     *
     * <p>It used to be fourteen small shards orbiting the body, which read as glitter rather than as a
     * crystal: at fourteen pixels across, a shard is a dot. One large sprite is recognisable at any distance,
     * and the shape carries the read on its own - the bloom, the bob and the turn are there to make it look
     * alive, not to make it legible.
     *
     * <p>The turn is a 2D rotation of the sprite. A crystal has no front, so revolving a front view is exactly
     * what the eye expects; building a real 3D crystal would cost a model, a shader and a projection for the
     * same picture.
     */
    public static void crystals(DrawContext ctx, LivingEntity t, Vec3d p, int color) {
        frame();
        double time = System.currentTimeMillis() / 1000.0;
        Vec3d up = cameraUp();
        Matrix3x2f pose = GuiRender.pose(ctx);

        // A slow bob and a breathing size, so the crystal floats over the body instead of hanging from a
        // string; both are small - a fast bob would read as a bouncing icon.
        double bob = Math.sin(time * 1.1) * 0.06;
        double pulse = 1.0 + 0.05 * Math.sin(time * 2.2);
        Vec3d centre = new Vec3d(p.x, p.y + t.getHeight() * 0.62 + bob, p.z);

        float[] c = sprite(centre, up, (float) (0.78 * pulse), 150f);
        if (c == null) return;

        // Two glow passes behind it: a wide wash and a tighter core. One pass is a grey blob; the pair reads
        // as light coming off the crystal.
        GuiRender.texturedAdditive(ctx, TextureStorage.ghostGlow, Render2DEngine.currentClip(), vc -> {
            int outer = withAlphaInt(color, 70);
            int inner = withAlphaInt(mixWhite(color, 0.45f), 100);
            quadSprite(vc, pose, c[0], c[1], c[2] * 2.2f, 0f, outer, outer, outer, outer);
            quadSprite(vc, pose, c[0], c[1], c[2] * 1.15f, 0f, inner, inner, inner, inner);
        });

        // Corner order is top-left, bottom-left, bottom-right, top-right, so the lit corner is the top-left
        // one - the light in the rest of the client comes from there too.
        float spin = (float) (time * 1.35);
        int top = withAlphaInt(mixWhite(color, 0.85f), 240);
        int left = withAlphaInt(mixWhite(color, 0.42f), 228);
        int right = withAlphaInt(scale(color, 0.92f), 216);
        int bottom = withAlphaInt(scale(color, 0.70f), 200);

        GuiRender.textured(ctx, TextureStorage.crystalTexture2, Render2DEngine.currentClip(), vc ->
                quadSprite(vc, pose, c[0], c[1], c[2], spin, top, left, right, bottom));
    }

    // ------------------------------------------------------------------ Wisps ("Ogniki")

    /**
     * Two plumes of fog rising off the target's shoulders.
     *
     * <p>This used to be a flame - one additive wisp sprite over a hot bloom - and additive blending can only
     * ever add brightness, so however soft the texture was, the result was a glowing ball hanging off the body.
     * Fog is the opposite of light: it hides what is behind it, which means normal alpha blending and a very
     * low alpha, layered heavily.
     *
     * <p>Each plume is a short column of puffs. A puff is born at the shoulder, rises, widens and thins out,
     * and the puffs are staggered in time so the column is continuous instead of a row of balls. Many faint
     * sprites rather than one bright one is the whole trick of the fog/cloud styles in the leaked clients, and
     * the only version of this that reads as vapour.
     *
     * @param scale the plume's size multiplier (the {@code WispScale} setting)
     */
    public static void wisps(DrawContext ctx, LivingEntity t, Vec3d p, int color, float scale) {
        frame();
        double time = System.currentTimeMillis() / 1000.0;
        double yaw = Math.toRadians(t.getYaw());
        Vec3d right = new Vec3d(Math.cos(yaw), 0, Math.sin(yaw));
        Vec3d up = cameraUp();
        Matrix3x2f pose = GuiRender.pose(ctx);

        // One block in pixels at the target, so a plume is a fixed height on the body rather than a fixed
        // number of pixels on the screen: it used to be a balloon up close and a spark far away.
        float[] unit = sprite(p.add(0, t.getHeight() * 0.5, 0), up, 1f, 4000f);
        if (unit == null) return;                     // the target is behind the camera
        float px = Math.max(10f, unit[2]);

        List<float[]> puffs = new ArrayList<>(16);
        List<Integer> cols = new ArrayList<>(16);

        int perSide = 7;
        for (int side = -1; side <= 1; side += 2) {
            double phase = side > 0 ? 0.0 : 0.5;
            for (int i = 0; i < perSide; i++) {
                // staggered birth: puff i is at a different point of its rise, so the plume never gaps
                double cycle = time * 0.34 + phase + (double) i / perSide;
                float f = (float) (cycle - Math.floor(cycle));
                double sway = Math.sin(time * 1.3 + phase + i * 1.7) * 0.05 * scale;
                Vec3d root = p.add(right.multiply(side * 0.20 * scale + sway))
                        .add(0, t.getHeight() * 0.64 + f * 0.60 * scale, 0);
                float[] s = proj(root.x, root.y, root.z);
                if (s == null) continue;

                // thin as it leaves the shoulder, widest halfway up, thin again once it has dispersed
                float body = 0.13f + 0.26f * (float) Math.sin(f * Math.PI);
                int alpha = Math.round(78f * (1f - f) * (float) Math.min(1.0, f * 5.0));
                if (alpha <= 2) continue;

                // two copies per puff: a wide faint wash and a tighter one. That is what gives a soft sprite
                // a body without making it a bright disc, which is exactly what one copy of it looked like.
                puffs.add(new float[]{s[0], s[1], body * px * scale * 1.9f});
                cols.add(withAlphaInt(mixWhite(color, 0.12f), Math.round(alpha * 0.55f)));
                puffs.add(new float[]{s[0], s[1], body * px * scale});
                cols.add(withAlphaInt(mixWhite(color, 0.20f), alpha));
            }
        }
        if (puffs.isEmpty()) return;

        // Normal blending, not texturedAdditive: fog occludes, it does not glow.
        GuiRender.textured(ctx, TextureStorage.ghostGlow, Render2DEngine.currentClip(), vc -> {
            for (int i = 0; i < puffs.size(); i++) {
                float[] d = puffs.get(i);
                int c = cols.get(i);
                quadSprite(vc, pose, d[0], d[1], d[2], 0f, c, c, c, c);
            }
        });
    }

    private static int withAlphaInt(int rgb, int alpha) {
        return (Math.max(0, Math.min(255, alpha)) << 24) | (rgb & 0xFFFFFF);
    }

    /** Mixes an RGB colour towards white by {@code k} (0..1), keeping only the colour bits. */
    private static int mixWhite(int rgb, float k) {
        float f = Math.clamp(k, 0f, 1f);
        int r = Math.round(((rgb >> 16) & 0xFF) + (255 - ((rgb >> 16) & 0xFF)) * f);
        int g = Math.round(((rgb >> 8) & 0xFF) + (255 - ((rgb >> 8) & 0xFF)) * f);
        int b = Math.round((rgb & 0xFF) + (255 - (rgb & 0xFF)) * f);
        return (r << 16) | (g << 8) | b;
    }

    /** Stable 0..1 value for a shard index, so its orbit never changes between frames. */
    private static double hash(int i, int salt) {
        double v = Math.sin(i * 127.1 + salt * 311.7) * 43758.5453;
        return v - Math.floor(v);
    }

    /**
     * One segment of a ribbon: a screen-space quad whose width is shared by both ends, extended a little
     * along its own direction so neighbouring segments overlap and never open a seam at a corner.
     */
    private static void trailQuad(net.minecraft.client.render.VertexConsumer vc, Matrix3x2f pose,
                                  float[] a, float[] b, float halfWidth, int color) {
        float dx = b[0] - a[0], dy = b[1] - a[1];
        float len = (float) Math.hypot(dx, dy);
        if (len < 1.0e-4f) return;
        float nx = -dy / len * halfWidth, ny = dx / len * halfWidth;
        float ux = dx / len * 0.4f, uy = dy / len * 0.4f;
        GuiRender.quad(vc, pose,
                a[0] - nx - ux, a[1] - ny - uy,
                a[0] + nx - ux, a[1] + ny - uy,
                b[0] + nx + ux, b[1] + ny + uy,
                b[0] - nx + ux, b[1] - ny + uy,
                color, color, color, color);
    }

    private static int scale(int rgb, float k) {
        int r = Math.min(255, Math.round(((rgb >> 16) & 0xFF) * k));
        int g = Math.min(255, Math.round(((rgb >> 8) & 0xFF) * k));
        int b = Math.min(255, Math.round((rgb & 0xFF) * k));
        return (r << 16) | (g << 8) | b;
    }

    // ------------------------------------------------------------------ BK Client markers

    /** BK's marker sheets, resolved once - the module rebuilds the name every frame and an Identifier is not free. */
    private static final java.util.Map<String, net.minecraft.util.Identifier> BK_MARKERS =
            new java.util.concurrent.ConcurrentHashMap<>();

    private static net.minecraft.util.Identifier bkMarkerTexture(String design) {
        // BK renames Nova to markernowy on disk; the design list keeps the readable name.
        String file = design.equals("nova") ? "markernowy" : design;
        return BK_MARKERS.computeIfAbsent(file,
                n -> net.minecraft.util.Identifier.of("gombal", "textures/target_render/" + n + ".png"));
    }

    /**
     * BK Client's Target ESP marker, ported 1:1 onto our projection: the design's own texture orbiting the
     * target in a ring, sized and spaced exactly as BK does it.
     *
     * <p>BK draws these as world-space billboards through {@code DrawUtility}; here each marker is projected and
     * drawn as a screen quad facing the camera, which is the same picture without a second render pass. The ring
     * parameters are BK's, not tuned: crystals step 30 degrees at 0.35 with the vertical wobble from
     * {@code |sin(i)|}, souls step 40 at 0.4 with the wider radius, and Among Us is flipped 180 degrees because
     * its sheet is drawn upside down.
     *
     * @param design  the BK design id, lower case ({@code amongus}, {@code skull}, {@code nova}, ...)
     * @param crystal the crystals animation style, otherwise the souls one
     * @param anim    0..1 marker appear animation
     * @param moving  the module's running rotation in degrees
     */
    public static void bkMarker(DrawContext ctx, LivingEntity t, Vec3d p, String design, boolean crystal,
                                int color, float sizeMul, float anim, float moving) {
        frame();
        if (anim <= 0.01f) return;

        Vec3d up = cameraUp();
        Matrix3x2f pose = GuiRender.pose(ctx);
        float width = t.getWidth() * 1.4f * sizeMul;
        boolean flip = design.contains("amongus");
        int alpha = Math.round(255f * Math.clamp(anim, 0f, 1f));
        int tint = withAlphaInt(color, alpha);
        int hot = withAlphaInt(mixWhite(color, 0.35f), alpha);

        GuiRender.textured(ctx, bkMarkerTexture(design), Render2DEngine.currentClip(), vc -> {
            if (crystal) {
                float val = 1.1f - 0.2f * anim;
                float half = 0.35f * sizeMul * 0.5f;
                for (int i = 0; i < 360; i += 30) {
                    double rad = Math.toRadians(i + moving * 0.8f);
                    Vec3d at = new Vec3d(
                            p.x + (float) (Math.sin(rad) * width * val),
                            p.y + 0.1 + t.getHeight() * Math.abs(Math.sin(Math.toRadians(i))),
                            p.z + (float) (Math.cos(rad) * width * val));
                    float[] s = sprite(at, up, half, 90f);
                    if (s == null) continue;
                    quadSprite(vc, pose, s[0], s[1], s[2], flip ? (float) Math.PI : 0f, tint, tint, tint, tint);
                }
            } else {
                float val = Math.max(0.5f, 1.2f - 0.5f * anim);
                float half = 0.4f * sizeMul * 0.5f;
                for (int i = 0; i < 360; i += 40) {
                    double rad = Math.toRadians(i + moving);
                    Vec3d at = new Vec3d(
                            p.x + (float) (Math.sin(rad) * width * val),
                            p.y + 0.1 + t.getHeight() * Math.abs(Math.sin(Math.toRadians(i * 2))),
                            p.z + (float) (Math.cos(rad) * width * val));
                    float[] s = sprite(at, up, half, 90f);
                    if (s == null) continue;
                    // Every other soul is lit a little brighter, which is what gives the ring depth on BK.
                    int c = (i / 40) % 2 == 0 ? tint : hot;
                    quadSprite(vc, pose, s[0], s[1], s[2], flip ? (float) Math.PI : 0f, c, c, c, c);
                }
            }
        });
    }

    // ------------------------------------------------------------------ NurikZapen

    /** NurikZapen ({@code CaptureMark}): the capture marker spinning (with its speed swinging back and forth) on the target. */
    public static void nurikZapen(DrawContext ctx, LivingEntity t, Vec3d p, float scale) {
        frame();
        Vec3d centre = p.add(0, t.getEyeHeight(t.getPose()) / 2f, 0);
        // ~1.25x the original 0.75 half-size, with a higher on-screen cap so it is not clipped back up close
        float[] s = sprite(centre, cameraUp(), 0.95f * scale, 110f);
        if (s == null) return;
        float angle = (float) Math.toRadians(thunder.hack.utility.render.animation.CaptureMark.angle());
        int c0 = HudEditor.getColor(270).getRGB(), c1 = HudEditor.getColor(90).getRGB();
        int c2 = HudEditor.getColor(0).getRGB(), c3 = HudEditor.getColor(180).getRGB();
        Matrix3x2f pose = GuiRender.pose(ctx);
        GuiRender.textured(ctx, TextureStorage.captureAlpha, Render2DEngine.currentClip(), vc -> quadSprite(vc, pose, s[0], s[1], s[2], angle, c0, c1, c2, c3));
    }

    /** Camera's up vector in world space. */
    private static Vec3d cameraUp() {
        var cam = net.minecraft.client.MinecraftClient.getInstance().gameRenderer.getCamera();
        Vec3d forward = Vec3d.fromPolar(cam.getPitch(), cam.getYaw());
        Vec3d right = forward.crossProduct(new Vec3d(0, 1, 0)).normalize();
        return right.crossProduct(forward).normalize();
    }

    /** A camera-facing sprite of world half-size {@code half}: {screen x, screen y, pixel half-size}, or null. */
    private static float[] sprite(Vec3d w, Vec3d up, float half, float maxPx) {
        Vec3d s = Render3DEngine.worldSpaceToScreenSpace(w);
        if (!(s.z > 0 && s.z < 1)) return null;
        Vec3d e = Render3DEngine.worldSpaceToScreenSpace(w.add(up.multiply(half)));
        if (!(e.z > 0 && e.z < 1)) return null;
        float px = (float) Math.hypot(e.x - s.x, e.y - s.y);
        // capped, so a target right in your face does not fill the screen
        return px < 0.3f ? null : new float[]{(float) s.x, (float) s.y, Math.min(px, maxPx)};
    }

    /** A textured square of half-size h at (x, y), turned by {@code angle}; corner colours top-left, bottom-left, bottom-right, top-right. */
    private static void quadSprite(net.minecraft.client.render.VertexConsumer vc, Matrix3x2f pose, float x, float y, float h, float angle,
                                   int c0, int c1, int c2, int c3) {
        float cos = (float) Math.cos(angle), sin = (float) Math.sin(angle);
        float[][] corners = {{-h, -h}, {-h, h}, {h, h}, {h, -h}};
        float[][] uv = {{0, 0}, {0, 1}, {1, 1}, {1, 0}};
        int[] cols = {c0, c1, c2, c3};
        for (int i = 0; i < 4; i++) {
            float cx = corners[i][0] * cos - corners[i][1] * sin, cy = corners[i][0] * sin + corners[i][1] * cos;
            GuiRender.vertexTex(vc, pose, x + cx, y + cy, uv[i][0], uv[i][1], cols[i]);
        }
    }

    // ------------------------------------------------------------------ Atom

    /**
     * Atom: a glowing nucleus over the target with three tilted electron orbits around it, each carrying a
     * fast electron and a short trail.
     *
     * <p>Borrowed from the "Atom" mode that turns up in most of the big target-ESP packs - the read is the
     * crossings: three ellipses at different roll angles keep passing over each other, so the shape stays
     * busy without anything actually having to move except the electrons.
     */
    public static void atom(DrawContext ctx, LivingEntity t, Vec3d p, int color) {
        frame();
        double time = System.currentTimeMillis() / 1000.0;
        Vec3d up = cameraUp();
        Vec3d centre = new Vec3d(p.x, p.y + t.getHeight() * 0.55, p.z);
        double radius = t.getWidth() * 0.75 + 0.30;

        List<float[]> dots = new ArrayList<>();
        List<Integer> cols = new ArrayList<>();

        for (int orbit = 0; orbit < 3; orbit++) {
            double roll = Math.toRadians(orbit * 60.0 + 18.0);
            double tilt = Math.toRadians(64.0);
            Vec3d e1 = new Vec3d(Math.cos(roll), 0, Math.sin(roll));
            Vec3d e2 = new Vec3d(-Math.sin(roll) * Math.cos(tilt), Math.sin(tilt), Math.cos(roll) * Math.cos(tilt));

            int segments = 48;
            float[] prev = null;
            for (int k = 0; k <= segments; k++) {
                double a = Math.PI * 2 * k / segments;
                Vec3d w = centre.add(e1.multiply(Math.cos(a) * radius)).add(e2.multiply(Math.sin(a) * radius));
                float[] s = proj(w.x, w.y, w.z);
                if (s != null && prev != null)
                    Render2DEngine.drawThickLine(ctx, prev[0], prev[1], s[0], s[1],
                            withAlphaInt(color, 86 + 40 * orbit), 1.0f);
                prev = s;
            }

            // The electron: a hot head with a short tail, so the orbit is the only thing that reads as a path
            // and the ring itself stays a thin line instead of a tube.
            double head = time * (2.4 + 0.45 * orbit) + orbit * 2.1;
            for (int k = 8; k >= 0; k--) {
                double a = head - k * 0.055;
                Vec3d w = centre.add(e1.multiply(Math.cos(a) * radius)).add(e2.multiply(Math.sin(a) * radius));
                float[] s = sprite(w, up, 0.05f, 26f);
                if (s == null) continue;
                dots.add(s);
                cols.add(withAlphaInt(mixWhite(color, k == 0 ? 0.75f : 0.30f), k == 0 ? 235 : (int) (150 * (1 - k / 9f))));
            }
        }

        float[] nucleus = sprite(centre, up, 0.13f, 70f);
        if (nucleus != null) {
            dots.add(new float[]{nucleus[0], nucleus[1], nucleus[2] * 2.1f});
            cols.add(withAlphaInt(color, 90));
            dots.add(new float[]{nucleus[0], nucleus[1], nucleus[2] * 1.15f});
            cols.add(withAlphaInt(mixWhite(color, 0.55f), 150));
        }

        if (dots.isEmpty()) return;
        Matrix3x2f pose = GuiRender.pose(ctx);
        GuiRender.texturedAdditive(ctx, TextureStorage.ghostGlow, Render2DEngine.currentClip(), vc -> {
            for (int i = 0; i < dots.size(); i++) {
                float[] d = dots.get(i);
                int c = cols.get(i);
                quadSprite(vc, pose, d[0], d[1], d[2], 0f, c, c, c, c);
            }
        });
    }

    // ------------------------------------------------------------------ Cube

    /** A wireframe box spinning around the target - the "Cube" family from the usual ESP packs. */
    public static void cube(DrawContext ctx, LivingEntity t, Vec3d p, int color) {
        frame();
        double time = System.currentTimeMillis() / 1000.0;
        box3D(ctx, t, p, color, time * 0.75);
    }

    /**
     * A box around the body, turning about the vertical axis.
     *
     * <p>Lines only, with the corners lit: a filled box hides the player it is supposed to mark, and a box
     * drawn in two colours to fake depth reads as a mistake at a distance. Turning it is what sells the third
     * dimension - the perspective of a still box is ambiguous.
     */
    public static void box3D(DrawContext ctx, LivingEntity t, Vec3d p, int color, double spin) {
        Vec3d up = cameraUp();
        double half = t.getWidth() * 0.8 + 0.22;
        double yh = t.getHeight() * 0.5 + 0.05;
        double cy = p.y + t.getHeight() * 0.5;
        double cs = Math.cos(spin), sn = Math.sin(spin);

        Vec3d[] c = new Vec3d[8];
        float[][] s = new float[8][];
        for (int i = 0; i < 8; i++) {
            double sx = (i & 1) == 0 ? -1 : 1;
            double sy = (i & 2) == 0 ? -1 : 1;
            double sz = (i & 4) == 0 ? -1 : 1;
            double x = sx * half, z = sz * half;
            c[i] = new Vec3d(p.x + x * cs - z * sn, cy + sy * yh, p.z + x * sn + z * cs);
            s[i] = proj(c[i].x, c[i].y, c[i].z);
        }

        int edge = withAlphaInt(color, 190);
        for (int i = 0; i < 8; i++) {
            if (s[i] == null) continue;
            for (int bit = 0; bit < 3; bit++) {
                if ((i & (1 << bit)) != 0) continue;
                float[] o = s[i | (1 << bit)];
                if (o == null) continue;
                Render2DEngine.drawThickLine(ctx, s[i][0], s[i][1], o[0], o[1], edge, 1.1f);
            }
        }

        List<float[]> dots = new ArrayList<>(8);
        for (Vec3d v : c) {
            float[] g = sprite(v, up, 0.045f, 22f);
            if (g != null) dots.add(g);
        }
        if (dots.isEmpty()) return;
        Matrix3x2f pose = GuiRender.pose(ctx);
        GuiRender.texturedAdditive(ctx, TextureStorage.ghostGlow, Render2DEngine.currentClip(), vc -> {
            int g = withAlphaInt(mixWhite(color, 0.35f), 150);
            for (float[] d : dots) quadSprite(vc, pose, d[0], d[1], d[2] * 1.6f, 0f, g, g, g, g);
        });
    }

    // ------------------------------------------------------------------ Garland

    /**
     * A garland: a ring of small lights draped around the body with a pulse of brightness travelling round
     * it. The heights sag in a two-hump wave so the ring hangs instead of floating flat.
     */
    public static void garland(DrawContext ctx, LivingEntity t, Vec3d p, int color) {
        frame();
        double time = System.currentTimeMillis() / 1000.0;
        Vec3d up = cameraUp();
        int beads = 24;
        double radius = t.getWidth() * 0.55 + 0.18;

        List<float[]> dots = new ArrayList<>(beads);
        List<Integer> cols = new ArrayList<>(beads);
        for (int i = 0; i < beads; i++) {
            double a = Math.PI * 2 * i / beads + time * 0.5;
            double y = p.y + t.getHeight() * (0.52 + 0.30 * Math.sin(a * 2.0 + time * 1.3));
            Vec3d w = new Vec3d(p.x + Math.cos(a) * radius, y, p.z + Math.sin(a) * radius);
            float[] s = sprite(w, up, 0.045f, 26f);
            if (s == null) continue;
            // one bright bead at a time runs round the garland
            double wave = 0.5 + 0.5 * Math.sin(a * 3.0 - time * 3.0);
            dots.add(s);
            cols.add(withAlphaInt(mixWhite(color, (float) (0.10 + 0.60 * wave)), (int) (70 + 175 * wave)));
        }
        if (dots.isEmpty()) return;
        Matrix3x2f pose = GuiRender.pose(ctx);
        GuiRender.texturedAdditive(ctx, TextureStorage.ghostGlow, Render2DEngine.currentClip(), vc -> {
            for (int i = 0; i < dots.size(); i++) {
                float[] d = dots.get(i);
                int c = cols.get(i);
                quadSprite(vc, pose, d[0], d[1], d[2] * 1.5f, 0f, c, c, c, c);
            }
        });
    }

    // ------------------------------------------------------------------ Helix

    /** Two strands spiralling up the target, brightest at the feet and thinning out above the head. */
    public static void helix(DrawContext ctx, LivingEntity t, Vec3d p, int color) {
        frame();
        double time = System.currentTimeMillis() / 1000.0;
        Vec3d up = cameraUp();
        double radius = t.getWidth() * 0.55 + 0.20;
        double h = t.getHeight() + 0.35;
        int strands = 2, steps = 64;

        List<float[]> dots = new ArrayList<>(strands * steps);
        List<Integer> cols = new ArrayList<>(strands * steps);
        for (int s = 0; s < strands; s++) {
            double phase = Math.PI * s;
            for (int k = 0; k <= steps; k++) {
                double f = (double) k / steps;
                double a = phase + f * Math.PI * 4 + time * 1.7;
                Vec3d w = new Vec3d(p.x + Math.cos(a) * radius, p.y + f * h, p.z + Math.sin(a) * radius);
                float[] sp = sprite(w, up, 0.045f, 24f);
                if (sp == null) continue;
                dots.add(sp);
                cols.add(withAlphaInt(mixWhite(color, (float) (0.22 + 0.35 * (1 - f))), (int) (200 * (1 - 0.55 * f))));
            }
        }
        if (dots.isEmpty()) return;
        Matrix3x2f pose = GuiRender.pose(ctx);
        GuiRender.texturedAdditive(ctx, TextureStorage.ghostGlow, Render2DEngine.currentClip(), vc -> {
            for (int i = 0; i < dots.size(); i++) {
                float[] d = dots.get(i);
                int c = cols.get(i);
                quadSprite(vc, pose, d[0], d[1], d[2] * 1.35f, 0f, c, c, c, c);
            }
        });
    }

    // ------------------------------------------------------------------ BK's ring modes

    /**
     * BK's Circles: bloom particles orbiting the target, drawn only on every other 45-degree arc, the whole
     * ring rising and falling with a cosine wave. Same step, width and bob as their {@code drawCircles}.
     */
    public static void circles(DrawContext ctx, LivingEntity t, Vec3d p, int color, float sizeMul, float anim,
                               float moving) {
        frame();
        Vec3d up = cameraUp();
        float width = t.getWidth() * 1.45f * sizeMul;
        float base = Math.max(0.5f, 0.8f - 0.1f * anim);
        int alpha = Math.round(255f * Math.clamp(anim, 0f, 1f));
        double radAngle = Math.toRadians(moving);
        float wave = (float) ((1.0 - Math.cos(radAngle)) / 2.0);
        double y = p.y + t.getHeight() * wave + 0.1;

        List<float[]> dots = new ArrayList<>();
        for (int i = 0; i < 360; i += 3) {
            if ((i / 45) % 2 == 0) continue;
            double rad = Math.toRadians(i + moving);
            Vec3d at = new Vec3d(p.x + Math.sin(rad) * width * base, y, p.z + Math.cos(rad) * width * base);
            float[] s = sprite(at, up, 0.06f * sizeMul, 34f);
            if (s != null) dots.add(s);
        }
        if (dots.isEmpty()) return;

        Matrix3x2f pose = GuiRender.pose(ctx);
        GuiRender.texturedAdditive(ctx, TextureStorage.ghostGlow, Render2DEngine.currentClip(), vc -> {
            for (float[] d : dots) {
                int bloom = withAlphaInt(color, Math.round(alpha * 0.35f));
                int core = withAlphaInt(mixWhite(color, 0.45f), Math.round(alpha * 0.95f));
                quadSprite(vc, pose, d[0], d[1], d[2] * 1.6f, 0f, bloom, bloom, bloom, bloom);
                quadSprite(vc, pose, d[0], d[1], d[2] * 0.55f, 0f, core, core, core, core);
            }
        });
    }

    /**
     * BK's Ring: a translucent band standing around the target, sliding up and down over a two-second cycle
     * with an eased bob. Their two edge rings are drawn here as a dense set of vertical lines between them.
     */
    public static void ring(DrawContext ctx, LivingEntity t, Vec3d p, int color, float sizeMul, float anim,
                            float speed) {
        frame();
        float scale = Math.max(0.35f, sizeMul);
        double radius = t.getWidth() * 0.85f * scale;
        double height = t.getHeight();

        double duration = 2000.0 / Math.max(0.1f, speed * 2.0f);
        double elapsed = System.currentTimeMillis() % duration;
        boolean side = elapsed > duration / 2.0;
        double progress = elapsed / (duration / 2.0);
        progress = side ? progress - 1.0 : 1.0 - progress;
        progress = Math.clamp((float) progress, 0f, 1f);
        double eased = (height / 2.0) * (progress > 0.5 ? 1.0 - progress : progress) * (side ? -1.0 : 1.0);
        double y0 = p.y + height * progress;
        double y1 = y0 + eased * 1.5;

        float fade = Math.clamp(anim, 0f, 1f);
        int glow = withAlphaInt(color, Math.round(145f * fade));
        int core = withAlphaInt(color, Math.round(80f * fade));

        float[] prevLow = null;
        for (int i = 0; i <= 360; i += 2) {
            double a = Math.toRadians(i);
            float[] low = proj(p.x + Math.cos(a) * radius, y0, p.z + Math.sin(a) * radius);
            float[] high = proj(p.x + Math.cos(a) * radius, y1, p.z + Math.sin(a) * radius);
            if (low != null && high != null) {
                Render2DEngine.drawThickLine(ctx, low[0], low[1], high[0], high[1], glow, 1.6f);
                if (prevLow != null)
                    Render2DEngine.drawThickLine(ctx, prevLow[0], prevLow[1], low[0], low[1], core, 1.2f);
            }
            prevLow = low;
        }
    }

    /**
     * BK's Ring2: 138 glow billboards around the target, each trailing sixteen samples down to where the ring
     * was a moment ago - a dense band of light rather than a solid ring.
     */
    public static void ring2(DrawContext ctx, LivingEntity t, Vec3d p, int color, float sizeMul, float anim,
                             float speed) {
        frame();
        Vec3d up = cameraUp();
        double radius = t.getWidth() * 0.9 * sizeMul;
        double height = t.getHeight();
        double step = System.currentTimeMillis() / 1000.0 * (speed * 2.0);
        double headY = Math.abs(Math.sin(step)) * height;
        double tailY = Math.abs(Math.sin(step - 0.4)) * height;
        float fade = Math.clamp(anim, 0f, 1f);

        List<float[]> dots = new ArrayList<>();
        List<Integer> cols = new ArrayList<>();
        int total = 138, tail = 16;
        for (int i = 0; i < total; i++) {
            double a = Math.PI * 2 * i / total;
            double x = p.x + Math.cos(a) * radius, z = p.z + Math.sin(a) * radius;
            float[] head = sprite(new Vec3d(x, p.y + headY, z), up, 0.07f * sizeMul, 30f);
            if (head != null) {
                dots.add(head);
                cols.add(withAlphaInt(color, Math.round(255f * fade * 0.9f)));
            }
            for (int k = 1; k <= tail; k++) {
                float f = (float) k / (tail + 1);
                float[] d = sprite(new Vec3d(x, p.y + headY + (tailY - headY) * f, z), up, 0.045f * sizeMul, 24f);
                if (d == null) continue;
                dots.add(d);
                cols.add(withAlphaInt(color, Math.round(255f * fade * (1f - f) * 0.6f)));
            }
        }
        if (dots.isEmpty()) return;

        Matrix3x2f pose = GuiRender.pose(ctx);
        GuiRender.texturedAdditive(ctx, TextureStorage.ghostGlow, Render2DEngine.currentClip(), vc -> {
            for (int i = 0; i < dots.size(); i++) {
                float[] d = dots.get(i);
                int c = cols.get(i);
                quadSprite(vc, pose, d[0], d[1], d[2], 0f, c, c, c, c);
            }
        });
    }

    // ------------------------------------------------------------------ shared markers

    /**
     * A dashed ring lying on the ground, turning with {@code spin}. Shared by the mace marker and its smash
     * wave: both are the same shape at different radii and alphas.
     */
    public static void groundRing(DrawContext ctx, Vec3d centre, double radius, int color, double spin) {
        int segments = 72;
        float[] prev = null;
        for (int i = 0; i <= segments; i++) {
            double a = spin + Math.PI * 2 * i / segments;
            float[] s = proj(centre.x + Math.cos(a) * radius, centre.y, centre.z + Math.sin(a) * radius);
            // three of every five segments - a ring of dashes reads as a marker, an unbroken ring as an effect
            if (s != null && prev != null && (i / 3) % 5 < 3)
                Render2DEngine.drawThickLine(ctx, prev[0], prev[1], s[0], s[1], color, 1.3f);
            prev = s;
        }
    }

    // ------------------------------------------------------------------ helpers

    private static float[] proj(double x, double y, double z) {
        Vec3d s = Render3DEngine.worldSpaceToScreenSpace(new Vec3d(x, y, z));
        return s.z > 0 && s.z < 1 ? new float[]{(float) s.x, (float) s.y} : null;
    }

    private static double easeInOutQuad(double t) {
        return t < 0.5 ? 2 * t * t : 1 - Math.pow(-2 * t + 2, 2) / 2;
    }
}
