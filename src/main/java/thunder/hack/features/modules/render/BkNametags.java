package thunder.hack.features.modules.render;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import thunder.hack.core.Managers;
import thunder.hack.gui.font.BkFonts;
import thunder.hack.gui.font.FontRenderer;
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
 * BKClient's NameTags ({@code esp/SimpleNametags} + {@code clicksys/port/util/NameTagCache}, MIT, bkubiakdev):
 * one rounded plate in BK's dark palette - [left hand] [friend] [prefix] name [HP pill] [armour x4] [right hand] -
 * the HP pill tinted red -> orange -> green by health, sized with BK's distance scale and eased between frames.
 *
 * <p>BK draws it as a camera-facing quad in the world with its own shaders; here the same layout (in BK's units)
 * is drawn on the HUD at the projected anchor, scaled so one unit covers exactly what it would in the world.
 */
final class BkNametags {
    private BkNametags() {
    }

    // BK dark palette (ThemePalette.INSTANCE2)
    private static final int BACKGROUND = 0xFF050505;
    private static final int ELEVATED = 0xFF191919;
    private static final int BORDER = 0xFF2C2C2C;
    private static final int FOREGROUND = 0xFFFAFAFA;
    private static final int SUCCESS = 0xFF86EFAC;
    private static final int CAUTION = 0xFFC2410C;
    private static final int DANGER = 0xFFB91C1C;

    private static final float TEXT = 14f;

    /** Eased scale per player (BK: value += (target - value) * min(1, dt * 10)). */
    private static final Map<UUID, Float> SCALES = new HashMap<>();
    private static long lastFrame = System.currentTimeMillis();

    record Options(float size, boolean background, float opacity, boolean prefix, boolean armor, boolean leftHand,
                   boolean rightHand, boolean coloredHp, boolean hearts, boolean hideEmpty, boolean itemCount,
                   boolean durability, boolean friends, boolean enemies, boolean self, double range) {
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
            double d = mc.player.distanceTo(p);
            if (d > o.range()) continue;
            boolean friend = Managers.FRIEND.isFriend(p);
            if (friend ? !o.friends() : !o.enemies()) continue;
            Vec3d pos = p.getLerpedPos(tickDelta).add(0, p.getHeight() + 0.5, 0);
            tags.add(new Tag(p, pos, cam.distanceTo(pos)));
        }
        // far first, so the nearest plate ends up on top
        tags.sort((a, b) -> Double.compare(b.distance(), a.distance()));
        SCALES.keySet().retainAll(tags.stream().map(t -> t.player().getUuid()).toList());

        float sh = mc.getWindow().getScaledHeight();
        double tanHalf = Math.tan(Math.toRadians(mc.options.getFov().getValue()) / 2.0);
        for (Tag t : tags) {
            Vec3d s = Render3DEngine.worldSpaceToScreenSpace(t.anchor());
            if (!(s.z > 0 && s.z < 1)) continue;
            // BK DistanceScale: clamp(d * 0.0025, 0.02, 0.1) * size, blocks per unit
            float target = (float) MathHelper.clamp(t.distance() * 0.0025, 0.02, 0.1) * o.size();
            Float prev = SCALES.get(t.player().getUuid());
            float scale = prev == null ? target : prev + (target - prev) * Math.min(1f, dt * 10f);
            SCALES.put(t.player().getUuid(), scale);
            // GUI pixels one block covers at that depth, times blocks per unit
            float unitPx = (float) (scale * (sh / 2.0) / (Math.max(0.05, t.distance()) * tanHalf));
            if (unitPx < 0.02f) continue;
            drawPlate(ctx, t.player(), (float) s.x, (float) s.y, unitPx, o);
        }
    }

    private static void drawPlate(DrawContext ctx, PlayerEntity p, float cx, float cy, float unit, Options o) {
        boolean friend = Managers.FRIEND.isFriend(p);
        FontRenderer font = BkFonts.MEDIUM.get(TEXT);

        String name = p.getName().getString();
        String prefix = "";
        if (o.prefix()) {
            String display = p.getDisplayName().getString();
            int at = display.indexOf(name);
            prefix = at > 0 ? display.substring(0, at).strip() : "";
        }
        float hp = p.getHealth() + p.getAbsorptionAmount(), max = p.getMaxHealth();
        String hpText = o.hearts() ? MathHelper.ceil(hp / 2f) + "/" + MathHelper.ceil(max / 2f) : MathHelper.ceil(hp) + "HP";

        ItemStack left = o.leftHand() ? p.getOffHandStack() : ItemStack.EMPTY;
        ItemStack right = o.rightHand() ? p.getMainHandStack() : ItemStack.EMPTY;
        ItemStack[] armor = new ItemStack[4];
        EquipmentSlot[] slots = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
        for (int i = 0; i < 4; i++) armor[i] = o.armor() ? p.getEquippedStack(slots[i]) : ItemStack.EMPTY;

        boolean showLeft = o.leftHand() && (!o.hideEmpty() || !left.isEmpty());
        boolean showRight = o.rightHand() && (!o.hideEmpty() || !right.isEmpty());
        int armorCount = 0;
        for (ItemStack a : armor) if (o.armor() && (!o.hideEmpty() || !a.isEmpty())) armorCount++;

        float prefixW = prefix.isEmpty() ? 0 : font.getStringWidth(prefix);
        float nameW = font.getStringWidth(name);
        float hpW = font.getStringWidth(hpText);
        float leftW = showLeft ? 16 + 6 : 0;
        float friendW = friend ? 21 : 0;
        float prefixBlock = prefix.isEmpty() ? 0 : prefixW + 6;
        float armorW = armorCount == 0 ? 0 : armorCount * 16 + (armorCount - 1) * 6 + 6;
        float rightW = showRight ? 6 + 16 : 0;
        float width = 6 + leftW + friendW + prefixBlock + nameW + 6 + (hpW + 8) + armorW + rightW + 6;

        boolean durabilityRow = o.durability() && (damageable(left) || damageable(right) || anyDamageable(armor));
        float height = durabilityRow ? 36 : 32;

        // HP tint (BK getIntByFloatFloat), its text at lightness .66 and its pill at .22 (dark palette)
        int hpTint = o.coloredHp() ? healthTint(hp, max) : 0;
        int hpTextColor = hpTint == 0 ? FOREGROUND : hsl(hpTint, 1.0f, 0.66f);
        int hpPill = hpTint == 0 ? ELEVATED : hsl(hpTint, 0.55f, 0.22f);
        int nameColor = friend ? SUCCESS : FOREGROUND;

        var m = ctx.getMatrices();
        m.pushMatrix();
        m.translate(cx, cy);
        m.scale(unit, unit);
        try {
            float x = -width / 2f, top = -16f;
            if (o.background())
                Render2DEngine.drawRound(ctx, x, top, width, height, 8f, argb(BACKGROUND, o.opacity()));

            float cursor = x + 6;
            float itemY = top + 8, textY = top + 9;
            if (showLeft) {
                item(ctx, left, cursor, itemY, unit, o);
                cursor += 16 + 6;
            }
            if (friend) {
                // BK's friends glyph: a filled green badge
                Render2DEngine.drawRound(ctx, cursor, top + 9.5f, 14f, 13f, 4f, new Color(SUCCESS, true));
                font.drawString(ctx, "+", cursor + 7f - font.getStringWidth("+") / 2f, textY, 0xFF052E16, unit);
                cursor += 21;
            }
            if (!prefix.isEmpty()) {
                font.drawString(ctx, prefix, cursor, textY, FOREGROUND, unit);
                cursor += prefixW + 6;
            }
            font.drawString(ctx, name, cursor, textY, nameColor, unit);
            cursor += nameW + 6;

            Render2DEngine.drawRound(ctx, cursor, -10f, hpW + 8, 20f, 4f, new Color(hpPill, true));
            font.drawString(ctx, hpText, cursor + 4, textY, hpTextColor, unit);
            cursor += hpW + 8;

            if (armorCount > 0) {
                cursor += 6;
                boolean first = true;
                for (ItemStack a : armor) {
                    if (!o.armor() || (o.hideEmpty() && a.isEmpty())) continue;
                    if (!first) cursor += 6;
                    item(ctx, a, cursor, itemY, unit, o);
                    cursor += 16;
                    first = false;
                }
            }
            if (showRight) {
                cursor += 6;
                item(ctx, right, cursor, itemY, unit, o);
            }
        } finally {
            m.popMatrix();
        }
    }

    /** A 16-unit item slot: the item, its count, its durability bar - or BK's faint "x" for an empty slot. */
    private static void item(DrawContext ctx, ItemStack stack, float x, float y, float unit, Options o) {
        if (stack.isEmpty()) {
            if (o.hideEmpty()) return;
            FontRenderer small = BkFonts.MEDIUM.get(9f);
            small.drawString(ctx, "x", x + 8 - small.getStringWidth("x") / 2f, y + 3.5f, BORDER, unit);
            return;
        }
        var m = ctx.getMatrices();
        m.pushMatrix();
        m.translate(x, y);
        ctx.drawItem(stack, 0, 0);
        m.popMatrix();

        if (o.itemCount() && stack.getCount() > 1) {
            FontRenderer f = BkFonts.MEDIUM.get(8f);
            String c = Integer.toString(stack.getCount());
            f.drawString(ctx, c, x + 16 - f.getStringWidth(c), y + 8, FOREGROUND, unit);
        }
        if (o.durability() && stack.isDamageable()) {
            float remaining = MathHelper.clamp((stack.getMaxDamage() - stack.getDamage()) / (float) stack.getMaxDamage(), 0, 1);
            Render2DEngine.drawRound(ctx, x, y + 17, 16, 1.5f, 0.6f, new Color(BORDER, true));
            if (remaining > 0)
                Render2DEngine.drawRound(ctx, x, y + 17, 16 * remaining, 1.5f, 0.6f, new Color(healthTint(remaining, 1f), true));
        }
    }

    private static boolean damageable(ItemStack s) {
        return !s.isEmpty() && s.isDamageable();
    }

    private static boolean anyDamageable(ItemStack[] stacks) {
        for (ItemStack s : stacks) if (damageable(s)) return true;
        return false;
    }

    /** BK: danger -> caution below half, caution -> success above it. */
    private static int healthTint(float value, float max) {
        if (max <= 0f) return SUCCESS;
        float f = MathHelper.clamp(value / max, 0f, 1f);
        return f >= 0.5f ? mix(CAUTION, SUCCESS, (f - 0.5f) / 0.5f) : mix(DANGER, CAUTION, f / 0.5f);
    }

    private static int mix(int a, int b, float t) {
        int ar = a >> 16 & 255, ag = a >> 8 & 255, ab = a & 255;
        int br = b >> 16 & 255, bg = b >> 8 & 255, bb = b & 255;
        return 0xFF000000 | Math.round(ar + (br - ar) * t) << 16 | Math.round(ag + (bg - ag) * t) << 8 | Math.round(ab + (bb - ab) * t);
    }

    /** BK getIntByFloatFloatInt: the colour's hue, its saturation times satMul, at the given lightness. */
    private static int hsl(int rgb, float satMul, float lightness) {
        float[] hsb = Color.RGBtoHSB(rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255, null);
        // RGB -> HSL saturation
        float r = (rgb >> 16 & 255) / 255f, g = (rgb >> 8 & 255) / 255f, b = (rgb & 255) / 255f;
        float max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
        float l = (max + min) / 2f;
        float s = max == min ? 0f : (l > 0.5f ? (max - min) / (2f - max - min) : (max - min) / (max + min));
        s = Math.min(1f, s * satMul);
        float q = lightness < 0.5f ? lightness * (1 + s) : lightness + s - lightness * s;
        float p = 2 * lightness - q;
        float h = hsb[0];
        int R = Math.round(hue(p, q, h + 1f / 3f) * 255), G = Math.round(hue(p, q, h) * 255), B = Math.round(hue(p, q, h - 1f / 3f) * 255);
        return 0xFF000000 | R << 16 | G << 8 | B;
    }

    private static float hue(float p, float q, float t) {
        if (t < 0) t += 1;
        if (t > 1) t -= 1;
        if (t < 1f / 6f) return p + (q - p) * 6 * t;
        if (t < 1f / 2f) return q;
        if (t < 2f / 3f) return p + (q - p) * (2f / 3f - t) * 6;
        return p;
    }

    private static Color argb(int rgb, float alpha) {
        return new Color((Math.round((rgb >>> 24) * MathHelper.clamp(alpha, 0f, 1f)) << 24) | (rgb & 0xFFFFFF), true);
    }
}
