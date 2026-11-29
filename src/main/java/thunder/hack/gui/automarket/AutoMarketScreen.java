package thunder.hack.gui.automarket;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.item.ItemStack;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;
import thunder.hack.core.manager.client.ModuleManager;
import thunder.hack.features.modules.misc.AutoMarket;
import thunder.hack.gui.font.FontRenderers;
import thunder.hack.market.setting.BooleanSetting;
import thunder.hack.market.setting.ModeSetting;
import thunder.hack.market.setting.PriceEntry;
import thunder.hack.market.setting.Setting;
import thunder.hack.market.setting.SliderSetting;
import thunder.hack.utility.render.Render2DEngine;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Panel AutoMarketu wzorowany na stronie z BK: nagłówek z wyszukiwarką i ikonami, trzy kolumny
 * (Market / Auto Actions / Settings). Wszystkie ustawienia czytamy wprost z modułu, więc panel
 * nie ma własnego stanu poza tym, co widać (zaznaczenie, wpisywany tekst, przeciąganie suwaków).
 */
public class AutoMarketScreen extends Screen {
    private static final Color ACCENT = new Color(155, 120, 255);
    private static final Color TEXT = new Color(235, 235, 240);
    private static final Color TEXT_DIM = new Color(140, 140, 152);
    private static final Color DIVIDER = new Color(32, 32, 38);

    /** The ClickGUI icon set, so the settings rows carry the same marks BK's do. */
    private static final java.util.Map<String, net.minecraft.util.Identifier> ICONS = new java.util.HashMap<>();

    private static void drawIcon(DrawContext context, String name, float x, float y, float size, Color color) {
        var id = ICONS.computeIfAbsent(name, n -> net.minecraft.util.Identifier.of("gombal", "textures/gui/icons/" + n + ".png"));
        Render2DEngine.renderTexture(context, id, x, y, size, size, 0, 0, 64, 64, 64, 64, color);
    }

    /**
     * The panel in design units, fitted to the screen in {@link #layout(int, int)} the way ClickGUI fits its own
     * window - the market is a page of the GUI, not a smaller window of its own.
     */
    private int W = 1040, H = 600;
    /** Height of the shell's header: the page body starts right under it. */
    private static final int HEADER = 56;
    /** The row with START / CFG / WEB / OFF, and where the three columns begin under it. */
    private static final int TOOLBAR_Y = 54;
    private static final int COL_TOP = 88;
    private static final int LEFT_W = 250, MID_W = 262;

    private static int contentX() {
        return (int) thunder.hack.gui.clickui.ClientShell.SIDEBAR_W + (int) thunder.hack.gui.clickui.ClientShell.PAD;
    }

    private int contentW() {
        return W - contentX() - (int) thunder.hack.gui.clickui.ClientShell.PAD;
    }

    private int rightX() {
        return contentX() + LEFT_W + MID_W + 1;
    }

    private int rightW() {
        return contentW() - LEFT_W - MID_W;
    }

    private final List<Row> settingsRows = new ArrayList<>();

    /** Per-mode-setting position of the segmented control's moving selection, eased every frame. */
    private final java.util.Map<String, Float> modeAnims = new java.util.HashMap<>();

    private String marketSearch = "";
    private boolean searchFocused;
    private PriceEntry selected;
    private PriceEntry draggingSlider;
    private SliderSetting draggingSetting;
    private float settingsScroll;

    /** Top-left of the panel in design units; the matrix does the centring, so these stay at 0. */
    private int px, py;

    /** Fit-to-window factor, so the panel is the same design at any window size and GUI scale. */
    private float scale = 1f;
    private float originX, originY;

    /**
     * Lays the panel out in design units: every draw below happens in the 860x480 design space and the matrix
     * maps it onto the window. Without this the panel was drawn 1:1 in GUI units, so on a large window its own
     * content was a small island in the middle of the screen and on a small one it ran off the edge.
     */
    private void layout(int sw, int sh) {
        // ClickGUI's geometry: min(sw - 24, 1040) by min(sh - 40, 600) at scale 1, so the market window is the
        // same size as the GUI that opens it.
        W = Math.max(420, Math.min(sw - 24, 1040));
        H = Math.max(300, Math.min(sh - 40, 600));
        scale = 1f;
        px = Math.round((sw - W) / 2f);
        py = Math.round((sh - H) / 2f);
        originX = 0f;
        originY = 0f;
    }

    private void layout() {
        var window = net.minecraft.client.MinecraftClient.getInstance().getWindow();
        layout(window.getScaledWidth(), window.getScaledHeight());
    }

    /** Screen pixel to design unit - the inverse of the render matrix. */
    private float designX(double screenX) {
        return (float) (screenX / scale - px);
    }

    private float designY(double screenY) {
        return (float) (screenY / scale - py);
    }

    public AutoMarketScreen() {
        super(Text.literal("AutoMarket"));
    }

    public static void open() {
        if (net.minecraft.client.MinecraftClient.getInstance() == null) return;
        net.minecraft.client.MinecraftClient.getInstance().setScreen(new AutoMarketScreen());
    }

    /** BK's quick add: the small table beside the container, not the whole market window. */
    public static void openQuickAdd(PriceEntry entry, ItemStack stack) {
        if (net.minecraft.client.MinecraftClient.getInstance() == null) return;
        QuickAddScreen.open(entry, stack);
    }

    private AutoMarket mod() {
        return ModuleManager.autoMarket;
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    /* ------------------------------------------------------------------ */
    /* Render                                                             */
    /* ------------------------------------------------------------------ */

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        AutoMarket mod = mod();
        if (mod == null) {
            close();
            return;
        }
        int sw = context.getScaledWindowWidth();
        int sh = context.getScaledWindowHeight();
        layout(sw, sh);

        // The world behind: one soft blur over the whole screen and a dim, so the panel has something to sit on.
        Render2DEngine.drawBackdropBlur(context, 0, 0, sw, sh, 0f, 14f);
        context.fill(0, 0, sw, sh, new Color(8, 8, 12, 110).getRGB());

        var matrices = context.getMatrices();
        matrices.pushMatrix();
        matrices.translate(px * scale, py * scale);
        matrices.scale(scale, scale);
        try {
            mouseX = Math.round(designX(mouseX));
            mouseY = Math.round(designY(mouseY));

            // The market is a page of the client now, not a window of its own: the shared sidebar and header draw
            // the frame, and only the three columns are this page's business.
            thunder.hack.gui.clickui.ClientShell.render(context, mouseX, mouseY, 0f, 0f, W, H,
                    "AutoMarket", "settings", "automarket", marketSearch, searchFocused);

            drawToolbar(context, mod, mouseX, mouseY);

            int bodyY = COL_TOP;
            int bodyH = H - COL_TOP - 16;
            context.fill(contentX() + LEFT_W, bodyY, contentX() + LEFT_W + 1, bodyY + bodyH, DIVIDER.getRGB());
            context.fill(contentX() + LEFT_W + MID_W, bodyY, contentX() + LEFT_W + MID_W + 1, bodyY + bodyH,
                    DIVIDER.getRGB());

            drawMarketColumn(context, mod, contentX(), bodyY, LEFT_W, bodyH, mouseX, mouseY);
            drawActionsColumn(context, mod, contentX() + LEFT_W, bodyY, MID_W, bodyH, mouseX, mouseY);
            drawSettingsColumn(context, mod, rightX(), bodyY, rightW(), bodyH, mouseX, mouseY);
        } finally {
            matrices.popMatrix();
        }
    }

    private void drawToolbar(DrawContext context, AutoMarket mod, int mouseX, int mouseY) {
        // The title and the search field belong to the shell header now, so what is left of the old header is
        // the row of controls, sitting at the top of the page body, right-aligned exactly where it was.
        int bx = contentX() + contentW() - 3 * 34 - 54 - 12;
        startButton(context, mod, bx, TOOLBAR_Y, mouseX, mouseY);
        iconButton(context, mod, bx + 60, TOOLBAR_Y, mouseX, mouseY, "CFG", false);
        iconButton(context, mod, bx + 94, TOOLBAR_Y, mouseX, mouseY, "WEB", false);
        iconButton(context, mod, bx + 128, TOOLBAR_Y, mouseX, mouseY, "OFF", mod.isEnabled());
    }

    private void startButton(DrawContext context, AutoMarket mod, int x, int y, int mouseX, int mouseY) {
        boolean active = mod.autoMarketController.isActive();
        boolean hover = hover(mouseX, mouseY, x, y, 54, 24);
        Render2DEngine.drawLiquidGlass(context, x, y, 54, 24, 8f, hover || active ? 0.95f : 0.6f);
        if (active) context.fill(x + 1, y + 1, x + 53, y + 23, new Color(155, 120, 255, 60).getRGB());
        FontRenderers.sf_medium_mini.drawCenteredString(context, active ? "STOP" : "START", x + 27, y + 8,
                active ? Color.WHITE : TEXT_DIM);
    }

    private void iconButton(DrawContext context, AutoMarket mod, int x, int y, int mouseX, int mouseY,
                            String label, boolean active) {
        boolean hover = hover(mouseX, mouseY, x, y, 28, 24);
        Render2DEngine.drawLiquidGlass(context, x, y, 28, 24, 12f, hover || active ? 0.95f : 0.6f);
        if (active) context.fill(x + 1, y + 1, x + 27, y + 23, new Color(155, 120, 255, 60).getRGB());
        FontRenderers.sf_medium_mini.drawCenteredString(context, label, x + 14, y + 8,
                active ? Color.WHITE : TEXT_DIM);
    }

    private void drawMarketColumn(DrawContext context, AutoMarket mod, int x, int y, int w, int h,
                                  int mouseX, int mouseY) {
        List<PriceEntry> all = mod.itemRegistry.getValue();
        FontRenderers.sf_medium.drawString(context, "Market (" + all.size() + ")", x + 16, y + 12, TEXT);

        int listTop = y + 36;
        int listBottom = y + h - 10;
        Render2DEngine.addWindow(context, new Render2DEngine.Rectangle(x, listTop, x + w, listBottom));
        if (all.isEmpty()) {
            FontRenderers.sf_medium_mini.drawCenteredString(context, "No items configured",
                    x + w / 2f, y + (h / 2f) - 12, TEXT_DIM);
            FontRenderers.sf_medium_mini.drawCenteredString(context, "Add them from a market screen",
                    x + w / 2f, y + (h / 2f) + 1, TEXT_DIM);
        } else {
            int ry = listTop;
            for (PriceEntry entry : all) {
                if (!matchesSearch(entry)) continue;
                boolean hover = hover(mouseX, mouseY, x + 8, ry, w - 16, 34);
                boolean sel = entry == selected;
                Render2DEngine.drawLiquidGlass(context, x + 8, ry, w - 16, 30, 10f, sel || hover ? 0.9f : 0.45f);
                if (sel) context.fill(x + 9, ry + 1, x + w - 9, ry + 29, new Color(155, 120, 255, 55).getRGB());

                ItemStack icon = entry.getCachedIconStack();
                if (icon != null && !icon.isEmpty()) {
                    context.drawItem(icon, x + 12, ry + 7);
                }
                String name = entry.getName() == null || entry.getName().isEmpty()
                        ? (entry.getMaterial() == null ? "?" : entry.getMaterial()) : entry.getName();
                FontRenderers.sf_medium_mini.drawString(context, trim(name, 120), x + 34, ry + 6, TEXT);
                String sub = String.format(Locale.US, "%.0f$ · %s", entry.getMaxPrice(),
                        entry.isBuyEnabled() ? "buy" : "watch");
                FontRenderers.sf_medium_mini.drawString(context, sub, x + 34, ry + 17, TEXT_DIM);
                ry += 34;
            }
        }
        Render2DEngine.popWindow();
    }

    private void drawActionsColumn(DrawContext context, AutoMarket mod, int x, int y, int w, int h,
                                   int mouseX, int mouseY) {
        FontRenderers.sf_medium.drawString(context, "Auto Actions", x + 16, y + 12, TEXT);
        if (selected == null) {
            FontRenderers.sf_medium_mini.drawCenteredString(context, "Select an item",
                    x + w / 2f, y + (h / 2f) - 6, TEXT_DIM);
            return;
        }

        int ry = y + 40;
        String name = selected.getName() == null ? selected.getMaterial() : selected.getName();
        FontRenderers.sf_medium_mini.drawString(context, trim(name, 200), x + 16, ry, TEXT);
        ry += 22;

        ry = toggleRow(context, x + 12, ry, w - 24, "Buy", selected.isBuyEnabled(), mouseX, mouseY);
        ry = toggleRow(context, x + 12, ry, w - 24, "Sell", selected.isSellEnabled(), mouseX, mouseY);

        ry += 6;
        FontRenderers.sf_medium_mini.drawString(context, "Max price", x + 16, ry, TEXT_DIM);
        FontRenderers.sf_medium_mini.drawString(context, String.format(Locale.US, "%.0f$", selected.getMaxPrice()),
                x + w - 16 - FontRenderers.sf_medium_mini.getStringWidth(
                        String.format(Locale.US, "%.0f$", selected.getMaxPrice())), ry, TEXT);
        ry += 14;
        sliderBar(context, x + 16, ry, w - 32, priceRatio(selected), mouseX, mouseY);
        ry += 20;

        FontRenderers.sf_medium_mini.drawString(context, "Sell price", x + 16, ry, TEXT_DIM);
        FontRenderers.sf_medium_mini.drawString(context, String.format(Locale.US, "%.0f$", selected.getSellPrice()),
                x + w - 16 - FontRenderers.sf_medium_mini.getStringWidth(
                        String.format(Locale.US, "%.0f$", selected.getSellPrice())), ry, TEXT);
        ry += 14;
        context.fill(x + 16, ry + 4, x + w - 16, ry + 6, DIVIDER.getRGB());
        float sellRatio = (float) Math.min(1.0, selected.getSellPrice() / Math.max(1.0, selected.getMaxPrice() * 2));
        context.fill(x + 16, ry + 4, x + 16 + (int) ((w - 32) * sellRatio), ry + 6, ACCENT.getRGB());
        ry += 24;

        FontRenderers.sf_medium_mini.drawString(context, "Required count: " + selected.getRequiredCount(),
                x + 16, ry, TEXT);
        ry += 18;
        FontRenderers.sf_medium_mini.drawString(context, "Sell count: " + selected.getSellCount(), x + 16, ry, TEXT);
    }

    private void drawSettingsColumn(DrawContext context, AutoMarket mod, int x, int y, int w, int h,
                                    int mouseX, int mouseY) {
        drawIcon(context, "settings", x + 16, y + 9, 10, TEXT);
        FontRenderers.sf_medium.drawString(context, "Settings", x + 31, y + 12, TEXT);

        List<Setting> settings = new ArrayList<>();
        settings.add(mod.aggressiveMode);
        settings.add(mod.rapyMode);
        settings.add(mod.minestarMode);
        settings.add(mod.autoReconnect);
        settings.add(mod.autoJump);
        settings.add(mod.autoRepair);
        settings.add(mod.unitModeGlobal);
        settings.add(mod.refreshRate);
        settings.add(mod.confirmDelay);
        settings.add(mod.restartDelay);
        settings.add(mod.sellInterval);
        settings.add(mod.sellTax);
        settings.add(mod.reconnectDelay);
        settings.add(mod.highlightMode);
        settings.add(mod.showHistory);

        int top = y + 36;
        int bottom = y + h - 10;
        int rowH = 30;
        int total = settings.size() * rowH;
        float maxScroll = Math.max(0, total - (bottom - top));
        settingsScroll = Math.max(0, Math.min(settingsScroll, maxScroll));

        Render2DEngine.addWindow(context, new Render2DEngine.Rectangle(x, top, x + w, bottom));
        int ry = top - (int) settingsScroll;
        for (Setting setting : settings) {
            if (ry + rowH >= top && ry <= bottom) {
                drawSettingRow(context, setting, x + 8, ry, w - 24, mouseX, mouseY);
            }
            ry += rowH;
        }
        Render2DEngine.popWindow();
    }

    private void drawSettingRow(DrawContext context, Setting setting, int x, int y, int w,
                                int mouseX, int mouseY) {
        String label = label(setting);
        if (setting instanceof BooleanSetting bs) {
            // BK's row: a quiet gear, the label, and a rounded square on the right that ticks when it is on.
            drawIcon(context, "settings", x + 6, y + 7, 9, TEXT_DIM);
            FontRenderers.sf_medium_mini.drawString(context, label, x + 21, y + 9, TEXT);
            drawSwitch(context, x + w - 20, y + 6, bs.isEnabled());
        } else if (setting instanceof SliderSetting ss) {
            drawIcon(context, "settings", x + 6, y + 3, 9, TEXT_DIM);
            FontRenderers.sf_medium_mini.drawString(context, label, x + 21, y + 3, TEXT_DIM);
            String value = formatSlider(ss);
            FontRenderers.sf_medium_mini.drawString(context, value, x + w - 6
                    - FontRenderers.sf_medium_mini.getStringWidth(value), y + 3, TEXT);
            sliderBar(context, x + 22, y + 20, w - 30, sliderRatio(ss), mouseX, mouseY);
        } else if (setting instanceof ModeSetting ms) {
            FontRenderers.sf_medium_mini.drawString(context, label, x + 6, y + 2, TEXT);
            for (ModeSetting.Value value : ms.getValues())
                if (ms.is(value))
                    FontRenderers.sf_medium_mini.drawString(context, value.getName(),
                            x + w - 6 - FontRenderers.sf_medium_mini.getStringWidth(value.getName()), y + 2, TEXT);

            // a segmented control, like BK's: one inset rail, the active half lifted out of it
            float boxX = x + 6, boxW = w - 12, boxY = y + 14, boxH = 14;
            Render2DEngine.drawLiquidGlass(context, boxX, boxY, boxW, boxH, 7f, 0.6f);
            Render2DEngine.drawGlassRim(context, boxX, boxY, boxW, boxH, 7f, 1f, 0.28f);
            int n = Math.max(1, ms.getValues().size());
            float segW = boxW / n;

            // The selection slides to the clicked half instead of teleporting - the same eased pill the
            // wallpaper gallery's category row uses, so the two read as one control across the client.
            int target = 0;
            for (int i = 0; i < n; i++) if (ms.is(ms.getValues().get(i))) target = i;
            float anim = modeAnims.getOrDefault(label, (float) target);
            anim = thunder.hack.utility.render.animation.AnimationUtility.fast(anim, target, 14f);
            modeAnims.put(label, anim);

            float indX = boxX + anim * segW;
            Render2DEngine.drawRound(context, indX + 1.5f, boxY + 1.5f, segW - 3f, boxH - 3f, 6f,
                    new Color(44, 45, 56, 245));
            Render2DEngine.drawGlassRim(context, indX + 1.5f, boxY + 1.5f, segW - 3f, boxH - 3f, 6f, 1f, 0.5f);

            for (int i = 0; i < n; i++) {
                ModeSetting.Value value = ms.getValues().get(i);
                boolean active = ms.is(value);
                float segX = boxX + i * segW;
                String text = value.getName();
                FontRenderers.sf_medium_mini.drawString(context, text,
                        segX + (segW - FontRenderers.sf_medium_mini.getStringWidth(text)) / 2f, boxY + 4f,
                        active ? Color.WHITE : TEXT_DIM);
            }
        } else {
            drawIcon(context, "settings", x + 6, y + 7, 9, TEXT_DIM);
            FontRenderers.sf_medium_mini.drawString(context, label, x + 21, y + 9, TEXT);
        }
    }

    /** BK's switch is a rounded square with a tick, not a sliding pill. */
    private void drawSwitch(DrawContext context, int x, int y, boolean on) {
        Render2DEngine.drawLiquidGlass(context, x, y, 14, 14, 4.5f, 0.55f);
        Render2DEngine.drawGlassRim(context, x, y, 14, 14, 4.5f, 1f, on ? 0.65f : 0.32f);
        if (on) Render2DEngine.drawRound(context, x + 4f, y + 4f, 6f, 6f, 2f, Color.WHITE);
    }

    /** BK's slider: a hairline rail, a lit portion, and a pill knob sitting on it. */
    private void sliderBar(DrawContext context, int x, int y, int w, float ratio, int mouseX, int mouseY) {
        float r = Math.max(0f, Math.min(1f, ratio));
        Render2DEngine.drawRound(context, x, y, w, 3f, 1.5f, new Color(255, 255, 255, 26));
        float fill = Math.max(3f, w * r);
        Render2DEngine.drawRound(context, x, y, fill, 3f, 1.5f, new Color(228, 228, 236, 235));
        float knobW = 18f;
        float knobX = Math.max(x - knobW / 2f + 1.5f, Math.min(x + fill - knobW / 2f, x + w - knobW + 1.5f));
        Render2DEngine.drawRound(context, knobX, y - 2f, knobW, 7f, 3.5f, Color.WHITE);
    }

    private int toggleRow(DrawContext context, int x, int y, int w, String label, boolean on,
                          int mouseX, int mouseY) {
        Render2DEngine.drawLiquidGlass(context, x, y, w, 24, 5f, hover(mouseX, mouseY, x, y, w, 24) ? 0.8f : 0.45f);
        FontRenderers.sf_medium_mini.drawString(context, label, x + 8, y + 8, TEXT);
        drawSwitch(context, x + w - 32, y + 6, on);
        return y + 28;
    }

    /* ------------------------------------------------------------------ */
    /* Input                                                              */
    /* ------------------------------------------------------------------ */

    @Override
    public boolean mouseClicked(net.minecraft.client.gui.Click click, boolean doubled) {
        layout();
        int mouseX = Math.round(designX(click.x()));
        int mouseY = Math.round(designY(click.y()));
        int button = click.button();
        AutoMarket mod = mod();
        if (mod == null) return super.mouseClicked(click, doubled);

        // The shell controls are hit-tested first: this is a page of the client, so the sidebar navigates here too.
        float[] field = thunder.hack.gui.clickui.ClientShell.searchRect(0f, W);
        if (hover(mouseX, mouseY, field[0], field[1], field[2], field[3])) {
            searchFocused = true;
            return true;
        }
        searchFocused = false;
        String shellAction = thunder.hack.gui.clickui.ClientShell.actionAt(mouseX, mouseY, 0f, 0f, W, H);
        if (shellAction != null) {
            if (shellAction.equals("focus-search")) searchFocused = true;
            else if (thunder.hack.gui.clickui.ClientShell.navigate(this, shellAction)) return true;
        }

        int bx = contentX() + contentW() - 3 * 34 - 54 - 12;
        if (hover(mouseX, mouseY, bx, TOOLBAR_Y, 54, 24)) {
            if (mod.autoMarketController.isActive()) mod.autoMarketController.cancel();
            else {
                // Scanning is the module's work, so starting with the module switched off would just sit there.
                if (!mod.isEnabled()) mod.toggle();
                mod.autoMarketController.start();
            }
            return true;
        }
        if (hover(mouseX, mouseY, bx + 128, TOOLBAR_Y, 28, 24)) {
            mod.toggle();
            close();
            return true;
        }

        int bodyY = COL_TOP;
        int leftW = LEFT_W, midW = MID_W;
        int rightX = rightX();
        int bodyH = H - COL_TOP - 16;

        // Market: wybór / usunięcie wpisu (prawy przycisk).
        if (mouseX >= contentX() + 8 && mouseX <= contentX() + leftW - 8 && mouseY >= bodyY + 36) {
            int ry = bodyY + 36;
            for (PriceEntry entry : mod.itemRegistry.getValue()) {
                if (!matchesSearch(entry)) continue;
                if (hover(mouseX, mouseY, contentX() + 8, ry, leftW - 16, 30)) {
                    if (button == 1) {
                        mod.itemRegistry.getValue().remove(entry);
                        mod.itemRegistry.notifyChanged();
                        if (selected == entry) selected = null;
                    } else {
                        selected = entry;
                    }
                    return true;
                }
                ry += 34;
            }
        }

        // Settings: przełączniki, segmenty, suwaki.
        if (mouseX >= rightX) {
            int top = bodyY + 36;
            int bottom = bodyY + bodyH - 10;
            List<Setting> settings = new ArrayList<>();
            settings.add(mod.aggressiveMode);
            settings.add(mod.rapyMode);
            settings.add(mod.minestarMode);
            settings.add(mod.autoReconnect);
            settings.add(mod.autoJump);
            settings.add(mod.autoRepair);
            settings.add(mod.unitModeGlobal);
            settings.add(mod.refreshRate);
            settings.add(mod.confirmDelay);
            settings.add(mod.restartDelay);
            settings.add(mod.sellInterval);
            settings.add(mod.sellTax);
            settings.add(mod.reconnectDelay);
            settings.add(mod.highlightMode);
            settings.add(mod.showHistory);

            int rowH = 30;
            int ry = top - (int) settingsScroll;
            int w = rightW() - 24;
            for (Setting setting : settings) {
                if (ry + rowH >= top && ry <= bottom) {
                    if (setting instanceof BooleanSetting bs && hover(mouseX, mouseY, rightX + 8, ry, w, 24)) {
                        bs.setEnabled(!bs.isEnabled());
                        return true;
                    }
                    if (setting instanceof ModeSetting ms) {
                        int boxX = rightX + 8 + 6, boxW = (rightW() - 24) - 12;
                        int n = Math.max(1, ms.getValues().size()), segW = boxW / n;
                        for (int i = 0; i < n; i++) {
                            ModeSetting.Value value = ms.getValues().get(i);
                            int x = boxX + i * segW;
                            int bw = segW;
                            if (hover(mouseX, mouseY, x, ry + 14, bw, 14)) {
                                ms.setValue(value);
                                return true;
                            }
                            x += bw + 4;
                        }
                    }
                    if (setting instanceof SliderSetting ss && hover(mouseX, mouseY, rightX + 8, ry, w, 30)) {
                        draggingSetting = ss;
                        applySlider(ss, mouseX, rightX + 30, w - 30);
                        return true;
                    }
                }
                ry += rowH;
            }
        }

        // Auto Actions: toggle kupna/sprzedaży i suwak ceny.
        if (selected != null && mouseX >= contentX() + leftW && mouseX < rightX) {
            int x = contentX() + leftW;
            int ry = bodyY + 62;
            if (hover(mouseX, mouseY, x + 12, ry, midW - 24, 24)) {
                selected.setBuyEnabled(!selected.isBuyEnabled());
                mod.itemRegistry.notifyChanged();
                return true;
            }
            if (hover(mouseX, mouseY, x + 12, ry + 28, midW - 24, 24)) {
                selected.setSellEnabled(!selected.isSellEnabled());
                mod.itemRegistry.notifyChanged();
                return true;
            }
            if (hover(mouseX, mouseY, x + 16, ry + 66, midW - 32, 10)) {
                double max = 100_000_000;
                selected.setMaxPrice(Math.round((mouseX - (x + 16)) / (double) (midW - 32) * max));
                mod.itemRegistry.notifyChanged();
                return true;
            }
        }

        return super.mouseClicked(click, doubled);
    }

    private void applySlider(SliderSetting ss, int mouseX, int barX, int barW) {
        float ratio = Math.max(0, Math.min(1, (mouseX - barX) / (float) barW));
        float value = ss.getMin() + (ss.getMax() - ss.getMin()) * ratio;
        float step = Math.max(0.0001f, ss.getStep());
        value = Math.round(value / step) * step;
        ss.setCurrentValueAndSave(value);
    }

    @Override
    public boolean mouseReleased(net.minecraft.client.gui.Click click) {
        draggingSetting = null;
        draggingSlider = null;
        return super.mouseReleased(click);
    }

    @Override
    public boolean mouseDragged(net.minecraft.client.gui.Click click, double offsetX, double offsetY) {
        if (draggingSetting != null) {
            layout();
            int rightX = rightX();
            int w = rightW() - 24;
            applySlider(draggingSetting, Math.round(designX(click.x())), rightX + 30, w - 30);
            return true;
        }
        return super.mouseDragged(click, offsetX, offsetY);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        layout();
        int rightX = rightX();
        if (designX(mouseX) >= rightX) {
            settingsScroll = Math.max(0, settingsScroll - (float) vertical * 24f);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontal, vertical);
    }

    @Override
    public boolean charTyped(net.minecraft.client.input.CharInput input) {
        if (searchFocused) {
            char chr = (char) input.codepoint();
            if (chr >= 32 && chr != 127) marketSearch += chr;
            return true;
        }
        return super.charTyped(input);
    }

    @Override
    public void close() {
        // back to the GUI at rest: it must not replay its arrival animation behind this page
        thunder.hack.gui.clickui.ClickGUI.resumeInstant();
        super.close();
    }

    @Override
    public boolean keyPressed(net.minecraft.client.input.KeyInput input) {
        int keyCode = input.key();
        if (searchFocused) {
            if (keyCode == GLFW.GLFW_KEY_BACKSPACE && !marketSearch.isEmpty()) {
                marketSearch = marketSearch.substring(0, marketSearch.length() - 1);
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                searchFocused = false;
                return true;
            }
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            close();
            return true;
        }
        return super.keyPressed(input);
    }

    /* ------------------------------------------------------------------ */
    /* Helpers                                                            */
    /* ------------------------------------------------------------------ */

    private boolean matchesSearch(PriceEntry entry) {
        if (marketSearch == null || marketSearch.isEmpty()) return true;
        String q = marketSearch.toLowerCase(Locale.ROOT);
        String name = entry.getName() == null ? "" : entry.getName().toLowerCase(Locale.ROOT);
        String material = entry.getMaterial() == null ? "" : entry.getMaterial().toLowerCase(Locale.ROOT);
        return name.contains(q) || material.contains(q);
    }

    private static boolean hover(int mx, int my, float x, float y, float w, float h) {
        return mx >= x && mx <= x + w && my >= y && my <= y + h;
    }

    private static String trim(String text, int width) {
        if (text == null) return "";
        if (FontRenderers.sf_medium_mini.getStringWidth(text) <= width) return text;
        StringBuilder sb = new StringBuilder();
        for (char c : text.toCharArray()) {
            if (FontRenderers.sf_medium_mini.getStringWidth(sb.toString() + c) > width - 8) break;
            sb.append(c);
        }
        return sb + "…";
    }

    private static String label(Setting setting) {
        String raw = setting.getName();
        if (raw == null) return "";
        String last = raw.substring(raw.lastIndexOf('.') + 1);
        switch (last) {
            case "aggressive_mode" -> {
                return "Anarchia";
            }
            case "rapy_mode" -> {
                return "Rapy";
            }
            case "minestar_mode" -> {
                return "MineStar";
            }
            case "auto_reconnect" -> {
                return "Auto Reconnect";
            }
            case "auto_jump" -> {
                return "Auto Jump";
            }
            case "auto_repair" -> {
                return "Auto Repair";
            }
            case "unit_mode_global" -> {
                return "Price Mode";
            }
            case "refresh_rate" -> {
                return "Refresh Rate";
            }
            case "confirm_delay" -> {
                return "Confirm Delay";
            }
            case "restart_delay" -> {
                return "Restart Delay";
            }
            case "sell_interval" -> {
                return "Sell Interval";
            }
            case "sell_tax" -> {
                return "Sell Tax";
            }
            case "reconnect_delay" -> {
                return "Reconnect Delay";
            }
            case "highlight_mode" -> {
                return "Highlight";
            }
            case "show_history" -> {
                return "Show History";
            }
            default -> {
            }
        }
        String spaced = last.replace('_', ' ');
        return spaced.isEmpty() ? raw : Character.toUpperCase(spaced.charAt(0)) + spaced.substring(1);
    }

    private static String formatSlider(SliderSetting ss) {
        float v = ss.getCurrentValue();
        String suffix = ss.getSuffix() == null ? "" : ss.getSuffix();
        if (suffix.isEmpty()) suffix = ss.getName() != null && ss.getName().endsWith("sell_tax") ? "%" : "ms";
        if (Math.abs(v - Math.round(v)) < 0.0001f) return (int) Math.round(v) + suffix;
        return String.format(Locale.US, "%.1f", v) + suffix;
    }

    private static float sliderRatio(SliderSetting ss) {
        float range = ss.getMax() - ss.getMin();
        return range <= 0 ? 0 : (ss.getCurrentValue() - ss.getMin()) / range;
    }

    private static float priceRatio(PriceEntry entry) {
        return (float) Math.min(1.0, entry.getMaxPrice() / 100_000_000d);
    }

    private record Row(Setting setting, int x, int y, int width) {
    }
}
