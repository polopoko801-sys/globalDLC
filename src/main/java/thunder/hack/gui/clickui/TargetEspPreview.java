package thunder.hack.gui.clickui;

import com.mojang.authlib.GameProfile;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.network.OtherClientPlayerEntity;
import net.minecraft.client.render.entity.state.EntityRenderState;
import net.minecraft.client.render.entity.state.LivingEntityRenderState;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.Identifier;
import org.joml.Quaternionf;
import org.joml.Vector2f;
import org.joml.Vector3f;
import thunder.hack.features.modules.render.TargetESP;
import thunder.hack.gui.font.BkFonts;
import thunder.hack.gui.font.FontRenderer;
import thunder.hack.utility.render.GuiRender;
import thunder.hack.utility.render.Render2DEngine;

import java.awt.Color;
import java.util.UUID;

/**
 * The Target ESP preview docked right of the module's settings in the click GUI: your own skin, turning slowly,
 * with the effect you have set up right now (mode, marker design, motion, colour, size, speed) animated on it.
 * The world effects are 3D billboards; here they are drawn in 2D around the model with the same motion.
 */
final class TargetEspPreview {
    private static final MinecraftClient mc = MinecraftClient.getInstance();
    private static final Identifier GLOW = Identifier.of("bkclient", "textures/target_render/glow.png");
    private static final Color TEXT = new Color(238, 239, 245);
    private static final Color MUTED = new Color(150, 153, 170);
    /** How much the orbits lean toward the viewer (0 = edge-on). */
    private static final float TILT = 0.28f;
    private static final float BODY_H = 1.8f, BODY_W = 0.6f;

    private ClientWorld world;
    private PlayerEntity player;

    /** Drawing state for one frame. */
    private float cx, base, s;

    static final float WIDTH = 128f;

    /** Zoom of the preview (mouse wheel over it): 1 = the body fills the view, lower = further away. */
    private float zoom = 1f, zoomTarget = 1f;
    /** The view's last on-screen rectangle {x0, y0, x1, y1}, in the coordinates mouse events come in. */
    private float[] screenRect;

    /** @return true when the wheel turned over the preview (it zoomed) */
    boolean scroll(double mx, double my, double amount) {
        float[] r = screenRect;
        if (r == null || mx < r[0] || mx > r[2] || my < r[1] || my > r[3]) return false;
        zoomTarget = Math.clamp(zoomTarget * (amount > 0 ? 1.12f : 1f / 1.12f), 0.35f, 1.6f);
        return true;
    }

    void render(DrawContext ctx, TargetESP esp, float x, float y, float w, float h) {
        ClickGUI.glassPanel(ctx, x, y, w, h, 10f, true);
        FontRenderer title = BkFonts.SEMIBOLD.get(8f), sub = BkFonts.MEDIUM.get(6f);
        title.drawString(ctx, "Podgląd", x + 10f, y + 10f, TEXT.getRGB());
        sub.drawString(ctx, modeLabel(esp), x + 10f, y + 21f, MUTED.getRGB());

        float top = y + 32f, bottom = y + h - 8f;
        Render2DEngine.drawRoundSmooth(ctx, x + 6f, top, w - 12f, bottom - top, 7f, new Color(0, 0, 0, ClickGUI.matt() ? 90 : 60));

        ensurePlayer();
        if (player == null) {
            String s1 = "Wejdź na świat,";
            String s2 = "żeby zobaczyć podgląd";
            sub.drawString(ctx, s1, x + (w - sub.getStringWidth(s1)) / 2f, y + h / 2f - 6f, MUTED.getRGB());
            sub.drawString(ctx, s2, x + (w - sub.getStringWidth(s2)) / 2f, y + h / 2f + 3f, MUTED.getRGB());
            return;
        }

        // where the preview sits on screen, for the mouse wheel (the click GUI scales and slides this panel)
        org.joml.Matrix3x2f pose = GuiRender.pose(ctx);
        Vector2f ra = pose.transformPosition(new Vector2f(x + 6f, top)), rb = pose.transformPosition(new Vector2f(x + w - 6f, bottom));
        screenRect = new float[]{Math.min(ra.x, rb.x), Math.min(ra.y, rb.y), Math.max(ra.x, rb.x), Math.max(ra.y, rb.y)};
        zoom += (zoomTarget - zoom) * 0.25f;

        cx = x + w / 2f;
        // zoomed out the body shrinks toward the middle of the view, so there is room around it for the effect
        float fit = Math.min((bottom - top - 34f) / BODY_H, (w - 24f) / (BODY_W * 3.2f));
        s = fit * zoom;
        float mid = (top + bottom) / 2f + 6f;
        base = mid + BODY_H * s / 2f + (bottom - 14f - (mid + BODY_H * fit / 2f)) * Math.min(1f, zoom);
        FontRenderer hint = BkFonts.MEDIUM.get(5f);
        String zoomText = "kółko myszy: przybliż / oddal  ·  " + Math.round(zoom * 100) + "%";
        hint.drawString(ctx, zoomText, x + (w - hint.getStringWidth(zoomText)) / 2f, bottom - 7f, MUTED.getRGB());

        Render2DEngine.addWindow(ctx, x + 6f, top, x + w - 6f, bottom, 1.0);
        try {
            // ground shadow
            Render2DEngine.drawRoundSmooth(ctx, cx - BODY_W * s, base - 2f, BODY_W * 2f * s, 4f, 2f, new Color(255, 255, 255, 16));
            float t = (System.currentTimeMillis() % 3_600_000L) / 1000f;
            if (esp.previewExact()) {
                // 1:1 with the world: the module's own drawing code, through a virtual camera in front of you -
                // the half behind the body under the model, the half in front over it
                java.util.List<TargetESP.PreviewQuad> quads = esp.renderPreview(player, cx, base - BODY_H * s / 2f, s);
                drawQuads(ctx, quads, true);
                drawModel(ctx, t);
                drawQuads(ctx, quads, false);
            } else {
                // effects behind the body first, then the model, then the front half
                drawEffect(ctx, esp, t, false);
                drawModel(ctx, t);
                drawEffect(ctx, esp, t, true);
            }
        } finally {
            Render2DEngine.popWindow();
        }
    }

    private static String modeLabel(TargetESP esp) {
        TargetESP.Mode m = esp.previewMode();
        if (m == TargetESP.Mode.Marker) return "Marker · " + esp.previewDesign();
        return m.name();
    }

    /* ------------------------------------------------------------------ */
    /* Model                                                               */
    /* ------------------------------------------------------------------ */

    private void ensurePlayer() {
        if (mc.world == null) {
            world = null;
            player = null;
            return;
        }
        if (world == mc.world && player != null) return;
        world = mc.world;
        GameProfile profile = mc.player != null ? mc.player.getGameProfile() : new GameProfile(UUID.randomUUID(), "Player");
        player = new OtherClientPlayerEntity(mc.world, profile);
        if (mc.player != null) {
            // wear what you wear
            for (net.minecraft.entity.EquipmentSlot slot : net.minecraft.entity.EquipmentSlot.values()) {
                try {
                    player.equipStack(slot, mc.player.getEquippedStack(slot).copy());
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private void drawModel(DrawContext ctx, float t) {
        try {
            EntityRenderState state = mc.getEntityRenderDispatcher().getRenderer(player).getAndUpdateRenderState(player, 1f);
            state.light = 15728880;
            state.shadowPieces.clear();
            state.outlineColor = 0;
            if (state instanceof LivingEntityRenderState living) {
                living.bodyYaw = 180f;
                living.relativeHeadYaw = 0f;
                living.pitch = 0f;
                living.width /= living.baseScale;
                living.height /= living.baseScale;
                living.baseScale = 1f;
            }
            state.displayName = null;
            // facing you, standing still
            Quaternionf rot = new Quaternionf().rotateZ((float) Math.PI);
            float midY = base - BODY_H * s / 2f;
            float half = BODY_H * s;
            var pose = GuiRender.pose(ctx);
            Vector2f a = pose.transformPosition(new Vector2f(cx - half, midY - half));
            Vector2f b = pose.transformPosition(new Vector2f(cx + half, midY + half));
            float poseScale = (float) Math.sqrt(pose.m00() * pose.m00() + pose.m01() * pose.m01());
            ctx.addEntity(state, s * poseScale, new Vector3f(0f, BODY_H / 2f, 0f), rot, null,
                    Math.round(a.x), Math.round(a.y), Math.round(b.x), Math.round(b.y));
        } catch (Throwable ignored) {
        }
    }

    /* ------------------------------------------------------------------ */
    /* Effects                                                             */
    /* ------------------------------------------------------------------ */

    /** Screen point of a spot on an orbit: angle around the body, radius and height in blocks. */
    private float ox(double angle, float radius) {
        return cx + (float) Math.sin(angle) * radius * s;
    }

    private float oy(double angle, float radius, float height) {
        return base - height * s + (float) Math.cos(angle) * radius * s * TILT;
    }

    /** +1 nearest the viewer, -1 behind the body. */
    private static float depth(double angle) {
        return (float) Math.cos(angle);
    }

    private static boolean side(double angle, boolean front) {
        return (depth(angle) >= 0) == front;
    }

    private static float depthAlpha(double angle) {
        return 0.45f + 0.55f * (depth(angle) + 1f) / 2f;
    }

    private void drawEffect(DrawContext ctx, TargetESP esp, float t, boolean front) {
        float sp = esp.previewSpeed(), sz = esp.previewSize();
        switch (esp.previewMode()) {
            case Marker -> marker(ctx, esp, t, sp, sz, front);
            case Crystals -> crystals(ctx, esp, t, sp, sz, front);
            case Circles -> circles(ctx, esp, t, sp, sz, front);
            case Ring -> ring(ctx, esp, t, sp, sz, front, 1, 1.4f);
            case Ring2 -> ring(ctx, esp, t, sp, sz, front, 2, 1.4f * esp.previewParticleThickness());
            case Cubes -> cubes(ctx, esp, t, sp, sz, front);
            case FragScan -> {
                if (front) scan(ctx, esp, t);
            }
            default -> souls(ctx, esp, t, sp, sz, front, esp.previewMode() == TargetESP.Mode.GlassGhosts);
        }
    }

    private void souls(DrawContext ctx, TargetESP esp, float t, float sp, float sz, boolean front, boolean glass) {
        float radius = BODY_W * 1.05f * sz;
        for (int k = 0; k < 3; k++) {
            Color c = esp.previewColor(k * 120);
            for (int i = 13; i >= 0; i--) {
                float tt = t - i * 0.03f;
                double a = tt * (2.2f + sp * 3.5f) + k * Math.PI * 2 / 3;
                if (!side(a, front)) continue;
                float height = BODY_H * 0.5f + (float) Math.sin(tt * (1.5f + sp * 2f) + k * 2.1f) * BODY_H * 0.33f;
                float fade = 1f - i / 14f;
                float size = (0.34f * sz * s) * (0.35f + 0.65f * fade) * (0.85f + 0.15f * depth(a));
                if (glass) {
                    // glass souls: clear bubbles, the head biggest, the trail shrinking and fading behind it
                    if (i % 2 == 0) bubble(ctx, ox(a, radius), oy(a, radius, height), size * 0.32f, c, fade * depthAlpha(a));
                    continue;
                }
                glow(ctx, ox(a, radius), oy(a, radius, height), size, c, fade * depthAlpha(a) * 0.9f);
                if (i == 0) glow(ctx, ox(a, radius), oy(a, radius, height), size * 0.4f, Color.WHITE, 0.7f * depthAlpha(a));
            }
        }
    }

    private void crystals(DrawContext ctx, TargetESP esp, float t, float sp, float sz, boolean front) {
        float radius = BODY_W * 1.1f * sz;
        for (int i = 0; i < 360; i += 30) {
            double a = Math.toRadians(i + t * 140f * (0.5f + sp));
            if (!side(a, front)) continue;
            float height = 0.15f + BODY_H * (float) Math.abs(Math.sin(Math.toRadians(i)));
            float px = ox(a, radius), py = oy(a, radius, height);
            Color c = esp.previewColor(i);
            float al = depthAlpha(a);
            glow(ctx, px, py, 0.3f * sz * s, c, 0.6f * al);
            float d = 0.07f * sz * s * (0.85f + 0.15f * depth(a));
            var m = ctx.getMatrices();
            m.pushMatrix();
            m.translate(px, py);
            m.rotate((float) Math.toRadians(45 + t * 90));
            Render2DEngine.drawRect(ctx, -d, -d * 1.6f, d * 2f, d * 3.2f, alpha(c, al));
            Render2DEngine.drawRect(ctx, -d * 0.4f, -d * 1.2f, d * 0.8f, d * 1.4f, alpha(Color.WHITE, 0.45f * al));
            m.popMatrix();
        }
    }

    private void marker(DrawContext ctx, TargetESP esp, float t, float sp, float sz, boolean front) {
        Identifier tex = esp.previewMarkerTexture();
        boolean flip = esp.previewDesign() == TargetESP.Design.AmongUs;
        switch (esp.previewMarkerMotion()) {
            case Nursultan -> {
                if (!front) return;
                float size = (BODY_W + BODY_H) * 0.55f * sz * s;
                sprite(ctx, tex, cx, base - BODY_H / 2f * s, size, (float) Math.toRadians(t * 300f * sp), esp.previewColor(0), 1f, flip);
            }
            case Crystals -> {
                float radius = BODY_W * 1.4f * sz * 0.9f;
                for (int i = 0; i < 360; i += 30) {
                    double a = Math.toRadians(i + t * 160f * (0.5f + sp));
                    if (!side(a, front)) continue;
                    float height = 0.1f + BODY_H * (float) Math.abs(Math.sin(Math.toRadians(i)));
                    sprite(ctx, tex, ox(a, radius), oy(a, radius, height), 0.35f * sz * s, 0f, esp.previewColor(i), depthAlpha(a), flip);
                }
            }
            default -> {
                float radius = BODY_W * 1.4f * sz * 0.7f;
                for (int i = 0; i < 360; i += 40) {
                    double a = Math.toRadians(i + t * 200f * (0.5f + sp));
                    if (!side(a, front)) continue;
                    float height = BODY_H / 1.5f + BODY_H / 3f * (float) Math.sin(Math.toRadians(i / 2f + t * 60f));
                    sprite(ctx, tex, ox(a, radius), oy(a, radius, height), 0.4f * sz * s, 0f, esp.previewColor(i), depthAlpha(a), flip);
                }
            }
        }
    }

    private void circles(DrawContext ctx, TargetESP esp, float t, float sp, float sz, boolean front) {
        float radius = BODY_W * 0.95f * sz;
        for (int ring = 0; ring < 4; ring++) {
            float lag = ring * 0.09f;
            float height = BODY_H * (0.5f + 0.5f * (float) Math.sin((t - lag) * (1.2f + sp * 2.5f)));
            float fade = 1f - ring * 0.24f;
            for (int i = 0; i < 360; i += 8) {
                double a = Math.toRadians(i);
                if (!side(a, front)) continue;
                glow(ctx, ox(a, radius), oy(a, radius, height), (ring == 0 ? 0.16f : 0.12f) * sz * s, esp.previewColor(i),
                        fade * 0.75f * depthAlpha(a));
            }
        }
    }

    private void ring(DrawContext ctx, TargetESP esp, float t, float sp, float sz, boolean front, int count, float width) {
        float radius = BODY_W * 1.0f * sz;
        for (int r = 0; r < count; r++) {
            float height = BODY_H * (0.5f + 0.48f * (float) Math.sin(t * (1.1f + sp * 2.2f) + r * Math.PI));
            float px = 0, py = 0;
            for (int i = 0; i <= 360; i += 6) {
                double a = Math.toRadians(i);
                float nx = ox(a, radius), ny = oy(a, radius, height);
                if (i > 0 && side(Math.toRadians(i - 3), front)) {
                    Color c = esp.previewColor(i);
                    Render2DEngine.drawThickLine(ctx, px, py, nx, ny, alpha(c, 0.95f * depthAlpha(a)).getRGB(), width);
                    glow(ctx, nx, ny, 0.2f * sz * s, c, 0.25f * depthAlpha(a));
                }
                px = nx;
                py = ny;
            }
        }
    }

    private void cubes(DrawContext ctx, TargetESP esp, float t, float sp, float sz, boolean front) {
        float radius = BODY_W * 1.15f * sz;
        for (int i = 0; i < 8; i++) {
            double a = i * Math.PI / 4 + t * (0.8f + sp * 2f);
            if (!side(a, front)) continue;
            float height = BODY_H * (0.2f + 0.6f * ((i * 0.37f + t * 0.15f * (0.5f + sp)) % 1f));
            float px = ox(a, radius), py = oy(a, radius, height);
            float d = 0.08f * sz * s * (0.85f + 0.15f * depth(a));
            Color c = esp.previewColor(i * 45);
            float al = depthAlpha(a);
            glow(ctx, px, py, d * 4f, c, 0.35f * al);
            var m = ctx.getMatrices();
            m.pushMatrix();
            m.translate(px, py);
            m.rotate(t * (1.5f + i * 0.2f));
            Render2DEngine.drawRect(ctx, -d, -d, d * 2f, d * 2f, alpha(c, 0.85f * al));
            Render2DEngine.drawRect(ctx, -d, -d, d * 2f, d * 0.6f, alpha(Color.WHITE, 0.3f * al));
            m.popMatrix();
        }
    }

    private void scan(DrawContext ctx, TargetESP esp, float t) {
        float dur = Math.max(0.5f, esp.previewScanDuration());
        float p = (t % dur) / dur;
        float topY = base - BODY_H * s - 4f, height = BODY_H * s + 8f;
        float lineY = topY + height * p;
        float left = cx - BODY_W * 1.3f * s, w = BODY_W * 2.6f * s;
        Color c = esp.previewColor(0);
        float band = 18f;
        Render2DEngine.verticalGradient(ctx, left, lineY - band, left + w, lineY, alpha(c, 0f), alpha(c, 0.45f));
        Render2DEngine.drawRect(ctx, left, lineY - 0.75f, w, 1.5f, alpha(Color.WHITE, 0.85f));
        glow(ctx, cx, lineY, w * 0.7f, c, 0.25f);
    }

    /**
     * Crystals / Glass Ghosts lenses: a round pane of liquid glass each (refracted rim, blurred inside), the way the
     * world's lens pass bends the scene behind them. In front of the body they are fainter, so the glass over the
     * model does not wipe it out (the glass samples the frame from before the GUI drew the model).
     */
    private static void drawLenses(DrawContext ctx, java.util.List<TargetESP.PreviewLens> lenses, boolean behind, Color tint) {
        // Drawn as glass spheres, not with the liquid glass shader: that one bends the frame captured BEHIND the
        // whole GUI, so inside the preview the lenses showed pieces of the blurred world instead of the body and
        // the dark panel that are really behind them.
        for (TargetESP.PreviewLens l : lenses) {
            if ((l.depth() > TargetESP.PREVIEW_DIST) != behind || l.radius() < 1f) continue;
            float strength = Math.clamp(l.strength() / 0.15f, 0.35f, 1f);
            bubble(ctx, l.x(), l.y(), l.radius(), tint, (behind ? 0.75f : 1f) * strength);
        }
    }

    /** The effect's quads behind (or in front of) the target's middle, blended SRC_ALPHA / ONE like in the world. */
    private static void drawQuads(DrawContext ctx, java.util.List<TargetESP.PreviewQuad> quads, boolean behind) {
        java.util.Map<Identifier, java.util.List<TargetESP.PreviewQuad>> byTexture = new java.util.LinkedHashMap<>();
        java.util.List<TargetESP.PreviewQuad> colour = new java.util.ArrayList<>();
        for (TargetESP.PreviewQuad q : quads) {
            if ((q.depth() > TargetESP.PREVIEW_DIST) != behind) continue;
            if (q.texture() == null) colour.add(q);
            else byTexture.computeIfAbsent(q.texture(), k -> new java.util.ArrayList<>()).add(q);
        }
        org.joml.Matrix3x2f pose = GuiRender.pose(ctx);
        var clip = Render2DEngine.currentClip();
        for (var e : byTexture.entrySet()) {
            GuiRender.texturedGlow(ctx, e.getKey(), clip, vc -> {
                for (TargetESP.PreviewQuad q : e.getValue())
                    for (int i = 0; i < 4; i++)
                        GuiRender.vertexTex(vc, pose, q.xy()[i * 2], q.xy()[i * 2 + 1], q.uv()[i * 2], q.uv()[i * 2 + 1], q.argb()[i]);
            });
        }
        if (!colour.isEmpty())
            GuiRender.quadsGlow(ctx, clip, vc -> {
                for (TargetESP.PreviewQuad q : colour)
                    for (int i = 0; i < 4; i++) GuiRender.vertex(vc, pose, q.xy()[i * 2], q.xy()[i * 2 + 1], q.argb()[i]);
            });
    }

    /* ------------------------------------------------------------------ */
    /* Primitives                                                          */
    /* ------------------------------------------------------------------ */

    private static Color alpha(Color c, float a) {
        return new Color(c.getRed(), c.getGreen(), c.getBlue(), Math.max(0, Math.min(255, Math.round(a * 255f))));
    }

    private static void glow(DrawContext ctx, float x, float y, float size, Color c, float a) {
        sprite(ctx, GLOW, x, y, size, 0f, c, a, false);
    }

    /**
     * A tinted texture centred on (x, y), {@code size} wide, turned by {@code rot} radians - blended SRC_ALPHA / ONE
     * like the world effect, so overlapping glows add up into light instead of a dim translucent smear.
     */
    private static void sprite(DrawContext ctx, Identifier tex, float x, float y, float size, float rot, Color c, float a, boolean flip) {
        if (size <= 0.5f || a <= 0.01f) return;
        int argb = alpha(c, a).getRGB();
        org.joml.Matrix3x2f pose = new org.joml.Matrix3x2f(GuiRender.pose(ctx)).translate(x, y);
        if (rot != 0f) pose.rotate(rot);
        float h = size / 2f;
        float u0 = flip ? 1f : 0f, u1 = flip ? 0f : 1f;
        GuiRender.texturedGlow(ctx, tex, Render2DEngine.currentClip(), vc -> {
            GuiRender.vertexTex(vc, pose, -h, h, u0, 1f, argb);
            GuiRender.vertexTex(vc, pose, h, h, u1, 1f, argb);
            GuiRender.vertexTex(vc, pose, h, -h, u1, 0f, argb);
            GuiRender.vertexTex(vc, pose, -h, -h, u0, 0f, argb);
        });
    }

    /** A glass bubble: faint tinted body, thin bright rim and a specular dot top-left. */
    private static void bubble(DrawContext ctx, float x, float y, float radius, Color c, float a) {
        if (radius <= 0.5f || a <= 0.01f) return;
        Render2DEngine.drawRoundSmooth(ctx, x - radius, y - radius, radius * 2f, radius * 2f, radius, alpha(c, 0.16f * a));
        int seg = 20;
        for (int i = 0; i < seg; i++) {
            double a0 = Math.PI * 2 * i / seg, a1 = Math.PI * 2 * (i + 1) / seg;
            // the rim is brightest at the top-left, where the light comes from
            float lit = 0.35f + 0.65f * (float) Math.max(0, -Math.cos(a0 - Math.PI / 4 * 5 + Math.PI));
            Render2DEngine.drawThickLine(ctx, x + (float) Math.cos(a0) * radius, y + (float) Math.sin(a0) * radius,
                    x + (float) Math.cos(a1) * radius, y + (float) Math.sin(a1) * radius,
                    alpha(blend(c, Color.WHITE, 0.55f), 0.75f * lit * a).getRGB(), 0.8f);
        }
        float d = radius * 0.32f;
        Render2DEngine.drawRoundSmooth(ctx, x - radius * 0.45f - d / 2f, y - radius * 0.45f - d / 2f, d, d, d / 2f, alpha(Color.WHITE, 0.7f * a));
        glow(ctx, x, y, radius * 3.2f, c, 0.22f * a);
    }

    private static Color blend(Color a, Color b, float t) {
        return new Color(Math.round(a.getRed() + (b.getRed() - a.getRed()) * t), Math.round(a.getGreen() + (b.getGreen() - a.getGreen()) * t),
                Math.round(a.getBlue() + (b.getBlue() - a.getBlue()) * t));
    }
}
