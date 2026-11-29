package thunder.hack.features.modules.render;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import thunder.hack.core.Managers;
import thunder.hack.features.modules.client.HudEditor;
import thunder.hack.gui.font.BkFonts;
import thunder.hack.gui.font.FontRenderer;
import thunder.hack.utility.render.BkLiquidGlass;
import thunder.hack.utility.render.Render2DEngine;
import thunder.hack.utility.render.Render3DEngine;

import java.awt.Color;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static thunder.hack.features.modules.Module.mc;

/**
 * GlobalDLC's own name tags ("Global" style): a soft, rounded liquid-glass card per player -
 * <pre>
 *        [helm] [chest] [legs] [boots] [hand] [offhand]      &lt;- item chips, each with its durability
 *   ╭────────────────────────────────────────────╮
 *   │ ▣ face   Name            ♥ 17.5   x2   12m │       &lt;- head from the skin (with its hat layer),
 *   │ ▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬░░░░░░░░░░░░░░░░░░░░░░░░░░ │          HP, totem pops, distance
 *   ╰────────────────────────────────────────────╯       &lt;- health bar: eased, red trail of HP just lost,
 * </pre>
 * gold absorption on top, the card glowing and pulsing red when the player is low. Friends get a green rim and
 * a badge, everyone else the GUI colour. Sized by distance like BK's, eased between frames.
 */
final class GlobalNametags {
    private GlobalNametags() {
    }

    private static final int TEXT_MAIN = 0xFFF4F5FA, TEXT_DIM = 0xFFA9ADBF;
    private static final Color FRIEND = new Color(0x4ADE80), LOW = new Color(0xEF4444), GOLD = new Color(0xFBBF24);
    private static final float W_MIN = 120f;

    /** Per player: eased scale, eased HP, the trailing "just lost" HP, and when the trail last moved. */
    private static final class State {
        float scale = -1f, hp = -1f, trail = -1f;
        long trailHold;
    }

    private static final Map<UUID, State> STATES = new HashMap<>();
    private static long lastFrame = System.currentTimeMillis();

    record Options(float size, boolean head, boolean armor, boolean hands, boolean durability, boolean itemCount,
                   boolean distance, boolean pops, boolean ping, boolean friends, boolean enemies, boolean self,
                   double range) {
    }

    private record Tag(PlayerEntity player, Vec3d anchor, double distance) {
    }

    static void render(DrawContext ctx, Options o) {
        if (mc.world == null || mc.player == null) return;
        long now = System.currentTimeMillis();
        float dt = Math.min((now - lastFrame) / 1000f, 0.1f);
        lastFrame = now;
        float tickDelta = Render3DEngine.getTickDelta();
        Vec3d cam = mc.gameRenderer.getCamera().getCameraPos();

        List<Tag> tags = new ArrayList<>();
        for (PlayerEntity p : mc.world.getPlayers()) {
            if (p == mc.player && (mc.options.getPerspective().isFirstPerson() || !o.self())) continue;
            if (!p.isAlive() || p.isSpectator()) continue;
            if (mc.player.distanceTo(p) > o.range()) continue;
            boolean friend = Managers.FRIEND.isFriend(p);
            if (friend ? !o.friends() : !o.enemies()) continue;
            Vec3d pos = p.getLerpedPos(tickDelta).add(0, p.getHeight() + 0.55, 0);
            tags.add(new Tag(p, pos, cam.distanceTo(pos)));
        }
        tags.sort((a, b) -> Double.compare(b.distance(), a.distance())); // nearest drawn last, on top
        STATES.keySet().retainAll(tags.stream().map(t -> t.player().getUuid()).toList());

        float sh = mc.getWindow().getScaledHeight();
        double tanHalf = Math.tan(Math.toRadians(mc.options.getFov().getValue()) / 2.0);
        for (Tag t : tags) {
            Vec3d s = Render3DEngine.worldSpaceToScreenSpace(t.anchor());
            if (!(s.z > 0 && s.z < 1)) continue;
            State st = STATES.computeIfAbsent(t.player().getUuid(), k -> new State());
            float target = (float) MathHelper.clamp(t.distance() * 0.0025, 0.02, 0.1) * o.size();
            st.scale = st.scale < 0 ? target : st.scale + (target - st.scale) * Math.min(1f, dt * 10f);
            float unitPx = (float) (st.scale * (sh / 2.0) / (Math.max(0.05, t.distance()) * tanHalf));
            if (unitPx < 0.02f) continue;
            drawCard(ctx, t, st, (float) s.x, (float) s.y, unitPx, dt, now, o);
        }
    }

    private static void drawCard(DrawContext ctx, Tag tag, State st, float cx, float cy, float unit, float dt, long now, Options o) {
        PlayerEntity p = tag.player();
        boolean friend = Managers.FRIEND.isFriend(p);
        FontRenderer nameFont = BkFonts.MEDIUM.get(15f);
        FontRenderer small = BkFonts.MEDIUM.get(11f);

        float max = Math.max(1f, p.getMaxHealth()), health = MathHelper.clamp(p.getHealth(), 0f, max);
        float absorption = p.getAbsorptionAmount();
        // eased bar, and the red trail that waits a moment and then drains after it
        if (st.hp < 0) st.hp = st.trail = health;
        st.hp += (health - st.hp) * Math.min(1f, dt * 14f);
        if (health > st.trail) st.trail = health;
        else if (health < st.trail - 0.01f) {
            if (st.trailHold == 0) st.trailHold = now + 350;
            if (now >= st.trailHold) st.trail = Math.max(health, st.trail - max * 0.9f * dt);
        } else st.trailHold = 0;
        if (st.trail <= health + 0.01f) st.trailHold = 0;

        float frac = st.hp / max;
        boolean low = health / max <= 0.3f;
        float pulse = low ? 0.5f + 0.5f * (float) Math.sin(now / 160.0) : 0f;
        Color accent = friend ? FRIEND : HudEditor.getColor(0);

        String name = p.getName().getString();
        String hpText = String.format(java.util.Locale.ROOT, absorption > 0 ? "%.0f +%.0f" : "%.1f", health, absorption);
        if (absorption <= 0 && health == Math.floor(health)) hpText = String.valueOf((int) health);
        int pops = o.pops() ? Managers.COMBAT.getPops(p) : 0;
        String popText = pops > 0 ? "x" + pops : "";
        String distText = o.distance() ? Math.round(mc.player.distanceTo(p)) + "m" : "";
        int latency = o.ping() ? ping(p) : -1;
        String pingText = latency >= 0 ? latency + "ms" : "";

        // layout (units)
        float pad = 8f, headS = o.head() ? 24f : 0f, gap = 7f;
        float nameW = nameFont.getStringWidth(name);
        float hpW = small.getStringWidth(hpText) + 13f;
        float popW = popText.isEmpty() ? 0 : small.getStringWidth(popText) + 12f;
        float distW = distText.isEmpty() ? 0 : small.getStringWidth(distText) + 10f;
        float pingW = pingText.isEmpty() ? 0 : small.getStringWidth(pingText) + 10f;
        float badgeW = friend ? 14f : 0f;
        float rightW = hpW + (popW > 0 ? popW + 4 : 0) + (distW > 0 ? distW + 4 : 0) + (pingW > 0 ? pingW + 4 : 0);
        float width = Math.max(W_MIN, pad + (headS > 0 ? headS + gap : 0) + badgeW + nameW + 14f + rightW + pad);
        float height = 38f;

        var m = ctx.getMatrices();
        m.pushMatrix();
        m.translate(cx, cy);
        m.scale(unit, unit);
        try {
            float x = -width / 2f, y = -height;
            float r = 11f;

            // low HP: a red glow breathing around the card
            if (low) softGlow(ctx, x, y, width, height, r, LOW, 7f, Math.round(60 + 70 * pulse));
            else softGlow(ctx, x, y, width, height, r, accent, 5f, 34);

            // the card: liquid glass + dark veil, an accent rim
            BkLiquidGlass.panel(ctx, x, y, width, height, r, 1f);
            Render2DEngine.drawGradientRound(ctx, x, y, width, height, r,
                    Render2DEngine.injectAlpha(accent, 10), new Color(0, 0, 0, 40),
                    Render2DEngine.injectAlpha(accent, 34), new Color(0, 0, 0, 30));
            outline(ctx, x + 0.5f, y + 0.5f, width - 1f, height - 1f, r - 0.5f,
                    Render2DEngine.injectAlpha(low ? LOW : accent, Math.round(low ? 150 + 90 * pulse : 120)), 1f);

            float cursor = x + pad;
            float rowY = y + 7f;
            // head from the skin, with the hat layer, in a rounded frame
            if (headS > 0) {
                Render2DEngine.drawRound(ctx, cursor - 1.5f, rowY - 1.5f, headS + 3f, headS + 3f, 7f, Render2DEngine.injectAlpha(accent, 140));
                if (p instanceof AbstractClientPlayerEntity cp) {
                    Render2DEngine.addWindow(ctx, cursor, rowY, cursor + headS, rowY + headS, 1.0);
                    net.minecraft.client.gui.PlayerSkinDrawer.draw(ctx, cp.getSkin(), Math.round(cursor), Math.round(rowY), Math.round(headS));
                    Render2DEngine.popWindow();
                    // hurt flash on the face
                    if (p.hurtTime > 0)
                        Render2DEngine.drawRound(ctx, cursor, rowY, headS, headS, 6f, new Color(255, 40, 40, Math.round(110 * p.hurtTime / 10f)));
                }
                cursor += headS + gap;
            }
            if (friend) {
                Render2DEngine.drawRound(ctx, cursor, rowY + 2f, 10f, 10f, 5f, FRIEND);
                small.drawString(ctx, "+", cursor + 5f - small.getStringWidth("+") / 2f, rowY + 3f, 0xFF052E16, unit);
                cursor += badgeW;
            }
            nameFont.drawString(ctx, name, cursor, rowY + 1f, friend ? 0xFFBBF7D0 : TEXT_MAIN, unit);

            // right side chips: HP, pops, ping, distance
            float rx = x + width - pad;
            if (distW > 0) {
                rx -= distW;
                chip(ctx, small, distText, rx, rowY + 1f, distW, new Color(255, 255, 255, 22), TEXT_DIM, unit);
                rx -= 4;
            }
            if (pingW > 0) {
                rx -= pingW;
                chip(ctx, small, pingText, rx, rowY + 1f, pingW, new Color(255, 255, 255, 22), pingColor(latency), unit);
                rx -= 4;
            }
            if (popW > 0) {
                rx -= popW;
                chip(ctx, small, popText, rx, rowY + 1f, popW, new Color(239, 68, 68, 70), 0xFFFECACA, unit);
                rx -= 4;
            }
            rx -= hpW;
            Color hpCol = healthColor(health / max);
            chip(ctx, small, hpText, rx + 10f, rowY + 1f, hpW - 10f, new Color(0, 0, 0, 0), hpCol.getRGB() | 0xFF000000, unit);
            heart(ctx, rx + 1f, rowY + 4f, 8f, hpCol);

            // health bar along the bottom of the card
            float bx = x + pad + (headS > 0 ? headS + gap : 0), bw = x + width - pad - bx, by = y + height - 10f, bh = 4f;
            Render2DEngine.drawRound(ctx, bx, by, bw, bh, bh / 2f, new Color(255, 255, 255, 26));
            float trailFrac = MathHelper.clamp(st.trail / max, 0f, 1f);
            if (trailFrac > frac + 0.002f)
                Render2DEngine.drawRound(ctx, bx, by, bw * trailFrac, bh, bh / 2f, new Color(255, 70, 70, 200));
            if (frac > 0.002f) {
                Color c1 = healthColor(Math.max(0f, frac - 0.35f)), c2 = healthColor(frac);
                // corner order: top-right, bottom-right, top-left, bottom-left
                Render2DEngine.drawGradientRound(ctx, bx, by, Math.max(bh, bw * MathHelper.clamp(frac, 0f, 1f)), bh, bh / 2f, c2, c2, c1, c1);
            }
            if (absorption > 0) {
                float af = MathHelper.clamp(absorption / max, 0f, 1f);
                Render2DEngine.drawRound(ctx, bx, by - 0.5f, Math.max(bh, bw * af), 1.6f, 0.8f, GOLD);
            }

            // items above the card, each in its own chip
            if (o.armor() || o.hands()) {
                List<ItemStack> items = new ArrayList<>();
                if (o.hands()) items.add(p.getMainHandStack());
                if (o.armor()) for (EquipmentSlot es : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET})
                    items.add(p.getEquippedStack(es));
                if (o.hands()) items.add(p.getOffHandStack());
                items.removeIf(ItemStack::isEmpty);
                if (!items.isEmpty()) {
                    float slot = 20f, sgap = 3f;
                    float total = items.size() * slot + (items.size() - 1) * sgap;
                    float ix = -total / 2f, iy = y - slot - 5f;
                    for (ItemStack stack : items) {
                        itemChip(ctx, stack, ix, iy, slot, unit, o);
                        ix += slot + sgap;
                    }
                }
            }
        } finally {
            m.popMatrix();
        }
    }

    private static void itemChip(DrawContext ctx, ItemStack stack, float x, float y, float s, float unit, Options o) {
        BkLiquidGlass.panel(ctx, x, y, s, s, 6f, 1f);
        var m = ctx.getMatrices();
        m.pushMatrix();
        m.translate(x + (s - 16f) / 2f, y + (s - 16f) / 2f - (o.durability() && stack.isDamageable() ? 1f : 0f));
        ctx.drawItem(stack, 0, 0);
        m.popMatrix();
        if (o.itemCount() && stack.getCount() > 1) {
            FontRenderer f = BkFonts.MEDIUM.get(8f);
            String c = Integer.toString(stack.getCount());
            f.drawString(ctx, c, x + s - 2f - f.getStringWidth(c), y + s - 8f, TEXT_MAIN, unit);
        }
        if (o.durability() && stack.isDamageable()) {
            float rem = MathHelper.clamp((stack.getMaxDamage() - stack.getDamage()) / (float) stack.getMaxDamage(), 0f, 1f);
            float bw = s - 6f;
            Render2DEngine.drawRound(ctx, x + 3f, y + s - 3.5f, bw, 1.6f, 0.8f, new Color(255, 255, 255, 30));
            if (rem > 0) Render2DEngine.drawRound(ctx, x + 3f, y + s - 3.5f, Math.max(1.6f, bw * rem), 1.6f, 0.8f, healthColor(rem));
        }
    }

    private static void chip(DrawContext ctx, FontRenderer f, String text, float x, float y, float w, Color bg, int fg, float unit) {
        if (bg.getAlpha() > 0) Render2DEngine.drawRound(ctx, x, y, w, 13f, 6.5f, bg);
        f.drawString(ctx, text, x + (w - f.getStringWidth(text)) / 2f, y + 2.5f, fg, unit);
    }

    /** A small filled heart. */
    private static void heart(DrawContext ctx, float x, float y, float s, Color c) {
        float r = s * 0.3f;
        Render2DEngine.drawRound(ctx, x, y, r * 2f, r * 2f, r, c);
        Render2DEngine.drawRound(ctx, x + s - r * 2f, y, r * 2f, r * 2f, r, c);
        // the point: stacked shrinking bars
        for (int i = 0; i < 5; i++) {
            float t = i / 5f, w = s * (1f - t) * 0.98f;
            Render2DEngine.drawRect(ctx, x + (s - w) / 2f, y + r + i * (s * 0.12f), w, s * 0.13f, c);
        }
    }

    private static void softGlow(DrawContext ctx, float x, float y, float w, float h, float r, Color c, float spread, int alpha) {
        int rings = 5;
        for (int i = rings; i >= 1; i--) {
            float g = spread * i / rings;
            int a = Math.round(alpha * 0.22f * (1f - i / (rings + 1f)));
            if (a <= 0) continue;
            Render2DEngine.drawRound(ctx, x - g, y - g, w + g * 2f, h + g * 2f, r + g, Render2DEngine.injectAlpha(c, a));
        }
    }

    private static void outline(DrawContext ctx, float x, float y, float w, float h, float r, Color c, float width) {
        thunder.hack.gui.clickui.ClickGUI.roundedOutline(ctx, x, y, w, h, r, c, width);
    }

    /** Red -> amber -> green by the share of health. */
    private static Color healthColor(float f) {
        f = MathHelper.clamp(f, 0f, 1f);
        Color red = new Color(0xEF4444), amber = new Color(0xF59E0B), green = new Color(0x4ADE80);
        return f < 0.5f ? Render2DEngine.interpolateColorC(red, amber, f / 0.5f) : Render2DEngine.interpolateColorC(amber, green, (f - 0.5f) / 0.5f);
    }

    private static int pingColor(int ms) {
        return ms < 80 ? 0xFF86EFAC : ms < 160 ? 0xFFFCD34D : 0xFFFCA5A5;
    }

    private static int ping(PlayerEntity p) {
        if (mc.getNetworkHandler() == null) return -1;
        PlayerListEntry e = mc.getNetworkHandler().getPlayerListEntry(p.getUuid());
        return e == null ? -1 : e.getLatency();
    }
}
