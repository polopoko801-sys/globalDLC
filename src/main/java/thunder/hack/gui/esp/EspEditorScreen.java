package thunder.hack.gui.esp;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.ZombieEntity;
import net.minecraft.entity.passive.PigEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.text.Text;
import net.minecraft.util.math.MathHelper;
import thunder.hack.core.manager.client.ModuleManager;
import thunder.hack.features.modules.Module;
import thunder.hack.features.modules.render.ESP;
import thunder.hack.gui.font.FontRenderers;
import thunder.hack.setting.Setting;
import thunder.hack.setting.impl.ColorSetting;
import thunder.hack.utility.render.Render2DEngine;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Edytor ESP w układzie z BK: lista ustawień z lewej, podgląd modelu z prawej. */
public class EspEditorScreen extends Screen {
    private static final Color GLASS_TINT = new Color(255, 255, 255, 12);
    private static final Color TEXT = new Color(236, 236, 240);
    private static final Color TEXT_DIM = new Color(150, 150, 160);
    private static final Color ACCENT = new Color(155, 120, 255);

    private static final int W = 478;
    private static final int H = 268;
    private static final String[] TABS = {"Players", "Mobs", "Animals", "Items"};

    private final ESP esp;
    private final Screen parent;

    private int tab;
    private float scale = 1f;
    private float px, py;
    private float scroll;
    private float zoom = 1f;
    private boolean draggingSlider;
    private Setting<?> draggingSetting;
    /** Model rotation, in the units the vanilla preview reads from the mouse - see renderPreviewEntity. */
    private float modelYaw, modelPitch;
    private boolean rotating;

    private LivingEntity player;
    private LivingEntity zombie;
    private LivingEntity pig;

    public EspEditorScreen(ESP esp, Screen parent) {
        super(Text.literal("ESP Editor"));
        this.esp = esp;
        this.parent = parent;
    }

    public static void open(ESP esp) {
        var client = net.minecraft.client.MinecraftClient.getInstance();
        if (client == null || esp == null) return;
        client.setScreen(new EspEditorScreen(esp, client.currentScreen));
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    private void layout(DrawContext context) {
        int sw = context.getScaledWindowWidth();
        int sh = context.getScaledWindowHeight();
        scale = Math.max(0.1f, Math.min(1.15f, 0.88f * Math.min(sw / (float) W, sh / (float) H)));
        px = (sw / scale - W) / 2f;
        py = (sh / scale - H) / 2f;
    }

    private void ensureSamples() {
        if (MinecraftClient.getInstance().world == null) return;
        if (player == null) player = MinecraftClient.getInstance().player;
        if (zombie == null) zombie = new ZombieEntity(EntityType.ZOMBIE, MinecraftClient.getInstance().world);
        if (pig == null) pig = new PigEntity(EntityType.PIG, MinecraftClient.getInstance().world);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        layout(context);
        int sw = context.getScaledWindowWidth();
        int sh = context.getScaledWindowHeight();

        Render2DEngine.drawBackdropBlur(context, 0, 0, sw, sh, 0f, 14f);
        context.fill(0, 0, sw, sh, new Color(8, 8, 12, 90).getRGB());

        context.getMatrices().pushMatrix();
        context.getMatrices().translate(px * scale, py * scale);
        context.getMatrices().scale(scale, scale);
        try {
            mouseX = (int) (mouseX / scale);
            mouseY = (int) (mouseY / scale);

            Render2DEngine.drawLiquidGlass(context, 0, 0, 302, H, 16f, 0.92f);
            Render2DEngine.drawLiquidGlass(context, 310, 0, 168, H, 16f, 0.92f);

            FontRenderers.sf_medium.drawString(context, "ESP", 12, 12, TEXT);
            FontRenderers.sf_medium_mini.drawString(context, "GlobalDLC", 38, 14, TEXT_DIM);
            FontRenderers.sf_medium.drawString(context, "Preview", 322, 12, TEXT);
            FontRenderers.sf_medium_mini.drawString(context, "X", 456, 13, TEXT_DIM);

            for (int i = 0; i < TABS.length; i++) {
                float bx = 8 + i * 72;
                boolean active = tab == i;
                boolean hover = hover(mouseX, mouseY, bx, 33, 69, 18);
                Render2DEngine.drawLiquidGlass(context, bx, 33, 69, 18, 6f, active ? 0.95f : 0.5f);
                if (active) context.fill((int) bx + 1, 34, (int) bx + 68, 50, new Color(155, 120, 255, 55).getRGB());
                FontRenderers.sf_medium_mini.drawCenteredString(context, TABS[i], bx + 34.5f, 40,
                        active ? Color.WHITE : hover ? TEXT : TEXT_DIM);
            }

            FontRenderers.sf_medium_mini.drawString(context, "Shared settings", 10, 57, TEXT_DIM);

            renderSettings(context, mouseX, mouseY);
            renderPreview(context, mouseX, mouseY);
        } finally {
            context.getMatrices().popMatrix();
        }
        renderPreviewEntity(context);
    }

    /**
     * The live model in the right-hand pane, drawn in real screen pixels, with ESP's own layers on top of it.
     *
     * <p>{@code InventoryScreen.drawEntity} works from screen coordinates and sets up its own matrices, so it
     * cannot be drawn inside the panel's scaled/translated design space - which is why the preview used to be
     * missing from its pane and a player stood in the top-left corner of the screen instead.
     *
     * <p>It also <b>centres</b> the model on the middle of the box it is given and scales it by {@code size}
     * pixels per block, so the fix for the player being cut in half at the bottom edge is simply to size the
     * block from the entity's own height and keep that box symmetric around the pane's centre. A player, a
     * zombie and a pig each then fit the pane exactly instead of one size being right for the player alone.
     */
    private void renderPreviewEntity(DrawContext context) {
        if (MinecraftClient.getInstance().world == null || tab == 3) return;
        LivingEntity entity = tab == 1 ? zombie : tab == 2 ? pig : player;
        if (entity == null) return;

        final int areaX = 318, areaY = 33, areaW = 152, areaH = 190;
        int sx = Math.round((px + areaX) * scale), sy = Math.round((py + areaY) * scale);
        int sw = Math.round(areaW * scale), sh = Math.round(areaH * scale);

        // Pixels per block: whatever the whole model needs to fit the pane with a margin, times the user's zoom.
        float modelH = Math.max(0.5f, entity.getHeight());
        float modelW = Math.max(0.6f, entity.getWidth());
        float margin = sh * 0.10f;
        float block = Math.min((sh - 2f * margin) / modelH, (sw - 2f * margin) / Math.max(0.9f, modelW))
                * Math.max(0.5f, zoom);
        int size = Math.max(4, Math.round(block));

        int cx = sx + sw / 2, cy = sy + sh / 2;
        // drawEntity turns the model by reading the mouse position; feeding it back the current drag angles is
        // how "drag to rotate" works without owning the entity's own yaw.
        int lookX = cx - Math.round(40f * (float) Math.tan(Math.toRadians(modelYaw / 20f)));
        int lookY = cy - Math.round(40f * (float) Math.tan(Math.toRadians(modelPitch / 20f)));

        Render2DEngine.addWindow(context, new Render2DEngine.Rectangle(sx, sy, sx + sw, sy + sh));
        try {
            InventoryScreen.drawEntity(context, cx - size, cy - size, cx + size, cy + size, size, 0f, lookX, lookY, entity);
        } catch (Throwable ignored) {
            // a model that cannot be built (a sample entity from another world) must not take the screen down
        }
        // ESP's real layers, drawn from the board on the left: box, fill, outline, glow, name, gear.
        esp.drawPreview(context, entity, cx - modelW * block / 2f, cy - modelH * block / 2f,
                modelW * block, modelH * block);
        Render2DEngine.popWindow();
    }

    private void renderSettings(DrawContext context, int mouseX, int mouseY) {
        int top = 68, bottom = H - 10, rowH = 30;
        // Each tab edits its own set: Players the module's, Mobs/Animals/Items their own option groups.
        List<Setting<?>> settings = esp.editorSettings(tab);
        float maxScroll = Math.max(0, settings.size() * rowH - (bottom - top));
        scroll = MathHelper.clamp(scroll, 0, maxScroll);

        Render2DEngine.addWindow(context, new Render2DEngine.Rectangle(6, top, 296, bottom));
        int ry = (int) (top - scroll);
        for (Setting<?> setting : settings) {
            if (ry + rowH >= top && ry <= bottom) drawSettingRow(context, setting, 8, ry, 286, mouseX, mouseY);
            ry += rowH;
        }
        Render2DEngine.popWindow();
    }

    /**
     * The tab's own prefix is noise once that tab is open: "MobsGlow" in the Mobs list is simply "Glow", and the
     * prefix is what made it look like the same rows as the Players tab instead of that category's own settings.
     */
    private String labelFor(Setting<?> setting) {
        String name = setting.getName();
        if (tab == 0) return name;
        String prefix = TABS[tab];
        return name.startsWith(prefix) && name.length() > prefix.length() ? name.substring(prefix.length()) : name;
    }

    private void drawSettingRow(DrawContext context, Setting<?> setting, int x, int y, int w, int mouseX, int mouseY) {
        Object value = setting.getValue();
        String label = labelFor(setting);
        if (value instanceof Boolean b) {
            FontRenderers.sf_medium_mini.drawString(context, label, x + 6, y + 9, TEXT);
            drawSwitch(context, x + w - 30, y + 6, b);
        } else if (setting.isNumberSetting() && setting.hasRestriction()) {
            FontRenderers.sf_medium_mini.drawString(context, label, x + 6, y + 3, TEXT_DIM);
            String shown = String.format(Locale.US, "%.2f", ((Number) value).floatValue());
            FontRenderers.sf_medium_mini.drawString(context, shown,
                    x + w - 6 - FontRenderers.sf_medium_mini.getStringWidth(shown), y + 3, TEXT);
            float ratio = 0f;
            float min = ((Number) setting.getMin()).floatValue(), max = ((Number) setting.getMax()).floatValue();
            if (max > min) ratio = (((Number) value).floatValue() - min) / (max - min);
            context.fill(x + 6, y + 21, x + w - 6, y + 23, new Color(48, 48, 56).getRGB());
            context.fill(x + 6, y + 21, x + 6 + (int) ((w - 12) * MathHelper.clamp(ratio, 0f, 1f)), y + 23,
                    ACCENT.getRGB());
        } else if (value instanceof ColorSetting cs) {
            FontRenderers.sf_medium_mini.drawString(context, label, x + 6, y + 9, TEXT);
            context.fill(x + w - 34, y + 6, x + w - 6, y + 18, cs.getColor());
        } else if (value instanceof Enum<?> e) {
            FontRenderers.sf_medium_mini.drawString(context, label, x + 6, y + 3, TEXT_DIM);
            String shown = e.name();
            Render2DEngine.drawLiquidGlass(context, x + w - 6 - FontRenderers.sf_medium_mini.getStringWidth(shown) - 12,
                    y + 13, FontRenderers.sf_medium_mini.getStringWidth(shown) + 12, 13, 5f, 0.6f);
            FontRenderers.sf_medium_mini.drawString(context, shown,
                    x + w - 12 - FontRenderers.sf_medium_mini.getStringWidth(shown), y + 16, TEXT);
        } else {
            FontRenderers.sf_medium_mini.drawString(context, label, x + 6, y + 9, TEXT);
        }
    }

    private void drawSwitch(DrawContext context, int x, int y, boolean on) {
        Render2DEngine.drawRound(context, x, y, 24, 13, 6.5f, on ? ACCENT : new Color(48, 48, 56));
        Render2DEngine.drawRound(context, on ? x + 12 : x + 1, y + 1, 11, 11, 5.5f, Color.WHITE);
    }

    private void renderPreview(DrawContext context, int mouseX, int mouseY) {
        ensureSamples();
        int areaX = 318, areaY = 33, areaW = 152, areaH = 190;
        Render2DEngine.drawLiquidGlass(context, areaX, areaY, areaW, areaH, 10f, 0.55f);

        if (MinecraftClient.getInstance().world == null) {
            FontRenderers.sf_medium_mini.drawCenteredString(context, "Join a world to preview", areaX + areaW / 2f,
                    areaY + areaH / 2f, TEXT_DIM);
        } else if (tab == 3) {
            context.drawItem(new ItemStack(Items.NETHERITE_SWORD), areaX + areaW / 2 - 8, areaY + 70);
        }
        // The living entity is NOT drawn here: see renderPreviewEntity. The entity renderer builds its own
        // matrices from screen coordinates, so inside this scaled design-space transform it ignored the pane
        // and drew the model at the top-left corner of the screen.

        Render2DEngine.drawLiquidGlass(context, 322, 232, 66, 15, 5f, 0.6f);
        FontRenderers.sf_medium_mini.drawCenteredString(context, "Reset", 355, 237, TEXT);
        if (tab == 0) {
            Render2DEngine.drawLiquidGlass(context, 394, 232, 70, 15, 5f, 0.6f);
            FontRenderers.sf_medium_mini.drawCenteredString(context, "Armor", 429, 237, TEXT);
        }
        FontRenderers.sf_medium_mini.drawCenteredString(context, "Drag to rotate, scroll to zoom",
                390, 253, TEXT_DIM);
    }

    @Override
    public boolean mouseClicked(net.minecraft.client.gui.Click click, boolean doubled) {
        int mx = (int) (click.x() / scale) - (int) px;
        int my = (int) (click.y() / scale) - (int) py;

        if (hover(mx, my, 456, 8, 18, 18)) {
            close();
            return true;
        }
        for (int i = 0; i < TABS.length; i++) {
            if (hover(mx, my, 8 + i * 72, 33, 69, 18)) {
                tab = i;
                return true;
            }
        }
        if (hover(mx, my, 322, 232, 66, 15)) {
            zoom = 1f;
            modelYaw = 0f;
            modelPitch = 0f;
            return true;
        }

        int top = 68, bottom = H - 10, rowH = 30;
        if (mx <= 302 && my >= top && my <= bottom) {
            List<Setting<?>> settings = esp.editorSettings(tab);
            int ry = (int) (top - scroll);
            for (Setting<?> setting : settings) {
                if (hover(mx, my, 8, ry, 286, 28)) {
                    Object value = setting.getValue();
                    // The list is typed Setting<?> so one method can render any tab's settings; writing needs the
                    // raw type back, since the new value's type follows the value that is already in there.
                    @SuppressWarnings("rawtypes")
                    Setting raw = setting;
                    if (value instanceof Boolean b) {
                        raw.setValue(!b);
                        return true;
                    }
                    if (value instanceof ColorSetting cs) {
                        float hue = (System.currentTimeMillis() % 3600) / 3600f;
                        cs.setColor(Color.HSBtoRGB(hue, 0.7f, 1f));
                        return true;
                    }
                    if (value instanceof Enum<?> e) {
                        Object[] values = e.getDeclaringClass().getEnumConstants();
                        raw.setValue(values[(e.ordinal() + 1) % values.length]);
                        return true;
                    }
                    if (setting.isNumberSetting() && setting.hasRestriction()) {
                        draggingSetting = setting;
                        applySlider(setting, mx, 8, 286);
                        return true;
                    }
                }
                ry += rowH;
            }
        }

        if (hover(mx, my, 318, 33, 152, 190)) {
            rotating = true;
            return true;
        }
        return super.mouseClicked(click, doubled);
    }

    private void applySlider(Setting setting, int mouseX, int barX, int barW) {
        float ratio = MathHelper.clamp((mouseX - barX) / (float) barW, 0f, 1f);
        float value = ((Number) setting.getMin()).floatValue()
                + (((Number) setting.getMax()).floatValue() - ((Number) setting.getMin()).floatValue()) * ratio;
        if (setting.getValue() instanceof Integer) setting.setValue(Math.round(value));
        else setting.setValue(value);
    }

    @Override
    public boolean mouseDragged(net.minecraft.client.gui.Click click, double offsetX, double offsetY) {
        if (draggingSetting != null) {
            applySlider(draggingSetting, (int) (click.x() / scale) - (int) px, 8, 286);
            return true;
        }
        if (rotating) {
            modelYaw = MathHelper.clamp(modelYaw - (float) offsetX * 1.6f, -178f, 178f);
            modelPitch = MathHelper.clamp(modelPitch + (float) offsetY * 1.6f, -85f, 85f);
            return true;
        }
        return super.mouseDragged(click, offsetX, offsetY);
    }

    @Override
    public boolean mouseReleased(net.minecraft.client.gui.Click click) {
        draggingSlider = false;
        draggingSetting = null;
        rotating = false;
        return super.mouseReleased(click);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        int mx = (int) (mouseX / scale) - (int) px;
        int my = (int) (mouseY / scale) - (int) py;
        if (mx <= 302) {
            scroll = Math.max(0, scroll - (float) vertical * 24f);
            return true;
        }
        if (mx >= 318 && my >= 33 && my <= 223) {
            zoom = MathHelper.clamp(zoom + (float) vertical * 0.1f, 0.5f, 2.5f);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontal, vertical);
    }

    @Override
    public void close() {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client != null) client.setScreen(parent);
    }

    private static boolean hover(int mx, int my, float x, float y, float w, float h) {
        return mx >= x && mx <= x + w && my >= y && my <= y + h;
    }
}
