package thunder.hack.features.hud.impl;

import net.minecraft.client.gui.DrawContext;
import thunder.hack.bk.systems.modules.modules.bkmods.AutoMarketHistoryManager;
import thunder.hack.features.hud.HudElement;
import thunder.hack.features.modules.client.HudEditor;
import thunder.hack.gui.font.FontRenderers;
import thunder.hack.setting.Setting;
import thunder.hack.utility.render.BkLiquidGlass;
import thunder.hack.utility.render.Render2DEngine;

import java.awt.Color;
import java.util.List;

/**
 * BK Client's Auto Rynek panel: how much this session spent, how many items it bought, the sale profit, how long it
 * has been running, and the purchases with their icon and price.
 *
 * <p>The purchase list stretches downward with every buy \u2014 nothing that happened earlier gets cut off \u2014 and
 * only stops at the bottom edge of the screen; whatever no longer fits is counted in a footer line.
 */
public class AutoRynekHud extends HudElement {
    public AutoRynekHud() {
        super("AutoRynekHud", 160, 90, 0.01f, 0.12f);
        // on out of the box, top-left - like BK's panel; can be switched off / moved in the HUD editor
        setEnabled(true);
    }

    private final Setting<Boolean> liquidGlass = new Setting<>("LiquidGlass", true);
    private final Setting<Boolean> onlyWhenRunning = new Setting<>("OnlyWhenRunning", false);
    /** Grow with every purchase, so the whole session stays visible. */
    private final Setting<Boolean> showAll = new Setting<>("ShowAll", true);
    /** With ShowAll off: how many of the newest purchases to draw. */
    private final Setting<Integer> rows = new Setting<>("Rows", 8, 1, 40, v -> !showAll.getValue());

    private static final float W = 160f, PAD = 6f, RADIUS = 6f, LINE = 10f, ROW = 13f;
    private static final java.util.regex.Pattern COLOR = java.util.regex.Pattern.compile("§.");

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
        float statsH = LINE * (sold > 0 ? 4 : 3);
        // The list grows downward; rows that would run past the bottom of the screen are left out (and counted).
        float listTop = y + PAD + 11f + statsH + 4f;
        int fits = Math.max(0, (int) ((mc.getWindow().getScaledHeight() - listTop - PAD - 3f) / ROW));
        int shownRows = Math.min(wanted, fits);
        int hiddenRows = wanted - shownRows;
        float H = PAD + 11f + statsH + (wanted > 0 ? 4f : 0f) + shownRows * ROW
                + (hiddenRows > 0 ? LINE : 0f) + PAD;

        if (liquidGlass.getValue()) {
            BkLiquidGlass.panel(context, x, y, W, H, RADIUS, 1f);
        } else {
            Render2DEngine.drawRoundSmooth(context, x - 0.5f, y - 0.5f, W + 1f, H + 1f, RADIUS + 0.5f, new Color(32, 32, 32));
            Render2DEngine.drawRoundSmooth(context, x, y, W, H, RADIUS, new Color(12, 12, 12, 217));
        }

        var font = FontRenderers.sf_medium_mini;
        Color acc = HudEditor.getColor(0);
        Color label = new Color(172, 175, 192);
        int white = Color.WHITE.getRGB();

        // header: title left, scanner state right
        font.drawString(context, "Auto Rynek", x + PAD, y + PAD, acc.getRGB());
        String state = running ? "SKANUJE" : "STOP";
        font.drawString(context, state, x + W - PAD - font.getStringWidth(state), y + PAD,
                (running ? new Color(80, 220, 120) : new Color(150, 150, 160)).getRGB());

        float ly = y + PAD + 11f;
        row(context, font, x, ly, "Kupiono", bought + " szt.", label.getRGB(), white);
        ly += LINE;
        row(context, font, x, ly, "Wydano", AutoMarketHistoryManager.formatPrice(spent) + "$", label.getRGB(),
                new Color(255, 120, 110).getRGB());
        ly += LINE;
        if (sold > 0) {
            row(context, font, x, ly, "Zysk (" + sold + " sprz.)", (profit >= 0 ? "+" : "") + AutoMarketHistoryManager.formatPrice(profit) + "$",
                    label.getRGB(), (profit >= 0 ? new Color(80, 220, 120) : new Color(255, 120, 110)).getRGB());
            ly += LINE;
        }
        long secs = Math.max(0, runMs / 1000);
        String time = secs >= 3600 ? String.format("%d:%02d:%02d", secs / 3600, secs / 60 % 60, secs % 60)
                : String.format("%02d:%02d", secs / 60, secs % 60);
        row(context, font, x, ly, "Czas", time, label.getRGB(), white);
        ly += LINE;

        if (wanted > 0) {
            Render2DEngine.drawRect(context, x + PAD, ly + 1f, W - PAD * 2f, 0.5f, new Color(255, 255, 255, 25));
            ly += 4f;
            for (int i = 0; i < shownRows; i++) {
                AutoMarketHistoryManager.HistoryEntry e = history.get(i);
                float iy = ly + i * ROW;
                if (e.stack() != null && !e.stack().isEmpty()) {
                    var m = context.getMatrices();
                    m.pushMatrix();
                    m.translate(x + PAD, iy);
                    m.scale(0.75f, 0.75f);
                    context.drawItem(e.stack(), 0, 0);
                    m.popMatrix();
                }
                String price = AutoMarketHistoryManager.formatPrice(e.price()) + "$";
                float priceW = font.getStringWidth(price);
                float nameX = x + PAD + 15f;
                String name = COLOR.matcher(e.name() == null ? "?" : e.name()).replaceAll("");
                if (e.count() > 1) name = e.count() + "x " + name;
                float maxName = x + W - PAD - priceW - 4f - nameX;
                while (name.length() > 1 && font.getStringWidth(name) > maxName) name = name.substring(0, name.length() - 2) + "…";
                font.drawString(context, name, nameX, iy + 3f, white);
                font.drawString(context, price, x + W - PAD - priceW, iy + 3f, new Color(255, 200, 90).getRGB());
            }
            if (hiddenRows > 0) {
                String more = "+" + hiddenRows + " wcze\u015bniej";
                font.drawString(context, more, x + W - PAD - font.getStringWidth(more),
                        ly + shownRows * ROW + 2f, new Color(140, 143, 158).getRGB());
            }
        }

        setBounds(x, y, W, H);
    }

    private static void row(DrawContext context, thunder.hack.gui.font.FontRenderer font, float x, float y,
                            String key, String value, int keyColor, int valueColor) {
        font.drawString(context, key, x + PAD, y, keyColor);
        font.drawString(context, value, x + W - PAD - font.getStringWidth(value), y, valueColor);
    }
}
