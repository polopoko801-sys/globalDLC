package thunder.hack.gui.misc;

import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.input.CharInput;
import net.minecraft.client.input.KeyInput;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.LoreComponent;
import net.minecraft.item.ItemStack;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;
import thunder.hack.bk.systems.setting.settings.rynek.PriceEntry;
import thunder.hack.bk.utility.inventory.ItemStackExtractor;
import thunder.hack.features.modules.client.HudEditor;
import thunder.hack.gui.font.BkFonts;
import thunder.hack.gui.font.FontRenderer;
import thunder.hack.utility.render.BkLiquidGlass;
import thunder.hack.utility.render.Render2DEngine;
import thunder.hack.utility.render.ScreenCapture;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * BKClient's QuickAddScreen ({@code ui/menu/rynek/QuickAddScreen}, MIT, bkubiakdev): Ctrl+A over an item in a
 * container opens a popup beside the container - the item with its name and lore, Buy price and Sell price
 * fields, then "Add to registry" or "Cancel". The container stays drawn behind it, dimmed.
 */
public class QuickAddScreen extends Screen {
    private static final float W = 140f, PAD = 8f, ROW = 20f, BTN = 18f;
    private static final Color TEXT = new Color(238, 239, 245);

    private final Screen parent;
    private final PriceEntry entry;
    private final ItemStack stack;
    private final String displayName;
    private final List<String> lore = new ArrayList<>();
    private final Field buy, sell;
    /** Buy, Sell, then a minimum per lore percent (swords) and minimum days left (pets / costumes). */
    private final List<Field> fields = new ArrayList<>();
    private Field daysField;
    private Field focused;
    private float px, py, ph;
    private final long openedAt = System.currentTimeMillis();

    private static final class Field {
        final String label;
        /** The lore stat this field sets a minimum for (null for prices and days). */
        String percentKey;
        String text;
        float x, y, w, h;

        Field(String label, double value) {
            this.label = label;
            this.text = value > 0 ? format(value) : "";
        }

        boolean hit(double mx, double my) {
            return mx >= x && mx <= x + w && my >= y && my <= y + h;
        }
    }

    public QuickAddScreen(Screen parent, PriceEntry entry, ItemStack stack) {
        super(Text.of("Quick Add"));
        this.parent = parent;
        this.entry = entry;
        this.stack = stack.copy();
        this.displayName = ItemStackExtractor.toReadablePlain(stack.getName());
        LoreComponent l = stack.get(DataComponentTypes.LORE);
        if (l != null)
            for (Text line : l.lines()) {
                if (ItemStackExtractor.shouldSkipLoreLine(line)) continue;
                String readable = ItemStackExtractor.toReadablePlain(line);
                if (!readable.isEmpty()) lore.add(readable);
            }
        buy = new Field("Cena zakupu", entry.getMaxPrice());
        sell = new Field("Cena sprzedazy", entry.getSellPrice());
        fields.add(buy);
        fields.add(sell);
        List<String> legacy = new ArrayList<>();
        if (l != null) for (Text line : l.lines()) legacy.add(ItemStackExtractor.toLegacy(line));
        // costumes: only buy price, sell price and minimum days - no stat percentages
        boolean costume = displayName.toLowerCase(Locale.ROOT).contains("kostium")
                || lore.stream().anyMatch(s -> s.toLowerCase(Locale.ROOT).contains("kostium"));
        // swords and other stat items: a minimum for every "label N%" line, filled with this item's own value
        int n = 0;
        if (!costume) for (var e : thunder.hack.bk.systems.modules.modules.bkmods.automarket.LorePercents.read(legacy).entrySet()) {
            if (n++ >= 4) break;
            Double current = entry.getMinPercents().getOrDefault(e.getKey(), e.getValue());
            Field f = new Field("Min " + e.getKey() + " %", current);
            f.percentKey = e.getKey();
            fields.add(f);
        }
        // pets and costumes: minimum days left, filled with what this one has
        Integer days = null;
        for (String line : legacy) {
            Integer d = thunder.hack.bk.systems.modules.modules.bkmods.automarket.AnarchiaPetExpiry.daysLeft(line);
            if (d != null) { days = d; break; }
        }
        // only pets and costumes expire: an ordinary item with a "Pozostało: 5d"-style line gets no days field
        boolean petOrCostume = costume
                || thunder.hack.bk.systems.modules.modules.bkmods.automarket.AnarchiaPetExpiry.isPetOrCostume(displayName)
                || legacy.stream().anyMatch(thunder.hack.bk.systems.modules.modules.bkmods.automarket.AnarchiaPetExpiry::isPetOrCostume);
        if (petOrCostume) {
            Integer start = entry.getMinDaysLeft() != null ? entry.getMinDaysLeft() : days;
            daysField = new Field("Minimum dni", start == null ? 0 : start);
            fields.add(daysField);
        }
        focused = buy;
    }

    private static String format(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.format(Locale.ROOT, "%.2f", v);
    }

    /** "1500", "1,5k", "2.5m" -> number; empty -> 0; garbage -> NaN. */
    private static double parse(String s) {
        String t = s.trim().toLowerCase(Locale.ROOT).replace(',', '.').replace(" ", "");
        if (t.isEmpty()) return 0;
        double mul = 1;
        if (t.endsWith("k")) { mul = 1_000; t = t.substring(0, t.length() - 1); }
        else if (t.endsWith("m")) { mul = 1_000_000; t = t.substring(0, t.length() - 1); }
        try {
            return Double.parseDouble(t) * mul;
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    private float headerH() {
        return lore.isEmpty() ? 32f : 32f + Math.min(lore.size(), 3) * 8f;
    }

    @Override
    public void resize(int width, int height) {
        super.resize(width, height);
        if (parent != null) parent.resize(width, height);
    }

    @Override
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
        // the container is the background (drawn in render)
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        if (parent != null) {
            parent.renderBackground(ctx, -1, -1, delta);
            parent.render(ctx, -1, -1, delta);
        }
        ScreenCapture.captureFrame();
        ctx.fill(0, 0, width, height, 0x64000000);

        ph = Math.max(130f, headerH() + fields.size() * ROW + 8f + 2 * (BTN + 4f) + 6f);
        if (parent instanceof HandledScreen<?> hs) {
            var acc = (thunder.hack.injection.accesors.BkHandledScreenAccessor) hs;
            px = acc.getX() + acc.getBackgroundWidth() + 5f;
            py = acc.getY() + acc.getBackgroundHeight() / 2f - ph / 2f;
            if (px + W > width) px = width - W - 5f;
            py = Math.clamp(py, 5f, Math.max(5f, height - ph - 5f));
        } else {
            px = width / 2f - W / 2f;
            py = height / 2f - ph / 2f;
        }

        // pops in with a small overshoot
        float t = Math.min(1f, (System.currentTimeMillis() - openedAt) / 220f);
        float c1 = 1.70158f, u = t - 1f, s = 0.88f + 0.12f * (1f + (c1 + 1f) * u * u * u + c1 * u * u);
        var m = ctx.getMatrices();
        m.pushMatrix();
        m.translate(px + W / 2f, py + ph / 2f);
        m.scale(s, s);
        m.translate(-(px + W / 2f), -(py + ph / 2f));
        try {
            drawPopup(ctx, mouseX, mouseY);
        } finally {
            m.popMatrix();
        }
    }

    private void drawPopup(DrawContext ctx, int mx, int my) {
        Color acc = HudEditor.getColor(0);
        BkLiquidGlass.panel(ctx, px, py, W, ph, 8f, 1f);

        // header: item, "Quick Add", name, up to three lore lines
        float hy = py;
        ctx.getMatrices().pushMatrix();
        ctx.getMatrices().translate(px + 8f, hy + 7f);
        ctx.getMatrices().scale(1.1f, 1.1f);
        ctx.drawItem(stack, 0, 0);
        ctx.getMatrices().popMatrix();
        FontRenderer title = BkFonts.SEMIBOLD.get(8f), name = BkFonts.MEDIUM.get(7f), small = BkFonts.REGULAR.get(6f);
        title.drawString(ctx, "Quick Add", px + 30f, hy + 6f, acc.getRGB());
        name.drawString(ctx, clip(displayName, name, W - 35f), px + 30f, hy + 16f, TEXT.getRGB());
        float ly = hy + 26f;
        for (int i = 0; i < Math.min(lore.size(), 3); i++) {
            small.drawString(ctx, clip(lore.get(i), small, W - 35f), px + 30f, ly, new Color(238, 239, 245, 170).getRGB());
            ly += 8f;
        }
        float y = hy + headerH();
        Render2DEngine.drawRect(ctx, px, y - 0.5f, W, 0.5f, new Color(255, 255, 255, 15));

        y += 4f;
        for (Field f : fields) y = field(ctx, f, px + PAD, y, W - 2 * PAD, mx, my);
        Render2DEngine.drawRect(ctx, px + PAD, y + 2f, W - 2 * PAD, 0.5f, new Color(255, 255, 255, 18));
        y += 6f;
        addY = y;
        button(ctx, "Add to registry", true, px + PAD, y, W - 2 * PAD, mx, my);
        cancelY = y + BTN + 4f;
        button(ctx, "Cancel", false, px + PAD, cancelY, W - 2 * PAD, mx, my);
    }

    private float addY, cancelY;

    private float field(DrawContext ctx, Field f, float x, float y, float w, int mx, int my) {
        FontRenderer lf = BkFonts.MEDIUM.get(6.5f), vf = BkFonts.MEDIUM.get(6.5f);
        lf.drawString(ctx, clip(f.label, lf, w - 66f), x, y + 6f, new Color(172, 175, 192).getRGB());
        float fw = 62f, fx = x + w - fw, fh = 14f, fy = y + 2f;
        f.x = fx; f.y = fy; f.w = fw; f.h = fh;
        boolean focus = focused == f, bad = Double.isNaN(parse(f.text));
        Color border = bad ? new Color(240, 85, 90) : focus ? HudEditor.getColor(0) : new Color(255, 255, 255, 30);
        Render2DEngine.drawRoundSmooth(ctx, fx - 0.5f, fy - 0.5f, fw + 1f, fh + 1f, 4.5f, Render2DEngine.injectAlpha(border, focus || bad ? 200 : 60));
        Render2DEngine.drawRoundSmooth(ctx, fx, fy, fw, fh, 4f, f.hit(mx, my) || focus ? new Color(30, 30, 36, 235) : new Color(20, 20, 26, 225));
        String shown = f.text.isEmpty() && !focus ? "0" : f.text;
        float tx = fx + (fw - vf.getStringWidth(shown)) / 2f, ty = fy + (fh - vf.getFontHeight("0")) / 2f;
        vf.drawString(ctx, shown, tx, ty, (f.text.isEmpty() && !focus ? new Color(238, 239, 245, 90) : TEXT).getRGB());
        if (focus && (System.currentTimeMillis() / 500) % 2 == 0) {
            float cx = (f.text.isEmpty() ? fx + fw / 2f : tx + vf.getStringWidth(f.text)) + 0.5f;
            Render2DEngine.drawRect(ctx, cx, fy + 3f, 0.6f, fh - 6f, TEXT);
        }
        return y + ROW;
    }

    private void button(DrawContext ctx, String label, boolean primary, float x, float y, float w, int mx, int my) {
        boolean hov = mx >= x && mx <= x + w && my >= y && my <= y + BTN;
        Color acc = HudEditor.getColor(0);
        Color bg = primary ? Render2DEngine.injectAlpha(acc, hov ? 230 : 190) : new Color(255, 255, 255, hov ? 30 : 16);
        Render2DEngine.drawRoundSmooth(ctx, x, y, w, BTN, 5f, bg);
        FontRenderer f = BkFonts.MEDIUM.get(7f);
        // check / cross glyph drawn as strokes, then the label
        float gx = x + 10f, gy = y + BTN / 2f;
        int ink = Color.WHITE.getRGB();
        if (primary) {
            Render2DEngine.drawThickLine(ctx, gx - 2.5f, gy, gx - 0.6f, gy + 2f, ink, 1.3f);
            Render2DEngine.drawThickLine(ctx, gx - 0.6f, gy + 2f, gx + 3f, gy - 2.2f, ink, 1.3f);
        } else {
            Render2DEngine.drawThickLine(ctx, gx - 2.2f, gy - 2.2f, gx + 2.2f, gy + 2.2f, ink, 1.2f);
            Render2DEngine.drawThickLine(ctx, gx - 2.2f, gy + 2.2f, gx + 2.2f, gy - 2.2f, ink, 1.2f);
        }
        f.drawString(ctx, label, x + 20f, y + (BTN - f.getFontHeight(label)) / 2f, ink);
    }

    private static String clip(String s, FontRenderer f, float maxW) {
        if (f.getStringWidth(s) <= maxW) return s;
        while (s.length() > 1 && f.getStringWidth(s + "...") > maxW) s = s.substring(0, s.length() - 1);
        return s + "...";
    }

    private void add() {
        double b = parse(buy.text), s = parse(sell.text);
        if (Double.isNaN(b) || Double.isNaN(s) || b < 0 || s < 0) {
            thunder.hack.utility.UiSounds.play(thunder.hack.utility.UiSounds.Sound.TAP, 0.5f);
            return;
        }
        entry.setMaxPrice(b);
        entry.setSellPrice(s);
        entry.setBuyEnabled(true);
        entry.setSellEnabled(s > 0.0);
        java.util.Map<String, Double> minimums = new java.util.LinkedHashMap<>();
        for (Field f : fields) {
            if (f.percentKey == null) continue;
            double v = parse(f.text);
            if (!Double.isNaN(v) && v > 0) minimums.put(f.percentKey, v);
        }
        entry.setMinPercents(minimums);
        if (daysField != null) {
            double d = parse(daysField.text);
            entry.setMinDaysLeft(Double.isNaN(d) || d <= 0 ? null : (int) Math.round(d));
            // every pet / costume copy has its own CustomModelData: match it by name and lore instead
            entry.setIgnoreCustomModelData(true);
        }
        thunder.hack.features.modules.misc.automarket.AutoMarketModule.market().addEntry(entry);
        thunder.hack.core.Managers.NOTIFICATION.publicity("Auto Rynek", "Dodano: " + displayName,
                3, thunder.hack.gui.notification.Notification.Type.SUCCESS);
        close();
    }

    @Override
    public boolean mouseClicked(Click click, boolean doubled) {
        double mx = click.x(), my = click.y();
        if (click.button() != 0) return true;
        for (Field f : fields) if (f.hit(mx, my)) { focused = f; return true; }
        float bx = px + PAD, bw = W - 2 * PAD;
        if (mx >= bx && mx <= bx + bw && my >= addY && my <= addY + BTN) { add(); return true; }
        if (mx >= bx && mx <= bx + bw && my >= cancelY && my <= cancelY + BTN) { close(); return true; }
        if (mx < px || mx > px + W || my < py || my > py + ph) close();
        return true;
    }

    @Override
    public boolean keyPressed(KeyInput input) {
        int key = input.key();
        if (key == GLFW.GLFW_KEY_ESCAPE) { close(); return true; }
        if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) { add(); return true; }
        if (key == GLFW.GLFW_KEY_TAB) { focused = fields.get((fields.indexOf(focused) + 1) % fields.size()); return true; }
        if (key == GLFW.GLFW_KEY_BACKSPACE && focused != null && !focused.text.isEmpty()) {
            focused.text = focused.text.substring(0, focused.text.length() - 1);
            return true;
        }
        if (key == GLFW.GLFW_KEY_V && (input.modifiers() & GLFW.GLFW_MOD_CONTROL) != 0 && focused != null) {
            String clip = client.keyboard.getClipboard();
            if (clip != null) focused.text = focused.text + clip.replaceAll("[^0-9.,kKmM]", "");
            return true;
        }
        return true;
    }

    @Override
    public boolean charTyped(CharInput input) {
        if (focused == null) return true;
        String s = new String(Character.toChars(input.codepoint()));
        for (char ch : s.toCharArray())
            if ((Character.isDigit(ch) || ch == '.' || ch == ',' || ch == 'k' || ch == 'K' || ch == 'm' || ch == 'M')
                    && focused.text.length() < 14)
                focused.text += ch;
        return true;
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    @Override
    public void close() {
        client.setScreen(parent);
    }
}
