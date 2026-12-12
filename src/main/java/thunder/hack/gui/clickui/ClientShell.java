package thunder.hack.gui.clickui;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.util.Identifier;
import thunder.hack.core.manager.client.ModuleManager;
import thunder.hack.features.modules.Module;
import thunder.hack.features.modules.client.HudEditor;
import thunder.hack.gui.font.FontRenderers;
import thunder.hack.utility.render.Render2DEngine;

import java.awt.Color;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The frame every page of the client sits in: the sidebar of client categories and settings on the left, and the
 * header of the page - icon, title, search field and the quick buttons - along the top of the content area.
 *
 * <p>The ClickGUI grew this frame first; the wardrobe and the colour/material page (the page the sidebar calls
 * <i>Themes</i>) are the same window with a different page inside it, so the three of them share this class instead
 * of each drawing its own idea of a sidebar.
 *
 * <p>Everything here is layout plus drawing in design coordinates: the caller sets up its own scale matrix, so the
 * shell never touches the pose stack.
 */
public final class ClientShell {
    /** Width of the sidebar, measured from the window's left edge. */
    public static final float SIDEBAR_W = 140f;
    /** Inset of the content area from the sidebar and the window's right edge. */
    public static final float PAD = 16f;
    /** Height of the page header (icon, title, search, quick buttons). */
    public static final float HEADER_H = 28f;
    /** Where the page's own content may start, measured from the window's top edge. */
    public static final float BODY_Y = 56f;

    private static final Color TEXT = new Color(236, 236, 240);
    private static final Color TEXT_DIM = new Color(150, 150, 160);
    private static final Color HAIRLINE = new Color(255, 255, 255, 22);

    private static final float ROW_H = 20f;
    private static final float ROW_GAP = 2f;

    private static final Map<String, Identifier> ICONS = new HashMap<>();

    /** One clickable line of the sidebar. {@code action} is what {@link #navigate} understands. */
    public record Row(String action, String label, String icon, float x, float y, float w, float h) {
    }

    private ClientShell() {
    }

    public static Identifier icon(String name) {
        return ICONS.computeIfAbsent(name, n -> Identifier.of("gombal", "textures/gui/icons/" + n + ".png"));
    }

    public static void drawIcon(DrawContext context, String name, float x, float y, float size, Color color) {
        Render2DEngine.renderTexture(context, icon(name), x, y, size, size, 0, 0, 64, 64, 64, 64, color);
    }

    /* ------------------------------------------------------------------ */
    /* Layout                                                             */
    /* ------------------------------------------------------------------ */

    /** Every sidebar line, top to bottom, for the given window rectangle. */
    public static List<Row> rows(float x, float y, float h) {
        List<Row> rows = new ArrayList<>();
        float rowX = x + 10f;
        float rowW = SIDEBAR_W - 20f;

        float ry = y + 58f;
        rows.add(new Row("cat:Combat", "Combat", "combat", rowX, ry, rowW, ROW_H));
        ry += ROW_H + ROW_GAP;
        rows.add(new Row("cat:Movement", "Movement", "movement", rowX, ry, rowW, ROW_H));
        ry += ROW_H + ROW_GAP;
        rows.add(new Row("cat:Player", "Player", "player", rowX, ry, rowW, ROW_H));
        ry += ROW_H + ROW_GAP;
        rows.add(new Row("cat:Render", "Visual", "render", rowX, ry, rowW, ROW_H));
        ry += ROW_H + ROW_GAP;
        rows.add(new Row("cat:Client", "Client", "client", rowX, ry, rowW, ROW_H));
        ry += ROW_H + ROW_GAP;
        rows.add(new Row("cosmetics", "Cosmetics", "star", rowX, ry, rowW, ROW_H));

        ry += ROW_H + 12f;
        rows.add(new Row("configs", "Configs", "configs", rowX, ry, rowW, ROW_H));
        ry += ROW_H + ROW_GAP;
        rows.add(new Row("friends", "Friends", "friends", rowX, ry, rowW, ROW_H));
        ry += ROW_H + ROW_GAP;
        rows.add(new Row("automarket", "AutoMarket", "settings", rowX, ry, rowW, ROW_H));

        // pinned to the bottom, like BK's themes / search / licence block
        float bottom = y + h - 10f;
        rows.add(new Row("themes", "Themes", "star", rowX, bottom - 78f, rowW, ROW_H));
        rows.add(new Row("search", "Search", "search", rowX, bottom - 54f, rowW, ROW_H));
        return rows;
    }

    /** Height of the "Client categories" caption, so the layout table above stays readable. */
    public static float categoriesLabelY(float y) {
        return y + 46f;
    }

    /** Y of the "Settings" caption: right after the category rows. */
    public static float settingsLabelY(float y) {
        return y + 58f + 6f * (ROW_H + ROW_GAP) + 8f;
    }

    /** The search field of the page header. */
    public static float[] searchRect(float x, float w) {
        float contentX = x + SIDEBAR_W + PAD;
        float contentW = w - SIDEBAR_W - PAD * 2f;
        float fieldW = 240f, fieldH = 22f;
        return new float[]{contentX + (contentW - fieldW) / 2f, 16f, fieldW, fieldH};
    }

    /** The page title chip at the left of the header. */
    private static float[] titleRect(float x) {
        return new float[]{x + SIDEBAR_W + PAD - 6f, 12f, 150f, 28f};
    }

    /** The three quick buttons at the right of the header: themes, material, close. */
    public static float[][] headerButtons(float x, float w) {
        float size = 22f, gap = 6f;
        float right = x + w - PAD;
        float y = 17f;
        return new float[][]{
                {right - size * 3f - gap * 2f, y, size, size},
                {right - size * 2f - gap, y, size, size},
                {right - size, y, size, size}
        };
    }

    /** @return the action under the cursor, or {@code null} when there is nothing to click there */
    public static String actionAt(double mx, double my, float x, float y, float w, float h) {
        for (Row row : rows(x, y, h))
            if (mx >= row.x() && mx <= row.x() + row.w() && my >= row.y() && my <= row.y() + row.h())
                return row.action();
        float[][] buttons = headerButtons(x, w);
        String[] actions = {"themes", "material", "close"};
        for (int i = 0; i < buttons.length; i++)
            if (mx >= buttons[i][0] && mx <= buttons[i][0] + buttons[i][2]
                    && my >= buttons[i][1] && my <= buttons[i][1] + buttons[i][3])
                return actions[i];
        float[] search = searchRect(x, w);
        if (mx >= search[0] && mx <= search[0] + search[2] && my >= search[1] && my <= search[1] + search[3])
            return "focus-search";
        return null;
    }

    /* ------------------------------------------------------------------ */
    /* Drawing                                                            */
    /* ------------------------------------------------------------------ */

    /**
     * The window itself plus its sidebar and header.
     *
     * @param pageTitle  what the header shows, e.g. "Themes" or "Cosmetics"
     * @param pageIcon   icon name of the page, e.g. "star"
     * @param selected   the sidebar action that is the current page, highlighted
     * @param searchText the text in the header's field, empty for the placeholder
     */
    public static void render(DrawContext context, int mouseX, int mouseY, float x, float y, float w, float h,
                              String pageTitle, String pageIcon, String selected,
                              String searchText, boolean searchFocused) {
        // the window paints itself with the client's material: liquid glass, BK's matte, or the flat stand-in
        Render2DEngine.drawLiquidGlass(context, x, y, w, h, 16f, 0.95f, HudEditor.getColor(0));
        if (!Render2DEngine.matteOn())
            Render2DEngine.drawGlassRim(context, x, y, w, h, 16f, 1.2f, 0.6f);

        renderSidebar(context, mouseX, mouseY, x, y, w, h, selected);
        renderHeader(context, mouseX, mouseY, x, y, w, pageTitle, pageIcon, searchText, searchFocused);
    }

    private static void renderSidebar(DrawContext context, int mouseX, int mouseY, float x, float y, float w,
                                      float h, String selected) {
        float contentX = x + SIDEBAR_W;
        Render2DEngine.drawRect(context, contentX, y + 12f, 0.6f, h - 24f, HAIRLINE);

        // brand
        thunder.hack.utility.render.GombalLogo.drawIcon(context, x + 12f, y + 11f, 20f);
        FontRenderers.sf_medium.drawString(context, "Client", x + 38f, y + 16f, TEXT.getRGB());

        FontRenderers.sf_medium_mini.drawString(context, "Client categories", x + 14f,
                categoriesLabelY(y), TEXT_DIM.getRGB());
        FontRenderers.sf_medium_mini.drawString(context, "Settings", x + 14f, settingsLabelY(y), TEXT_DIM.getRGB());

        float mx = mouseX, my = mouseY;
        for (Row row : rows(x, y, h)) {
            boolean active = row.action().equals(selected);
            boolean hovered = mx >= row.x() && mx <= row.x() + row.w() && my >= row.y() && my <= row.y() + row.h();

            if (active) {
                Render2DEngine.drawRound(context, row.x(), row.y(), row.w(), row.h(), 6f,
                        Render2DEngine.injectAlpha(HudEditor.getColor(0), 44));
                Render2DEngine.drawRound(context, row.x(), row.y() + 5f, 2.5f, row.h() - 10f, 1.25f,
                        HudEditor.getColor(0));
            } else if (hovered) {
                Render2DEngine.drawRound(context, row.x(), row.y(), row.w(), row.h(), 6f,
                        new Color(255, 255, 255, 14));
            }

            Color iconColour = active ? Color.WHITE
                    : Render2DEngine.interpolateColorC(TEXT_DIM, TEXT, hovered ? 1f : 0f);
            drawIcon(context, row.icon(), row.x() + 5f, row.y() + 4f, 12f, iconColour);
            FontRenderers.sf_medium_mini.drawString(context, row.label(), row.x() + 22f, row.y() + 6f,
                    (active || hovered ? TEXT : TEXT_DIM).getRGB());
        }

        drawLicence(context, x, y, h);
    }

    private static void renderHeader(DrawContext context, int mouseX, int mouseY, float x, float y, float w,
                                     String pageTitle, String pageIcon, String searchText, boolean searchFocused) {
        float[] title = titleRect(x);
        drawIcon(context, pageIcon, title[0] + 4f, title[1] + 7f, 13f, TEXT_DIM);
        FontRenderers.sf_medium.drawString(context, pageTitle, title[0] + 22f, title[1] + 9f, TEXT.getRGB());

        float[] search = searchRect(x, w);
        boolean searchHover = mouseX >= search[0] && mouseX <= search[0] + search[2]
                && mouseY >= search[1] && mouseY <= search[1] + search[3];
        Render2DEngine.drawSurface(context, search[0], search[1], search[2], search[3], 11f,
                searchFocused || searchHover ? 0.95f : 0.55f);
        drawIcon(context, "search", search[0] + 8f, search[1] + 6f, 10f,
                searchFocused ? TEXT : TEXT_DIM);
        FontRenderers.sf_medium_mini.drawString(context,
                searchText.isEmpty() ? "Search" : searchText, search[0] + 23f, search[1] + 7f,
                (searchText.isEmpty() ? TEXT_DIM : TEXT).getRGB());
        FontRenderers.sf_medium_mini.drawString(context, "Tab",
                search[0] + search[2] - 24f, search[1] + 7f, TEXT_DIM.getRGB());

        float[][] buttons = headerButtons(x, w);
        String[] icons = {"star", "settings", "close"};
        for (int i = 0; i < buttons.length; i++) {
            float[] b = buttons[i];
            boolean hovered = mouseX >= b[0] && mouseX <= b[0] + b[2] && mouseY >= b[1] && mouseY <= b[1] + b[3];
            Render2DEngine.drawSurface(context, b[0], b[1], b[2], b[3], 7f, hovered ? 0.95f : 0.45f);
            drawIcon(context, icons[i], b[0] + 5.5f, b[1] + 5.5f, 11f, hovered ? TEXT : TEXT_DIM);
        }
    }

    /** The licence at the bottom of the sidebar: avatar, rank and the short UID. */
    private static void drawLicence(DrawContext context, float x, float y, float h) {
        var licence = thunder.hack.core.manager.client.ClientUid.licence();
        if (licence == null) return;

        float lx = x + 12f;
        float bottom = y + h - 10f;

        var avatar = thunder.hack.core.manager.client.ClientUid.avatar();
        if (avatar != null) {
            float size = 18f;
            Render2DEngine.drawRound(context, lx, bottom - 14f, size, size, 4f, new Color(0x33FFFFFF, true));
            Render2DEngine.renderTexture(context, avatar, lx, bottom - 14f, size, size, 0, 0, size, size, size, size);
            lx += size + 6f;
        }

        if (!licence.rank().isEmpty()) {
            String label = licence.banned() ? "BANNED" : licence.rank().toUpperCase(Locale.ROOT);
            FontRenderers.monsterrat.drawString(context, label, lx, bottom - 12f, rankColour(licence).getRGB());
        }

        String shown = thunder.hack.core.manager.client.ClientUid.shortId();
        FontRenderers.sf_medium_mini.drawString(context, "UID " + (shown == null ? licence.uid() : shown),
                lx, bottom, TEXT_DIM.getRGB());
    }

    private static Color rankColour(thunder.hack.core.manager.client.ClientUid.Licence licence) {
        if (licence.banned()) return new Color(0xFF6B6B);
        return switch (licence.rank().toUpperCase(Locale.ROOT)) {
            case "OWNER" -> new Color(0xFFC65A);
            case "SELLER" -> new Color(0x4ADE80);
            case "DEV" -> new Color(0x7C3AED);
            case "TESTER" -> new Color(0xFF9646);
            default -> HudEditor.getColor(0);
        };
    }

    /* ------------------------------------------------------------------ */
    /* Navigation                                                         */
    /* ------------------------------------------------------------------ */

    /**
     * Runs the sidebar's action: a category opens the ClickGUI on it, the pages swap, the windows open, and the
     * quick buttons switch the material or close the screen.
     *
     * @return true when the action was handled
     */
    public static boolean navigate(Screen self, String action) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (action == null || mc == null) return false;

        if (action.startsWith("cat:")) {
            Module.Category category = Module.Category.getCategory(action.substring(4));
            ClickGUI gui = ClickGUI.getClickGui();
            gui.setCategory(category);
            mc.setScreen(gui);
            return true;
        }

        switch (action) {
            case "cosmetics" -> {
                mc.setScreen(new thunder.hack.gui.cosmetics.CosmeticsScreen(self));
                return true;
            }
            case "themes" -> {
                GuiEditorScreen.open();
                return true;
            }
            case "search" -> {
                ClickGUI gui = ClickGUI.getClickGui();
                gui.focusSearch();
                mc.setScreen(gui);
                return true;
            }
            case "configs", "friends" -> {
                ModuleManager.windows.open(action);
                return true;
            }
            case "automarket" -> {
                thunder.hack.gui.automarket.AutoMarketScreen.open();
                return true;
            }
            case "material" -> {
                var cg = ModuleManager.clickGui;
                if (cg != null) {
                    boolean matte = cg.matte.getValue();
                    cg.matte.setValue(!matte);
                    if (!matte) cg.liquidGlass.setValue(false);
                    else cg.liquidGlass.setValue(true);
                }
                return true;
            }
            case "close" -> {
                self.close();
                return true;
            }
            default -> {
                return false;
            }
        }
    }
}
