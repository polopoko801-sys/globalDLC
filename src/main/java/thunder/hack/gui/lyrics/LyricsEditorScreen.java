package thunder.hack.gui.lyrics;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;
import net.minecraft.util.math.MathHelper;
import thunder.hack.features.modules.render.Lyrics3D;
import thunder.hack.gui.font.FontRenderers;
import thunder.hack.lyrics3d.systems.setting.Setting;
import thunder.hack.lyrics3d.systems.setting.settings.BooleanSetting;
import thunder.hack.lyrics3d.systems.setting.settings.ButtonSetting;
import thunder.hack.lyrics3d.systems.setting.settings.ColorSetting;
import thunder.hack.lyrics3d.systems.setting.settings.ModeSetting;
import thunder.hack.lyrics3d.systems.setting.settings.SelectSetting;
import thunder.hack.lyrics3d.systems.setting.settings.SliderSetting;
import thunder.hack.lyrics3d.utility.render.lyrics.LyricsOptions;
import thunder.hack.lyrics3d.utility.render.lyrics.LyricsPreviewClock;
import thunder.hack.lyrics3d.utility.render.lyrics.LyricsPreviewScene;
import thunder.hack.utility.render.Render2DEngine;

import java.awt.Color;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Edytor Lyrics 3D jak w BK: panel ustawień z sekcjami i presetami oraz niezależny, ciągle
 * renderowany podgląd. Okno 520x308 z płynnym szkłem, przyciski play/replay/reset i pasek
 * postępu; przeciąganie obraca, kółko zoomuje.
 */
public class LyricsEditorScreen extends Screen {
    private static final Color TEXT = new Color(236, 236, 240);
    private static final Color TEXT_DIM = new Color(150, 150, 160);
    private static final Color ACCENT = new Color(155, 120, 255);

    private static final int WIDTH = 520;
    private static final int HEIGHT = 308;
    private static final int LEFT = 208;
    private static final int RIGHT = 220;
    private static final int VIEW_W = 288;
    private static final String[] SECTIONS = {"Appearance", "Movement", "Animations", "History", "Synchronization"};
    private static final String[] PRESETS = {"Classic", "Neon", "Scattered"};

    private final Lyrics3D module;
    private final Screen parent;
    private final LyricsPreviewClock clock = new LyricsPreviewClock();
    private final LyricsPreviewScene scene = new LyricsPreviewScene();

    private float scale = 1f;
    private float x, y;
    private float zoom = 1f;
    private float yaw, pitch;
    private boolean draggingView;
    private float scroll;
    private SliderSetting draggingSetting;
    private long replayAfter;

    private final Map<Setting, List<float[]>> modeBounds = new HashMap<>();
    private final Map<Setting, List<float[]>> selectBounds = new HashMap<>();

    public LyricsEditorScreen(Lyrics3D module, Screen parent) {
        super(Text.literal("Lyrics 3D Editor"));
        this.module = module;
        this.parent = parent;
    }

    public static void open(Lyrics3D module) {
        var client = MinecraftClient.getInstance();
        if (client == null || module == null) return;
        // Opening the window used to take the game down when the editor's own state was off (no synced track,
        // a font atlas still building): an exception inside the constructor happened on the click handler,
        // which is inside the render loop, and nothing caught it. Log the throwable and leave the previous
        // screen up instead.
        try {
            client.setScreen(new LyricsEditorScreen(module, client.currentScreen));
        } catch (Throwable failure) {
            thunder.hack.ThunderHack.LOGGER.error("[Lyrics3D] Editor failed to open", failure);
            client.setScreen(null);
        }
    }

    private LyricsOptions options() {
        return module.getLyricsOptions();
    }

    @Override
    protected void init() {
        draggingView = false;
        scroll = 0;
    }

    private void layout(DrawContext context) {
        int sw = context.getScaledWindowWidth();
        int sh = context.getScaledWindowHeight();
        scale = Math.max(0.1f, Math.min(1.15f, 0.94f * Math.min(sw / (float) WIDTH, sh / (float) HEIGHT)));
        x = (sw / scale - WIDTH) / 2f;
        y = (sh / scale - HEIGHT) / 2f;
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        layout(context);
        long now = System.nanoTime();
        clock.tick(now);
        if (replayAfter != 0 && now >= replayAfter) {
            replayAfter = 0;
            replay();
        }
        Render2DEngine.drawBackdropBlur(context, 0, 0, context.getScaledWindowWidth(), context.getScaledWindowHeight(), 0f, 14f);
        context.fill(0, 0, context.getScaledWindowWidth(), context.getScaledWindowHeight(), new Color(8, 8, 12, 95).getRGB());

        context.getMatrices().pushMatrix();
        context.getMatrices().translate(x * scale, y * scale);
        context.getMatrices().scale(scale, scale);
        try {
            int mx = (int) (mouseX / scale);
            int my = (int) (mouseY / scale);

            Render2DEngine.drawLiquidGlass(context, 0, 0, WIDTH, HEIGHT, 14f, 0.93f);

            FontRenderers.sf_medium.drawString(context, "Lyrics 3D", 12, 12, TEXT);
            FontRenderers.sf_medium_mini.drawString(context, "LIVE PREVIEW", 78, 15, ACCENT);
            FontRenderers.sf_medium_mini.drawString(context, "GlobalDLC", WIDTH - 60, 15, TEXT_DIM);
            FontRenderers.sf_medium_mini.drawString(context, "X", WIDTH - 20, 11, TEXT_DIM);

            for (int i = 0; i < SECTIONS.length; i++) {
                boolean selected = LyricsOptions.is(options().section, SECTIONS[i].toLowerCase());
                float bx = 8 + i * 101;
                boolean hover = hover(mx, my, bx, 33, 97, 19);
                Render2DEngine.drawLiquidGlass(context, bx, 33, 97, 19, 6f, selected ? 0.95f : 0.5f);
                if (selected) context.fill((int) bx + 1, 34, (int) bx + 96, 50, new Color(155, 120, 255, 55).getRGB());
                FontRenderers.sf_medium_mini.drawCenteredString(context, SECTIONS[i], bx + 48.5f, 39,
                        selected ? Color.WHITE : hover ? TEXT : TEXT_DIM);
            }
            for (int i = 0; i < PRESETS.length; i++) {
                float bx = 8 + i * 67;
                boolean hover = hover(mx, my, bx, 60, 63, 17);
                Render2DEngine.drawLiquidGlass(context, bx, 60, 63, 17, 5f, hover ? 0.85f : 0.5f);
                FontRenderers.sf_medium_mini.drawCenteredString(context, PRESETS[i], bx + 31.5f, 66,
                        hover ? COLOR_WHITE : TEXT);
            }

            FontRenderers.sf_medium.drawString(context, "Preview", RIGHT, 64, TEXT);
            drawPreview(context, mx, my);
            drawSettings(context, mx, my);
        } finally {
            context.getMatrices().popMatrix();
        }
    }

    private static final Color COLOR_WHITE = Color.WHITE;

    private void drawPreview(DrawContext context, int mouseX, int mouseY) {
        float top = 82;
        float h = 170;
        Render2DEngine.drawLiquidGlass(context, RIGHT, top, VIEW_W, h, 8f, 0.55f);

        float alpha = 0.28f;
        for (int i = 1; i < 8; i++) context.fill((int) (RIGHT + i * VIEW_W / 8), (int) top, (int) (RIGHT + i * VIEW_W / 8) + 1, (int) (top + h), new Color(255, 255, 255, Math.round(255 * alpha * 0.25f)).getRGB());
        for (int i = 1; i < 5; i++) context.fill((int) RIGHT, (int) (top + i * h / 5), (int) (RIGHT + VIEW_W), (int) (top + i * h / 5) + 1, new Color(255, 255, 255, Math.round(255 * alpha * 0.25f)).getRGB());

        Render2DEngine.addWindow(context, new Render2DEngine.Rectangle((int) RIGHT + 1, (int) top + 1, (int) (RIGHT + VIEW_W - 2), (int) (top + h - 2)));
        try {
            LyricsOptions o = options();
            var lines = scene.frame(clock.positionMs(), o);
            float span = o.scattered() ? 260 * o.scatterSpread.getCurrentValue() / 100 + 60 : o.wrap.getCurrentValue();
            float fit = Math.min(1.25f, (VIEW_W - 30) / span) * o.size.getCurrentValue() / 100 * zoom;
            org.joml.Matrix3x2f pose = thunder.hack.utility.render.GuiRender.pose(context);
            org.joml.Matrix4f base = new org.joml.Matrix4f(
                    pose.m00, pose.m01, 0, 0,
                    pose.m10, pose.m11, 0, 0,
                    pose.m20, pose.m21, 1, 0,
                    0, 0, 0, 1);
            org.joml.Matrix4f matrix = base.translate(RIGHT + VIEW_W / 2, top + h * 0.59f, 100)
                    .rotateX(pitch).rotateY(yaw).scale(fit);
            scene.renderer.renderPreview(matrix, lines, o, clock.positionMs() / 1000.0);
        } finally {
            Render2DEngine.popWindow();
        }

        drawButton(context, RIGHT, 260, 81, clock.playing() ? "Pause" : "Play", mouseX, mouseY);
        drawButton(context, RIGHT + 86, 260, 105, "Replay", mouseX, mouseY);
        drawButton(context, RIGHT + 196, 260, 92, "Reset view", mouseX, mouseY);

        float progress = (clock.positionMs() % LyricsPreviewScene.VERSE_MS) / (float) LyricsPreviewScene.VERSE_MS;
        float barY = 281.5f;
        context.fill((int) RIGHT, (int) barY, (int) (RIGHT + VIEW_W), (int) (barY + 3),
                new Color(255, 255, 255, 35).getRGB());
        float filled = VIEW_W * progress;
        if (filled > 0) context.fill((int) RIGHT, (int) barY, (int) (RIGHT + filled), (int) (barY + 3), ACCENT.getRGB());

        boolean worldTab = LyricsOptions.is(options().section, "movement") || LyricsOptions.is(options().section, "synchronization");
        FontRenderers.sf_medium_mini.drawCenteredString(context,
                worldTab ? "Movement shows only in the world" : "Drag to orbit, scroll to zoom",
                RIGHT + VIEW_W / 2f, 292, TEXT_DIM);
    }

    private void drawButton(DrawContext context, float bx, float by, float w, String title, int mouseX, int mouseY) {
        boolean hover = hover(mouseX, mouseY, bx, by, w, 17);
        Render2DEngine.drawLiquidGlass(context, bx, by, w, 17, 5f, hover ? 0.85f : 0.5f);
        FontRenderers.sf_medium_mini.drawCenteredString(context, title, bx + w / 2f, by + 5f, hover ? COLOR_WHITE : TEXT);
    }

    /* Settings column */
    private List<Setting> currentSettings() {
        List<Setting> result = new ArrayList<>();
        LyricsOptions o = options();
        if (o == null) return result;
        for (Field f : LyricsOptions.class.getDeclaredFields()) {
            if (f.isSynthetic()) continue;
            try {
                f.setAccessible(true);
                Object value = f.get(o);
                if (value instanceof Setting s) {
                    if (s instanceof ButtonSetting) continue;
                    if (s == o.section) continue;
                    if (s == o.preview && !LyricsOptions.is(o.section, "synchronization")) continue;
                    if (s instanceof BooleanSetting b && !b.visible()) continue;
                    if (s instanceof SliderSetting sl && !sl.visible()) continue;
                    if (s instanceof ModeSetting m && !m.visible()) continue;
                    if (s instanceof ColorSetting c && !c.visible()) continue;
                    if (s instanceof SelectSetting se && !se.visible()) continue;
                    result.add(s);
                } else if (value instanceof Map<?, ?> map) {
                    for (Object v : map.values()) {
                        if (v instanceof Setting s) {
                            if (s instanceof SliderSetting sl && !sl.visible()) continue;
                            if (s instanceof BooleanSetting b && !b.visible()) continue;
                            result.add(s);
                        }
                    }
                }
            } catch (Exception ignored) {
            }
        }
        return result;
    }

    private void drawSettings(DrawContext context, int mouseX, int mouseY) {
        int top = 82;
        int bottom = 252;
        int rowH = 34;
        List<Setting> settings = currentSettings();
        float maxScroll = Math.max(0, settings.size() * rowH - (bottom - top));
        scroll = MathHelper.clamp(scroll, 0, maxScroll);

        Render2DEngine.addWindow(context, new Render2DEngine.Rectangle(6, top, LEFT - 6, bottom));
        int ry = (int) (top - scroll);
        modeBounds.clear();
        selectBounds.clear();
        for (Setting s : settings) {
            if (ry + rowH >= top && ry <= bottom) drawSettingRow(context, s, 8, ry, LEFT - 16, mouseX, mouseY);
            ry += rowH;
        }
        Render2DEngine.popWindow();
    }

    private void drawSettingRow(DrawContext context, Setting s, int x, int y, int w, int mouseX, int mouseY) {
        String label = label(s);
        if (s instanceof BooleanSetting b) {
            FontRenderers.sf_medium_mini.drawString(context, label, x + 6, y + 9, TEXT);
            drawSwitch(context, x + w - 30, y + 6, b.isEnabled());
        } else if (s instanceof SliderSetting sl) {
            String shown = String.format(Locale.US, "%.1f%s", sl.getCurrentValue(), sl.getSuffix() == null ? "" : sl.getSuffix());
            FontRenderers.sf_medium_mini.drawString(context, label, x + 6, y + 3, TEXT_DIM);
            FontRenderers.sf_medium_mini.drawString(context, shown,
                    x + w - 6 - FontRenderers.sf_medium_mini.getStringWidth(shown), y + 3, TEXT);
            int bx = x + 6, bw = w - 12;
            context.fill(bx, y + 21, bx + bw, y + 23, new Color(48, 48, 56).getRGB());
            float ratio = sl.getMax() == sl.getMin() ? 0f : (sl.getCurrentValue() - sl.getMin()) / (sl.getMax() - sl.getMin());
            context.fill(bx, y + 21, bx + (int) (bw * MathHelper.clamp(ratio, 0f, 1f)), y + 23, ACCENT.getRGB());
        } else if (s instanceof ModeSetting m) {
            FontRenderers.sf_medium_mini.drawString(context, label, x + 6, y + 3, TEXT_DIM);
            List<float[]> bounds = new ArrayList<>();
            int bx = x + 6;
            for (ModeSetting.Value v : m.getValues()) {
                String id = id(v.getName());
                int bw = (int) FontRenderers.sf_medium_mini.getStringWidth(id) + 12;
                boolean active = m.getValue() == v;
                boolean hov = hover(mouseX, mouseY, bx, y + 14, bw, 13);
                Render2DEngine.drawLiquidGlass(context, bx, y + 14, bw, 13, 4f, active ? 0.95f : hov ? 0.75f : 0.45f);
                FontRenderers.sf_medium_mini.drawString(context, id, bx + 6, y + 18, active ? COLOR_WHITE : TEXT_DIM);
                bounds.add(new float[]{bx, y + 14, bw, 13});
                bx += bw + 4;
            }
            modeBounds.put(m, bounds);
        } else if (s instanceof ColorSetting c) {
            FontRenderers.sf_medium_mini.drawString(context, label, x + 6, y + 9, TEXT);
            int rgb = c.getColor().getRGB();
            context.fill(x + w - 34, y + 6, x + w - 6, y + 18, rgb);
        } else if (s instanceof SelectSetting se) {
            FontRenderers.sf_medium_mini.drawString(context, label, x + 6, y + 3, TEXT_DIM);
            List<float[]> bounds = new ArrayList<>();
            int bx = x + 6;
            for (SelectSetting.Value v : se.getValues()) {
                String id = id(v.getName());
                int bw = (int) FontRenderers.sf_medium_mini.getStringWidth(id) + 12;
                boolean active = v.isSelected();
                boolean hov = hover(mouseX, mouseY, bx, y + 14, bw, 13);
                Render2DEngine.drawLiquidGlass(context, bx, y + 14, bw, 13, 4f, active ? 0.95f : hov ? 0.75f : 0.45f);
                FontRenderers.sf_medium_mini.drawString(context, id, bx + 6, y + 18, active ? COLOR_WHITE : TEXT_DIM);
                bounds.add(new float[]{bx, y + 14, bw, 13});
                bx += bw + 4;
            }
            selectBounds.put(se, bounds);
        } else {
            FontRenderers.sf_medium_mini.drawString(context, label, x + 6, y + 9, TEXT);
        }
    }

    private void drawSwitch(DrawContext context, int x, int y, boolean on) {
        Render2DEngine.drawRound(context, x, y, 24, 13, 6.5f, on ? ACCENT : new Color(48, 48, 56));
        Render2DEngine.drawRound(context, on ? x + 12 : x + 1, y + 1, 11, 11, 5.5f, Color.WHITE);
    }

    private void replay() {
        clock.replay(System.nanoTime());
        scene.reset();
    }

    @Override
    public boolean mouseClicked(net.minecraft.client.gui.Click click, boolean doubled) {
        int mx = (int) (click.x() / scale) - (int) x;
        int my = (int) (click.y() / scale) - (int) y;
        LyricsOptions o = options();

        if (hover(mx, my, WIDTH - 24, 8, 18, 18)) {
            close();
            return true;
        }
        for (int i = 0; i < SECTIONS.length; i++) {
            if (hover(mx, my, 8 + i * 101, 33, 97, 19)) {
                LyricsOptions.select(o.section, SECTIONS[i].toLowerCase());
                scroll = 0;
                return true;
            }
        }
        for (int i = 0; i < PRESETS.length; i++) {
            if (hover(mx, my, 8 + i * 67, 60, 63, 17)) {
                o.preset(PRESETS[i].toLowerCase());
                replay();
                return true;
            }
        }
        if (hover(mx, my, RIGHT, 260, 81, 17)) {
            clock.toggle(System.nanoTime());
            return true;
        }
        if (hover(mx, my, RIGHT + 86, 260, 105, 17)) {
            replay();
            return true;
        }
        if (hover(mx, my, RIGHT + 196, 260, 92, 17)) {
            yaw = pitch = 0;
            zoom = 1;
            return true;
        }

        // Settings rows
        int top = 82;
        int bottom = 252;
        int rowH = 34;
        if (mx <= LEFT && my >= top && my <= bottom) {
            List<Setting> settings = currentSettings();
            int ry = (int) (top - scroll);
            for (Setting s : settings) {
                if (hover(mx, my, 8, ry, LEFT - 16, 32)) {
                    if (s instanceof BooleanSetting b) {
                        b.enabled(!b.isEnabled());
                        if (LyricsOptions.is(o.section, "animations")) replayAfter = System.nanoTime() + 180_000_000;
                        return true;
                    }
                    if (s instanceof SliderSetting sl) {
                        draggingSetting = sl;
                        applySlider(sl, mx, 8, LEFT - 16);
                        return true;
                    }
                    if (s instanceof ModeSetting m) {
                        List<float[]> bounds = modeBounds.get(m);
                        if (bounds != null) {
                            for (int i = 0; i < bounds.size(); i++) {
                                float[] b = bounds.get(i);
                                if (hover(mx, my, b[0], b[1], b[2], b[3])) {
                                    m.getValues().get(i).select();
                                    if (LyricsOptions.is(o.section, "animations")) replayAfter = System.nanoTime() + 180_000_000;
                                    return true;
                                }
                            }
                        }
                    }
                    if (s instanceof SelectSetting se) {
                        List<float[]> bounds = selectBounds.get(se);
                        if (bounds != null) {
                            for (int i = 0; i < bounds.size(); i++) {
                                float[] b = bounds.get(i);
                                if (hover(mx, my, b[0], b[1], b[2], b[3])) {
                                    var v = se.getValues().get(i);
                                    if (v.isSelected()) {
                                        int selected = 0;
                                        for (SelectSetting.Value other : se.getValues()) if (other.isSelected()) selected++;
                                        if (selected > 1) {
                                            java.lang.reflect.Field f;
                                            try {
                                                f = SelectSetting.Value.class.getDeclaredField("selected");
                                                f.setAccessible(true);
                                                f.setBoolean(v, false);
                                            } catch (Exception ignored) {
                                            }
                                        }
                                    } else {
                                        v.select();
                                    }
                                    return true;
                                }
                            }
                        }
                    }
                    if (s instanceof ColorSetting c) {
                        float hue = (System.currentTimeMillis() % 3600) / 3600f;
                        int rgb = Color.HSBtoRGB(hue, 0.7f, 1f);
                        c.setColor(new thunder.hack.lyrics3d.utility.colors.ColorRGBA((rgb >> 16) & 255, (rgb >> 8) & 255, rgb & 255));
                        return true;
                    }
                }
                ry += rowH;
            }
        }

        if (hover(mx, my, RIGHT, 82, VIEW_W, 170)) {
            draggingView = true;
            return true;
        }
        return super.mouseClicked(click, doubled);
    }

    private void applySlider(SliderSetting sl, int mouseX, int barX, int barW) {
        float ratio = MathHelper.clamp((mouseX - (barX + 6)) / (float) (barW - 12), 0f, 1f);
        float value = sl.getMin() + (sl.getMax() - sl.getMin()) * ratio;
        float step = Math.max(0.0001f, sl.getStep());
        value = Math.round(value / step) * step;
        sl.setCurrentValue(value);
    }

    @Override
    public boolean mouseDragged(net.minecraft.client.gui.Click click, double offsetX, double offsetY) {
        if (draggingSetting != null) {
            applySlider(draggingSetting, (int) (click.x() / scale) - (int) x, 8, LEFT - 16);
            return true;
        }
        if (draggingView) {
            yaw = MathHelper.clamp(yaw + (float) offsetX / scale * 0.008f, -1.2f, 1.2f);
            pitch = MathHelper.clamp(pitch - (float) offsetY / scale * 0.008f, -0.8f, 0.8f);
            return true;
        }
        return super.mouseDragged(click, offsetX, offsetY);
    }

    @Override
    public boolean mouseReleased(net.minecraft.client.gui.Click click) {
        draggingSetting = null;
        draggingView = false;
        return super.mouseReleased(click);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        int mx = (int) (mouseX / scale) - (int) x;
        int my = (int) (mouseY / scale) - (int) y;
        if (mx <= LEFT) {
            scroll = Math.max(0, scroll - (float) vertical * 24f);
            return true;
        }
        if (hover(mx, my, RIGHT, 82, VIEW_W, 170)) {
            zoom = MathHelper.clamp(zoom + (float) vertical * 0.1f, 0.5f, 2f);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontal, vertical);
    }

    @Override
    public void close() {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client != null) client.setScreen(parent);
    }

    @Override
    public void removed() {
        scene.close();
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    @Override
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
    }

    private static boolean hover(int mx, int my, float x, float y, float w, float h) {
        return mx >= x && mx <= x + w && my >= y && my <= y + h;
    }

    private static String id(String name) {
        if (name == null) return "";
        int i = name.lastIndexOf('.');
        return i >= 0 ? name.substring(i + 1) : name;
    }

    private static String label(Setting s) {
        String raw = id(s.getName());
        String spaced = raw.replace('_', ' ');
        return spaced.isEmpty() ? raw : Character.toUpperCase(spaced.charAt(0)) + spaced.substring(1);
    }
}
