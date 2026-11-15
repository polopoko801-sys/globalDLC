package thunder.hack.gui.clickui;

import com.mojang.authlib.GameProfile;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.network.OtherClientPlayerEntity;
import net.minecraft.client.render.entity.state.EntityRenderState;
import net.minecraft.client.render.entity.state.LivingEntityRenderState;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.mob.ZombieEntity;
import net.minecraft.entity.passive.PigEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.text.Text;
import net.minecraft.util.math.Vec2f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import thunder.hack.features.modules.render.ESP;
import thunder.hack.gui.font.BkFonts;
import thunder.hack.gui.font.FontRenderer;
import thunder.hack.gui.font.FontRenderers;
import thunder.hack.setting.Setting;
import thunder.hack.setting.impl.ColorSetting;
import thunder.hack.utility.ColorPalette;
import thunder.hack.utility.render.Render2DEngine;
import thunder.hack.utility.render.ScreenCapture;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import static thunder.hack.features.modules.Module.mc;

/**
 * BKClient's ESP editor ({@code ui/menu/esp/EspEditorScreen}, MIT, bkubiakdev), rebuilt for this client: a 478x268
 * window scaled to the screen - the settings panel on the left (Players / Mobs / Animals / Items tabs, then the
 * appearance column and the labels column) and the preview panel on the right, where a sample entity is drawn with
 * the ESP box and nameplate exactly as configured. Drag the model to turn it, scroll to zoom; Reset and Armor below.
 */
public class EspEditorScreen extends Screen {
    private static final float WIDTH = 478, HEIGHT = 268, PREVIEW_X = 310, PREVIEW_W = 168;
    private static final float COL_W = 142f, COL_TOP = 66f, COL_BOTTOM = 262f;
    private static final String[] TABS = {"Players", "Mobs", "Animals", "Items"};
    private static final Color TEXT = new Color(238, 239, 245);
    private static final Color MUTED = new Color(150, 153, 170);
    private static final Color FIELD = new Color(255, 255, 255, 14);
    private static final Color FIELD_HOVER = new Color(255, 255, 255, 26);

    private final Screen parent;
    private final ESP esp;
    private int tab;
    private float scale = 1f, x, y;
    private float yaw = 205f, pitch = 0f, zoom = 1f;
    private boolean draggingModel, modelArmor;
    private double lastMx, lastMy;

    private ClientWorld sampleWorld;
    private Entity[] samples;
    private PlayerEntity plainPlayer;

    private record Hot(float x, float y, float w, float h, Runnable action) {
        boolean covers(double mx, double my) {
            return mx >= x && mx <= x + w && my >= y && my <= y + h;
        }
    }

    private final List<Hot> hots = new ArrayList<>();
    private final float[] scroll = new float[2], scrollTarget = new float[2], contentH = new float[2];
    private Setting<?> draggingSlider;
    private float sliderX, sliderW;

    public EspEditorScreen(Screen parent, ESP esp) {
        super(Text.of("ESP"));
        this.parent = parent;
        this.esp = esp;
    }

    /* ------------------------------------------------------------------ */
    /* Layout                                                              */
    /* ------------------------------------------------------------------ */

    private void layout() {
        scale = Math.max(.1f, Math.min(1.15f, .88f * Math.min((width - 24f) / WIDTH, (height - 24f) / HEIGHT)));
        x = (width / scale - WIDTH) / 2f;
        y = (height / scale - HEIGHT) / 2f;
    }

    private double lx(double mx) { return mx / scale; }
    private double ly(double my) { return my / scale; }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        ScreenCapture.captureFrame();
        layout();
        hots.clear();
        ctx.fill(0, 0, width, height, 0x50000000);
        float mx = (float) lx(mouseX), my = (float) ly(mouseY);
        if (draggingSlider != null) applySlider(mx);

        var m = ctx.getMatrices();
        m.pushMatrix();
        m.scale(scale, scale);
        try {
            ClickGUI.glassPanel(ctx, x, y, 302, HEIGHT, 8f, true);
            ClickGUI.glassPanel(ctx, x + PREVIEW_X, y, PREVIEW_W, HEIGHT, 8f, true);
            BkFonts.SEMIBOLD.get(10f).drawString(ctx, "ESP", x + 12, y + 12, TEXT.getRGB());
            BkFonts.REGULAR.get(7f).drawString(ctx, "GlobalDLC", x + 39, y + 14, MUTED.getRGB());
            BkFonts.MEDIUM.get(8f).drawString(ctx, "Preview", x + PREVIEW_X + 12, y + 13, TEXT.getRGB());
            // close cross
            float cx0 = x + PREVIEW_X + PREVIEW_W - 16, cy0 = y + 16;
            boolean xh = Render2DEngine.isHovered(mx, my, cx0 - 8, cy0 - 8, 16, 16);
            int xc = (xh ? TEXT : MUTED).getRGB();
            Render2DEngine.drawThickLine(ctx, cx0 - 3.5f, cy0 - 3.5f, cx0 + 3.5f, cy0 + 3.5f, xc, 1.2f);
            Render2DEngine.drawThickLine(ctx, cx0 - 3.5f, cy0 + 3.5f, cx0 + 3.5f, cy0 - 3.5f, xc, 1.2f);
            hots.add(new Hot(cx0 - 8, cy0 - 8, 16, 16, this::close));

            Color acc = ClickGUI.accent();
            FontRenderer tabFont = BkFonts.MEDIUM.get(7f);
            for (int i = 0; i < 4; i++) {
                float bx = x + 8 + i * 72;
                boolean sel = tab == i, hov = Render2DEngine.isHovered(mx, my, bx, y + 33, 69, 18);
                Render2DEngine.drawRoundSmooth(ctx, bx, y + 33, 69, 18, 4, sel ? Render2DEngine.injectAlpha(acc, 60) : hov ? FIELD_HOVER : FIELD);
                tabFont.drawString(ctx, TABS[i], bx + (69 - tabFont.getStringWidth(TABS[i])) / 2f, y + 39, (sel ? acc : MUTED).getRGB());
                final int t = i;
                hots.add(new Hot(bx, y + 33, 69, 18, () -> {
                    tab = t;
                    scroll[0] = scroll[1] = scrollTarget[0] = scrollTarget[1] = 0;
                }));
            }
            BkFonts.REGULAR.get(6f).drawString(ctx, tab == 0 ? "Settings for players" : "Settings shared by every " + TABS[tab].toLowerCase(Locale.ROOT),
                    x + 10, y + 57, MUTED.getRGB());

            column(ctx, 0, x + 7, mx, my);
            column(ctx, 1, x + 153, mx, my);
            drawPreview(ctx, mx, my);
        } finally {
            m.popMatrix();
        }
    }

    /* ------------------------------------------------------------------ */
    /* Settings columns                                                    */
    /* ------------------------------------------------------------------ */

    private void column(DrawContext ctx, int col, float cx, float mx, float my) {
        float top = y + COL_TOP, bottom = y + COL_BOTTOM;
        BkFonts.MEDIUM.get(6.5f).drawString(ctx, col == 0 ? "APPEARANCE" : "LABELS", cx + 2, top - 1, MUTED.getRGB());
        float viewTop = top + 9;
        scroll[col] += (scrollTarget[col] - scroll[col]) * 0.3f;
        Render2DEngine.addWindow(ctx, cx - 2, viewTop, cx + COL_W + 2, bottom, 1.0);
        float cy = viewTop + scroll[col];
        float start = cy;
        int hotsBefore = hots.size();
        try {
            if (col == 0) cy = toggle(ctx, cx, cy, "Enabled", esp.targetSetting(tab), mx, my);
            for (Setting<?> s : esp.editorSettings(tab, col == 0)) {
                if (!s.isVisibleIgnoringGroup()) continue;
                cy = setting(ctx, cx, cy, s, mx, my);
            }
        } finally {
            Render2DEngine.popWindow();
        }
        contentH[col] = cy - start;
        float viewH = bottom - viewTop;
        scrollTarget[col] = Math.clamp(scrollTarget[col], Math.min(0f, viewH - contentH[col]), 0f);
        // controls scrolled out of the column take no clicks
        for (int i = hots.size() - 1; i >= hotsBefore; i--) {
            Hot h = hots.get(i);
            if (h.y() + h.h() < viewTop || h.y() > bottom) hots.remove(i);
        }
    }

    @SuppressWarnings("unchecked")
    private float setting(DrawContext ctx, float cx, float cy, Setting<?> s, float mx, float my) {
        Object v = s.getValue();
        if (v instanceof Boolean) return toggle(ctx, cx, cy, label(s.getName()), (Setting<Boolean>) s, mx, my);
        if (v instanceof ColorSetting) return swatches(ctx, cx, cy, label(s.getName()), (Setting<ColorSetting>) s, mx, my);
        if (v instanceof Float || v instanceof Integer) return slider(ctx, cx, cy, s, mx, my);
        if (v instanceof Enum<?>) return chips(ctx, cx, cy, s, mx, my);
        return cy;
    }

    /** "MobGradientFill" -> "Gradient Fill"; the tab prefix is dropped, words split. */
    private static String label(String name) {
        for (String p : new String[]{"Mob", "Animal", "Drop"})
            if (name.startsWith(p) && name.length() > p.length() && Character.isUpperCase(name.charAt(p.length())))
                name = name.substring(p.length());
        return name.replaceAll("([a-z])([A-Z])", "$1 $2").replace("HP", "HP");
    }

    private float toggle(DrawContext ctx, float cx, float cy, String text, Setting<Boolean> s, float mx, float my) {
        boolean on = s.getValue(), hov = Render2DEngine.isHovered(mx, my, cx, cy, COL_W, 16);
        Render2DEngine.drawRoundSmooth(ctx, cx, cy, COL_W, 16, 4, hov ? FIELD_HOVER : FIELD);
        FontRenderer f = BkFonts.MEDIUM.get(6.5f);
        f.drawString(ctx, text, cx + 6, cy + (16 - f.getFontHeight(text)) / 2f, (on ? TEXT : MUTED).getRGB());
        float sw = 20, sh = 10, sx = cx + COL_W - sw - 4, sy = cy + 3;
        Render2DEngine.drawRoundSmooth(ctx, sx, sy, sw, sh, sh / 2, on ? ClickGUI.accent() : new Color(255, 255, 255, 34));
        Render2DEngine.drawRoundSmooth(ctx, on ? sx + sw - 9 : sx + 1, sy + 1, 8, 8, 4, TEXT);
        hots.add(new Hot(cx, cy, COL_W, 16, () -> s.setValue(!s.getValue())));
        return cy + 18;
    }

    private float slider(DrawContext ctx, float cx, float cy, Setting<?> s, float mx, float my) {
        float min = ((Number) s.getMin()).floatValue(), max = ((Number) s.getMax()).floatValue();
        float val = ((Number) s.getValue()).floatValue();
        float h = 22, t = Math.clamp((val - min) / (max - min), 0f, 1f);
        boolean hov = Render2DEngine.isHovered(mx, my, cx, cy, COL_W, h) || draggingSlider == s;
        Render2DEngine.drawRoundSmooth(ctx, cx, cy, COL_W, h, 4, hov ? FIELD_HOVER : FIELD);
        FontRenderer f = BkFonts.MEDIUM.get(6.5f), vf = BkFonts.SEMIBOLD.get(6f);
        f.drawString(ctx, label(s.getName()), cx + 6, cy + 4, TEXT.getRGB());
        String text = max - min <= 2f ? String.format(Locale.ROOT, "%.2f", val) : String.valueOf(Math.round(val));
        vf.drawString(ctx, text, cx + COL_W - 6 - vf.getStringWidth(text), cy + 4.5f, MUTED.getRGB());
        float tx = cx + 6, tw = COL_W - 12, ty = cy + h - 6.5f;
        Color acc = ClickGUI.accent();
        Render2DEngine.drawRoundSmooth(ctx, tx, ty, tw, 2.5f, 1.25f, new Color(255, 255, 255, 24));
        Render2DEngine.drawRoundSmooth(ctx, tx, ty, Math.max(2.5f, tw * t), 2.5f, 1.25f, acc);
        float k = hov ? 7f : 6f;
        Render2DEngine.drawRoundSmooth(ctx, tx + tw * t - k / 2, ty + 1.25f - k / 2, k, k, k / 2, TEXT);
        hots.add(new Hot(cx, cy, COL_W, h, () -> {
            draggingSlider = s;
            sliderX = tx;
            sliderW = tw;
        }));
        return cy + h + 2;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void applySlider(float mx) {
        Setting s = draggingSlider;
        float min = ((Number) s.getMin()).floatValue(), max = ((Number) s.getMax()).floatValue();
        float t = Math.clamp((mx - sliderX) / sliderW, 0f, 1f), v = min + (max - min) * t;
        if (s.getValue() instanceof Integer) s.setValue(Math.round(v));
        else s.setValue(Math.round(v * 100f) / 100f);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private float chips(DrawContext ctx, float cx, float cy, Setting<?> s, float mx, float my) {
        FontRenderer f = BkFonts.MEDIUM.get(6.5f), cf = BkFonts.MEDIUM.get(6f);
        f.drawString(ctx, label(s.getName()), cx + 2, cy + 1, TEXT.getRGB());
        cy += 10;
        Enum<?> cur = (Enum<?>) s.getValue();
        Enum<?>[] values = cur.getDeclaringClass().getEnumConstants();
        float gap = 3, w = (COL_W - gap * (values.length - 1)) / values.length;
        Color acc = ClickGUI.accent();
        for (int i = 0; i < values.length; i++) {
            Enum<?> v = values[i];
            float bx = cx + i * (w + gap);
            boolean on = v == cur, hov = Render2DEngine.isHovered(mx, my, bx, cy, w, 14);
            Render2DEngine.drawRoundSmooth(ctx, bx, cy, w, 14, 4, on ? Render2DEngine.injectAlpha(acc, 70) : hov ? FIELD_HOVER : FIELD);
            String n = v.name();
            cf.drawString(ctx, n, bx + (w - cf.getStringWidth(n)) / 2f, cy + (14 - cf.getFontHeight(n)) / 2f, (on ? TEXT : MUTED).getRGB());
            hots.add(new Hot(bx, cy, w, 14, () -> ((Setting) s).setValue(v)));
        }
        return cy + 14 + 4;
    }

    private float swatches(DrawContext ctx, float cx, float cy, String text, Setting<ColorSetting> s, float mx, float my) {
        FontRenderer f = BkFonts.MEDIUM.get(6.5f);
        f.drawString(ctx, text, cx + 2, cy + 1, TEXT.getRGB());
        cy += 10;
        float dot = 8.5f, step = 10.2f;
        int perRow = (int) (COL_W / step);
        int current = s.getValue().getColor() & 0xFFFFFF;
        int n = ColorPalette.SWATCHES.size();
        for (int i = 0; i < n; i++) {
            Color c = ColorPalette.SWATCHES.get(i);
            float dx = cx + (i % perRow) * step + 1, dy = cy + (i / perRow) * step + 1;
            boolean on = (c.getRGB() & 0xFFFFFF) == current, hov = Render2DEngine.isHovered(mx, my, dx - 1, dy - 1, dot + 2, dot + 2);
            if (on) Render2DEngine.drawRoundSmooth(ctx, dx - 1.2f, dy - 1.2f, dot + 2.4f, dot + 2.4f, (dot + 2.4f) / 2f, TEXT);
            Render2DEngine.drawRoundSmooth(ctx, dx, dy, dot, dot, dot / 2f, hov ? c.brighter() : c);
            final Color pick = c;
            hots.add(new Hot(dx - 1, dy - 1, dot + 2, dot + 2, () -> s.getValue().setColor(pick.getRGB() | 0xFF000000)));
        }
        int rows = (n + perRow - 1) / perRow;
        return cy + rows * step + 4;
    }

    /* ------------------------------------------------------------------ */
    /* Preview                                                             */
    /* ------------------------------------------------------------------ */

    private void ensureSamples() {
        if (mc.world == null) {
            samples = null;
            return;
        }
        if (sampleWorld == mc.world && samples != null) return;
        sampleWorld = mc.world;
        GameProfile profile = mc.player != null ? mc.player.getGameProfile() : new GameProfile(UUID.randomUUID(), "Player");
        OtherClientPlayerEntity armored = new OtherClientPlayerEntity(mc.world, profile);
        plainPlayer = new OtherClientPlayerEntity(mc.world, profile);
        EquipmentSlot[] slots = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET, EquipmentSlot.MAINHAND};
        net.minecraft.item.Item[] items = {Items.NETHERITE_HELMET, Items.NETHERITE_CHESTPLATE, Items.NETHERITE_LEGGINGS, Items.NETHERITE_BOOTS, Items.NETHERITE_SWORD};
        var enchants = mc.world.getRegistryManager().getOrThrow(RegistryKeys.ENCHANTMENT);
        for (int i = 0; i < slots.length; i++) {
            ItemStack stack = new ItemStack(items[i]);
            stack.setDamage(Math.round(stack.getMaxDamage() * (.1f + i * .12f)));
            try {
                stack.addEnchantment(enchants.getOrThrow(i == 4 ? Enchantments.SHARPNESS : Enchantments.PROTECTION), i == 4 ? 5 : 4);
            } catch (Throwable ignored) {
            }
            armored.equipStack(slots[i], stack);
        }
        armored.equipStack(EquipmentSlot.OFFHAND, new ItemStack(Items.GOLDEN_APPLE, 16));
        armored.setHealth(18);
        plainPlayer.equipStack(EquipmentSlot.MAINHAND, armored.getMainHandStack());
        plainPlayer.equipStack(EquipmentSlot.OFFHAND, armored.getOffHandStack());
        ItemEntity item = new ItemEntity(EntityType.ITEM, mc.world);
        item.setStack(new ItemStack(Items.NETHERITE_SWORD));
        samples = new Entity[]{armored, new ZombieEntity(EntityType.ZOMBIE, mc.world), new PigEntity(EntityType.PIG, mc.world), item};
    }

    private void drawPreview(DrawContext ctx, float mx, float my) {
        float px = x + PREVIEW_X, cx = px + PREVIEW_W / 2f, top = y + 37, bottom = y + 226;
        Render2DEngine.drawRoundSmooth(ctx, px + 8, top, PREVIEW_W - 16, bottom - top, 6, new Color(0, 0, 0, 70));
        ensureSamples();
        if (samples == null) {
            FontRenderer f = BkFonts.REGULAR.get(7f);
            String s = "Join a world to see the preview";
            f.drawString(ctx, s, cx - f.getStringWidth(s) / 2f, y + 125, MUTED.getRGB());
        } else {
            Entity entity = samples[tab];
            float modelScale = (tab == 3 ? 128 : tab == 2 ? 62 : 63) * zoom * 0.8f;
            float base = y + 211;
            float eh = tab == 3 ? .5f : entity.getHeight(), ew = tab == 3 ? .5f : entity.getWidth();
            Render2DEngine.addWindow(ctx, px + 8, top, px + PREVIEW_W - 8, bottom, 1.0);
            try {
                // ground shadow, glow, the model, then the box and the label on top
                Render2DEngine.drawRoundSmooth(ctx, cx - 30, base - 2, 60, 4, 2, new Color(255, 255, 255, 18));
                Quaternionf rot = new Quaternionf().rotateZ((float) Math.PI).rotateX((float) Math.toRadians(pitch)).rotateY((float) Math.toRadians(yaw));
                float[] bounds = projectBox(cx, base, modelScale, ew, eh, rot);
                if (esp.previewGlowEnabled(tab))
                    Render2DEngine.drawBlurredShadow(ctx, bounds[0], bounds[1], bounds[4], bounds[5], 14,
                            Render2DEngine.injectAlpha(esp.previewGlowColor(tab), 90));
                Entity model = !modelArmor && tab == 0 ? plainPlayer : entity;
                drawModel(ctx, model, cx, base, modelScale, eh, rot);
                if (esp.previewBoxEnabled(tab)) {
                    if (esp.boxStyleValue() == ESP.BoxStyle.Box3D) drawBox(ctx, cx, base, modelScale, ew, eh, rot);
                    else ESP.drawFlatBox(ctx, bounds[0], bounds[1], bounds[4], bounds[5], esp.previewBoxColor(tab),
                            esp.previewFillEnabled(tab), esp.previewOutlineEnabled(tab), esp.boxStyleValue());
                }
                if (entity instanceof PlayerEntity player) {
                    esp.drawDetailedOverlay(ctx, player, bounds, new Vec2f(cx, bounds[1] - 8));
                } else if (esp.previewNameEnabled(tab)) {
                    String label = entity instanceof ItemEntity it ? it.getStack().getName().getString() : entity.getName().getString();
                    float size = Math.clamp(80 * esp.previewNameSize(tab), 5.5f, 12f) * esp.previewLabelScale(tab);
                    FontRenderer lf = BkFonts.MEDIUM.get(size);
                    float lw = lf.getStringWidth(label), pad = size * .35f, bh = size + pad * 2;
                    float ly = bounds[1] - bh - 4;
                    Render2DEngine.drawRoundSmooth(ctx, cx - lw / 2 - pad, ly, lw + pad * 2, bh, bh / 2, new Color(0, 0, 0, 140));
                    lf.drawString(ctx, label, cx - lw / 2, ly + (bh - lf.getFontHeight(label)) / 2f, Color.WHITE.getRGB());
                }
            } finally {
                Render2DEngine.popWindow();
            }
            hots.add(new Hot(px + 8, top, PREVIEW_W - 16, bottom - top, () -> draggingModel = true));
        }
        FontRenderer small = BkFonts.REGULAR.get(6f);
        String hint = "Drag to rotate, scroll to zoom";
        small.drawString(ctx, hint, cx - small.getStringWidth(hint) / 2f, y + 233, MUTED.getRGB());
        smallButton(ctx, px + 10, y + 245, 70, 15, "Reset", false, mx, my, () -> {
            yaw = 205;
            pitch = 0;
            zoom = 1;
        });
        if (tab == 0)
            smallButton(ctx, px + 86, y + 245, 72, 15, modelArmor ? "Armor: on" : "Armor: off", modelArmor, mx, my, () -> modelArmor = !modelArmor);
    }

    private void smallButton(DrawContext ctx, float bx, float by, float w, float h, String text, boolean on, float mx, float my, Runnable action) {
        boolean hov = Render2DEngine.isHovered(mx, my, bx, by, w, h);
        Render2DEngine.drawRoundSmooth(ctx, bx, by, w, h, 4, on ? Render2DEngine.injectAlpha(ClickGUI.accent(), 70) : hov ? FIELD_HOVER : FIELD);
        FontRenderer f = BkFonts.MEDIUM.get(6f);
        f.drawString(ctx, text, bx + (w - f.getStringWidth(text)) / 2f, by + (h - f.getFontHeight(text)) / 2f, TEXT.getRGB());
        hots.add(new Hot(bx, by, w, h, action));
    }

    /** The model, turned by the editor's yaw / pitch, feet on {@code base}. */
    private void drawModel(DrawContext ctx, Entity entity, float cx, float base, float size, float eh, Quaternionf rot) {
        try {
            EntityRenderState state = mc.getEntityRenderDispatcher().getRenderer(entity).getAndUpdateRenderState(entity, 1f);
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
            // the entity's middle sits at the rect centre, so the rect is centred on the body's middle
            float midY = base - eh * size / 2f;
            float half = Math.max(eh, 1f) * size;
            Vector3f translation = new Vector3f(0f, eh / 2f, 0f);
            // addEntity takes its rect in raw screen space - it ignores the matrix this window is drawn with - so the
            // rect and the scale go through the pose by hand, or the model lands somewhere else than its box
            var pose = thunder.hack.utility.render.GuiRender.pose(ctx);
            org.joml.Vector2f a = pose.transformPosition(new org.joml.Vector2f(cx - half, midY - half));
            org.joml.Vector2f b = pose.transformPosition(new org.joml.Vector2f(cx + half, midY + half));
            float poseScale = (float) Math.sqrt(pose.m00() * pose.m00() + pose.m01() * pose.m01());
            ctx.addEntity(state, size * poseScale, translation, rot, new Quaternionf().rotateX((float) Math.toRadians(pitch)),
                    Math.round(a.x), Math.round(a.y), Math.round(b.x), Math.round(b.y));
        } catch (Throwable ignored) {
            // a renderer that cannot draw outside the world: the box and label still show
        }
    }

    /** Screen point of a body-local point (feet origin), with the same transform the model is drawn with. */
    private static float[] project(float cx, float base, float size, float eh, Quaternionf rot, float px, float py, float pz) {
        Vector3f v = rot.transform(new Vector3f(px, py, pz));
        float midY = base - eh * size / 2f;
        return new float[]{cx + size * v.x, midY + size * (eh / 2f + v.y)};
    }

    private float[] projectBox(float cx, float base, float size, float ew, float eh, Quaternionf rot) {
        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
        float hw = ew / 2f;
        for (int i = 0; i < 8; i++) {
            float[] p = project(cx, base, size, eh, rot, (i & 1) == 0 ? -hw : hw, i < 4 ? 0 : eh, (i & 2) == 0 ? -hw : hw);
            minX = Math.min(minX, p[0]);
            minY = Math.min(minY, p[1]);
            maxX = Math.max(maxX, p[0]);
            maxY = Math.max(maxY, p[1]);
        }
        return new float[]{minX, minY, maxX, maxY, maxX - minX, maxY - minY};
    }

    private static final int[][] FACES = {{0, 1, 2, 3}, {4, 5, 6, 7}, {3, 2, 6, 7}, {0, 1, 5, 4}, {0, 3, 7, 4}, {1, 2, 6, 5}};
    private static final int[][] EDGES = {{0, 1}, {1, 2}, {2, 3}, {3, 0}, {4, 5}, {5, 6}, {6, 7}, {7, 4}, {0, 4}, {1, 5}, {2, 6}, {3, 7}};

    /** BK's GradientBoxRenderer.preview: faces at 10% / 35%, edges at full, each fading to the top when its gradient is on. */
    private void drawBox(DrawContext ctx, float cx, float base, float size, float ew, float eh, Quaternionf rot) {
        float hw = ew / 2f;
        float[][] pts = new float[8][];
        for (int v = 0; v < 8; v++) {
            int c = v & 3;
            pts[v] = project(cx, base, size, eh, rot, c == 1 || c == 2 ? hw : -hw, v >= 4 ? eh : 0, c >= 2 ? hw : -hw);
        }
        Color col = esp.previewBoxColor(tab);
        boolean fill = esp.previewFillEnabled(tab), outline = esp.previewOutlineEnabled(tab);
        int faceBottom = argb(col, fill && !outline ? .35f : .1f), faceTop = fill ? argb(col, 0f) : faceBottom;
        var pose = thunder.hack.utility.render.GuiRender.pose(ctx);
        for (int[] f : FACES) {
            float[] a = pts[f[0]], b = pts[f[1]], c = pts[f[2]], d = pts[f[3]];
            int ca = f[0] >= 4 ? faceTop : faceBottom, cb = f[1] >= 4 ? faceTop : faceBottom,
                    cc = f[2] >= 4 ? faceTop : faceBottom, cd = f[3] >= 4 ? faceTop : faceBottom;
            thunder.hack.utility.render.GuiRender.quads(ctx, Render2DEngine.currentClip(), vc ->
                    thunder.hack.utility.render.GuiRender.quad(vc, pose, a[0], a[1], b[0], b[1], c[0], c[1], d[0], d[1], ca, cb, cc, cd));
        }
        int edgeBottom = argb(col, 1f), edgeTop = outline ? argb(col, 0f) : edgeBottom;
        for (int[] e : EDGES) {
            float[] a = pts[e[0]], b = pts[e[1]];
            int ca = e[0] >= 4 ? edgeTop : edgeBottom, cb = e[1] >= 4 ? edgeTop : edgeBottom;
            float dx = b[0] - a[0], dy = b[1] - a[1], len = (float) Math.sqrt(dx * dx + dy * dy);
            if (len < 0.01f) continue;
            float nx = -dy / len * 0.45f, ny = dx / len * 0.45f;
            thunder.hack.utility.render.GuiRender.quads(ctx, Render2DEngine.currentClip(), vc ->
                    thunder.hack.utility.render.GuiRender.quad(vc, pose, a[0] + nx, a[1] + ny, b[0] + nx, b[1] + ny,
                            b[0] - nx, b[1] - ny, a[0] - nx, a[1] - ny, ca, cb, cb, ca));
        }
    }

    private static int argb(Color c, float a) {
        int al = Math.clamp(Math.round(c.getAlpha() * a), 0, 255);
        return (al << 24) | (c.getRGB() & 0xFFFFFF);
    }

    /* ------------------------------------------------------------------ */
    /* Input                                                               */
    /* ------------------------------------------------------------------ */

    @Override
    public boolean mouseClicked(Click click, boolean doubled) {
        if (click.button() != 0) return true;
        double mx = lx(click.x()), my = ly(click.y());
        lastMx = mx;
        lastMy = my;
        for (int i = hots.size() - 1; i >= 0; i--) {
            Hot h = hots.get(i);
            if (h.covers(mx, my)) {
                if (!draggingModelHot(h)) thunder.hack.utility.UiSounds.play(thunder.hack.utility.UiSounds.Sound.TAP, 0.5f);
                h.action().run();
                if (draggingSlider != null) applySlider((float) mx);
                return true;
            }
        }
        return true;
    }

    private boolean draggingModelHot(Hot h) {
        return h.w() == PREVIEW_W - 16;
    }

    @Override
    public boolean mouseDragged(Click click, double dx, double dy) {
        double mx = lx(click.x()), my = ly(click.y());
        if (draggingModel) {
            yaw += (float) (mx - lastMx) * 1.5f;
            pitch = Math.clamp(pitch + (float) (my - lastMy) * .3f, -45f, 45f);
        }
        lastMx = mx;
        lastMy = my;
        return true;
    }

    @Override
    public boolean mouseReleased(Click click) {
        draggingModel = false;
        draggingSlider = null;
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        double mx = lx(mouseX), my = ly(mouseY);
        if (mx >= x + PREVIEW_X && mx <= x + PREVIEW_X + PREVIEW_W) {
            zoom = Math.clamp(zoom + (float) vertical * .08f, .65f, 1.3f);
        } else {
            int col = mx < x + 150 ? 0 : 1;
            scrollTarget[col] += (float) vertical * 20f;
        }
        return true;
    }

    @Override
    public void close() {
        samples = null;
        mc.setScreen(parent);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
