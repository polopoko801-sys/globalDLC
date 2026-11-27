package thunder.hack.gui.clickui;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.CustomModelDataComponent;
import net.minecraft.component.type.DyedColorComponent;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;
import thunder.hack.bk.systems.modules.modules.bkmods.AutoMarket;
import thunder.hack.bk.systems.modules.modules.bkmods.automarket.AutoSellController;
import thunder.hack.bk.systems.modules.modules.bkmods.automarket.MarketSearch;
import thunder.hack.bk.systems.setting.settings.SliderSetting;
import thunder.hack.bk.systems.setting.settings.StringSetting;
import thunder.hack.bk.systems.setting.settings.rynek.PriceEntry;
import thunder.hack.bk.utility.inventory.ItemStackExtractor;
import thunder.hack.features.modules.client.HudEditor;
import thunder.hack.features.modules.misc.automarket.AutoMarketModule;
import thunder.hack.gui.font.BkFonts;
import thunder.hack.gui.font.FontRenderer;
import thunder.hack.utility.render.BkLiquidGlass;
import thunder.hack.utility.render.Render2DEngine;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

import static thunder.hack.bk.systems.localization.Localizator.translate;

/**
 * BKClient's Auto-Market tab ({@code ui/menu/clickgui/content/AutoMarketContent}, MIT, bkubiakdev), drawn with this
 * client's renderer: the same three glass panels - Market (search, the item list with its toggle / edit / remove and
 * the price / limit / enchant details of the selected item), Auto Actions or Edit Item, and Settings (server modes,
 * price mode, BK's sliders and command fields) - with BK's sizes, fonts and colours, bound to the real Auto-Market.
 */
final class BkMarketPage {
    private static final MinecraftClient mc = MinecraftClient.getInstance();

    private static final float PANEL_RADIUS = 8f, PANEL_GAP = 8f, PAD = 8f;
    private static final float TOGGLE_WIDTH = 26f;
    private static final Color GREEN = new Color(76, 217, 100);
    private static final Color BG = new Color(12, 12, 12);

    private static final String[] ALL_ENCHANTS = {
            "protection", "fire_protection", "feather_falling", "blast_protection", "projectile_protection",
            "respiration", "aqua_affinity", "thorns", "depth_strider", "frost_walker", "binding_curse",
            "sharpness", "smite", "bane_of_arthropods", "knockback", "fire_aspect", "looting",
            "sweeping", "efficiency", "silk_touch", "unbreaking", "fortune", "power", "punch",
            "flame", "infinity", "luck_of_the_sea", "lure", "loyalty", "impaling", "riptide",
            "channeling", "multishot", "piercing", "quick_charge", "mending", "vanishing_curse",
            "density", "breach", "wind_burst"
    };

    /* ------------------------------------------------------------------ */
    /* Widgets                                                             */
    /* ------------------------------------------------------------------ */

    /** BK's TextField, as much as the page needs: focus, typing, backspace, paste, a preview when empty. */
    private static final class Field {
        String text = "";
        boolean focused;
        float x, y, w, h;
        String preview = "Enter text";

        boolean hit(double mx, double my) {
            return w > 0 && mx >= x && mx <= x + w && my >= y && my <= y + h;
        }
    }

    /** BK's CsSlider row: label on the left, value on the right, a thin track underneath. */
    private static final float SLIDER_H = 24f;

    private static final class Slider {
        final String label;
        final double min, max;
        final java.util.function.DoubleFunction<String> format;
        SliderSetting setting;
        float x, y, w;
        boolean dragging;
        /** The drawn fill, easing toward the value (-1 until the first frame). */
        float anim = -1f;

        Slider(String label, double min, double max, java.util.function.DoubleFunction<String> format) {
            this.label = label;
            this.min = min;
            this.max = max;
            this.format = format;
        }
    }

    private record Hit(float x, float y, float w, float h, Runnable action) {
        boolean contains(double mx, double my) {
            return w > 0 && h > 0 && mx >= x && mx <= x + w && my >= y && my <= y + h;
        }
    }

    private final Field marketSearch = new Field(), enchantSearch = new Field(), bannedSearch = new Field();
    private final Field nameField = new Field(), materialField = new Field(), loreField = new Field(), bannedLoreField = new Field();
    private final Field maxBuyField = new Field(), minBuyField = new Field(), sellPriceField = new Field(), minSellField = new Field();
    /** Pets / costumes: skip offers with fewer days left than this (empty or 0 = no minimum). */
    private final Field minDaysField = new Field();
    private final Field marketCommandField = new Field(), customTitleField = new Field(), sellCommandField = new Field();
    private final Field loreRegexField = new Field(), sellerRegexField = new Field(), confirmItemField = new Field();
    private final Field sortingKeywordField = new Field(), passwordField = new Field(), loginCommandField = new Field();
    private final List<Field> editorFields = List.of(nameField, materialField, loreField, bannedLoreField, maxBuyField, minBuyField, sellPriceField, minSellField, minDaysField);
    private final List<Field> settingFields = List.of(marketCommandField, customTitleField, sellCommandField, loreRegexField,
            sellerRegexField, confirmItemField, sortingKeywordField, passwordField, loginCommandField);

    private final Slider refreshSlider = new Slider("Refresh Rate", 10, 1000, v -> Math.round(v) + "ms");
    private final Slider confirmSlider = new Slider("Confirm Delay", 0, 1000, v -> Math.round(v) + "ms");
    private final Slider restartSlider = new Slider("Restart Delay", 0, 5000, v -> Math.round(v) + "ms");
    private final Slider sellIntervalSlider = new Slider("Sell Interval", 0.1, 5, v -> String.format(Locale.ROOT, "%.1fs", v));
    private final Slider sellTaxSlider = new Slider("Sell Tax", 0, 25, v -> String.format(Locale.ROOT, "%.1f%%", v));
    private final Slider reconnectSlider = new Slider("Reconnect Delay", 0, 30, v -> Math.round(v) + "s");
    private final Slider confirmSlotSlider = new Slider("Confirm Slot", 0, 53, v -> String.valueOf(Math.round(v)));
    private final Slider sortingSlotSlider = new Slider("Sorting Slot", 0, 53, v -> String.valueOf(Math.round(v)));
    private final Slider refreshSlotSlider = new Slider("Refresh Slot", 0, 53, v -> String.valueOf(Math.round(v)));
    private final Slider nextPageSlider = new Slider("Next Page Slot", 0, 53, v -> String.valueOf(Math.round(v)));
    private final Slider minestarNextSlider = new Slider("MineStar Next", 0, 53, v -> String.valueOf(Math.round(v)));
    private final Slider minestarPrevSlider = new Slider("MineStar Prev", 0, 53, v -> String.valueOf(Math.round(v)));
    private final List<Slider> sliders = List.of(refreshSlider, confirmSlider, restartSlider, sellIntervalSlider, sellTaxSlider,
            reconnectSlider, confirmSlotSlider, sortingSlotSlider, refreshSlotSlider, nextPageSlider, minestarNextSlider, minestarPrevSlider);

    private final List<Hit> hits = new ArrayList<>();
    private PriceEntry selected, syncedEntry;
    private String syncedName = "", syncedLore = "";
    private boolean editMode, settingsSynced;
    private float marketScroll, enchantScroll, bannedScroll, editScroll, settingsScroll;
    private float marketBox[] = new float[4], enchantBox[] = new float[4], bannedBox[] = new float[4], editBox[] = new float[4], settingsBox[] = new float[4];
    private double mouseX, mouseY;

    private static AutoMarket module() {
        return AutoMarketModule.market();
    }

    /* ------------------------------------------------------------------ */
    /* Colours and text                                                    */
    /* ------------------------------------------------------------------ */

    private static Color ink(float a) {
        return new Color(255, 255, 255, Math.round(255 * Math.max(0, Math.min(1, a))));
    }

    private static Color accent(float a) {
        Color c = HudEditor.getColor(0);
        return new Color(c.getRed(), c.getGreen(), c.getBlue(), Math.round(255 * Math.max(0, Math.min(1, a))));
    }

    private static Color bg(float a255) {
        return new Color(BG.getRed(), BG.getGreen(), BG.getBlue(), Math.round(Math.max(0, Math.min(255, a255))));
    }

    private static void text(DrawContext c, FontRenderer f, String s, float x, float y, Color color) {
        f.drawString(c, s, x, y, color.getRGB());
    }

    private static void textRight(DrawContext c, FontRenderer f, String s, float right, float y, Color color) {
        f.drawString(c, s, right - f.getStringWidth(s), y, color.getRGB());
    }

    private static float fh(FontRenderer f) {
        return f.getFontHeight("Ag");
    }

    /** The y to draw at so the text sits optically centred on midY (see FontRenderer.getCapCenter). */
    private static float mid(FontRenderer f, float midY) {
        return midY - f.getCapCenter();
    }

    private static String trim(String value, FontRenderer font, float maxW) {
        if (value == null) return "";
        String clean = ItemStackExtractor.toReadablePlain(value);
        if (font.getStringWidth(clean) <= maxW) return clean;
        while (clean.length() > 1 && font.getStringWidth(clean + "...") > maxW) clean = clean.substring(0, clean.length() - 1);
        return clean + "...";
    }

    private void hit(float x, float y, float w, float h, Runnable action) {
        hits.add(new Hit(x, y, w, h, action));
    }

    private boolean hover(float x, float y, float w, float h) {
        return mouseX >= x && mouseX <= x + w && mouseY >= y && mouseY <= y + h;
    }

    /* ------------------------------------------------------------------ */
    /* Frame                                                               */
    /* ------------------------------------------------------------------ */

    void render(DrawContext context, int mx, int my, float x, float y, float w, float h) {
        mouseX = mx;
        mouseY = my;
        hits.clear();
        AutoMarket module = module();
        dragSliders(module);
        ensureSelected(module);

        float panelW = (w - PANEL_GAP * 4f) / 3f;
        float panelH = h - PANEL_GAP * 2f;
        float py = y + PANEL_GAP;
        float p0 = x + PANEL_GAP, p1 = p0 + panelW + PANEL_GAP, p2 = p1 + panelW + PANEL_GAP;

        // BK drawClientRect: liquid glass under the theme background at half strength
        // (Edit GUI's Matt style: solid panels instead, no glass)
        if (ClickGUI.matt()) {
            ClickGUI.mattInnerPanel(context, p0, py, panelW, panelH, PANEL_RADIUS);
            ClickGUI.mattInnerPanel(context, p1, py, panelW, panelH, PANEL_RADIUS);
            ClickGUI.mattInnerPanel(context, p2, py, panelW, panelH, PANEL_RADIUS);
        } else {
            if (!BkLiquidGlass.guiPanel(context, p0, py, panelW, panelH, PANEL_RADIUS, 1f, -1)) BkLiquidGlass.panel(context, p0, py, panelW, panelH, PANEL_RADIUS, 1f);
            if (!BkLiquidGlass.guiPanel(context, p1, py, panelW, panelH, PANEL_RADIUS, 1f, -1)) BkLiquidGlass.panel(context, p1, py, panelW, panelH, PANEL_RADIUS, 1f);
            if (!BkLiquidGlass.guiPanel(context, p2, py, panelW, panelH, PANEL_RADIUS, 1f, -1)) BkLiquidGlass.panel(context, p2, py, panelW, panelH, PANEL_RADIUS, 1f);
        }

        renderMarket(context, module, p0, py, panelW, panelH);
        renderAutoActions(context, module, p1, py, panelW, panelH);
        renderSettings(context, module, p2, py, panelW, panelH);
    }

    private float header(DrawContext c, float x, float y, String glyph, String title, boolean on) {
        float hy = y + PAD;
        FontRenderer font = BkFonts.SEMIBOLD.get(9f);
        float lineH = Math.max(11f, fh(font));
        // BK's header icon: an accent dot (status for the market panel)
        Render2DEngine.drawRound(c, x + PAD + 2.5f, hy + (lineH - 6f) / 2f, 6f, 6f, 3f, on ? GREEN : accent(1f));
        text(c, font, translate(title), x + PAD + 14f, mid(font, hy + lineH / 2f), ink(1f));
        return hy + lineH + 6f;
    }

    private void divider(DrawContext c, float x, float y, float w) {
        Render2DEngine.drawRect(c, x, y, w, 1f, ink(0.08f));
    }

    /* ------------------------------------------------------------------ */
    /* Market panel                                                        */
    /* ------------------------------------------------------------------ */

    private void renderMarket(DrawContext c, AutoMarket module, float x, float y, float w, float h) {
        float cx = x + PAD, cw = w - PAD * 2f;
        boolean sellTab = this.sellTab;
        List<PriceEntry> entries = sellTab ? sellEntries(module) : filteredEntries(module);
        AutoSellController seller = module.getAutoSellController();
        boolean running = sellTab ? seller.isSellOnlyActive() : module.autoMarketController.isActive();
        float cy = header(c, x, y, "!", translate(sellTab ? "Auto Sell" : "Market") + " (" + entries.size() + ")", running);

        // BK: start / stop of the scanner sits in the market header
        FontRenderer small = BkFonts.SEMIBOLD.get(6.5f);
        String state = running ? "STOP" : "START";
        float bw = small.getStringWidth(state) + 12f, bx = x + w - PAD - bw, by = y + PAD - 1f;
        Render2DEngine.drawRound(c, bx, by, bw, 13f, 4f, running ? new Color(230, 60, 60, 200) : accent(hover(bx, by, bw, 13f) ? 0.85f : 0.65f));
        text(c, small, state, bx + 6f, mid(small, by + 13f / 2f), ink(1f));
        if (sellTab) hit(bx, by, bw, 13f, () -> {
            // Auto Sell: only lists inventory items that have a sell price - never buys
            if (seller.isSellOnlyActive()) seller.stopSellOnly();
            else {
                if (!AutoMarketModule.marketOn()) AutoMarketModule.turnOn();
                module.syncControllersConfig();
                if (module.autoMarketController.isActive()) module.autoMarketController.cancel();
                seller.startSellOnly();
                if (mc.currentScreen != null && mc.player != null) mc.setScreen(null);
            }
        });
        else hit(bx, by, bw, 13f, () -> {
            if (module.autoMarketController.isActive()) module.autoMarketController.cancel();
            else {
                if (!AutoMarketModule.marketOn()) AutoMarketModule.turnOn();
                module.syncControllersConfig();
                module.autoMarketController.start();
                if (mc.currentScreen != null && mc.player != null) {
                    mc.setScreen(null);
                    module.autoMarketController.forceMarketOpen();
                }
            }
        });

        divider(c, cx, cy, cw);
        cy += 7f;

        // tabs: Rynek (buy + sell) | Auto Sell (only sell prices, only listing)
        float tabH = 13f, tabGap = 4f, tabW = (cw - tabGap) / 2f;
        segmented(c, tabPill, cx, cy, tabW, tabH, tabGap, "Rynek", "Auto Sell", sellTab ? 1 : 0);
        hit(cx, cy, tabW, tabH, () -> switchTab(false));
        hit(cx + tabW + tabGap, cy, tabW, tabH, () -> switchTab(true));
        cy += tabH + 6f;

        searchField(c, marketSearch, cx, cy, cw);
        cy += 18f;

        float listY = cy, listH = Math.max(42f, y + h - PAD - cy);
        marketBox = new float[]{cx - 3f, listY - 3f, cw + 6f, listH + 3f};
        if (sellTab) renderSellList(c, module, entries, cx, listY, cw, listH);
        else renderMarketList(c, module, entries, cx, listY, cw, listH);
    }

    /* ------------------------------------------------------------------ */
    /* Auto Sell tab                                                       */
    /* ------------------------------------------------------------------ */

    private boolean sellTab;

    private void switchTab(boolean sell) {
        if (sellTab == sell) return;
        sellTab = sell;
        marketScroll = 0f;
        editMode = false;
    }

    /** Items with a sell price set (the search filter applies too). */
    private List<PriceEntry> sellEntries(AutoMarket module) {
        List<PriceEntry> out = new ArrayList<>();
        for (PriceEntry entry : filteredEntries(module)) if (entry.getSellPrice() > 0) out.add(entry);
        return out;
    }

    private void renderSellList(DrawContext c, AutoMarket module, List<PriceEntry> entries, float x, float y, float w, float h) {
        float rowH = 14f;
        Render2DEngine.addWindow(c, marketBox[0], marketBox[1], marketBox[0] + marketBox[2], marketBox[1] + marketBox[3], 1.0);
        if (entries.isEmpty()) {
            text(c, BkFonts.MEDIUM.get(6.5f), "Brak przedmiotow z cena sprzedazy", x + 2f, y + 1f, ink(0.25f));
            text(c, BkFonts.MEDIUM.get(5.5f), "Ustaw \"Sell Price\" w edycji przedmiotu (✎) na Rynku", x + 2f, y + 12f, ink(0.2f));
        }
        float contentH = 0f;
        for (PriceEntry entry : entries) {
            float rowY = y + contentH + marketScroll;
            if (rowY + rowH >= y && rowY <= y + h) sellRow(c, module, x, rowY, w, entry, y, y + h);
            contentH += rowH;
        }
        Render2DEngine.popWindow();
        marketScroll = clampScroll(marketScroll, h, contentH);
    }

    private void sellRow(DrawContext c, AutoMarket module, float x, float y, float w, PriceEntry entry, float top, float bottom) {
        FontRenderer font = BkFonts.SEMIBOLD.get(6.5f), priceFont = BkFonts.SEMIBOLD.get(6f);
        float centerY = y + 5f;
        if (entry == selected) Render2DEngine.drawRound(c, x - 3f, y - 1f, w + 6f, 12f, 4f, accent(0.08f));
        ItemStack icon = iconStack(entry);
        if (icon != null && !icon.isEmpty()) drawItem(c, icon, x - 1.5f, centerY - 7f + 1f, 0.75f);

        float tx = x + w - TOGGLE_WIDTH;
        String priceText = price(entry.getSellPrice()) + " x" + Math.max(1, entry.getMinSellCount());
        float pw = priceFont.getStringWidth(priceText);
        textRight(c, priceFont, priceText, tx - 5f, mid(priceFont, centerY), entry.isSellEnabled() ? accent(1f) : ink(0.3f));
        text(c, font, trim(displayName(entry), font, Math.max(10f, w - TOGGLE_WIDTH - pw - 24f)), x + 13f, mid(font, centerY),
                ink(entry.isSellEnabled() ? 0.75f : 0.35f));
        option(c, tx, centerY - 5f, entry.isSellEnabled() ? 1f : 0f);

        if (y < top - 4f || y + 12f > bottom + 4f) return;
        hit(tx - 2f, centerY - 6f, TOGGLE_WIDTH + 4f, 12f, () -> {
            entry.setSellEnabled(!entry.isSellEnabled());
            module.itemRegistry.notifyChanged();
        });
        hit(x - 3f, y - 1f, w + 6f, 12f, () -> {
            selected = selected == entry && !editMode ? null : entry;
            editMode = false;
        });
    }

    private void renderMarketList(DrawContext c, AutoMarket module, List<PriceEntry> entries, float x, float y, float w, float h) {
        float rowH = 14f, detailsH = 92f;
        Render2DEngine.addWindow(c, marketBox[0], marketBox[1], marketBox[0] + marketBox[2], marketBox[1] + marketBox[3], 1.0);
        if (entries.isEmpty()) {
            FontRenderer empty = BkFonts.MEDIUM.get(6.5f);
            text(c, empty, translate("No items configured"), x + 2f, y + 1f, ink(0.25f));
            FontRenderer hint = BkFonts.MEDIUM.get(5.5f);
            text(c, hint, "Najedź na przedmiot w GUI i wciśnij klawisz Quick Add", x + 2f, y + 12f, ink(0.2f));
        }
        float contentH = 0f;
        for (PriceEntry entry : entries) {
            float rowY = y + contentH + marketScroll;
            if (rowY + rowH >= y && rowY <= y + h) marketRow(c, module, x, rowY, w, entry, y, y + h);
            contentH += rowH;
            if (entry == selected) {
                float dy = y + contentH + marketScroll;
                if (dy + detailsH >= y && dy <= y + h) marketDetails(c, entry, x, dy, w, detailsH);
                contentH += detailsH + 5f;
            }
        }
        Render2DEngine.popWindow();
        marketScroll = clampScroll(marketScroll, h, contentH);
    }

    private void marketRow(DrawContext c, AutoMarket module, float x, float y, float w, PriceEntry entry, float top, float bottom) {
        FontRenderer font = BkFonts.SEMIBOLD.get(6.5f);
        float centerY = y + 5f;
        if (entry == selected)
            Render2DEngine.drawRound(c, x - 3f, y - 1f, w + 6f, 12f, 4f, accent(0.08f));
        ItemStack icon = iconStack(entry);
        if (icon != null && !icon.isEmpty()) drawItem(c, icon, x - 1.5f, centerY - 7f + 1f, 0.75f);
        text(c, font, trim(displayName(entry), font, w - 72f), x + 13f, mid(font, centerY), ink(0.75f));

        float tx = x + w - 56f;
        option(c, tx, centerY - 5f, entry.isEnabled() ? 1f : 0f);
        // BK: pencil (edit) and cross (remove)
        FontRenderer glyph = BkFonts.MEDIUM.get(8f);
        boolean editHover = hover(x + w - 24f, centerY - 7f, 12f, 12f), delHover = hover(x + w - 11f, centerY - 7f, 12f, 12f);
        text(c, glyph, "✎", x + w - 22f, mid(glyph, centerY), ink(editHover ? 0.7f : 0.25f));
        if (delHover) Render2DEngine.drawRound(c, x + w - 11f, centerY - 6f, 12f, 12f, 3.5f, new Color(240, 85, 90, 40));
        crossGlyph(c, x + w - 5f, centerY, 4.5f, delHover ? new Color(240, 85, 90) : ink(0.3f), 1.1f);

        if (y < top - 4f || y + 12f > bottom + 4f) return;
        hit(tx - 2f, centerY - 6f, TOGGLE_WIDTH + 4f, 12f, () -> toggleEntry(module, entry));
        hit(x + w - 24f, centerY - 7f, 12f, 12f, () -> {
            selected = entry;
            editMode = true;
            syncedEntry = null;
        });
        hit(x + w - 11f, centerY - 7f, 12f, 12f, () -> removeEntry(module, entry));
        hit(x - 3f, y - 1f, w + 6f, 12f, () -> {
            if (selected == entry && !editMode) selected = null;
            else {
                selected = entry;
                editMode = false;
            }
        });
    }

    private void marketDetails(DrawContext c, PriceEntry entry, float x, float y, float w, float h) {
        Render2DEngine.drawRound(c, x - 2.5f, y, w + 5f, h, 5f, bg(155f));
        float py = y + 6f;
        pricesBlock(c, entry, x + 2f, py, w);
        divider(c, x, py + 31f, w);
        infoBlock(c, x + 2f, py + 41f, w, "LIMIT", limitText(entry));
        divider(c, x, py + 63f, w);
        infoBlock(c, x + 2f, py + 73f, w, "ENCHANTMENTS", enchantText(entry));
    }

    private void pricesBlock(DrawContext c, PriceEntry entry, float x, float y, float w) {
        FontRenderer small = BkFonts.SEMIBOLD.get(6.5f), lbl = BkFonts.MEDIUM.get(7f), amt = BkFonts.SEMIBOLD.get(6.5f);
        text(c, small, translate("PRICES"), x, y, ink(0.25f));
        float rowY = y + 11f, iconSz = 10f;
        Render2DEngine.drawRound(c, x, rowY + 1f, iconSz, iconSz, 3f, new Color(GREEN.getRed(), GREEN.getGreen(), GREEN.getBlue(), 60));
        text(c, BkFonts.SEMIBOLD.get(7f), "$", x + 3f, rowY + 2f, GREEN);
        float bx = x + iconSz + 4f;
        text(c, lbl, translate("Buy"), bx, rowY, ink(0.75f));
        text(c, amt, price(entry.getMaxPrice()), bx, rowY + 7f, GREEN);

        float sx = x + w * 0.52f;
        Render2DEngine.drawRound(c, sx, rowY + 1f, iconSz, iconSz, 3f, accent(0.25f));
        text(c, BkFonts.SEMIBOLD.get(7f), "↑", sx + 2.5f, rowY + 1.5f, accent(1f));
        float sbx = sx + iconSz + 4f;
        text(c, lbl, translate("Sell"), sbx, rowY, ink(0.75f));
        text(c, amt, price(entry.getSellPrice()), sbx, rowY + 7f, accent(1f));
    }

    private void infoBlock(DrawContext c, float x, float y, float w, String title, String value) {
        FontRenderer small = BkFonts.SEMIBOLD.get(6f), val = BkFonts.SEMIBOLD.get(6.5f);
        text(c, small, translate(title), x, y, ink(0.25f));
        text(c, val, trim(value, val, w - 4f), x, y + 8f, ink(0.5f));
    }

    /* ------------------------------------------------------------------ */
    /* Auto actions / edit panel                                           */
    /* ------------------------------------------------------------------ */

    private void renderAutoActions(DrawContext c, AutoMarket module, float x, float y, float w, float h) {
        float cx = x + PAD, cw = w - PAD * 2f;
        float cy = header(c, x, y, "8", editMode ? "Edit Item" : "Auto Actions", false);
        divider(c, cx, cy, cw);
        cy += 6f;
        PriceEntry entry = selected;
        if (entry == null) {
            text(c, BkFonts.MEDIUM.get(7f), translate("Select an item"), cx + 2f, cy, ink(0.25f));
            return;
        }
        if (editMode) {
            renderEditMode(c, module, entry, cx, cy, cw, y + h - PAD - cy);
            return;
        }
        cy = entryToggles(c, module, entry, cx, cy, cw, false);
        divider(c, cx, cy, cw);
        cy += 6f;
        cy = enchantSections(c, module, entry, cx, cy, cw, y + h - PAD);
    }

    private float entryToggles(DrawContext c, AutoMarket module, PriceEntry entry, float x, float y, float w, boolean withCmd) {
        if (withCmd && (entry.getCustomModelData() != null || isExpiringItem(entry))) {
            toggleRow(c, x, y, w, "Ignore CMD", null, entry.isIgnoreCustomModelData());
            hit(x, y - 2f, w, 12f, () -> {
                entry.setIgnoreCustomModelData(!entry.isIgnoreCustomModelData());
                module.itemRegistry.notifyChanged();
            });
            y += 14f;
        }
        toggleRow(c, x, y, w, "Unit Mode", "(Price per item)", entry.isUnitMode());
        hit(x, y - 2f, w, 12f, () -> {
            entry.setUnitMode(!entry.isUnitMode());
            module.itemRegistry.notifyChanged();
        });
        y += 12f;
        toggleRow(c, x, y, w, "Buying Mode", null, entry.isBuyEnabled());
        hit(x, y - 2f, w, 12f, () -> {
            entry.setBuyEnabled(!entry.isBuyEnabled());
            module.itemRegistry.notifyChanged();
        });
        y += 12f;
        toggleRow(c, x, y, w, "Selling Mode", null, entry.isSellEnabled());
        hit(x, y - 2f, w, 12f, () -> {
            entry.setSellEnabled(!entry.isSellEnabled());
            module.itemRegistry.notifyChanged();
        });
        return y + 14f;
    }

    private float enchantSections(DrawContext c, AutoMarket module, PriceEntry entry, float x, float y, float w, float bottom) {
        sectionLabel(c, x, y, w, "Select Enchantments", entry.getEnchantments().size() + " / 40");
        y += 10f;
        searchField(c, enchantSearch, x, y, w);
        y += 14f;
        enchantBox = new float[]{x - 2.5f, y, w + 5f, 44f};
        enchantScroll = enchantList(c, module, entry, enchantSearch.text, false, enchantScroll, enchantBox);
        y += 44f + 7f;

        sectionLabel(c, x, y, w, "Banned Enchants", entry.getBannedEnchantsList().size() + " / 40");
        y += 10f;
        searchField(c, bannedSearch, x, y, w);
        y += 14f;
        float bh = bottom > 0 ? Math.min(44f, Math.max(0f, bottom - y)) : 44f;
        bannedBox = new float[]{x - 2.5f, y, w + 5f, bh};
        if (bh > 8f) bannedScroll = enchantList(c, module, entry, bannedSearch.text, true, bannedScroll, bannedBox);
        return y + bh + 4f;
    }

    private void renderEditMode(DrawContext c, AutoMarket module, PriceEntry entry, float x, float y, float w, float h) {
        syncEditorFields(entry);
        editBox = new float[]{x - 3f, y - 3f, w + 6f, h + 3f};
        Render2DEngine.addWindow(c, editBox[0], editBox[1], editBox[0] + editBox[2], editBox[1] + editBox[3], 1.0);
        float contentY = y + 3f + editScroll;
        float cy = contentY;

        cy = editorInfo(c, entry, x, cy, w);
        if (isCostume(entry)) {
            // costumes: only what matters for them - buy price, sell price, minimum days left
            float half = (w - 6f) / 2f;
            cy = editorFieldPair(c, maxBuyField, "Cena zakupu", sellPriceField, "Cena sprzedazy", x, cy, half);
            cy = editorField(c, minDaysField, "Minimum dni", x, cy, w);
            cy = entryToggles(c, module, entry, x, cy, w, true);
            Render2DEngine.popWindow();
            editScroll = clampScroll(editScroll, h, cy - contentY);
            commitEditorFields(module, entry);
            return;
        }
        cy = editorField(c, nameField, "Item Name", x, cy, w);
        cy = editorField(c, materialField, "Material (ID)", x, cy, w);
        cy = editorField(c, loreField, "Required Lore (Regex/Text)", x, cy, w);
        cy = editorField(c, bannedLoreField, "Banned lore (buying)", x, cy, w);
        float colW = (w - 6f) / 2f;
        cy = editorFieldPair(c, maxBuyField, "Max Buy Price", minBuyField, "Min Buy Count", x, cy, colW);
        cy = editorFieldPair(c, sellPriceField, "Sell Price", minSellField, "Min Sell Count", x, cy, colW);
        if (isExpiringItem(entry)) cy = editorField(c, minDaysField, "Minimum dni", x, cy, w);
        cy = entryToggles(c, module, entry, x, cy, w, true);
        divider(c, x, cy, w);
        cy += 6f;
        cy = enchantSections(c, module, entry, x, cy, w, -1f);
        divider(c, x, cy, w);
        cy += 6f;

        Render2DEngine.popWindow();
        editScroll = clampScroll(editScroll, h, cy - contentY);
        commitEditorFields(module, entry);
    }

    private float editorInfo(DrawContext c, PriceEntry entry, float x, float y, float w) {
        ItemStack icon = iconStack(entry);
        if (icon != null && !icon.isEmpty()) drawItem(c, icon, x - 1.5f, y - 2f, 0.75f);
        FontRenderer nameFont = BkFonts.SEMIBOLD.get(6.5f);
        text(c, nameFont, trim(displayName(entry), nameFont, w - 16f), x + 13f, y + 1f, ink(0.75f));
        y += 14f;
        FontRenderer label = BkFonts.MEDIUM.get(6f), value = BkFonts.SEMIBOLD.get(6.2f);
        text(c, label, translate("Material"), x, y, ink(0.25f));
        text(c, value, trim(entry.getMaterial() != null ? entry.getMaterial() : "air", value, w * 0.44f), x, y + 7f, ink(0.5f));
        text(c, label, translate("Lore"), x + w * 0.5f, y, ink(0.25f));
        String lore = entry.getLore() == null || entry.getLore().isBlank() ? "No lore" : ItemStackExtractor.toReadablePlain(entry.getLore());
        text(c, value, trim(lore, value, w * 0.45f), x + w * 0.5f, y + 7f, ink(0.5f));
        y += 19f;
        divider(c, x, y, w);
        return y + 5f;
    }

    private float editorField(DrawContext c, Field field, String label, float x, float y, float w) {
        text(c, BkFonts.MEDIUM.get(6f), translate(label), x + 1f, y, ink(0.5f));
        y += 8f;
        textInput(c, field, x, y, w);
        return y + 15f;
    }

    private float editorFieldPair(DrawContext c, Field left, String leftLabel, Field right, String rightLabel, float x, float y, float colW) {
        FontRenderer f = BkFonts.MEDIUM.get(6f);
        text(c, f, translate(leftLabel), x + 1f, y, ink(0.5f));
        text(c, f, translate(rightLabel), x + colW + 7f, y, ink(0.5f));
        y += 8f;
        textInput(c, left, x, y, colW);
        textInput(c, right, x + colW + 6f, y, colW);
        return y + 15f;
    }

    private void textInput(DrawContext c, Field field, float x, float y, float w) {
        float h = 12f;
        Render2DEngine.drawRound(c, x - 2.5f, y, w + 4f, h, 4f, bg(155f));
        if (field.focused) Render2DEngine.drawRound(c, x - 2.5f, y, w + 4f, h, 4f, ink(0.04f));
        field.x = x - 2.5f;
        field.y = y;
        field.w = w + 4f;
        field.h = h;
        drawFieldText(c, field, x - 0.5f, y, w - 2f, h, BkFonts.MEDIUM.get(6.5f));
    }

    private void drawFieldText(DrawContext c, Field field, float x, float y, float w, float h, FontRenderer font) {
        boolean empty = field.text.isEmpty();
        String shown = empty ? translate(field.preview) : field.text;
        // long text scrolls so its end (where you type) stays visible
        while (!empty && shown.length() > 1 && font.getStringWidth(shown) > w - 3f) shown = shown.substring(1);
        float ty = mid(font, y + h / 2f);
        text(c, font, shown, x + 1f, ty, ink(empty ? 0.25f : 0.9f));
        if (field.focused && (System.currentTimeMillis() / 500) % 2 == 0) {
            float cx = x + 1f + (empty ? 0f : font.getStringWidth(shown)) + 0.5f;
            Render2DEngine.drawRect(c, cx, y + h / 2f - 3.5f, 0.6f, 7f, ink(0.8f));
        }
    }

    private void searchField(DrawContext c, Field field, float x, float y, float w) {
        float fh = 12f;
        Render2DEngine.drawRound(c, x - 2.5f, y, w + 4f, fh, 4f, bg(155f));
        field.preview = "Search...";
        field.x = x - 2.5f;
        field.y = y;
        field.w = w + 4f;
        field.h = fh;
        drawFieldText(c, field, x - 0.5f, y, w - 10f, fh, BkFonts.MEDIUM.get(6.5f));
        // BK's magnifier
        float mx = x + w - 7f, my = y + fh / 2f - 1f;
        Render2DEngine.drawRound(c, mx - 2.5f, my - 2.5f, 5f, 5f, 2.5f, ink(0.25f));
        Render2DEngine.drawRound(c, mx - 1.6f, my - 1.6f, 3.2f, 3.2f, 1.6f, bg(255f));
        Render2DEngine.drawRect(c, mx + 1.4f, my + 1.4f, 1.6f, 1.6f, ink(0.25f));
    }

    private float enchantList(DrawContext c, AutoMarket module, PriceEntry entry, String query, boolean banned, float scroll, float[] box) {
        float x = box[0], y = box[1], w = box[2], h = box[3];
        Render2DEngine.drawRound(c, x, y, w, h, 6f, bg(76.5f));
        List<String> shown = filteredEnchants(query);
        float rowH = 12f;
        Render2DEngine.addWindow(c, x, y, x + w, y + h, 1.0);
        FontRenderer ef = BkFonts.REGULAR.get(7f);
        if (shown.isEmpty()) text(c, ef, translate("No matching entries"), x + 7f, y + 12f, ink(0.4f));
        float ey = y + 4f + scroll;
        for (int i = 0; i < shown.size(); i++) {
            String id = shown.get(i);
            float rowY = ey + i * rowH;
            if (rowY + rowH < y || rowY > y + h) continue;
            boolean on = banned ? entry.getBannedEnchantsList().contains(id) : entry.getEnchantments().containsKey(id);
            boolean hovered = hover(x, rowY - 2f, w, rowH);
            text(c, ef, trim(id, ef, w - 28f), x + 7f, rowY, ink((on || hovered ? 1f : 0.75f)));
            if (on) checkGlyph(c, x + w - 11f, rowY + ef.getCapCenter(), 5.5f, ink(1f), 1.2f);
            float hitTop = Math.max(y, rowY - 3f), hitBottom = Math.min(y + h, rowY - 3f + rowH);
            hit(x, hitTop, w, Math.max(0f, hitBottom - hitTop), () -> {
                if (banned) {
                    if (!entry.getBannedEnchantsList().remove(id)) entry.getBannedEnchantsList().add(id);
                } else {
                    Map<String, Integer> enchants = entry.getEnchantments();
                    if (enchants.remove(id) == null) enchants.put(id, 1);
                }
                module.itemRegistry.notifyChanged();
            });
        }
        Render2DEngine.popWindow();
        float contentH = shown.size() * rowH + 8f;
        scroll = clampScroll(scroll, h, contentH);
        if (contentH > h) {
            float trackH = h - 6f, sbW = 1.5f, sbX = x + w - sbW - 4f;
            float thumbH = Math.max(12f, trackH * h / contentH);
            float maxScroll = Math.max(1f, contentH - h);
            float thumbY = y + 3f + (trackH - thumbH) * (-scroll / maxScroll);
            Render2DEngine.drawRound(c, sbX, y + 3f, sbW, trackH, sbW / 2f, ink(0.06f));
            Render2DEngine.drawRound(c, sbX, thumbY, sbW, thumbH, sbW / 2f, ink(0.25f));
        }
        return scroll;
    }

    private void sectionLabel(DrawContext c, float x, float y, float w, String name, String right) {
        FontRenderer f = BkFonts.SEMIBOLD.get(7f);
        text(c, f, translate(name), x, y, ink(0.5f));
        textRight(c, f, right, x + w, y, ink(0.25f));
    }

    private void toggleRow(DrawContext c, float x, float y, float w, String name, String hint, boolean on) {
        FontRenderer f = BkFonts.SEMIBOLD.get(7f);
        float centerY = y + 5f;
        String label = translate(name);
        text(c, f, label, x, mid(f, centerY), ink(0.75f));
        if (hint != null) {
            FontRenderer hf = BkFonts.MEDIUM.get(6.5f);
            text(c, hf, translate(hint), x + f.getStringWidth(label) + 3f, mid(hf, centerY), ink(0.25f));
        }
        option(c, x + w - TOGGLE_WIDTH, centerY - 5f, on ? 1f : 0f);
    }

    /** BK's SettingControls.option: a 26x10 pill, accent when on, with a white knob. */
    private static void option(DrawContext c, float x, float y, float progress) {
        Color off = new Color(255, 255, 255, 30);
        Color on = accent(0.9f);
        Render2DEngine.drawRound(c, x, y, TOGGLE_WIDTH, 10f, 5f, Render2DEngine.interpolateColorC(off, on, progress));
        float knob = 8f;
        float kx = x + 1f + (TOGGLE_WIDTH - knob - 2f) * progress;
        Render2DEngine.drawRound(c, kx, y + 1f, knob, knob, knob / 2f, new Color(255, 255, 255, 235));
    }

    /* ------------------------------------------------------------------ */
    /* Settings panel                                                      */
    /* ------------------------------------------------------------------ */

    private void renderSettings(DrawContext c, AutoMarket module, float x, float y, float w, float h) {
        float cx = x + PAD, cw = w - PAD * 2f;
        float cy = header(c, x, y, "5", "Settings", false);
        divider(c, cx, cy, cw);
        float contentTop = cy + 6f, contentBottom = y + h - PAD;
        float viewH = Math.max(0f, contentBottom - contentTop);
        syncSettingsFields(module);
        settingsBox = new float[]{x, contentTop - 2f, w, viewH + 2f};
        cy = contentTop + settingsScroll;
        float start = cy;
        Render2DEngine.addWindow(c, x, contentTop - 2f, x + w, contentBottom, 1.0);

        cy = settingsToggle(c, cx, cy, cw, "Anarchia", module.aggressiveMode.isEnabled(), module.aggressiveMode::toggle);
        cy = settingsToggle(c, cx, cy, cw, "Rapy", module.rapyMode.isEnabled(), module.rapyMode::toggle);
        cy = settingsToggle(c, cx, cy, cw, "MineStar", module.minestarMode.isEnabled(), module.minestarMode::toggle);
        cy = settingsToggle(c, cx, cy, cw, "Auto Reconnect", module.autoReconnect.isEnabled(), module.autoReconnect::toggle);
        cy = settingsToggle(c, cx, cy, cw, "Auto Jump", module.autoJump.isEnabled(), module.autoJump::toggle);
        cy = settingsToggle(c, cx, cy, cw, "Auto Repair", module.autoRepair.isEnabled(), module.autoRepair::toggle);
        cy = settingsToggle(c, cx, cy, cw, "Auto Sell", module.autoSellEnabled.isEnabled(), module.autoSellEnabled::toggle);
        divider(c, cx, cy, cw);
        cy += 8f;

        FontRenderer lbl = BkFonts.SEMIBOLD.get(7f);
        text(c, lbl, translate("Price Mode"), cx + 3f, cy, ink(0.75f));
        cy += 9f;
        float pmH = 14f, pmGap = 4f, pmW = (cw - pmGap) / 2f;
        boolean unit = module.unitModeVal.isSelected();
        segmented(c, pricePill, cx, cy, pmW, pmH, pmGap, "Unit", "Sum", unit ? 0 : 1);
        hit(cx, cy, pmW, pmH, () -> module.unitModeGlobal.setValue(module.unitModeVal));
        hit(cx + pmW + pmGap, cy, pmW, pmH, () -> module.unitModeGlobal.setValue(module.sumModeVal));
        cy += pmH + 8f;
        divider(c, cx, cy, cw);
        cy += 8f;

        cy = sliderRow(c, refreshSlider, module.refreshRate, cx, cy, cw);
        cy = sliderRow(c, confirmSlider, module.confirmDelay, cx, cy, cw);
        cy = sliderRow(c, restartSlider, module.restartDelay, cx, cy, cw);
        cy = sliderRow(c, sellIntervalSlider, module.sellInterval, cx, cy, cw);
        cy = sliderRow(c, sellTaxSlider, module.sellTax, cx, cy, cw);
        cy = sliderRow(c, reconnectSlider, module.reconnectDelay, cx, cy, cw);
        cy = sliderRow(c, confirmSlotSlider, module.confirmSlotSetting, cx, cy, cw);
        cy = sliderRow(c, sortingSlotSlider, module.sortingSlotSetting, cx, cy, cw);
        cy = sliderRow(c, refreshSlotSlider, module.refreshSlotSetting, cx, cy, cw);
        cy = sliderRow(c, nextPageSlider, module.nextPageSlotSetting, cx, cy, cw);
        if (module.minestarMode.isEnabled()) {
            cy = sliderRow(c, minestarNextSlider, module.minestarNextSlot, cx, cy, cw);
            cy = sliderRow(c, minestarPrevSlider, module.minestarPrevSlot, cx, cy, cw);
        } else {
            minestarNextSlider.w = minestarPrevSlider.w = 0f;
        }
        divider(c, cx, cy, cw);
        cy += 8f;

        cy = settingsField(c, marketCommandField, "Market Command", cx, cy, cw);
        cy = settingsField(c, customTitleField, "Custom Title", cx, cy, cw);
        cy = settingsField(c, sellCommandField, "Sell Command", cx, cy, cw);
        cy = settingsField(c, loreRegexField, "Lore Regex", cx, cy, cw);
        cy = settingsField(c, sellerRegexField, "Seller Regex", cx, cy, cw);
        cy = settingsField(c, confirmItemField, "Confirm Item", cx, cy, cw);
        cy = settingsField(c, sortingKeywordField, "Sorting Keyword", cx, cy, cw);
        if (module.nonPremium.isSelected()) {
            cy = settingsField(c, passwordField, "Login Password", cx, cy, cw);
            cy = settingsField(c, loginCommandField, "Login Command", cx, cy, cw);
        } else {
            passwordField.w = loginCommandField.w = 0f;
        }
        cy = settingsTextBind(c, "Webhook URL", module.discordWebhookUrl, cx, cy, cw);
        commitSettingsFields(module);

        Render2DEngine.popWindow();
        settingsScroll = clampScroll(settingsScroll, viewH, cy - start + 8f);
    }

    /** The Discord webhook (BK keeps it in the module's settings list): a plain field bound to the setting. */
    private final Field webhookField = new Field();

    private float settingsTextBind(DrawContext c, String label, StringSetting setting, float x, float y, float w) {
        if (!webhookField.focused && !java.util.Objects.equals(webhookField.text, setting.getText()))
            webhookField.text = setting.getText() == null ? "" : setting.getText();
        float ny = settingsField(c, webhookField, label, x, y, w);
        if (!java.util.Objects.equals(setting.getText(), webhookField.text)) setting.setText(webhookField.text);
        return ny;
    }

    private float settingsToggle(DrawContext c, float x, float y, float w, String name, boolean on, Runnable toggle) {
        settingRowLabel(c, name, x, y, w);
        float bs = 10f, bx = x + w - 6f - bs, by = y + (17f - bs) / 2f;
        Render2DEngine.drawRound(c, bx, by, bs, bs, 3f, on ? accent(0.9f) : ink(0.10f));
        float gcx = bx + bs / 2f, gcy = by + bs / 2f;
        if (on) checkGlyph(c, gcx, gcy, 5.5f, ink(0.95f), 1.2f);
        else crossGlyph(c, gcx, gcy, 4f, ink(0.45f), 1.1f);
        hit(x, y, w, 17f, toggle);
        return y + 19f;
    }

    /** BK's MarketSettingRow: the label on a faint full-width row. */
    private void settingRowLabel(DrawContext c, String label, float x, float y, float w) {
        Render2DEngine.drawRound(c, x, y, w, 17f, 4f, hover(x, y, w, 17f) ? ink(0.05f) : ink(0.025f));
        FontRenderer f = BkFonts.MEDIUM.get(6.5f);
        text(c, f, translate(label), x + 6f, mid(f, y + 17f / 2f), ink(0.8f));
    }

    private final SegmentPill tabPill = new SegmentPill(), pricePill = new SegmentPill();

    /** Two options side by side; the accent pill glides to the selected one and its label lights up as it arrives. */
    private void segmented(DrawContext c, SegmentPill pill, float x, float y, float w, float h, float gap, String a, String b, int selected) {
        float[] ox = {x, x + w + gap};
        String[] labels = {translate(a), translate(b)};
        for (float px : ox) Render2DEngine.drawRound(c, px, y, w, h, 6f, hover(px, y, w, h) ? bg(120f) : bg(85f));
        float[] p = pill.step(x, ox[selected], w);
        Render2DEngine.drawRound(c, p[0], y, p[1], h, 6f, accent(0.45f));
        FontRenderer f = BkFonts.SEMIBOLD.get(6.5f);
        for (int i = 0; i < 2; i++) {
            float lit = pill.cover(x, ox[i], w);
            text(c, f, labels[i], ox[i] + (w - f.getStringWidth(labels[i])) / 2f, mid(f, y + h / 2f), ink(0.65f + 0.3f * lit));
        }
    }

    private void modeButton(DrawContext c, float x, float y, float w, float h, String label, boolean on) {
        Render2DEngine.drawRound(c, x, y, w, h, 6f, on ? accent(0.45f) : bg(85f));
        FontRenderer f = BkFonts.SEMIBOLD.get(6.5f);
        String s = translate(label);
        text(c, f, s, x + (w - f.getStringWidth(s)) / 2f, mid(f, y + h / 2f), on ? ink(0.95f) : ink(0.65f));
    }

    private float sliderRow(DrawContext c, Slider s, SliderSetting setting, float x, float y, float w) {
        s.setting = setting;
        s.x = x;
        s.y = y;
        s.w = w;
        boolean hov = hover(x, y, w, SLIDER_H);
        Render2DEngine.drawRound(c, x, y, w, SLIDER_H, 4f, hov || s.dragging ? ink(0.05f) : ink(0.025f));
        FontRenderer lf = BkFonts.MEDIUM.get(6.5f);
        text(c, lf, translate(s.label), x + 6f, y + 5f, ink(0.8f));

        double v = setting.getCurrentValue();
        float frac = (float) Math.max(0, Math.min(1, (v - s.min) / (s.max - s.min)));
        s.anim = s.anim < 0f ? frac : s.anim + (frac - s.anim) * (s.dragging ? 0.6f : 0.25f);
        float t = s.anim;

        // value in a small pill on the right
        FontRenderer vf = BkFonts.SEMIBOLD.get(6f);
        String value = s.format.apply(v);
        float vw = vf.getStringWidth(value) + 8f, vh = 9f, vx = x + w - 6f - vw, vy = y + 3.5f;
        Render2DEngine.drawRound(c, vx, vy, vw, vh, 3f, s.dragging ? accent(0.35f) : ink(0.06f));
        text(c, vf, value, vx + 4f, mid(vf, vy + vh / 2f), s.dragging ? ink(1f) : ink(0.7f));

        // track: a thick rounded rail, accent fill, white knob with an accent halo on hover / drag
        float trackX = x + 8f, trackW = w - 16f, trackH = 3f, trackY = y + SLIDER_H - 7.5f;
        Render2DEngine.drawRound(c, trackX, trackY, trackW, trackH, trackH / 2f, ink(0.09f));
        Render2DEngine.drawRound(c, trackX, trackY, Math.max(trackH, trackW * t), trackH, trackH / 2f, accent(0.9f));
        float knob = s.dragging ? 8f : hov ? 7.5f : 6.5f;
        float kx = trackX + trackW * t - knob / 2f, ky = trackY + trackH / 2f - knob / 2f;
        if (hov || s.dragging)
            Render2DEngine.drawRound(c, kx - 2f, ky - 2f, knob + 4f, knob + 4f, (knob + 4f) / 2f, accent(0.25f));
        Render2DEngine.drawRound(c, kx, ky, knob, knob, knob / 2f, new Color(255, 255, 255, 240));
        return y + SLIDER_H + 2f;
    }

    /** An X drawn as two strokes, centred on (cx, cy) - a font glyph sits high in its box. */
    private static void crossGlyph(DrawContext c, float cx, float cy, float size, Color col, float width) {
        float h = size / 2f;
        Render2DEngine.drawThickLine(c, cx - h, cy - h, cx + h, cy + h, col.getRGB(), width);
        Render2DEngine.drawThickLine(c, cx - h, cy + h, cx + h, cy - h, col.getRGB(), width);
    }

    private static void checkGlyph(DrawContext c, float cx, float cy, float size, Color col, float width) {
        float h = size / 2f;
        Render2DEngine.drawThickLine(c, cx - h, cy, cx - h * 0.25f, cy + h * 0.7f, col.getRGB(), width);
        Render2DEngine.drawThickLine(c, cx - h * 0.25f, cy + h * 0.7f, cx + h, cy - h * 0.7f, col.getRGB(), width);
    }

    private float settingsField(DrawContext c, Field field, String label, float x, float y, float w) {
        float fieldW = Math.max(35f, w * 0.48f), fieldX = x + w - fieldW - 5f;
        settingRowLabel(c, label, x, y, w);
        Render2DEngine.drawRound(c, fieldX, y + 2f, fieldW, 13f, 3f, ink(field.focused ? 0.075f : 0.035f));
        field.preview = "Type...";
        field.x = fieldX;
        field.y = y + 2f;
        field.w = fieldW;
        field.h = 13f;
        drawFieldText(c, field, fieldX + 4f, y + 2f, fieldW - 8f, 13f, BkFonts.MEDIUM.get(6f));
        return y + 19f;
    }

    /* ------------------------------------------------------------------ */
    /* Input                                                               */
    /* ------------------------------------------------------------------ */

    private List<Field> allFields() {
        List<Field> all = new ArrayList<>(List.of(marketSearch, enchantSearch, bannedSearch, webhookField));
        all.addAll(editorFields);
        all.addAll(settingFields);
        return all;
    }

    boolean click(double mx, double my, int button) {
        if (button != 0) return false;
        Field clickedField = null;
        for (Field f : allFields()) if (f.hit(mx, my)) clickedField = f;
        for (Field f : allFields()) f.focused = f == clickedField;
        if (clickedField != null) return true;

        for (Slider s : sliders) {
            if (s.setting != null && s.w > 0 && mx >= s.x && mx <= s.x + s.w && my >= s.y && my <= s.y + SLIDER_H
                    && inBox(settingsBox, mx, my)) {
                s.dragging = true;
                applySlider(s, mx);
                return true;
            }
        }
        for (Hit h : new ArrayList<>(hits)) {
            if (h.contains(mx, my)) {
                h.action().run();
                return true;
            }
        }
        return false;
    }

    private static boolean inBox(float[] b, double mx, double my) {
        return mx >= b[0] && mx <= b[0] + b[2] && my >= b[1] && my <= b[1] + b[3];
    }

    /** Sliders drag while the left button is held (the click GUI has no drag callback). */
    private void dragSliders(AutoMarket module) {
        boolean down = GLFW.glfwGetMouseButton(mc.getWindow().getHandle(), GLFW.GLFW_MOUSE_BUTTON_LEFT) == GLFW.GLFW_PRESS;
        for (Slider s : sliders) {
            if (!s.dragging) continue;
            if (!down) s.dragging = false;
            else applySlider(s, mouseX);
        }
    }

    private void applySlider(Slider s, double mx) {
        float trackX = s.x + 8f, trackW = s.w - 16f;
        double frac = Math.max(0, Math.min(1, (mx - trackX) / trackW));
        s.setting.setCurrentValue((float) (s.min + (s.max - s.min) * frac));
    }

    void release() {
        for (Slider s : sliders) s.dragging = false;
    }

    boolean scroll(double mx, double my, double amount) {
        float amt = (float) (amount * 18D);
        if (inBox(enchantBox, mx, my) && selected != null) enchantScroll += amt;
        else if (inBox(bannedBox, mx, my) && selected != null) bannedScroll += amt;
        else if (editMode && inBox(editBox, mx, my)) editScroll += amt;
        else if (inBox(marketBox, mx, my)) marketScroll += amt;
        else if (inBox(settingsBox, mx, my)) settingsScroll += amt;
        else return false;
        return true;
    }

    private Field focused() {
        for (Field f : allFields()) if (f.focused) return f;
        return null;
    }

    boolean charTyped(char chr) {
        Field f = focused();
        if (f == null || chr < ' ') return false;
        f.text += chr;
        if (f == marketSearch) marketScroll = 0f;
        if (f == enchantSearch) enchantScroll = 0f;
        if (f == bannedSearch) bannedScroll = 0f;
        return true;
    }

    boolean keyPressed(int key, int modifiers) {
        Field f = focused();
        if (f == null) return false;
        boolean ctrl = (modifiers & GLFW.GLFW_MOD_CONTROL) != 0;
        if (key == GLFW.GLFW_KEY_ESCAPE || key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
            f.focused = false;
            return true;
        }
        if (key == GLFW.GLFW_KEY_BACKSPACE) {
            if (ctrl) f.text = "";
            else if (!f.text.isEmpty()) f.text = f.text.substring(0, f.text.length() - 1);
            return true;
        }
        if (ctrl && key == GLFW.GLFW_KEY_V) {
            String clip = mc.keyboard.getClipboard();
            if (clip != null) f.text += clip.replace("\n", " ").replace("\r", "");
            return true;
        }
        if (ctrl && key == GLFW.GLFW_KEY_A) {
            f.text = "";
            return true;
        }
        return true;
    }

    boolean anyFocused() {
        return focused() != null;
    }

    /* ------------------------------------------------------------------ */
    /* Model                                                               */
    /* ------------------------------------------------------------------ */

    private static float clampScroll(float scroll, float viewH, float contentH) {
        float min = Math.min(0f, viewH - contentH);
        return Math.max(min, Math.min(0f, scroll));
    }

    private void ensureSelected(AutoMarket module) {
        List<PriceEntry> entries = module.itemRegistry.getValue();
        if (selected == null || !entries.contains(selected)) {
            selected = AutoMarket.editingEntry != null && entries.contains(AutoMarket.editingEntry) ? AutoMarket.editingEntry : null;
            editMode = selected != null;
            AutoMarket.editingEntry = null;
        }
    }

    private List<PriceEntry> filteredEntries(AutoMarket module) {
        List<PriceEntry> out = new ArrayList<>();
        for (PriceEntry entry : new ArrayList<>(module.itemRegistry.getValue()))
            if (MarketSearch.matches(displayName(entry), entry.getMaterial(), marketSearch.text)) out.add(entry);
        return out;
    }

    private static List<String> filteredEnchants(String query) {
        String q = query == null ? "" : query.toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        for (String e : ALL_ENCHANTS) if (q.isBlank() || e.contains(q)) out.add(e);
        return out;
    }

    private void toggleEntry(AutoMarket module, PriceEntry entry) {
        if (entry.isEnabled()) {
            entry.setBuyEnabled(false);
            entry.setSellEnabled(false);
        } else entry.setBuyEnabled(true);
        module.itemRegistry.notifyChanged();
    }

    private void removeEntry(AutoMarket module, PriceEntry entry) {
        module.itemRegistry.getValue().remove(entry);
        if (selected == entry) {
            selected = null;
            editMode = false;
        }
        module.itemRegistry.notifyChanged();
    }

    private void syncEditorFields(PriceEntry entry) {
        if (entry == null || syncedEntry == entry) return;
        syncedEntry = entry;
        editScroll = enchantScroll = bannedScroll = 0f;
        syncedName = entry.getName() != null ? ItemStackExtractor.toEditableLegacy(entry.getName()) : "";
        nameField.text = syncedName;
        materialField.text = entry.getMaterial() != null ? entry.getMaterial() : "";
        syncedLore = entry.getLore() != null ? ItemStackExtractor.toEditableLore(entry.getLore()) : "";
        loreField.text = syncedLore;
        bannedLoreField.text = entry.getBannedLore() == null ? "" : entry.getBannedLore();
        maxBuyField.text = numberText(entry.getMaxPrice());
        minBuyField.text = String.valueOf(entry.getMinBuyCount());
        sellPriceField.text = numberText(entry.getSellPrice());
        minSellField.text = String.valueOf(entry.getMinSellCount());
        minDaysField.text = entry.getMinDaysLeft() == null ? "0" : String.valueOf(entry.getMinDaysLeft());
        for (Field f : editorFields) f.focused = false;
    }

    private void commitEditorFields(AutoMarket module, PriceEntry entry) {
        if (entry == null || !editMode) return;
        boolean changed = false;
        if (!java.util.Objects.equals(syncedName, nameField.text)) {
            String name = ItemStackExtractor.fromEditableLegacy(nameField.text);
            if (!java.util.Objects.equals(entry.getName(), name)) {
                entry.setName(name);
                changed = true;
            }
            syncedName = nameField.text;
        }
        if (!java.util.Objects.equals(entry.getMaterial(), materialField.text)) {
            entry.setMaterial(materialField.text);
            entry.setCachedIconStack(null);
            changed = true;
        }
        if (!java.util.Objects.equals(syncedLore, loreField.text)) {
            String lore = normalizeLore(ItemStackExtractor.fromEditableLore(loreField.text));
            if (!java.util.Objects.equals(entry.getLore(), lore)) {
                entry.setLore(lore);
                changed = true;
            }
            syncedLore = loreField.text;
        }
        if (!java.util.Objects.equals(entry.getBannedLore(), bannedLoreField.text)) {
            entry.setBannedLore(bannedLoreField.text);
            changed = true;
        }
        Double maxBuy = parseDouble(maxBuyField.text);
        if (maxBuy != null && entry.getMaxPrice() != maxBuy) {
            entry.setMaxPrice(maxBuy);
            changed = true;
        }
        Integer minBuy = parseInt(minBuyField.text);
        if (minBuy != null && entry.getMinBuyCount() != minBuy) {
            entry.setMinBuyCount(minBuy);
            changed = true;
        }
        Double sell = parseDouble(sellPriceField.text);
        if (sell != null && entry.getSellPrice() != sell) {
            entry.setSellPrice(sell);
            changed = true;
        }
        Integer minSell = parseInt(minSellField.text);
        if (minSell != null && entry.getMinSellCount() != minSell) {
            entry.setMinSellCount(minSell);
            changed = true;
        }
        if (isExpiringItem(entry)) {
            Integer days = parseInt(minDaysField.text);
            Integer wanted = days == null || days <= 0 ? null : days;
            if (days != null && !java.util.Objects.equals(entry.getMinDaysLeft(), wanted)) {
                entry.setMinDaysLeft(wanted);
                // each costume / pet copy has its own CustomModelData - match by name instead
                if (wanted != null) entry.setIgnoreCustomModelData(true);
                changed = true;
            }
        }
        if (changed) module.itemRegistry.notifyChanged();
    }

    private void syncSettingsFields(AutoMarket module) {
        boolean force = !settingsSynced;
        sync(marketCommandField, module.marketCommand, force);
        sync(customTitleField, module.customMarketTitle, force);
        sync(sellCommandField, module.sellCommand, force);
        sync(loreRegexField, module.loreRegex, force);
        sync(sellerRegexField, module.loreSellerRegex, force);
        sync(confirmItemField, module.confirmItemName, force);
        sync(sortingKeywordField, module.sortingKeyword, force);
        sync(passwordField, module.password, force);
        sync(loginCommandField, module.loginCommand, force);
        settingsSynced = true;
    }

    private static void sync(Field field, StringSetting setting, boolean force) {
        String value = setting.getText() == null ? "" : setting.getText();
        if ((force || !field.focused) && !java.util.Objects.equals(field.text, value)) field.text = value;
    }

    private void commitSettingsFields(AutoMarket module) {
        commit(marketCommandField, module.marketCommand);
        commit(customTitleField, module.customMarketTitle);
        commit(sellCommandField, module.sellCommand);
        commit(loreRegexField, module.loreRegex);
        commit(sellerRegexField, module.loreSellerRegex);
        commit(confirmItemField, module.confirmItemName);
        commit(sortingKeywordField, module.sortingKeyword);
        commit(passwordField, module.password);
        commit(loginCommandField, module.loginCommand);
    }

    private static void commit(Field field, StringSetting setting) {
        if (!java.util.Objects.equals(setting.getText(), field.text)) setting.setText(field.text);
    }

    private static String normalizeLore(String text) {
        if (text == null || text.isBlank()) return "";
        List<String> parts = new ArrayList<>();
        for (String part : text.split(";")) if (!part.trim().isEmpty()) parts.add(part.trim());
        return String.join(";", parts);
    }

    private static Double parseDouble(String text) {
        if (text == null || text.isBlank() || text.equals("-") || text.equals(".")) return null;
        try {
            return Double.parseDouble(text.replace(",", "."));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Integer parseInt(String text) {
        Double v = parseDouble(text);
        return v == null ? null : Math.max(0, v.intValue());
    }

    private static String numberText(double v) {
        return Math.floor(v) == v ? String.valueOf((long) v) : String.format(Locale.US, "%.2f", v);
    }

    private static String displayName(PriceEntry entry) {
        if (entry == null) return "Unknown";
        if (entry.getName() != null && !entry.getName().isEmpty()) return entry.getName();
        return entry.getMaterial() != null && !entry.getMaterial().isEmpty() ? entry.getMaterial() : "Unknown";
    }

    static boolean isCostume(PriceEntry entry) {
        if (entry == null || entry.getName() == null) return false;
        return ItemStackExtractor.toReadablePlain(entry.getName()).toLowerCase().contains("kostium");
    }

    private static boolean isExpiringItem(PriceEntry entry) {
        if (entry == null || entry.getName() == null) return false;
        String n = ItemStackExtractor.toReadablePlain(entry.getName()).toLowerCase().trim();
        return n.startsWith("pet ") || n.startsWith("kostium ") || n.contains("zwierzątko") || n.contains("zwierzatko") || n.contains("kostium");
    }

    private static String price(double value) {
        return value <= 0.0 ? "$0" : "$" + Math.round(value);
    }

    private static String limitText(PriceEntry entry) {
        String buy = entry.isBuyEnabled() ? translate("Buy") + ": " + entry.getMinBuyCount() : "";
        String sell = entry.isSellEnabled() ? translate("Sell") + ": " + entry.getMinSellCount() : "";
        if (!buy.isEmpty() && !sell.isEmpty()) return buy + " | " + sell;
        if (!buy.isEmpty()) return buy;
        if (!sell.isEmpty()) return sell;
        return translate("No Limits Set");
    }

    private static String enchantText(PriceEntry entry) {
        if (entry.getEnchantments().isEmpty()) return translate("No Enchantments required");
        StringBuilder b = new StringBuilder();
        int i = 0;
        for (Map.Entry<String, Integer> e : entry.getEnchantments().entrySet()) {
            if (i++ > 0) b.append(", ");
            b.append(e.getKey()).append(" ").append(e.getValue());
            if (i == 2 && entry.getEnchantments().size() > 2) {
                b.append(" +").append(entry.getEnchantments().size() - 2);
                break;
            }
        }
        return b.toString();
    }

    private static void drawItem(DrawContext c, ItemStack stack, float x, float y, float scale) {
        c.getMatrices().pushMatrix();
        c.getMatrices().translate(x, y);
        c.getMatrices().scale(scale, scale);
        c.drawItem(stack, 0, 0);
        c.getMatrices().popMatrix();
    }

    private static ItemStack iconStack(PriceEntry entry) {
        if (entry == null) return Items.BARRIER.getDefaultStack();
        try {
            ItemStack cached = entry.getCachedIconStack();
            if (cached != null && !cached.isEmpty()) return cached;
            String mat = entry.getMaterial();
            if (mat == null || mat.isEmpty()) return Items.BARRIER.getDefaultStack();
            if (!mat.contains(":")) mat = "minecraft:" + mat;
            ItemStack stack = Registries.ITEM.get(Identifier.of(mat)).getDefaultStack().copy();
            if (stack.isEmpty()) stack = Items.BARRIER.getDefaultStack();
            if (entry.getCustomModelData() != null)
                stack.set(DataComponentTypes.CUSTOM_MODEL_DATA,
                        new CustomModelDataComponent(List.of((float) entry.getCustomModelData()), List.of(), List.of(), List.of()));
            if (entry.getDyeColor() != null)
                stack.set(DataComponentTypes.DYED_COLOR, new DyedColorComponent(entry.getDyeColor()));
            entry.setCachedIconStack(stack);
            return stack;
        } catch (Exception e) {
            return Items.BARRIER.getDefaultStack();
        }
    }
}
