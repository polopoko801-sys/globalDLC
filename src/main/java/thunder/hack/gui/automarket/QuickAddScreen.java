package thunder.hack.gui.automarket;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.gui.Click;
import net.minecraft.client.input.CharInput;
import net.minecraft.client.input.KeyInput;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.LoreComponent;
import net.minecraft.item.ItemStack;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;
import thunder.hack.gui.font.FontRenderers;
import thunder.hack.core.manager.client.ModuleManager;
import thunder.hack.market.setting.PriceEntry;
import thunder.hack.market.util.HandledScreenAccessor;
import thunder.hack.market.util.ItemStackExtractor;
import thunder.hack.utility.render.Render2DEngine;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * BK's quick-add table: Ctrl + A on an item inside an open container. The item's icon, name and lore on top,
 * the buy and sell price right under them, then Add to registry / Cancel. It is a popup beside the container
 * rather than a full window, exactly like BK's QuickAddScreen - the container stays visible behind it, so the
 * item you are pricing does not vanish while you type a number.
 */
public class QuickAddScreen extends Screen {
    private static final float W = 214f;
    private static final float PAD = 12f;
    private static final float HEADER = 46f;
    private static final float ROW = 30f;
    private static final float BTN = 24f;

    private static final Color PANEL = new Color(16, 16, 20, 236);
    private static final Color TEXT = new Color(236, 236, 240);
    private static final Color TEXT_DIM = new Color(150, 150, 158);
    private static final Color ACCENT = new Color(255, 95, 95);
    private static final Color TRACK = new Color(255, 255, 255, 26);

    private final Screen parent;
    private final PriceEntry entry;
    private final ItemStack stack;
    private final List<String> lore = new ArrayList<>();

    private float px, py, ph;
    private double buy, sell;
    private int dragging = -1;

    private QuickAddScreen(Screen parent, PriceEntry entry, ItemStack stack) {
        super(Text.literal("Quick Add"));
        this.parent = parent;
        this.entry = entry;
        this.stack = stack;
        this.buy = entry.getMaxPrice();
        this.sell = entry.getSellPrice();
        if (stack != null && !stack.isEmpty()) {
            LoreComponent component = stack.get(DataComponentTypes.LORE);
            if (component != null) {
                for (Text line : component.lines()) {
                    if (ItemStackExtractor.shouldSkipLoreLine(line)) continue;
                    String readable = ItemStackExtractor.toReadablePlain(line).trim();
                    if (!readable.isEmpty()) lore.add(readable);
                }
            }
        }
    }

    /** Opens the table for an entry picked up inside a container. */
    public static void open(PriceEntry entry, ItemStack stack) {
        var mc = net.minecraft.client.MinecraftClient.getInstance();
        if (mc == null) return;
        mc.setScreen(new QuickAddScreen(mc.currentScreen, entry, stack));
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    private float headerHeight() {
        return HEADER + Math.min(lore.size(), 3) * 9f;
    }

    private double buyMax() {
        return Math.max(1000.0, Math.max(entry.getMaxPrice(), entry.getSellPrice()) * 4.0);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        // the container stays behind the popup, like BK: you still see which slot you are pricing
        if (parent != null) parent.render(context, -1, -1, delta);
        context.fill(0, 0, width, height, new Color(8, 8, 12, 120).getRGB());

        ph = headerHeight() + ROW * 2f + BTN + PAD * 2f + 10f;
        float[] anchor = anchor();
        px = anchor[0];
        py = anchor[1];

        Render2DEngine.drawLiquidGlass(context, px, py, W, ph, 12f, 0.9f);
        Render2DEngine.drawGlassRim(context, px, py, W, ph, 12f, 1f, 0.55f);

        drawHeader(context);

        float ry = py + headerHeight();
        context.fill((int) (px + PAD), (int) (ry - 1), (int) (px + W - PAD), (int) ry,
                new Color(255, 255, 255, 22).getRGB());

        drawPriceRow(context, ry, "Buy price", buy, buyMax(), mouseX, mouseY, 0);
        ry += ROW;
        drawPriceRow(context, ry, "Sell price", sell, buyMax(), mouseX, mouseY, 1);

        drawButtons(context, mouseX, mouseY);
    }

    private void drawHeader(DrawContext context) {
        float x = px + PAD;
        if (stack != null && !stack.isEmpty()) {
            context.drawItem(stack, (int) x, (int) (py + 10f));
            FontRenderers.sf_bold_mini.drawString(context, "Quick Add", x + 24, py + 9, ACCENT.getRGB());
            String name = ItemStackExtractor.toReadablePlain(stack.getName());
            FontRenderers.sf_medium_mini.drawString(context, name, x + 24, py + 20, TEXT.getRGB());
            float ly = py + 31f;
            for (int i = 0; i < Math.min(lore.size(), 3); i++) {
                FontRenderers.sf_medium_mini.drawString(context, lore.get(i), x + 24, ly, TEXT_DIM.getRGB());
                ly += 9f;
            }
        } else {
            FontRenderers.sf_bold_big.drawString(context, "Quick Add", x, py + 12, TEXT.getRGB());
        }
    }

    private void drawPriceRow(DrawContext context, float ry, String label, double value, double max,
                              int mouseX, int mouseY, int index) {
        float x = px + PAD;
        float w = W - PAD * 2f;
        boolean hovered = Render2DEngine.isHovered(mouseX, mouseY, x, ry, w, ROW);
        FontRenderers.sf_medium_mini.drawString(context, label, x, ry + 5, hovered ? TEXT.getRGB() : TEXT_DIM.getRGB());
        String shown = String.format(Locale.US, "%.0f$", value);
        FontRenderers.sf_medium_mini.drawString(context, shown, x + w - FontRenderers.sf_medium_mini.getStringWidth(shown),
                ry + 5, TEXT.getRGB());

        float trackY = ry + 20f;
        Render2DEngine.drawRound(context, x, trackY, w, 3f, 1.5f, TRACK);
        float ratio = (float) Math.clamp(value / Math.max(1.0, max), 0.0, 1.0);
        if (ratio > 0.001f)
            Render2DEngine.drawRound(context, x, trackY, w * ratio, 3f, 1.5f, ACCENT);
        Render2DEngine.drawRound(context, x + w * ratio - 3f, trackY - 1.5f, 6f, 6f, 3f, Color.WHITE);
    }

    private void drawButtons(DrawContext context, int mouseX, int mouseY) {
        float y = py + ph - PAD - BTN;
        float addW = (W - PAD * 2f) * 0.58f;
        float cancelW = W - PAD * 2f - addW - 6f;

        boolean addHover = Render2DEngine.isHovered(mouseX, mouseY, px + PAD, y, addW, BTN);
        Render2DEngine.drawRoundSmooth(context, px + PAD, y, addW, BTN, 8f,
                addHover ? new Color(ACCENT.getRed(), ACCENT.getGreen(), ACCENT.getBlue(), 235)
                        : new Color(ACCENT.getRed(), ACCENT.getGreen(), ACCENT.getBlue(), 190));
        String add = "Add to registry";
        FontRenderers.sf_medium_mini.drawString(context, add,
                px + PAD + (addW - FontRenderers.sf_medium_mini.getStringWidth(add)) / 2f, y + 8f, Color.WHITE.getRGB());

        float cx = px + PAD + addW + 6f;
        boolean cancelHover = Render2DEngine.isHovered(mouseX, mouseY, cx, y, cancelW, BTN);
        Render2DEngine.drawRoundSmooth(context, cx, y, cancelW, BTN, 8f,
                new Color(255, 255, 255, cancelHover ? 30 : 16));
        String cancel = "Cancel";
        FontRenderers.sf_medium_mini.drawString(context, cancel,
                cx + (cancelW - FontRenderers.sf_medium_mini.getStringWidth(cancel)) / 2f, y + 8f, TEXT.getRGB());
    }

    /** Beside the container's own window, and kept on screen - BK's placement. */
    private float[] anchor() {
        if (parent instanceof HandledScreen<?> handled) {
            HandledScreenAccessor accessor = (HandledScreenAccessor) handled;
            float x = accessor.getX() + 176 + 6f;
            if (x + W > width - 4f) x = width - W - 4f;
            float y = height / 2f - ph / 2f;
            return new float[]{Math.max(4f, x), (float) Math.clamp(y, 4f, Math.max(4f, height - ph - 4f))};
        }
        return new float[]{(width - W) / 2f, (height - ph) / 2f};
    }

    @Override
    public boolean mouseClicked(Click click, boolean doubled) {
        if (click.button() != 0) return super.mouseClicked(click, doubled);
        float mx = (float) click.x(), my = (float) click.y();
        float ry = py + headerHeight();
        float x = px + PAD, w = W - PAD * 2f;
        if (Render2DEngine.isHovered(mx, my, x, ry, w, ROW)) {
            dragging = 0;
            apply(mx, x, w, buyMax(), true);
            return true;
        }
        if (Render2DEngine.isHovered(mx, my, x, ry + ROW, w, ROW)) {
            dragging = 1;
            apply(mx, x, w, buyMax(), false);
            return true;
        }

        float by = py + ph - PAD - BTN;
        float addW = (W - PAD * 2f) * 0.58f;
        float cancelW = W - PAD * 2f - addW - 6f;
        if (Render2DEngine.isHovered(mx, my, px + PAD, by, addW, BTN)) {
            commit();
            return true;
        }
        if (Render2DEngine.isHovered(mx, my, px + PAD + addW + 6f, by, cancelW, BTN)) {
            close();
            return true;
        }
        return super.mouseClicked(click, doubled);
    }

    private void apply(float mx, float x, float w, double max, boolean isBuy) {
        double ratio = Math.clamp((mx - x) / Math.max(1f, w), 0.0, 1.0);
        double value = Math.round(ratio * max);
        if (isBuy) buy = value;
        else sell = value;
    }

    @Override
    public boolean mouseDragged(Click click, double offsetX, double offsetY) {
        if (dragging >= 0) {
            apply((float) click.x(), px + PAD, W - PAD * 2f, buyMax(), dragging == 0);
            return true;
        }
        return super.mouseDragged(click, offsetX, offsetY);
    }

    @Override
    public boolean mouseReleased(Click click) {
        dragging = -1;
        return super.mouseReleased(click);
    }

    @Override
    public boolean keyPressed(KeyInput input) {
        if (input.key() == GLFW.GLFW_KEY_ESCAPE) {
            close();
            return true;
        }
        if (input.key() == GLFW.GLFW_KEY_ENTER || input.key() == GLFW.GLFW_KEY_KP_ENTER) {
            commit();
            return true;
        }
        return super.keyPressed(input);
    }

    @Override
    public boolean charTyped(CharInput input) {
        return super.charTyped(input);
    }

    /** BK's Add: buy on, sell on only when a sell price was given, then straight into the registry. */
    private void commit() {
        entry.setMaxPrice(buy);
        entry.setSellPrice(sell);
        entry.setBuyEnabled(true);
        entry.setSellEnabled(sell > 0);
        var mod = ModuleManager.autoMarket;
        if (mod != null) mod.addEntry(entry);
        close();
    }

    @Override
    public void close() {
        net.minecraft.client.MinecraftClient.getInstance().setScreen(parent);
    }
}
