package thunder.hack.gui.cosmetics;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.input.CharInput;
import net.minecraft.client.input.KeyInput;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;
import thunder.hack.gui.clickui.ClientShell;
import thunder.hack.gui.font.FontRenderers;
import thunder.hack.systems.cosmetics.CosmeticCatalog;
import thunder.hack.systems.cosmetics.CosmeticEntry;
import thunder.hack.systems.cosmetics.CosmeticManager;
import thunder.hack.systems.cosmetics.CosmeticSlot;
import thunder.hack.utility.render.Render2DEngine;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The wardrobe: BK Client's cosmetics screen, laid out 1:1 - the page inside the client's own window (the shared
 * sidebar and the header with the title and the search field), the slot tabs underneath, the cards in a three-wide
 * grid, and the collection count along the bottom.
 *
 * <p>Equipping is BK's rule: one entry per slot, clicking the equipped card takes it off, and the first card of
 * every tab is "None" - keep your original look.
 */
public final class CosmeticsScreen extends Screen {
    private static final Color TEXT = new Color(235, 235, 240);
    private static final Color TEXT_DIM = new Color(140, 140, 152);
    private static final Color ACCENT = new Color(155, 120, 255);

    /**
     * The window, in design units. Fitted to the screen in {@link #layout()} exactly the way ClickGUI fits its
     * own window (as wide as the screen allows, up to 1040), so this page is the same size as the GUI it opens
     * from instead of a scaled-down copy of it.
     */
    private int W = 1040, H = 600;
    private static final int COLS = 3;
    private static final float CARD_H = 104f;
    private static final float CARD_GAP = 10f;
    /** Where the cards may be drawn: below the title block, above the footer. */
    private static final float GRID_TOP = 140f;

    /** BK's menu arrival, the same curve the other pages use. */
    private static final long OPEN_MS = 500L, CLOSE_MS = 300L;
    private static final float MENU_ZOOM = 0.12f;

    private final Screen parent;

    private CosmeticSlot slot = CosmeticSlot.BACKPACK;
    private String search = "";
    private boolean searchFocused;
    private float scroll;

    private float scale = 1f;
    private float px, py;
    private float contentX, contentW;

    private final long openedAt = System.currentTimeMillis();
    private boolean closing;
    private long closeStartedAt;
    private float menuAnim;

    public CosmeticsScreen(Screen parent) {
        super(Text.literal("Cosmetics"));
        this.parent = parent;
    }

    private CosmeticManager manager() {
        return CosmeticManager.getInstance();
    }

    /* ------------------------------------------------------------------ */
    /* Layout                                                              */
    /* ------------------------------------------------------------------ */

    private void layout() {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null) return;
        int sw = client.getWindow().getScaledWidth();
        int sh = client.getWindow().getScaledHeight();
        // ClickGUI's own geometry: min(sw - 24, 1040) by min(sh - 40, 600) at scale 1. The 0.9 that used to be
        // here shrunk every page by another tenth and is why this window looked like a smaller GUI.
        W = Math.max(420, Math.min(sw - 24, 1040));
        H = Math.max(300, Math.min(sh - 40, 600));
        scale = 1f;
        px = (sw - W) / 2f;
        py = (sh - H) / 2f;
        contentX = ClientShell.SIDEBAR_W + ClientShell.PAD;
        contentW = W - ClientShell.SIDEBAR_W - ClientShell.PAD * 2f;
    }

    private float designX(double screenX) {
        return (float) (screenX / scale - px);
    }

    private float designY(double screenY) {
        return (float) (screenY / scale - py);
    }

    private float cardW() {
        return (contentW - CARD_GAP * (COLS - 1)) / COLS;
    }

    private static String tabLabel(CosmeticSlot value) {
        return switch (value) {
            case BACKPACK -> "Backpacks";
            case WINGS -> "Wings";
            case MELEE -> "Melee";
            case CHARACTER -> "Characters";
        };
    }

    private List<CosmeticEntry> visible() {
        List<CosmeticEntry> list = new ArrayList<>();
        String q = search.toLowerCase(Locale.ROOT).trim();
        for (CosmeticEntry entry : CosmeticCatalog.entries(slot)) {
            if (q.isEmpty() || entry.name().toLowerCase(Locale.ROOT).contains(q)) list.add(entry);
        }
        return list;
    }

    /* ------------------------------------------------------------------ */
    /* Rendering                                                           */
    /* ------------------------------------------------------------------ */

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        layout();
        int sw = context.getScaledWindowWidth();
        int sh = context.getScaledWindowHeight();

        long now = System.currentTimeMillis();
        // No arrival animation: BK's zoom-and-fade over the world was noise in a window this small.
        menuAnim = 1f;

        Render2DEngine.drawBackdropBlur(context, 0, 0, sw, sh, 0f, 14f);
        context.fill(0, 0, sw, sh, new Color(8, 8, 12, 90).getRGB());

        float menuScale = 1f;
        float toCentre = 0f;
        float slideX = (sw / scale - px) / 2f - W / 2f;

        context.getMatrices().pushMatrix();
        context.getMatrices().translate(px * scale, py * scale);
        context.getMatrices().scale(scale, scale);
        context.getMatrices().translate(W / 2f + slideX * toCentre, H / 2f);
        context.getMatrices().scale(menuScale, menuScale);
        context.getMatrices().translate(-W / 2f, -H / 2f);
        try {
            float mx = designX(mouseX), my = designY(mouseY);

            ClientShell.render(context, (int) mx, (int) my, 0, 0, W, H,
                    "Cosmetics", "star", "cosmetics", search, searchFocused);

            FontRenderers.sf_bold_big.drawString(context, "Your wardrobe", contentX, ClientShell.BODY_Y, TEXT.getRGB());
            FontRenderers.sf_medium_mini.drawString(context, "Choose your look. Click an equipped item to remove it.",
                    contentX, ClientShell.BODY_Y + 18f, TEXT_DIM.getRGB());

            float tabY = ClientShell.BODY_Y + 34f;
            float tabX = contentX;
            for (CosmeticSlot value : CosmeticSlot.values()) {
                String label = tabLabel(value);
                float wTab = FontRenderers.sf_medium.getStringWidth(label) + 30f;
                boolean on = value == slot;
                Render2DEngine.drawLiquidGlass(context, tabX, tabY, wTab, 22, 8f, on ? 0.95f : 0.42f);
                Render2DEngine.drawGlassRim(context, tabX, tabY, wTab, 22, 8f, 1f, on ? 0.7f : 0.35f);
                FontRenderers.sf_medium.drawString(context, label, tabX + 15, tabY + 8f,
                        (on ? TEXT : TEXT_DIM).getRGB());
                tabX += wTab + 8f;
            }

            CosmeticEntry equipped = manager().equipped(slot);
            FontRenderers.sf_medium_mini.drawString(context,
                    "Equipped: " + (equipped == null ? "None" : equipped.name()),
                    contentX, tabY + 32f, TEXT_DIM.getRGB());

            List<CosmeticEntry> withNone = new ArrayList<>();
            withNone.add(null);          // the "None" card, BK's "Keep your original look"
            withNone.addAll(visible());

            float cardW = cardW();
            float startY = GRID_TOP;
            float gridBottom = H - 30f;

            // The grid is clipped to the page body: cards scrolling past the footer were being drawn over the
            // window's bottom edge, outside the pane the page belongs to.
            Render2DEngine.addWindow(context, new Render2DEngine.Rectangle(contentX - 2f, GRID_TOP - 2f,
                    contentX + contentW + 2f, H - 26f));
            for (int i = 0; i < withNone.size(); i++) {
                int col = i % COLS, row = i / COLS;
                float cx = contentX + col * (cardW + CARD_GAP);
                float cy = startY + row * (CARD_H + CARD_GAP) - scroll;
                if (cy + CARD_H < GRID_TOP || cy > gridBottom) continue;

                CosmeticEntry entry = withNone.get(i);
                boolean isEquipped = entry == null ? equipped == null : manager().isEquipped(entry);
                boolean hovered = Render2DEngine.isHovered(mx, my, cx, cy, cardW, CARD_H);

                Render2DEngine.drawLiquidGlass(context, cx, cy, cardW, CARD_H, 10f, hovered || isEquipped ? 0.92f : 0.5f);
                Render2DEngine.drawGlassRim(context, cx, cy, cardW, CARD_H, 10f, 1f, hovered || isEquipped ? 0.65f : 0.32f);
                if (isEquipped)
                    Render2DEngine.drawRoundSmooth(context, cx, cy, cardW, CARD_H, 10f,
                            new Color(ACCENT.getRed(), ACCENT.getGreen(), ACCENT.getBlue(), 26));

                String name = entry == null ? "None" : entry.name();
                String hint = isEquipped ? "Selected" : "Click to equip";
                FontRenderers.sf_medium.drawString(context, name, cx + 12, cy + CARD_H - 34f, TEXT.getRGB());
                FontRenderers.sf_medium_mini.drawString(context, hint, cx + 12, cy + CARD_H - 20f, TEXT_DIM.getRGB());

                if (entry == null) {
                    FontRenderers.sf_bold_big.drawString(context, "x", cx + cardW / 2f - 6f, cy + 30f,
                            (isEquipped ? ACCENT : TEXT_DIM).getRGB());
                } else if (cy >= GRID_TOP && cy + CARD_H <= gridBottom) {
                    // Only cards fully inside the grid: the preview is drawn straight into the frame and would
                    // otherwise paint over the header or the footer while scrolling.
                    thunder.hack.systems.cosmetics.render.CosmeticRenderer.renderPreview(
                            context, entry, cx + 6f, cy + 6f, cardW - 12f, CARD_H - 44f);
                }
            }
            Render2DEngine.popWindow();

            FontRenderers.sf_medium_mini.drawString(context,
                    withNone.size() - 1 + " cosmetics in this collection", contentX, H - 20f, TEXT_DIM.getRGB());

            String error = manager().persistenceError();
            if (error != null)
                FontRenderers.sf_medium_mini.drawString(context, error, contentX, H - 34f,
                        new Color(255, 110, 110).getRGB());
        } finally {
            context.getMatrices().popMatrix();
        }
    }

    /* ------------------------------------------------------------------ */
    /* Input                                                              */
    /* ------------------------------------------------------------------ */

    @Override
    public boolean mouseClicked(Click click, boolean doubled) {
        layout();
        float mx = designX(click.x()), my = designY(click.y());
        int button = click.button();


        // the shared sidebar, the page's search field and the quick buttons first
        String shellAction = ClientShell.actionAt(mx, my, 0, 0, W, H);
        if (shellAction != null) {
            if ("focus-search".equals(shellAction)) {
                // here the header's field is this page's own filter, so it is focused instead of handing over
                searchFocused = true;
                return true;
            }
            searchFocused = false;
            ClientShell.navigate(this, shellAction);
            return true;
        }

        float tabY = ClientShell.BODY_Y + 34f;
        float tabX = contentX;
        for (CosmeticSlot value : CosmeticSlot.values()) {
            String label = tabLabel(value);
            float wTab = FontRenderers.sf_medium.getStringWidth(label) + 30f;
            if (Render2DEngine.isHovered(mx, my, tabX, tabY, wTab, 22)) {
                slot = value;
                scroll = 0f;
                return true;
            }
            tabX += wTab + 8f;
        }

        List<CosmeticEntry> withNone = new ArrayList<>();
        withNone.add(null);
        withNone.addAll(visible());

        float cardW = cardW();
        float startY = GRID_TOP;
        for (int i = 0; i < withNone.size(); i++) {
            int col = i % COLS, row = i / COLS;
            float cx = contentX + col * (cardW + CARD_GAP);
            float cy = startY + row * (CARD_H + CARD_GAP) - scroll;
            if (!Render2DEngine.isHovered(mx, my, cx, cy, cardW, CARD_H)) continue;

            if (button != GLFW.GLFW_MOUSE_BUTTON_LEFT) return true;

            CosmeticEntry entry = withNone.get(i);
            if (entry == null) manager().unequip(slot);
            else if (manager().isEquipped(entry)) manager().unequip(slot);
            else manager().equip(entry);
            return true;
        }
        return super.mouseClicked(click, doubled);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        scroll = Math.max(0f, scroll - (float) vertical * 28f);
        return true;
    }

    @Override
    public boolean keyPressed(KeyInput input) {
        if (input.key() == GLFW.GLFW_KEY_ESCAPE) {
            close();
            return true;
        }
        if (input.key() == GLFW.GLFW_KEY_TAB) {
            searchFocused = !searchFocused;
            return true;
        }
        if (!searchFocused) return super.keyPressed(input);
        if (input.key() == GLFW.GLFW_KEY_BACKSPACE) {
            if (!search.isEmpty()) search = search.substring(0, search.length() - 1);
            return true;
        }
        return true;
    }

    @Override
    public boolean charTyped(CharInput input) {
        if (!searchFocused) return super.charTyped(input);
        char c = (char) input.codepoint();
        if (c >= ' ' && c != 127) search += c;
        return true;
    }

    /** BK closes over 300 ms instead of cutting; the screen hands back once the progress has run out. */
    @Override
    public void close() {
        MinecraftClient client = MinecraftClient.getInstance();
        // back to the GUI at rest: the window is already there, so it must not replay its arrival
        thunder.hack.gui.clickui.ClickGUI.resumeInstant();
        if (client != null) client.setScreen(parent);
    }
}
