package thunder.hack.features.hud.impl;

import net.minecraft.client.gui.DrawContext;
import thunder.hack.bk.systems.modules.modules.bkmods.AutoMarketHistoryManager;
import thunder.hack.features.hud.HudElement;
import thunder.hack.features.modules.client.HudEditor;
import thunder.hack.gui.font.BkFonts;
import thunder.hack.gui.font.FontRenderer;
import thunder.hack.setting.Setting;
import thunder.hack.utility.render.BkLiquidGlass;
import thunder.hack.utility.render.GombalLogo;
import thunder.hack.utility.render.Render2DEngine;

import java.awt.Color;
import java.util.List;

/**
 * The Auto Rynek panel: a header with the logo, the title and a live state pill (pulsing green while it scans),
 * four tiles - bought, spent, profit, time - and the purchases below, each with its item in a small square and the
 * price in a pill. The list grows with every buy and stops at the bottom of the screen ("+N wcześniej").
 */
public class AutoRynekHud extends HudElement {
    public AutoRynekHud() {
        super("AutoRynekHud", 172, 90, 0.01f, 0.12f);
        setEnabled(true);
    }

    private final Setting<Boolean> liquidGlass = new Setting<>("LiquidGlass", true);
    private final Setting<Boolean> onlyWhenRunning = new Setting<>("OnlyWhenRunning", false);
    private final Setting<Boolean> showAll = new Setting<>("ShowAll", true);
    private final Setting<Integer> rows = new Setting<>("Rows", 8, 1, 40, v -> !showAll.getValue());

    private static final float W = 172f, PAD = 7f, RADIUS = 8f, HEAD = 24f, TILE_H = 24f, GAP = 4f, ROW = 15f;
    private static final java.util.regex.Pattern COLOR = java.util.regex.Pattern.compile("§.");
    private static final Color GREEN = new Color(76, 217, 100), RED = new Color(255, 105, 97), MUTED = new Color(150, 153, 170);

    public void onRender2D(DrawContext context) {
        super.onRender2D(context);
        if (fullNullCheck()) return;

        AutoMarketHistoryManager h = AutoMarketHistoryManager.getInstance();
        var market = thunder.hack.features.modules.misc.automarket.AutoMarketModule.marketOrNull();
        boolean running = market != null && market.getAutoMarketController().isActive();
        if (onlyWhenRunning.getValue() && !running) return;

        int bought = h == null ? 0 : h.getBoughtCount();
        int sold = h == null ? 0 : h.getSoldCount();
        double spent = h == null ? 0 : h.getTotalSpent();
        double profit = h == null ? 0 : h.getTotalProfit();
        long runMs = h == null ? 0 : h.runTimeMs(running);
        List<AutoMarketHistoryManager.HistoryEntry> history = h == null ? List.of() : h.getHistory();
        int wanted = showAll.getValue() ? history.size() : Math.min(rows.getValue(), history.size());

        float x = getPosX(), y = getPosY();
        float tilesTop = y + HEAD + 4f;
        float listTop = tilesTop + TILE_H * 2f + GAP + 8f + (wanted > 0 ? 11f : 0f);
        int fits = Math.max(0, (int) ((mc.getWindow().getScaledHeight() - listTop - PAD - 10f) / ROW));
        int shown = Math.min(wanted, fits);
        int hidden = wanted - shown;
        float H = (listTop - y) + shown * ROW + (hidden > 0 ? 10f : 0f) + PAD - (wanted > 0 ? 0f : 4f);

        if (liquidGlass.getValue()) BkLiquidGlass.panel(context, x, y, W, H, RADIUS, 1f);
        else {
            Render2DEngine.drawRoundSmooth(context, x - 0.6f, y - 0.6f, W + 1.2f, H + 1.2f, RADIUS + 0.6f, new Color(60, 60, 72));
            Render2DEngine.drawRoundSmooth(context, x, y, W, H, RADIUS, new Color(14, 14, 17, 235));
        }

        Color acc = HudEditor.getColor(0);
        FontRenderer title = BkFonts.SEMIBOLD.get(8f), small = BkFonts.MEDIUM.get(5.5f), value = BkFonts.SEMIBOLD.get(7.5f),
                rowFont = BkFonts.MEDIUM.get(6.5f), priceFont = BkFonts.SEMIBOLD.get(6f);

        // header: logo chip, title, state pill
        Render2DEngine.drawRound(context, x + PAD, y + PAD, 14f, 14f, 4f, Render2DEngine.injectAlpha(acc, 70));
        GombalLogo.draw(context, x + PAD + 2f, y + PAD + 2f, 10f, 1f);
        title.drawString(context, "Auto Rynek", x + PAD + 19f, y + PAD + 7f - title.getCapCenter(), Color.WHITE.getRGB());
        String state = running ? "SKANUJE" : "STOP";
        float pw = small.getStringWidth(state) + 16f, px = x + W - PAD - pw, py = y + PAD + 1.5f;
        Color stateCol = running ? GREEN : MUTED;
        Render2DEngine.drawRound(context, px, py, pw, 11f, 5.5f, Render2DEngine.injectAlpha(stateCol, 40));
        float pulse = running ? 0.55f + 0.45f * (float) Math.abs(Math.sin(System.currentTimeMillis() / 400.0)) : 1f;
        Render2DEngine.drawRound(context, px + 4.5f, py + 3.5f, 4f, 4f, 2f, Render2DEngine.injectAlpha(stateCol, Math.round(255 * pulse)));
        small.drawString(context, state, px + 11f, py + 5.5f - small.getCapCenter(), stateCol.getRGB());
        Render2DEngine.drawRect(context, x + PAD, y + HEAD, W - PAD * 2f, 0.6f, new Color(255, 255, 255, 22));

        // tiles
        float tw = (W - PAD * 2f - GAP) / 2f;
        long secs = Math.max(0, runMs / 1000);
        String time = secs >= 3600 ? String.format("%d:%02d:%02d", secs / 3600, secs / 60 % 60, secs % 60)
                : String.format("%02d:%02d", secs / 60, secs % 60);
        tile(context, x + PAD, tilesTop, tw, "KUPIONO", bought + " szt.", Color.WHITE, small, value);
        tile(context, x + PAD + tw + GAP, tilesTop, tw, "WYDANO", AutoMarketHistoryManager.formatPrice(spent) + "$", RED, small, value);
        tile(context, x + PAD, tilesTop + TILE_H + GAP, tw, sold > 0 ? "ZYSK (" + sold + ")" : "ZYSK",
                (profit > 0 ? "+" : "") + AutoMarketHistoryManager.formatPrice(profit) + "$", profit >= 0 ? GREEN : RED, small, value);
        tile(context, x + PAD + tw + GAP, tilesTop + TILE_H + GAP, tw, "CZAS", time, Color.WHITE, small, value);

        // purchases
        if (wanted > 0) {
            float ly = tilesTop + TILE_H * 2f + GAP + 8f;
            small.drawString(context, "OSTATNIE ZAKUPY", x + PAD + 1f, ly + 3f - small.getCapCenter(), MUTED.getRGB());
            ly += 11f;
            for (int i = 0; i < shown; i++) {
                AutoMarketHistoryManager.HistoryEntry e = history.get(i);
                float iy = ly + i * ROW;
                if (i % 2 == 0) Render2DEngine.drawRound(context, x + PAD - 2f, iy, W - PAD * 2f + 4f, ROW - 1f, 4f, new Color(255, 255, 255, 9));
                Render2DEngine.drawRound(context, x + PAD, iy + 1.5f, 11f, 11f, 3f, new Color(255, 255, 255, 18));
                if (e.stack() != null && !e.stack().isEmpty()) {
                    var m = context.getMatrices();
                    m.pushMatrix();
                    m.translate(x + PAD + 0.5f, iy + 2f);
                    m.scale(0.625f, 0.625f);
                    context.drawItem(e.stack(), 0, 0);
                    m.popMatrix();
                }
                String price = AutoMarketHistoryManager.formatPrice(e.price()) + "$";
                float priceW = priceFont.getStringWidth(price) + 8f;
                float pX = x + W - PAD - priceW;
                Render2DEngine.drawRound(context, pX, iy + 2.5f, priceW, 9f, 4.5f, Render2DEngine.injectAlpha(acc, 45));
                priceFont.drawString(context, price, pX + 4f, iy + 7f - priceFont.getCapCenter(), acc.getRGB());
                String name = COLOR.matcher(e.name() == null ? "?" : e.name()).replaceAll("");
                if (e.count() > 1) name = e.count() + "× " + name;
                float nameX = x + PAD + 15f, maxName = pX - 4f - nameX;
                while (name.length() > 1 && rowFont.getStringWidth(name) > maxName) name = name.substring(0, name.length() - 2) + "…";
                rowFont.drawString(context, name, nameX, iy + 7f - rowFont.getCapCenter(), Color.WHITE.getRGB());
            }
            if (hidden > 0) {
                String more = "+" + hidden + " wcześniej";
                small.drawString(context, more, x + W - PAD - small.getStringWidth(more), ly + shown * ROW + 4f - small.getCapCenter(), MUTED.getRGB());
            }
        }

        setBounds(x, y, W, H);
    }

    private static void tile(DrawContext context, float x, float y, float w, String label, String value, Color valueColor,
                             FontRenderer small, FontRenderer big) {
        Render2DEngine.drawRound(context, x, y, w, TILE_H, 5f, new Color(255, 255, 255, 14));
        small.drawString(context, label, x + 6f, y + 6f - small.getCapCenter(), MUTED.getRGB());
        String v = value;
        while (v.length() > 1 && big.getStringWidth(v) > w - 12f) v = v.substring(0, v.length() - 1);
        big.drawString(context, v, x + 6f, y + 16f - big.getCapCenter(), valueColor.getRGB());
    }
}
