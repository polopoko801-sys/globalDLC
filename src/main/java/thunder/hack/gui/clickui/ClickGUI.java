package thunder.hack.gui.clickui;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.resource.language.I18n;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;
import thunder.hack.core.Managers;
import thunder.hack.core.manager.client.ModuleManager;
import thunder.hack.features.modules.Module;
import thunder.hack.features.modules.client.HudEditor;
import thunder.hack.gui.clickui.impl.*;
import thunder.hack.gui.font.FontRenderer;
import thunder.hack.gui.font.FontRenderers;
import thunder.hack.utility.ColorPalette;
import thunder.hack.utility.render.Render2DEngine;
import thunder.hack.utility.render.ScreenCapture;
import thunder.hack.utility.render.animation.AnimationUtility;
import thunder.hack.utility.render.animation.EaseOutBack;

import java.awt.*;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static thunder.hack.features.modules.Module.mc;

/**
 * Gombal ClickGUI: one centred frosted-glass window - category sidebar with icon chips and a sliding
 * selection pill, a 2/3-column grid of module cards (icon, name, description, toggle switch, bind chip), an
 * always-visible search pill, and a detached glass settings panel on the right.
 *
 * <p>Glass = this frame's {@link ScreenCapture} blurred inside each panel ({@link Render2DEngine#drawBackdropBlur})
 * with a dark veil on top; toggled by ClickGui -> GlassBlur. Icons are white+alpha PNGs in
 * {@code textures/gui/icons}, tinted per state, so restyling an icon is swapping a file.
 */
public class ClickGUI extends Screen {

    // ---- kept for external API compatibility ----
    public static boolean anyHovered;
    public static boolean close = false;
    public static String currentDescription = "";
    public EaseOutBack imageAnimation = new EaseOutBack(6);

    // ---- palette ----
    private static final Color ACCENT_DEFAULT = new Color(139, 100, 246);
    // text colours: set each frame by style (see applyTextColours) - Matt reads in clean white, Liquid Glass keeps
    // its softer cool greys over the glass
    private static Color TEXT = new Color(238, 239, 245);
    private static Color TEXT_DIM = new Color(172, 175, 192);
    private static Color TEXT_MUTED = new Color(98, 101, 118);

    private static void applyTextColours() {
        if (matt()) {
            TEXT = new Color(255, 255, 255);
            TEXT_DIM = new Color(228, 228, 232);
            TEXT_MUTED = new Color(160, 160, 168);
        } else {
            TEXT = new Color(238, 239, 245);
            TEXT_DIM = new Color(172, 175, 192);
            TEXT_MUTED = new Color(98, 101, 118);
        }
    }
    private static final Color SOLID_PANEL = new Color(17, 18, 25, 242);
    private static final Color CARD = new Color(0, 0, 0, 46);
    private static final Color CARD_HOVER = new Color(255, 255, 255, 18);
    private static final Color HAIRLINE = new Color(255, 255, 255, 20);
    private static final Color SWITCH_OFF = new Color(255, 255, 255, 34);

    private static final float SIDEBAR_W = 136f;
    private static final float HEADER_H = 46f;
    private static final float CARD_H = 54f;
    /** Card / window rounding: soft, "cookie" corners. */
    private static final float CARD_R = 12f, WINDOW_R = 18f;
    private static final float ROW_H = 20f;

    /** The GUI colour chosen in Edit GUI, for other surfaces (the Dynamic Island karaoke). */
    public static Color accentColor() {
        return accent();
    }

    static Color accent() {
        Color c = ColorPalette.getActive();
        return c == null ? ACCENT_DEFAULT : c;
    }

    private static Color accentText() {
        Color c = accent();
        return new Color(
                Math.min(255, (int) (c.getRed() * 0.45f + 140)),
                Math.min(255, (int) (c.getGreen() * 0.45f + 140)),
                Math.min(255, (int) (c.getBlue() * 0.45f + 140)));
    }

    // ---- icons ----
    private static final Map<String, Identifier> ICONS = new HashMap<>();

    private static Identifier icon(String name) {
        return ICONS.computeIfAbsent(name, n -> Identifier.of("gombal", "textures/gui/icons/" + n + ".png"));
    }

    /**
     * Icons ship in 16, 24, 32, 48 and 64 px (pre-scaled with area averaging); the smallest one at least as big as
     * the icon is on screen is drawn. A 64 px icon shrunk by the GPU to ~25 px (no mipmaps) skipped pixels and
     * came out jagged.
     */
    private static final int[] ICON_SIZES = {16, 24, 32, 48, 64};

    private static void drawIcon(DrawContext context, String name, float x, float y, float size, Color color) {
        float px = thunder.hack.utility.render.GombalLogo.screenPixels(context, size);
        int pick = 64;
        for (int s : ICON_SIZES) if (s >= px) { pick = s; break; }
        Identifier id = pick == 64 ? icon(name) : icon(name + "_" + pick);
        Render2DEngine.renderTexture(context, id, x, y, size, size, 0, 0, pick, pick, pick, pick, color);
    }

    private static String categoryIcon(Module.Category cat) {
        if (cat == null || Module.Category.isCustomCategory(cat)) return "star";
        return switch (cat.getName().toLowerCase(Locale.ROOT)) {
            case "combat" -> "combat";
            case "render" -> "render";
            case "movement" -> "movement";
            case "player" -> "player";
            case "waypoints" -> "client";
            case "misc" -> "misc";
            case "hud" -> "hud";
            default -> "star";
        };
    }

    // ---- state ----
    private Module.Category selectedCategory = Module.Category.COMBAT;
    private Module settingsModule;
    private Module bindingModule; // middle-click a card to bind: next key/mouse-button sets the bind
    /** Set when a key press was used for a bind, so its character is not typed into the search too. */
    private boolean swallowChar;
    private final Map<Module, List<AbstractElement>> elementCache = new HashMap<>();

    /** A click ripple on a card: when it started and where (relative to the card). */
    private record Ripple(long start, float x, float y) {
    }

    private static final float RIPPLE_MS = 450f;
    /** Header subtitle cross-fade and the scrollbar's wake-up glow. */
    private String subtitleShown = "";
    private long subtitleChangedAt;
    private float scrollbarAnim;
    private final Map<Module, Ripple> ripples = new HashMap<>();
    private final Map<Module, Float> cardHoverAnim = new HashMap<>();
    private final Map<Module, Float> cardEnableAnim = new HashMap<>();
    private final Map<String, Float> rowHoverAnim = new HashMap<>();

    private float openAnim, settingsAnim;
    private float catAnim = 1f;
    /** When the category last changed (or the GUI opened) - the module cards cascade in from here. */
    private long catChangedAt;
    private static final long CARD_STAGGER_MS = 30L;
    private static final float CARD_IN_MS = 260f;
    private float pillY = -1f;
    /** The pill's animated top and bottom edges (they move at different speeds while gliding). */
    private float pillTop, pillBottom;
    private float sidebarPy;
    private float searchFocusAnim;
    private boolean closing;
    private static long arrowCursor = 0L;
    private float scrollGrid, scrollSettings;
    private float scrollGridTarget, scrollSettingsTarget;
    /** Kafelek „Dodaj waypoint” w zakładce Waypoints (x, y, w, h) - null poza nią. */
    private float[] wpPlus;
    private float wpPlusHover;

    private boolean searchActive;
    private String searchText = "";
    private String hoveredDesc;

    // geometry rebuilt every frame, consumed by input handlers
    private final List<Row> sidebarRows = new ArrayList<>();
    private final List<float[]> paletteRects = new ArrayList<>();
    private final List<Card> cards = new ArrayList<>();
    private float searchX, searchY, searchW, searchH;
    private float spX, spY, spW, spH, spCloseX, spCloseY, spSwitchX, spSwitchY;
    private float gridTop, gridBottom;

    private record Row(Module.Category cat, String action, String label, float x, float y, float w, float h) {}

    private static final class Card {
        Module module;
        float x, y, w, h;
    }

    public ClickGUI() {
        super(Text.of("ClickGUI"));
        setInstance();
    }

    private static ClickGUI INSTANCE = new ClickGUI();

    public static ClickGUI getInstance() {
        if (INSTANCE == null) INSTANCE = new ClickGUI();
        return INSTANCE;
    }

    public static ClickGUI getClickGui() {
        ClickGUI gui = getInstance();
        gui.openAnim = 0f;
        gui.settingsModule = null;
        gui.bindingModule = null;
        gui.settingsAnim = 0f;
        gui.searchActive = false;
        gui.searchText = "";
        gui.closing = false;
        return gui;
    }

    private void setInstance() {
        INSTANCE = this;
    }

    /**
     * Returns to an already-open ClickGUI without replaying the entrance: the screen it comes back from already
     * showed the window, so sliding it in again reads as a glitch.
     */
    public static void resumeInstant() {
        ClickGUI gui = getInstance();
        gui.closing = false;
        gui.openAnim = 1f;
    }

    /** Opens on one category, closing whatever page was showing. */
    public void setCategory(Module.Category category) {
        if (category != null) selectedCategory = category;
        page = null;
        cosmeticsOpen = false;
    }

    /** Puts the cursor in the search pill, the same state a click on it sets. */
    public void focusSearch() {
        page = null;
        cosmeticsOpen = false;
        searchActive = true;
        searchText = "";
    }

    @Override
    protected void init() {
        // init also runs on every window resize; only a GUI that is actually opening from nothing chimes
        if (openAnim < 0.05f && !closing)
        {
            thunder.hack.utility.UiSounds.play(thunder.hack.utility.UiSounds.Sound.GUI_OPEN);
            catChangedAt = System.currentTimeMillis(); // the cards cascade in on open too
        }
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    // ------------------------------------------------------------------ glass

    private static boolean glassOn() {
        return ModuleManager.clickGui == null || ModuleManager.clickGui.glass.getValue();
    }

    /** Edit GUI's size, clamped so a hand-edited config cannot make the window unusable. */
    static float guiSize() {
        if (ModuleManager.clickGui == null) return 1f;
        return Math.clamp(ModuleManager.clickGui.guiSize.getValue(), 0.75f, 1.3f);
    }

    /** Edit GUI's style: Matt is BKClient's solid GUI, without glass. */
    public static boolean matt() {
        return ModuleManager.clickGui != null
                && ModuleManager.clickGui.guiStyle.getValue() == thunder.hack.features.modules.client.ClickGui.GuiStyle.Matt;
    }

    /** BKClient's matt panel: the dark theme background (12, 12, 12) at 85%, rounded 7 with a soft squircle. */
    static final Color MATT_PANEL = new Color(14, 14, 16);
    static final Color MATT_OUTLINE = new Color(32, 32, 32);
    /** Matt's solid card / button fill (the Edit GUI preview draws its cards in the same colour). */
    static final Color MATT_CARD = new Color(28, 28, 34);
    static final Color MATT_CARD_HOVER = new Color(42, 42, 52);

    private static Color card() {
        return matt() ? MATT_CARD : CARD;
    }

    private static Color cardHover() {
        return matt() ? MATT_CARD_HOVER : CARD_HOVER;
    }

    /** Matt's inner panel (the Auto Rynek columns): solid, with the matt outline - no glass. */
    static void mattInnerPanel(DrawContext context, float x, float y, float w, float h, float r) {
        mattSurface(context, x, y, w, h, r, new Color(26, 26, 32), new Color(14, 14, 17), new Color(62, 62, 74));
    }

    /**
     * A matt surface: opaque, a soft top-to-bottom shade (lit from above), a 1 px border a step lighter than
     * the fill and a faint highlight along the top edge - solid like paper, but with depth instead of a flat slab.
     */
    static void mattSurface(DrawContext context, float x, float y, float w, float h, float r, Color top, Color bottom, Color border) {
        Render2DEngine.drawRoundSmooth(context, x - 0.6f, y - 0.6f, w + 1.2f, h + 1.2f, r + 0.6f, border);
        // drawGradientRound corner order: top-right, bottom-right, top-left, bottom-left
        Render2DEngine.drawGradientRound(context, x, y, w, h, r, top, bottom, top, bottom);
        float inset = Math.max(1f, r);
        if (w > inset * 2f + 1f)
            Render2DEngine.drawRect(context, x + inset, y + 0.4f, w - inset * 2f, 0.7f, new Color(255, 255, 255, 30));
    }

    /**
     * Frosted panel: blurred backdrop + dark veil + top hairline. Falls back to a solid panel when glass is
     * off or the backend gave us no snapshot this frame.
     */
    static void glassPanel(DrawContext context, float x, float y, float w, float h, float r, boolean shadow) {
        glassPanel(context, x, y, w, h, r, shadow, matt());
    }

    /** @param matt draw this panel in the Matt style regardless of the setting (Edit GUI's hover preview) */
    static void glassPanel(DrawContext context, float x, float y, float w, float h, float r, boolean shadow, boolean matt) {
        // a shadow in the panel's own rounded shape (the blurred rectangle showed dark square corners)
        if (shadow && matt) // pod liquid glass cień prześwitywał ciemnymi rogami - tylko pod matowym panelem
            Render2DEngine.drawRoundedShadow(context, x, y + 2f, w, h, r, 12f, 120);

        if (matt) {
            // truly matt: fully opaque, no blur, no glass - nothing of the world shows through
            mattSurface(context, x, y, w, h, r, new Color(24, 24, 30), new Color(8, 8, 10), new Color(60, 60, 72));
            return;
        }

        // Liquid glass: a smooth, strong blur of what is behind (BK's shader only blurs ~3 px, which on a big
        // panel read as a grainy grey slab), a lighter smoked tint so the glass shows, a top-lit sheen, and a
        // thin bright rim - brighter along the top edge where the light catches it - like the edge of a pane
        // the same liquid glass as the HUD and the toasts (BK's shader: refracted edge, fresnel rim, glare) - the
        // strong backdrop blur tried here sampled the world at low resolution and showed it as big squares
        // BK's click GUI window: its liquid glass with the wide window blur, then the theme background at 50%
        // (GlassDarkness moves that veil; its default lands on BK's 50%)
        if (glassOn() && thunder.hack.utility.render.BkLiquidGlass.guiPanel(context, x, y, w, h, r, 1f,
                Math.round(ModuleManager.clickGui.glassDarkness.getValue() * 0.72f)))
            return;

        boolean blurred = glassOn() && Render2DEngine.drawBackdropBlur(context, x, y, w, h, r,
                ModuleManager.clickGui.glassBlur.getValue());
        if (blurred) {
            // smoked glass: one veil, a touch lighter at the top where the light hits, darker at the
            // bottom so text in the lower half stays readable over a bright world
            int d = ModuleManager.clickGui.glassDarkness.getValue();
            Color top = new Color(16, 17, 25, Math.max(0, d - 30));
            Color bottom = new Color(10, 11, 16, Math.min(255, d + 15));
            // renderRoundedQuad2 corner order: top-right, bottom-right, top-left, bottom-left
            Render2DEngine.drawGradientRound(context, x, y, w, h, r, top, bottom, top, bottom);
        } else {
            Render2DEngine.drawRound(context, x, y, w, h, r, SOLID_PANEL);
        }

        // no rim: the hairline along the top (and the fainter sides and bottom) read as a stray line over the
        // panel rather than as an edge - the blur and the veil carry the glass on their own
    }

    // ------------------------------------------------------------------ render

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        applyTextColours();
        anyHovered = false;
        hoveredDesc = null;
        // fresh backdrop snapshot for the glass panels (the GUI itself is not in it - it draws later).
        // 1.21.11 already blurs+darkens the world behind any screen once per frame, so no applyBlur here.
        ScreenCapture.captureFrame();

        // Edit GUI's size: the whole window is laid out in a space 1/size as large and drawn scaled up, so every
        // hit test below works in that space too (see local())
        float size = guiSize();
        float sw = mc.getWindow().getScaledWidth() / size;
        float sh = mc.getWindow().getScaledHeight() / size;
        mouseX = (int) (mouseX / size);
        mouseY = (int) (mouseY / size);

        openAnim = AnimationUtility.fast(openAnim, closing ? 0f : 1f, 11f);
        if (closing && openAnim < 0.03f) {
            reallyClose();
            return;
        }
        float ease = easeOutCubic(openAnim);

        // the settings panel docks to the right; when the window + panel do not fit, the window slides left and
        // narrows instead of the panel covering the cards
        // a timed tween (not an exponential chase): constant progress over SETTINGS_SLIDE seconds, shaped with
        // ease-in-out, so the window starts moving gently and settles softly instead of jumping sideways
        float target = settingsModule != null ? 1f : 0f;
        float step = AnimationUtility.deltaTime() / SETTINGS_SLIDE;
        settingsAnim = settingsAnim < target ? Math.min(target, settingsAnim + step) : Math.max(target, settingsAnim - step);
        float sa = easeInOutCubic(settingsAnim);
        float fullW = Math.min(sw - 24f, 620f);
        float extra = previewExtra();
        float dockedW = Math.max(380f, Math.min(fullW, sw - 24f - 180f - extra));
        float panelW = fullW + (dockedW - fullW) * sa;
        float panelH = Math.min(sh - 70f, 360f);
        float groupW = panelW + (180f + extra) * sa;
        float px = Math.max(12f, (sw - groupW) / 2f);
        float py = (sh - panelH - 40f) / 2f + (1f - ease) * 12f;

        float scale = 0.9f + 0.1f * ease;
        var matrix = context.getMatrices();
        matrix.pushMatrix();
        matrix.translate(sw * size / 2f, sh * size / 2f);
        matrix.scale(scale * size, scale * size);
        matrix.translate(-sw / 2f, -sh / 2f);

        if (Render2DEngine.isHovered(mouseX, mouseY, px, py, panelW, panelH))
            anyHovered = true;

        glassPanel(context, px, py, panelW, panelH, WINDOW_R, true);

        renderSidebar(context, mouseX, mouseY, px, py, panelH);
        renderContent(context, mouseX, mouseY, px, py, panelW, panelH);
        // colour palette at the bottom removed on request (paletteRects stays empty, so it takes no clicks)
        renderSettings(context, mouseX, mouseY, px, py, panelW, panelH, delta);

        matrix.popMatrix();

        // toasts on top of the GUI: under it (where the HUD draws them) they were blurred away and gone by the
        // time the GUI closed, so toggling a module here looked like the notification never came
        // ...but never over the window: they stack at the bottom of the screen, under its lower edge
        float windowBottom = sh * size / 2f + (py + panelH - sh / 2f) * scale * size;
        thunder.hack.core.Managers.NOTIFICATION.onRender2D(context, windowBottom);

        if (!anyHovered && GLFW.glfwGetPlatform() != GLFW.GLFW_PLATFORM_WAYLAND) {
            if (arrowCursor == 0L) arrowCursor = GLFW.glfwCreateStandardCursor(GLFW.GLFW_ARROW_CURSOR);
            GLFW.glfwSetCursor(mc.getWindow().getHandle(), arrowCursor);
        }
    }

    // ------------------------------------------------------------------ sidebar

    private void renderSidebar(DrawContext context, int mouseX, int mouseY, float px, float py, float panelH) {
        // a slightly lighter strip, rounded on the left only (clip a wider rounded rect)
        Render2DEngine.addWindow(context, px, py, px + SIDEBAR_W, py + panelH, 1.0);
        Render2DEngine.drawRound(context, px, py, SIDEBAR_W + 22f, panelH, WINDOW_R, new Color(255, 255, 255, 7));
        Render2DEngine.popWindow();
        Render2DEngine.drawRect(context, px + SIDEBAR_W, py + 12f, 0.6f, panelH - 24f, HAIRLINE);

        // brand: animated glass G logo + name
        Color acc = accent();
        thunder.hack.utility.render.GombalLogo.draw(context, px + 9f, py + 9f, 24f, 1f);
        FontRenderers.monsterrat.drawString(context, "GlobalDLC", px + 36f, py + 15f, TEXT.getRGB());

        drawLicence(context, px, py, panelH);

        // layout first, so the selection pill can be drawn under the rows it slides between
        sidebarPy = py;
        sidebarRows.clear();
        float rowX = px + 8f;
        float rowW = SIDEBAR_W - 16f;
        float ry = py + 44f;
        float labelFeaturesY = ry;
        ry += 12f;
        // no HUD tab: the HUD elements are set up in the HUD editor (chat / T + right click), the tab only took room
        List<Module.Category> cats = new ArrayList<>(Managers.MODULE.getCategories());
        cats.remove(Module.Category.HUD);
        float activeY = -1f;
        for (Module.Category cat : cats) {
            sidebarRows.add(new Row(cat, null, cat.getName(), rowX, ry, rowW, ROW_H));
            if (cat == selectedCategory && !onPage()) activeY = ry;
            ry += ROW_H + 2f;
        }
        ry += 6f;
        float labelOtherY = ry;
        ry += 12f;
        sidebarRows.add(new Row(null, "cosmetics", "Cosmetics", rowX, ry, rowW, ROW_H));
        if (cosmeticsOpen) activeY = ry;
        ry += ROW_H + 2f;
        // one tab for both: it opens the config and friends windows side by side
        sidebarRows.add(new Row(null, "configs", "Configs & Friends", rowX, ry, rowW, ROW_H));
        if ("configs".equals(page)) activeY = ry;
        ry += ROW_H + 2f;
        sidebarRows.add(new Row(null, "rynek", "Auto Rynek", rowX, ry, rowW, ROW_H));
        if ("rynek".equals(page)) activeY = ry;
        ry += ROW_H + 2f;
        sidebarRows.add(new Row(null, "gui", "Edit GUI", rowX, ry, rowW, ROW_H));
        if ("gui".equals(page)) activeY = ry;

        FontRenderers.sf_medium_mini.drawString(context, "FEATURES", rowX + 4f, labelFeaturesY, TEXT_MUTED.getRGB());
        FontRenderers.sf_medium_mini.drawString(context, "OTHER", rowX + 4f, labelOtherY, TEXT_MUTED.getRGB());

        // selection pill: glides to the newly picked tab. The leading edge runs ahead and the trailing edge
        // follows a little later, so the pill stretches toward the new tab in flight and settles back to one row.
        boolean searching = searchActive && !searchText.isEmpty();
        if (activeY >= 0f && !searching) {
            // kept relative to the window, which itself slides when the settings panel docks
            float rel = activeY - py;
            if (pillY < 0f) {
                pillTop = rel;
                pillBottom = rel + ROW_H;
            }
            pillY = activeY;
            boolean down = rel + ROW_H > pillBottom;
            pillTop = AnimationUtility.fast(pillTop, rel, down ? 11f : 20f);
            pillBottom = AnimationUtility.fast(pillBottom, rel + ROW_H, down ? 20f : 11f);
            float top = py + Math.min(pillTop, pillBottom - ROW_H * 0.6f), h = Math.max(ROW_H * 0.6f, py + pillBottom - top);
            softGlow(context, rowX, top, rowW, h, 9f, acc, 4f, 70);
            Render2DEngine.drawGradientRound(context, rowX, top, rowW, h, 9f, Render2DEngine.injectAlpha(acc, 40), Render2DEngine.injectAlpha(acc, 40), Render2DEngine.injectAlpha(acc, 90), Render2DEngine.injectAlpha(acc, 90));
            Render2DEngine.drawRound(context, rowX, top + 5f, 2.5f, h - 10f, 1.25f, acc);
        }

        for (Row r : sidebarRows) drawSidebarRow(context, mouseX, mouseY, r, searching);
    }

    private void drawSidebarRow(DrawContext context, int mouseX, int mouseY, Row r, boolean searching) {
        boolean active = !searching && (r.cat() != null
                ? r.cat() == selectedCategory && !onPage()
                : "cosmetics".equals(r.action()) && cosmeticsOpen || r.action() != null && r.action().equals(page));
        boolean hovered = Render2DEngine.isHovered(mouseX, mouseY, r.x(), r.y(), r.w(), r.h());

        float hv = AnimationUtility.fast(rowHoverAnim.getOrDefault(r.label(), 0f), hovered ? 1f : 0f, 16f);
        rowHoverAnim.put(r.label(), hv);
        // the tab lights up as the gliding pill covers it, and dims as the pill leaves
        float act = 0f;
        if (!searching && pillY >= 0f) {
            float cover = Math.min(sidebarPy + pillBottom, r.y() + r.h()) - Math.max(sidebarPy + pillTop, r.y());
            act = Math.clamp(cover / r.h(), 0f, 1f);
            if (!active) act *= 0.85f;
        } else if (active) act = 1f;

        if (hv > 0.01f && act < 0.99f)
            Render2DEngine.drawRound(context, r.x(), r.y(), r.w(), r.h(), 9f, new Color(255, 255, 255, (int) (14 * hv * (1f - act))));

        // icon chip
        float chip = 14f;
        float cx = r.x() + 6f, cy = r.y() + (r.h() - chip) / 2f;
        Color chipBg = Render2DEngine.interpolateColorC(new Color(255, 255, 255, 12), Render2DEngine.injectAlpha(accent(), 90), act);
        Render2DEngine.drawRound(context, cx, cy, chip, chip, 6.5f, chipBg);
        String iconName = r.cat() != null ? categoryIcon(r.cat()) : switch (r.action()) {
            case "cosmetics" -> "star";
            case "configs" -> "configs";
            case "friends" -> "friends";
            case "rynek" -> "misc";
            case "gui" -> "settings";
            default -> "edithud";
        };
        Color iconCol = Render2DEngine.interpolateColorC(Render2DEngine.interpolateColorC(TEXT_DIM, TEXT, hv), Color.WHITE, act);
        // fixed size and position: the icon no longer grows and the label no longer slides on hover/selection
        drawIcon(context, iconName, cx + 2.5f, cy + 2.5f, chip - 5f, iconCol);

        Color textColor = Render2DEngine.interpolateColorC(Render2DEngine.interpolateColorC(TEXT_DIM, TEXT, hv), TEXT, act);
        FontRenderers.sf_medium.drawString(context, r.label(), r.x() + 26f, r.y() + 7f, textColor.getRGB());

    }

    /** The licence, bottom-left of the sidebar (rank over UID, optional avatar). */
    private void drawLicence(DrawContext context, float px, float py, float panelH) {
        var licence = thunder.hack.core.manager.client.ClientUid.licence();
        if (licence == null) return;

        float x = px + 12f;
        float bottom = py + panelH - 10f;

        var avatar = thunder.hack.core.manager.client.ClientUid.avatar();
        if (avatar != null) {
            float size = 18f;
            Render2DEngine.drawRound(context, x, bottom - 14f, size, size, 4f, new Color(0x33FFFFFF, true));
            Render2DEngine.renderTexture(context, avatar, x, bottom - 14f, size, size, 0, 0, size, size, size, size);
            x += size + 6f;
        }

        if (!licence.rank().isEmpty()) {
            String label = licence.banned() ? "BANNED" : licence.rank().toUpperCase();
            FontRenderers.monsterrat.drawString(context, label, x, bottom - 12f, rankColour(licence).getRGB());
        }

        String shown = thunder.hack.core.manager.client.ClientUid.shortId();
        FontRenderers.sf_medium_mini.drawString(context, "UID " + (shown == null ? licence.uid() : shown),
                x, bottom, TEXT_DIM.getRGB());
    }

    private static Color rankColour(thunder.hack.core.manager.client.ClientUid.Licence licence) {
        if (licence.banned()) return new Color(0xFF6B6B);
        return switch (licence.rank().toUpperCase()) {
            case "OWNER" -> new Color(0xFFC65A);
            case "SELLER" -> new Color(0x4ADE80);
            case "DEV" -> new Color(0x7C3AED);
            case "TESTER" -> new Color(0xFF9646);
            default -> HudEditor.getColor(0);
        };
    }

    // ------------------------------------------------------------------ content

    private void renderContent(DrawContext context, int mouseX, int mouseY, float px, float py, float panelW, float panelH) {
        float cx = px + SIDEBAR_W;
        float cw = panelW - SIDEBAR_W;
        List<Module> mods = filteredModules();
        boolean searching = searchActive && !searchText.isEmpty();
        boolean cosmetics = cosmeticsOpen && !searching;
        boolean editGuiPage = "gui".equals(page) && !searching;
        boolean rynekPage = "rynek".equals(page) && !searching;
        boolean configsPage = "configs".equals(page) && !searching;

        // ---- header: icon + title + subtitle (static: no pop / slide-in when the tab changes) ----
        String title = searching ? "Search" : cosmetics ? "Cosmetics" : editGuiPage ? "Edit GUI"
                : rynekPage ? "Auto Rynek" : configsPage ? "Configs & Friends" : selectedCategory.getName();
        String headIcon = searching ? "search" : cosmetics ? "star" : editGuiPage ? "settings"
                : rynekPage ? "misc" : configsPage ? "configs" : categoryIcon(selectedCategory);
        float chipS = 22f, iconS = 14f;
        float chipCx = cx + 25f, chipCy = py + 23f;
        Render2DEngine.drawRound(context, chipCx - chipS / 2f, chipCy - chipS / 2f, chipS, chipS, 9f,
                Render2DEngine.injectAlpha(accent(), 60));
        drawIcon(context, headIcon, chipCx - iconS / 2f, chipCy - iconS / 2f, iconS, accentText());
        FontRenderers.monsterrat.drawString(context, title, cx + 44f, py + 13f, TEXT.getRGB());

        String subtitle = cosmetics ? cosmeticsSubtitle()
                : editGuiPage ? "Kolor, rozmiar i styl okna"
                : rynekPage ? "Automatyczny rynek"
                : hoveredDescPrev != null ? hoveredDescPrev
                : "LMB toggle  •  RMB settings  •  MMB bind  •  type to search";
        // the line under the title cross-fades when it changes (hovering card to card) instead of flicking
        if (!subtitle.equals(subtitleShown)) {
            subtitleShown = subtitle;
            subtitleChangedAt = System.currentTimeMillis();
        }
        float subT = Math.clamp((System.currentTimeMillis() - subtitleChangedAt) / 180f, 0f, 1f);

        // ---- search pill (always visible; typing anywhere also starts a search) ----
        searchW = 132f;
        searchH = 20f;
        searchX = cx + cw - searchW - 14f;
        searchY = py + 13f;
        searchFocusAnim = AnimationUtility.fast(searchFocusAnim, searchActive ? 1f : 0f, 14f);
        boolean searchHov = Render2DEngine.isHovered(mouseX, mouseY, searchX, searchY, searchW, searchH);
        boolean searchLit = searchHov || searchActive;
        if (matt()) {
            // Matt: a solid field
            if (searchFocusAnim > 0.01f)
                Render2DEngine.drawRound(context, searchX - 1f, searchY - 1f, searchW + 2f, searchH + 2f, 11f,
                        Render2DEngine.injectAlpha(accent(), (int) (120 * searchFocusAnim)));
            Render2DEngine.drawRound(context, searchX, searchY, searchW, searchH, 10f, searchLit ? MATT_CARD_HOVER : MATT_CARD);
        } else {
            // Liquid glass: a small pane of BK's glass (refracted edge, rim, glare) with a light smoke over it
            if (!glassOn() || !thunder.hack.utility.render.BkLiquidGlass.glass(context, searchX, searchY, searchW, searchH, 10f,
                    thunder.hack.utility.render.BkLiquidGlass.DISTORTION, 1f))
                Render2DEngine.drawRound(context, searchX, searchY, searchW, searchH, 10f, new Color(20, 21, 28, 200));
            Render2DEngine.drawRound(context, searchX, searchY, searchW, searchH, 10f,
                    new Color(12, 12, 16, searchLit ? 120 : 90));
            // no resting outline: the glass has its own rim, and an outline with other rounding stuck out at the
            // corners as stray lines. Focus: an accent rim in exactly the pill's shape.
            if (searchFocusAnim > 0.01f)
                roundedOutline(context, searchX + 0.4f, searchY + 0.4f, searchW - 0.8f, searchH - 0.8f, searchH / 2f - 0.4f,
                        Render2DEngine.injectAlpha(accent(), (int) (170 * searchFocusAnim)), 1.1f);
        }
        drawIcon(context, "search", searchX + 7f, searchY + 5.5f, 9f, searchActive ? accentText() : TEXT_DIM);
        if (searchText.isEmpty()) {
            FontRenderers.sf_medium_mini.drawString(context, searchActive ? "Type to search..." : "Search modules",
                    searchX + 21f, searchY + 7f, TEXT_MUTED.getRGB());
        } else {
            String shown = trimLeft(FontRenderers.sf_medium_mini, searchText, searchW - 30f);
            FontRenderers.sf_medium_mini.drawString(context, shown, searchX + 21f, searchY + 7f, TEXT.getRGB());
            if (searchActive) {
                // caret breathes in and out instead of blinking hard on/off
                float blink = 0.5f + 0.5f * (float) Math.cos(System.currentTimeMillis() / 1000.0 * Math.PI * 2 * 0.9);
                float tw = FontRenderers.sf_medium_mini.getStringWidth(shown);
                Render2DEngine.drawRect(context, searchX + 22f + tw, searchY + 5f, 0.8f, 10f,
                        Render2DEngine.injectAlpha(accentText(), (int) (255 * blink)));
            }
        }

        float subMaxW = searchX - (cx + 44f) - 10f;
        FontRenderers.sf_medium_mini.drawString(context, trim(FontRenderers.sf_medium_mini, subtitle, subMaxW),
                cx + 44f, py + 27f + (1f - subT) * 2f,
                Render2DEngine.injectAlpha(TEXT_DIM, (int) (TEXT_DIM.getAlpha() * easeOutCubic(subT))).getRGB());

        Render2DEngine.drawRect(context, cx + 12f, py + HEADER_H - 1f, cw - 24f, 0.6f, HAIRLINE);

        if (cosmetics) {
            cards.clear();
            renderCosmetics(context, mouseX, mouseY, cx, py, cw, panelH);
            hoveredDescPrev = null;
            return;
        }
        if (editGuiPage) {
            cards.clear();
            editGui.render(context, mouseX, mouseY, cx, py + HEADER_H, cw, panelH - HEADER_H);
            hoveredDescPrev = null;
            return;
        }
        if (rynekPage) {
            cards.clear();
            renderRynekPage(context, mouseX, mouseY, cx, py + HEADER_H, cw, panelH - HEADER_H);
            hoveredDescPrev = null;
            return;
        }
        if (configsPage) {
            cards.clear();
            renderConfigsPage(context, mouseX, mouseY, cx, py + HEADER_H, cw, panelH - HEADER_H);
            hoveredDescPrev = null;
            return;
        }
        cosmeticCards.clear();
        cosmeticChips.clear();

        // ---- grid ----
        float gx = cx + 12f;
        float gy = py + HEADER_H + 6f;
        // Waypoints: na górze duży kafelek z plusem - zapisuje waypoint (tu gdzie stoisz albo z wpisanych kordów)
        wpPlus = null;
        if (!searching && selectedCategory == Module.Category.WAYPOINTS) {
            float pw = cw - 24f, ph = 58f;
            float ppy = gy + scrollGrid;
            wpPlus = new float[]{gx, ppy, pw, ph};
            boolean hov = Render2DEngine.isHovered(mouseX, mouseY, gx, ppy, pw, ph) && mouseY >= gridTop;
            wpPlusHover = AnimationUtility.fast(wpPlusHover, hov ? 1f : 0f, 14f);
            Render2DEngine.addWindow(context, cx, gridTop, cx + cw, gridBottom, 1.0);
            Render2DEngine.drawRoundSmooth(context, gx, ppy, pw, ph, 12f, new Color(255, 255, 255, Math.round(10 + 12 * wpPlusHover)));
            roundedOutline(context, gx + 0.5f, ppy + 0.5f, pw - 1f, ph - 1f, 11.5f,
                    Render2DEngine.interpolateColorC(new Color(255, 255, 255, 40), Render2DEngine.injectAlpha(accent(), 200), wpPlusHover), 1f);
            // duży plus w kółku z akcentem
            float pcx = gx + 34f, pcy = ppy + ph / 2f, r = 17f + wpPlusHover;
            Render2DEngine.drawRoundSmooth(context, pcx - r, pcy - r, r * 2f, r * 2f, r, Render2DEngine.injectAlpha(accent(), Math.round(150 + 80 * wpPlusHover)));
            Render2DEngine.drawRoundSmooth(context, pcx - 8f, pcy - 1.6f, 16f, 3.2f, 1.6f, Color.WHITE);
            Render2DEngine.drawRoundSmooth(context, pcx - 1.6f, pcy - 8f, 3.2f, 16f, 1.6f, Color.WHITE);
            FontRenderers.sf_bold.drawString(context, "Dodaj waypoint", gx + 62f, ppy + ph / 2f - 9f, TEXT.getRGB());
            FontRenderers.sf_medium_mini.drawString(context, "Zapisz kordy, w których stoisz, albo wpisz własne", gx + 62f, ppy + ph / 2f + 4f, TEXT_DIM.getRGB());
            Render2DEngine.popWindow();
            gy += ph + 8f;
        }
        float gw = cw - 24f;
        float gap = 8f;
        int cols = (ModuleManager.clickGui.threeColumns.getValue() && gw >= 430f) ? 3 : 2;
        float cardW = (gw - gap * (cols - 1)) / cols;
        float viewH = panelH - HEADER_H - 12f;
        gridTop = py + HEADER_H + 2f;
        gridBottom = py + panelH - 6f;

        int rows = (mods.size() + cols - 1) / cols;
        float totalH = rows * (CARD_H + gap) + (wpPlus != null ? 66f : 0f);
        float maxScroll = Math.max(0f, totalH - viewH);
        scrollGridTarget = Math.max(-maxScroll, Math.min(0f, scrollGridTarget));
        scrollGrid = AnimationUtility.fast(scrollGrid, scrollGridTarget, 12f);

        cards.clear();
        Render2DEngine.addWindow(context, cx, gridTop, cx + cw, gridBottom, 1.0);
        for (int i = 0; i < mods.size(); i++) {
            Module m = mods.get(i);
            int col = i % cols;
            int row = i / cols;
            float cxp = gx + col * (cardW + gap);
            float cyp = gy + row * (CARD_H + gap) + scrollGrid;
            // cards appear in place at once when the tab changes (no cascade / slide-up / fade-in)
            drawCard(context, mouseX, mouseY, m, cxp, cyp, cardW, CARD_H, 0f, searching);
        }
        Render2DEngine.popWindow();

        // scrollbar
        if (maxScroll > 0f) {
            float trackH = viewH - 8f;
            float thumbH = Math.max(18f, trackH * (viewH / totalH));
            float thumbY = gy + (trackH - thumbH) * (-scrollGrid / maxScroll);
            // the thumb wakes up while scrolling or when the mouse is near it: wider and brighter, then settles
            boolean near = Render2DEngine.isHovered(mouseX, mouseY, cx + cw - 14f, gridTop, 14f, gridBottom - gridTop);
            boolean moving = Math.abs(scrollGridTarget - scrollGrid) > 0.5f;
            scrollbarAnim = AnimationUtility.fast(scrollbarAnim, near || moving ? 1f : 0f, near || moving ? 14f : 4f);
            float tw = 2.5f + 1.5f * scrollbarAnim;
            Render2DEngine.drawRound(context, cx + cw - 4f - tw, thumbY, tw, thumbH, tw / 2f,
                    Render2DEngine.interpolateColorC(new Color(255, 255, 255, 40), Render2DEngine.injectAlpha(accent(), 170), scrollbarAnim));
        }

        if (mods.isEmpty()) {
            // the empty-search icon floats gently up and down
            float bob = (float) Math.sin(System.currentTimeMillis() / 1000.0 * Math.PI) * 2.5f;
            float mx = cx + cw / 2f, my = gy + viewH / 2f - 20f + bob;
            drawIcon(context, "search", mx - 12f, my, 24f, TEXT_MUTED);
            FontRenderers.sf_medium.drawCenteredString(context, "Nothing found for \"" + searchText + "\"", mx, my + 32f, TEXT_DIM.getRGB());
        }

        hoveredDescPrev = hoveredDesc;
    }

    /** Last frame's hovered description, so the header can show it (cards are drawn after the header). */
    private String hoveredDescPrev;

    /** A thin stroke along a rounded rectangle: four straight edges and four corner arcs. */
    /**
     * An outline whose colour flows around the rounded rect: each short segment takes a colour between {@code a}
     * and {@code b} by where it sits on the perimeter, shifted by time - a slow shimmer running round the card.
     */
    public static void flowingOutline(DrawContext context, float x, float y, float w, float h, float r, Color a, Color b, float width, float alpha) {
        r = Math.min(r, Math.min(w, h) / 2f);
        // the perimeter as points: four straight edges and four quarter circles, clockwise from the top-left
        java.util.List<float[]> pts = new java.util.ArrayList<>();
        float[][] corners = {{x + w - r, y + r, -90f}, {x + w - r, y + h - r, 0f}, {x + r, y + h - r, 90f}, {x + r, y + r, 180f}};
        int arcSteps = 7;
        for (float[] c : corners)
            for (int i = 0; i <= arcSteps; i++) {
                double ang = Math.toRadians(c[2] + 90f * i / arcSteps);
                pts.add(new float[]{c[0] + (float) Math.cos(ang) * r, c[1] + (float) Math.sin(ang) * r});
            }
        pts.add(pts.getFirst());
        // straight edges are one long segment each between the arcs: split them so the colour can flow along them
        java.util.List<float[]> fine = new java.util.ArrayList<>();
        for (int i = 0; i < pts.size() - 1; i++) {
            float[] p = pts.get(i), q = pts.get(i + 1);
            float len = (float) Math.hypot(q[0] - p[0], q[1] - p[1]);
            int parts = Math.max(1, (int) (len / 6f));
            for (int k = 0; k < parts; k++)
                fine.add(new float[]{p[0] + (q[0] - p[0]) * k / parts, p[1] + (q[1] - p[1]) * k / parts});
        }
        fine.add(fine.getFirst());
        float time = (System.currentTimeMillis() % 4000L) / 4000f;
        int n = fine.size() - 1;
        for (int i = 0; i < n; i++) {
            float[] p = fine.get(i), q = fine.get(i + 1);
            float t = (float) (0.5 + 0.5 * Math.sin((i / (float) n + time) * Math.PI * 2));
            Color c = Render2DEngine.interpolateColorC(a, b, t);
            Render2DEngine.drawThickLine(context, p[0], p[1], q[0], q[1],
                    Render2DEngine.injectAlpha(c, Math.round(c.getAlpha() * alpha)).getRGB(), width);
        }
    }

    /** A soft coloured halo in the shape's own rounding (stacked, growing rounded copies at falling alpha). */
    public static void softGlow(DrawContext context, float x, float y, float w, float h, float r, Color c, float spread, int alpha) {
        if (alpha <= 0) return;
        int rings = 6;
        for (int i = rings; i >= 1; i--) {
            float g = spread * i / rings;
            int a = Math.round(alpha * 0.2f * (1f - i / (rings + 1f)));
            if (a <= 0) continue;
            Render2DEngine.drawRound(context, x - g, y - g, w + g * 2f, h + g * 2f, r + g, Render2DEngine.injectAlpha(c, a));
        }
    }

    /** A thin stroke along a rounded rectangle, as one anti-aliased ring (no joints at the corners). */
    public static void roundedOutline(DrawContext context, float x, float y, float w, float h, float r, Color color, float width) {
        Render2DEngine.drawRoundStroke(context, x, y, w, h, r, width, color, color);
    }

    /**
     * A module's description for its card. A module with no translation used to show its raw key
     * ("descriptions.render.blockjump") - now it shows nothing instead of that.
     */
    private static String describe(Module m) {
        String key = m.getDescription();
        if (key == null) return "";
        String t = I18n.translate(key);
        if (t == null || t.isBlank() || t.equals(key) || t.startsWith("descriptions.")) return "";
        return t;
    }

    private void drawCard(DrawContext context, int mouseX, int mouseY, Module m, float x, float y, float w, float h, float slide, boolean searching) {
        if (y + h < gridTop || y > gridBottom) return; // text is not scissor-clipped, cull instead
        float my = mouseY; // cards are laid out in already-slid coordinates
        boolean hovered = Render2DEngine.isHovered(mouseX, my, x, y, w, h) && mouseY >= gridTop && mouseY <= gridBottom;
        boolean on = m.isEnabled();

        float hv = AnimationUtility.fast(cardHoverAnim.getOrDefault(m, 0f), hovered ? 1f : 0f, 16f);
        cardHoverAnim.put(m, hv);
        float en = AnimationUtility.fast(cardEnableAnim.getOrDefault(m, on ? 1f : 0f), on ? 1f : 0f, 9f);
        cardEnableAnim.put(m, en);
        Color acc = accent();
        // hover lift: the card rises a touch and its shadow deepens - drawing only, the hit box stays put
        final float baseY = y;
        // soft "cookie" card: generous rounding, a springy lift on hover
        final float R = CARD_R;
        y -= 2f * hv;
        if (hv > 0.01f && matt())
            Render2DEngine.drawRoundedShadow(context, x + 1f, y + 3f, w - 2f, h - 1f, R, 9f, (int) (60 * hv));
        // enabled: a faint halo in the GUI colour just outside the card
        if (en > 0.01f)
            softGlow(context, x, y, w, h, R, acc, 3.5f, (int) ((16 + 22 * hv) * en));

        // body: soft film, brighter on hover
        Render2DEngine.drawRound(context, x, y, w, h, R, Render2DEngine.interpolateColorC(card(), cardHover(), hv));
        if (en > 0.01f) {
            // enabled: the GUI colour filling the card, strongest at the top-left
            // (corner order: top-right, bottom-right, top-left, bottom-left)
            Render2DEngine.drawGradientRound(context, x, y, w, h, R,
                    Render2DEngine.injectAlpha(acc, (int) (34 * en)), Render2DEngine.injectAlpha(acc, (int) (14 * en)),
                    Render2DEngine.injectAlpha(acc, (int) (80 * en)), Render2DEngine.injectAlpha(acc, (int) (34 * en)));
        }

        // border: one smooth anti-aliased ring, lit from the top-left. The off and on rims cross-fade with the
        // switch, so toggling a module glows its frame up instead of swapping one outline for another.
        float ox = x + 0.5f, oy = y + 0.5f, ow = w - 1f, oh = h - 1f, orr = R - 0.5f;
        float off = 1f - en;
        if (off > 0.01f) {
            Color top = new Color(255, 255, 255, (int) (((matt() ? 40 : 30) + 45 * hv) * off));
            Color bottom = Render2DEngine.injectAlpha(Render2DEngine.interpolateColorC(Color.WHITE, acc, hv),
                    (int) (((matt() ? 16 : 10) + 50 * hv) * off));
            Render2DEngine.drawRoundStroke(context, ox, oy, ow, oh, orr, 1f, top, bottom);
        }
        if (en > 0.01f) {
            Color hi = Render2DEngine.interpolateColorC(acc, Color.WHITE, 0.4f);
            Render2DEngine.drawRoundStroke(context, ox, oy, ow, oh, orr, 1.2f,
                    Render2DEngine.injectAlpha(hi, (int) ((175 + 60 * hv) * en)),
                    Render2DEngine.injectAlpha(acc, (int) ((60 + 50 * hv) * en)));
        }

        // click ripple: a soft accent circle grows from where you clicked and fades out
        Ripple rp = ripples.get(m);
        if (rp != null) {
            float t = (System.nanoTime() - rp.start()) / 1e6f / RIPPLE_MS;
            if (t >= 1f) {
                ripples.remove(m);
            } else {
                // a flash in the card's own rounded shape (a clipped circle showed square corners)
                float e = 1f - easeOutCubic(t);
                Render2DEngine.drawRound(context, x, y, w, h, R, Render2DEngine.injectAlpha(acc, (int) (45 * e)));
            }
        }

        // no icon on the cards (like BK): the name starts at the card's left edge
        float textX = x + 11f;

        // toggle switch (top-right)
        float swW = 22f, swH = 12f;
        float swX = x + w - swW - 9f, swY = y + 13f;
        Render2DEngine.drawRound(context, swX, swY, swW, swH, swH / 2f, Render2DEngine.interpolateColorC(SWITCH_OFF, acc, en));
        float knob = swH - 4f;
        // springy knob: a small overshoot (ease-out-back) so the switch snaps over instead of sliding flat
        float knobT = (float) Math.min(1.08, Math.max(-0.08, EaseOutBack.dropAnimation(en)));
        Render2DEngine.drawRound(context, swX + 2f + (swW - knob - 4f) * knobT, swY + 2f, knob, knob, knob / 2f, Color.WHITE);

        // settings gear appears on hover, left of the switch
        if (hv > 0.02f && hasSettings(m))
            drawIcon(context, "settings", swX - 15f, swY + 1f, 10f, Render2DEngine.injectAlpha(TEXT_DIM, (int) (255 * hv)));

        // name
        float nameMax = (swX - 18f) - textX;
        Color nameColor = Render2DEngine.interpolateColorC(TEXT, Color.WHITE, en);
        FontRenderers.sf_medium.drawString(context, trim(FontRenderers.sf_medium, m.getName(), nameMax), textX, y + 12f, nameColor.getRGB());
        if (searching) {
            FontRenderers.sf_medium_mini.drawString(context, m.getCategory().getName(), textX, y + 22f, TEXT_MUTED.getRGB());
        }

        // description
        String desc = trim(FontRenderers.sf_medium_mini, describe(m), w - 18f - (hasBind(m) ? 34f : 0f));
        FontRenderers.sf_medium_mini.drawString(context, desc, x + 9f, y + h - 15f, TEXT_DIM.getRGB());

        // bind chip (bottom-right)
        String bindStr = bindingModule == m ? "..." : shortBind(m.getBind().getBind());
        if (!bindStr.isEmpty()) {
            float bw = FontRenderers.sf_medium_mini.getStringWidth(bindStr) + 8f;
            float bx = x + w - bw - 8f, by = y + h - 18f;
            Render2DEngine.drawRound(context, bx, by, bw, 11f, 5.5f,
                    bindingModule == m ? Render2DEngine.injectAlpha(acc, 140) : new Color(255, 255, 255, 18));
            FontRenderers.sf_medium_mini.drawString(context, bindStr, bx + 4f, by + 3f,
                    (bindingModule == m ? Color.WHITE : TEXT_DIM).getRGB());
        }

        if (hovered) { String d = describe(m); hoveredDesc = d.isEmpty() ? null : d; }

        Card c = new Card();
        c.module = m;
        c.x = x;
        c.y = baseY;
        c.w = w;
        c.h = h;
        cards.add(c);
    }

    private boolean hasBind(Module m) {
        return bindingModule == m || !shortBind(m.getBind().getBind()).isEmpty();
    }

    private boolean hasSettings(Module m) {
        for (AbstractElement el : getElements(m)) if (el.isVisible()) return true;
        return false;
    }

    // ------------------------------------------------------------------ palette

    private void renderPalette(DrawContext context, int mouseX, int mouseY, float px, float py, float panelW, float panelH) {
        paletteRects.clear();

        int n = ColorPalette.SWATCHES.size();
        float dot = 14f, gap = 6f, barPadX = 11f, barH = 28f;
        float resetW = 44f, sep = 10f;
        float rowW = n * dot + (n - 1) * gap + sep + resetW;
        float barW = rowW + barPadX * 2f;
        float barX = px + (panelW - barW) / 2f;
        float barY = py + panelH + 9f;

        if (Render2DEngine.isHovered(mouseX, mouseY, barX, barY, barW, barH))
            anyHovered = true;

        glassPanel(context, barX, barY, barW, barH, 13f, true);

        Color active = ColorPalette.getActive();
        float x = barX + barPadX;
        float y = barY + (barH - dot) / 2f;
        String tip = null;
        float tipX = 0f;

        for (int i = 0; i < n; i++) {
            Color c = ColorPalette.SWATCHES.get(i);
            boolean hovered = Render2DEngine.isHovered(mouseX, mouseY, x - 2f, y - 2f, dot + 4f, dot + 4f);
            boolean selected = active != null && active.getRGB() == c.getRGB();

            // eased hover and selection, per swatch
            float hv = AnimationUtility.fast(swatchHover[i], hovered ? 1f : 0f, 18f);
            swatchHover[i] = hv;
            float sl = AnimationUtility.fast(swatchSel[i], selected ? 1f : 0f, 14f);
            swatchSel[i] = sl;

            float grow = 1.8f * hv;
            float s = dot + grow * 2f;
            if (sl > 0.02f || hv > 0.02f)
                Render2DEngine.drawBlurredShadow(context, x - 3f, y - 3f, dot + 6f, dot + 6f, 9,
                        Render2DEngine.injectAlpha(c, (int) (60 * hv + 120 * sl)));
            // selected: a white ring around the swatch, drawn as a slightly bigger white disc behind it
            if (sl > 0.02f) {
                float ring = 2.2f * sl;
                Render2DEngine.drawRound(context, x - grow - ring, y - grow - ring, s + ring * 2f, s + ring * 2f,
                        (s + ring * 2f) / 2f, Render2DEngine.injectAlpha(Color.WHITE, (int) (235 * sl)));
                Render2DEngine.drawRound(context, x - grow - ring * 0.45f, y - grow - ring * 0.45f, s + ring * 0.9f, s + ring * 0.9f,
                        (s + ring * 0.9f) / 2f, new Color(18, 18, 24, (int) (255 * sl)));
            }
            Render2DEngine.drawRound(context, x - grow, y - grow, s, s, s / 2f, c);

            if (hovered) {
                tip = ColorPalette.NAMES.get(i);
                tipX = x + dot / 2f;
            }
            paletteRects.add(new float[]{x, y, dot, dot, i});
            x += dot + gap;
        }
        x += sep - gap;

        // divider
        Render2DEngine.drawRect(context, x - sep / 2f, barY + 7f, 0.6f, barH - 14f, HAIRLINE);


        Render2DEngine.drawRect(context, x - sep / 2f, barY + 7f, 0.6f, barH - 14f, HAIRLINE);

        // reset
        float ry = barY + (barH - 16f) / 2f;
        boolean resetHov = Render2DEngine.isHovered(mouseX, mouseY, x, ry, resetW, 16f);
        resetHover = AnimationUtility.fast(resetHover, resetHov ? 1f : 0f, 16f);
        Render2DEngine.drawRound(context, x, ry, resetW, 16f, 5f, Render2DEngine.interpolateColorC(card(), cardHover(), resetHover));
        // a little circular arrow
        float cx0 = x + 9f, cy0 = ry + 8f;
        Color rc = Render2DEngine.interpolateColorC(TEXT_DIM, TEXT, resetHover);
        for (int k = 0; k < 14; k++) {
            double a = Math.toRadians(-60 + k * 20 + resetHover * 90);
            Render2DEngine.drawRound(context, (float) (cx0 + Math.cos(a) * 3.6f) - 0.7f, (float) (cy0 + Math.sin(a) * 3.6f) - 0.7f, 1.4f, 1.4f, 0.7f, rc);
        }
        FontRenderers.sf_medium_mini.drawString(context, "Reset", x + 16f, ry + 5.5f, rc.getRGB());
        if (resetHov) {
            tip = "Default colours";
            tipX = x + resetW / 2f;
        }
        paletteRects.add(new float[]{x, ry, resetW, 16f, -1});

        // tooltip under the bar
        if (tip != null) {
            float tw = FontRenderers.sf_medium_mini.getStringWidth(tip) + 10f;
            float tx = tipX - tw / 2f, ty = barY + barH + 4f;
            Render2DEngine.drawRound(context, tx, ty, tw, 12f, 4f, new Color(16, 16, 22, 230));
            FontRenderers.sf_medium_mini.drawString(context, tip, tx + 5f, ty + 3.5f, TEXT.getRGB());
        }
    }

    private final float[] swatchHover = new float[32];
    private final float[] swatchSel = new float[32];
    private float resetHover;

    // ------------------------------------------------------------------ settings panel

    private final TargetEspPreview targetEspPreview = new TargetEspPreview();

    /** Room the Target ESP preview takes right of the settings panel (0 for every other module). */
    private float previewExtra() {
        Module sm = settingsModule != null ? settingsModule : settingsShown;
        return sm instanceof thunder.hack.features.modules.render.TargetESP ? TargetEspPreview.WIDTH + 8f : 0f;
    }

    private void renderSettings(DrawContext context, int mouseX, int mouseY, float px, float py, float panelW, float panelH, float delta) {
        // While the panel closes, settingsModule is already null - keep drawing the module it showed so it can
        // slide away, shrink and fade out instead of vanishing in one frame.
        Module sm = settingsModule != null ? settingsModule : settingsShown;
        if (settingsAnim < 0.01f || sm == null) return;
        float vis = easeInOutCubic(settingsAnim);
        var panelM = context.getMatrices();
        panelM.pushMatrix();
        try {
        thunder.hack.gui.font.FontRenderer.globalAlpha = vis;

        float sw = mc.getWindow().getScaledWidth() / guiSize();
        spW = 172f;
        // Text in Minecraft keeps its settings in its own editor: the panel holds one button that opens it
        boolean editor = sm instanceof thunder.hack.features.modules.render.LyricsText || sm instanceof thunder.hack.features.modules.render.ESP
                || sm instanceof thunder.hack.features.modules.misc.AutoMine || sm instanceof thunder.hack.features.modules.misc.Emotes;
        List<AbstractElement> els = editor ? List.of() : getElements(sm);
        float contentTotal = editor ? 44f : 0f;
        for (AbstractElement el : els) if (el.isVisible()) contentTotal += elementHeight(el);
        float headH = 34f;
        spH = Math.max(60f, Math.min(panelH, headH + contentTotal + 8f));
        spY = py;
        float targetX = px + panelW + 8f;
        float animatedX = targetX - (1f - vis) * 34f;
        spX = Math.min(animatedX, sw - spW - 4f - previewExtra());
        // grows in from 94% / shrinks back to it, anchored on the panel's left edge (the side it slides from)
        float sc = 0.94f + 0.06f * vis;
        panelM.translate(spX, spY + spH / 2f);
        panelM.scale(sc, sc);
        panelM.translate(-spX, -(spY + spH / 2f));

        if (Render2DEngine.isHovered(mouseX, mouseY, spX, spY, spW, spH))
            anyHovered = true;

        glassPanel(context, spX, spY, spW, spH, 14f, true);

        // header: icon chip, name, enable switch, close
        Color acc = accent();
        Render2DEngine.drawRound(context, spX + 9f, spY + 9f, 16f, 16f, 5f, Render2DEngine.injectAlpha(acc, 90));
        drawIcon(context, categoryIcon(sm.getCategory()), spX + 12f, spY + 12f, 10f, Color.WHITE);

        spCloseX = spX + spW - 17f;
        spCloseY = spY + 12f;
        spSwitchX = spCloseX - 28f;
        spSwitchY = spY + 11f;

        String title = trim(FontRenderers.sf_medium, sm.getName(), spSwitchX - (spX + 31f) - 4f);
        FontRenderers.sf_medium.drawString(context, title, spX + 31f, spY + 14f, TEXT.getRGB());

        float en = cardEnableAnim.getOrDefault(sm, sm.isEnabled() ? 1f : 0f);
        Render2DEngine.drawRound(context, spSwitchX, spSwitchY, 22f, 12f, 6f, Render2DEngine.interpolateColorC(SWITCH_OFF, acc, en));
        Render2DEngine.drawRound(context, spSwitchX + 2f + 10f * en, spSwitchY + 2f, 8f, 8f, 4f, Color.WHITE);

        boolean closeHov = Render2DEngine.isHovered(mouseX, mouseY, spCloseX - 3f, spCloseY - 3f, 14f, 14f);
        if (closeHov) Render2DEngine.drawRound(context, spCloseX - 3f, spCloseY - 3f, 14f, 14f, 4f, CARD_HOVER);
        drawIcon(context, "close", spCloseX, spCloseY, 8f, closeHov ? TEXT : TEXT_DIM);
        Render2DEngine.drawRect(context, spX + 9f, spY + headH - 4f, spW - 18f, 0.6f, HAIRLINE);

        // elements
        float ex = spX + 9f;
        float ew = spW - 18f;
        float top = spY + headH;
        float viewH = spH - headH - 4f;

        float maxScroll = Math.max(0f, contentTotal - viewH);
        scrollSettingsTarget = Math.max(-maxScroll, Math.min(0f, scrollSettingsTarget));
        scrollSettings = AnimationUtility.fast(scrollSettings, scrollSettingsTarget, 12f);

        Render2DEngine.addWindow(context, spX, top, spX + spW, spY + spH - 4f, 1.0);
        float offY = scrollSettings;
        long now = System.currentTimeMillis();
        int arriving = 0;
        for (AbstractElement el : els) {
            if (!el.isVisible()) {
                // hidden (a closed group, another module) - it reveals again from scratch next time it shows
                revealedAt.remove(el);
                continue;
            }
            el.setOffsetY(offY);
            el.setX(ex);
            el.setY(top);
            el.setWidth(ew);
            el.setHeight(13);
            if (el instanceof ColorPickerElement picker) el.setHeight(picker.getHeight());
            else if (el instanceof SliderElement) el.setHeight(18);
            if (el instanceof ModeElement combo) {
                combo.setWHeight(13);
                el.setHeight(13 + combo.listHeight());
            }
            // Text reveal: rows that just appeared cascade in, each a little after the one above, sliding from
            // the left while their text fades up.
            Long shown = revealedAt.get(el);
            if (shown == null) {
                shown = now + arriving * REVEAL_STAGGER_MS;
                revealedAt.put(el, shown);
                arriving++;
            }
            float reveal = easeOutCubic(Math.clamp((now - shown) / REVEAL_MS, 0f, 1f));

            float elY = top + offY;
            if (elY + el.getHeight() >= top && elY <= spY + spH - 4f && reveal > 0.01f) {
                var m = context.getMatrices();
                m.pushMatrix();
                m.translate(-(1f - reveal) * 14f, 0f);
                thunder.hack.gui.font.FontRenderer.globalAlpha = reveal * vis;
                try {
                    el.render(context, mouseX, mouseY, delta);
                } finally {
                    thunder.hack.gui.font.FontRenderer.globalAlpha = vis;
                    m.popMatrix();
                }
            }
            offY += el.getHeight();
        }
        Render2DEngine.popWindow();

        if (editor) {
            // a pane of liquid glass with an icon: "Otwórz edytor"
            editorBtnX = ex;
            editorBtnY = top + 6f;
            editorBtnW = ew;
            editorBtnH = 30f;
            boolean hov = Render2DEngine.isHovered(mouseX, mouseY, editorBtnX, editorBtnY, editorBtnW, editorBtnH);
            if (matt()) {
                // Matt: a solid button, no glass
                Render2DEngine.drawRoundSmooth(context, editorBtnX - 0.5f, editorBtnY - 0.5f, editorBtnW + 1f, editorBtnH + 1f, 9.5f, MATT_OUTLINE);
                Render2DEngine.drawRoundSmooth(context, editorBtnX, editorBtnY, editorBtnW, editorBtnH, 9f, hov ? MATT_CARD_HOVER : MATT_CARD);
                if (hov)
                    Render2DEngine.drawRound(context, editorBtnX, editorBtnY, editorBtnW, editorBtnH, 9f, Render2DEngine.injectAlpha(acc, 40));
            } else {
                if (!thunder.hack.utility.render.BkLiquidGlass.glass(context, editorBtnX, editorBtnY, editorBtnW, editorBtnH, 9f,
                        thunder.hack.utility.render.BkLiquidGlass.DISTORTION, vis))
                    Render2DEngine.drawRound(context, editorBtnX, editorBtnY, editorBtnW, editorBtnH, 9f, new Color(30, 30, 38, 200));
                Render2DEngine.drawRound(context, editorBtnX, editorBtnY, editorBtnW, editorBtnH, 9f,
                        hov ? Render2DEngine.injectAlpha(acc, 70) : new Color(12, 12, 12, 110));
            }
            Render2DEngine.drawRound(context, editorBtnX + 8f, editorBtnY + 7f, 16f, 16f, 5f, Render2DEngine.injectAlpha(acc, 110));
            drawIcon(context, "edithud", editorBtnX + 11f, editorBtnY + 10f, 10f, Color.WHITE);
            FontRenderers.sf_medium.drawString(context, "Otwórz edytor", editorBtnX + 31f, editorBtnY + 9f, TEXT.getRGB());
            FontRenderers.sf_medium_mini.drawString(context, "efekty, kolory, podgląd", editorBtnX + 31f, editorBtnY + 19f, TEXT_DIM.getRGB());
        } else if (contentTotal <= 0.5f)
            FontRenderers.sf_medium_mini.drawString(context, "No configurable settings.", spX + 10f, top + 6f, TEXT_DIM.getRGB());

        // Target ESP: your skin with the effect you have set up, right of its settings
        if (sm instanceof thunder.hack.features.modules.render.TargetESP targetEsp) {
            float prH = Math.min(panelH, Math.max(spH, 220f));
            targetEspPreview.render(context, targetEsp, spX + spW + 8f, spY, TargetEspPreview.WIDTH, prH);
        }
        } finally {
            thunder.hack.gui.font.FontRenderer.globalAlpha = 1f;
            panelM.popMatrix();
        }
    }

    private float elementHeight(AbstractElement el) {
        if (el instanceof ColorPickerElement picker) return picker.getHeight();
        if (el instanceof SliderElement) return 18;
        if (el instanceof ModeElement combo)
            return 13 + combo.listHeight();
        return 13;
    }

    // ------------------------------------------------------------------ cosmetics

    /*
     * Wardrobe page, ported from BKClient's CosmeticsPage (MIT, bkubiakdev) into this GUI's style: slot chips,
     * a "none" card plus one card per cosmetic with a live 3D preview, click to equip, click again to remove.
     * Like the rest of the tabs it has no switch animations - the page, its chips and its cards appear at once.
     */
    private boolean cosmeticsOpen;
    /** The other in-window tabs: "gui" (Edit GUI) or "rynek" (Auto Rynek), null for a category. */
    private String page;
    private final EditGuiPanel editGui = new EditGuiPanel();

    private boolean onPage() {
        return cosmeticsOpen || page != null;
    }

    /** Opens the click GUI on one of its in-window tabs ("rynek", "gui"). */
    public static void openPage(String tab) {
        ClickGUI gui = getClickGui();
        gui.cosmeticsOpen = false;
        gui.page = tab;
        net.minecraft.client.MinecraftClient.getInstance().setScreen(gui);
    }

    /** Opens the Edit GUI tab (dev hook for screenshot checks). */
    public void devOpenEditGui() {
        cosmeticsOpen = false;
        page = "gui";
    }

    private float rynekBtnX, rynekBtnY, rynekBtnW, rynekBtnH;
    /** The Text in Minecraft settings panel's "Otwórz edytor" button, as last drawn. */
    private float editorBtnX, editorBtnY, editorBtnW, editorBtnH;

    /**
     * Auto Rynek tab. BK's market page arrives with the AutoMarket port; until then the tab switches the current
     * market module and opens its window.
     */
    /** BKClient's Auto-Market tab, 1:1 (see BkMarketPage). */
    private final BkMarketPage marketPage = new BkMarketPage();

    /** Configs & Friends inside the window, like Auto Rynek: the config list and the friends list side by side. */
    private final thunder.hack.gui.windows.impl.ConfigWindow cfgWin = new thunder.hack.gui.windows.impl.ConfigWindow(0, 0, 200, 180, null);
    private final thunder.hack.gui.windows.impl.FriendsWindow frWin = new thunder.hack.gui.windows.impl.FriendsWindow(0, 0, 200, 180, null);

    private void renderConfigsPage(DrawContext context, int mouseX, int mouseY, float x, float y, float w, float h) {
        float gap = 8f, pw = (w - gap * 3f) / 2f, ph = h - gap * 2f, py = y + gap;
        float p0 = x + gap, p1 = p0 + pw + gap;
        // bez ramek: dwie kolumny (configi i znajomi) leżą wprost na oknie, rozdzielone cienką linią
        Render2DEngine.drawRect(context, p1 - gap / 2f - 0.5f, py + 6f, 1f, ph - 12f, new Color(255, 255, 255, 18));
        cfgWin.embed(p0 + 4f, py + 4f, pw - 6f, ph - 8f);
        frWin.embed(p1 + 4f, py + 4f, pw - 6f, ph - 8f);
        cfgWin.render(context, mouseX, mouseY);
        frWin.render(context, mouseX, mouseY);
    }

    private void renderRynekPage(DrawContext context, int mouseX, int mouseY, float x, float y, float w, float h) {
        marketPage.render(context, mouseX, mouseY, x, y, w, h);
    }

    private void rynekClick(double mx, double my, int button) {
        marketPage.click(mx, my, button);
    }
    private thunder.hack.features.cosmetics.CosmeticSlot cosmeticSlot = thunder.hack.features.cosmetics.CosmeticSlot.BACKPACK;
    private float cosScroll, cosScrollTarget;
    private float cosGridTop, cosGridBottom;
    private record CosmeticCard(thunder.hack.features.cosmetics.CosmeticEntry entry, float x, float y, float w, float h) {}
    private record CosmeticChip(thunder.hack.features.cosmetics.CosmeticSlot slot, float x, float y, float w, float h) {}
    private final List<CosmeticCard> cosmeticCards = new ArrayList<>();
    private final List<CosmeticChip> cosmeticChips = new ArrayList<>();
    private static final float COS_CARD_H = 112f;
    private static final float COS_PREVIEW_H = 76f;

    private static String slotName(thunder.hack.features.cosmetics.CosmeticSlot slot) {
        return switch (slot) {
            case BACKPACK -> "Backpacks";
            case WINGS -> "Wings";
            case MELEE -> "Melee";
            case CHARACTER -> "Characters";
        };
    }

    private String cosmeticsSubtitle() {
        var equipped = thunder.hack.features.cosmetics.CosmeticManager.getInstance().equipped(cosmeticSlot);
        String hint = cosmeticSlot == thunder.hack.features.cosmetics.CosmeticSlot.MELEE
                ? "swords & axes  •  G inspect" : cosmeticSlot == thunder.hack.features.cosmetics.CosmeticSlot.CHARACTER
                ? "replaces your skin" : "only you see it";
        return "Equipped: " + (equipped == null ? "none" : equipped.name()) + "  •  " + hint;
    }

    private void renderCosmetics(DrawContext context, int mouseX, int mouseY, float cx, float py, float cw, float panelH) {
        var manager = thunder.hack.features.cosmetics.CosmeticManager.getInstance();
        var slots = thunder.hack.features.cosmetics.CosmeticSlot.values();
        float gx = cx + 12f, gw = cw - 24f;

        // slot chips
        cosmeticChips.clear();
        float chipY = py + HEADER_H + 6f, chipH = 18f, chipGap = 6f;
        float chipW = Math.min(96f, (gw - chipGap * (slots.length - 1)) / slots.length);
        for (int i = 0; i < slots.length; i++) {
            var slot = slots[i];
            float x = gx + i * (chipW + chipGap);
            boolean selected = slot == cosmeticSlot;
            boolean hovered = Render2DEngine.isHovered(mouseX, mouseY, x, chipY, chipW, chipH);
            Render2DEngine.drawRound(context, x, chipY, chipW, chipH, 6f, selected
                    ? Render2DEngine.injectAlpha(accent(), 70)
                    : new Color(255, 255, 255, hovered ? 22 : 10));
            FontRenderers.sf_medium_mini.drawCenteredString(context, slotName(slot), x + chipW / 2f, chipY + 6.5f,
                    (selected ? accentText() : hovered ? TEXT : TEXT_DIM).getRGB());
            cosmeticChips.add(new CosmeticChip(slot, x, chipY, chipW, chipH));
        }

        // grid
        var entries = thunder.hack.features.cosmetics.CosmeticCatalog.entries(cosmeticSlot);
        cosGridTop = chipY + chipH + 7f;
        cosGridBottom = py + panelH - 18f;
        float viewH = cosGridBottom - cosGridTop;
        float gap = 8f;
        int cols = Math.max(2, Math.min(4, (int) (gw / 112f)));
        float cardW = (gw - gap * (cols - 1)) / cols;
        int count = entries.size() + 1;
        int rows = (count + cols - 1) / cols;
        float totalH = rows * (COS_CARD_H + gap) - gap;
        float maxScroll = Math.max(0f, totalH - viewH);
        cosScrollTarget = Math.max(-maxScroll, Math.min(0f, cosScrollTarget));
        cosScroll = AnimationUtility.fast(cosScroll, cosScrollTarget, 12f);

        cosmeticCards.clear();
        List<thunder.hack.features.cosmetics.render.CosmeticPreviewGui.Card> previews = new ArrayList<>();
        var equipped = manager.equipped(cosmeticSlot);
        Render2DEngine.addWindow(context, gx - 2f, cosGridTop, gx + gw + 2f, cosGridBottom, 1.0);
        for (int i = 0; i < count; i++) {
            float x = gx + (i % cols) * (cardW + gap);
            float y = cosGridTop + (i / cols) * (COS_CARD_H + gap) + cosScroll;
            if (y + COS_CARD_H < cosGridTop || y > cosGridBottom) continue;
            var entry = i == 0 ? null : entries.get(i - 1);
            boolean selected = entry == null ? equipped == null : manager.isEquipped(entry);
            boolean hovered = Render2DEngine.isHovered(mouseX, mouseY, x, y, cardW, COS_CARD_H)
                    && mouseY >= cosGridTop && mouseY <= cosGridBottom;
            cosmeticCards.add(new CosmeticCard(entry, x, y, cardW, COS_CARD_H));

            Render2DEngine.drawRound(context, x, y, cardW, COS_CARD_H, 8f, hovered ? cardHover() : card());
            if (selected)
                Render2DEngine.drawRound(context, x, y, cardW, COS_CARD_H, 8f, Render2DEngine.injectAlpha(accent(), 38));
            Render2DEngine.drawRound(context, x + 5f, y + 5f, cardW - 10f, COS_PREVIEW_H, 6f, new Color(0, 0, 0, 60));
            if (entry == null) {
                drawIcon(context, "close", x + cardW / 2f - 9f, y + 5f + COS_PREVIEW_H / 2f - 9f, 18f, TEXT_MUTED);
            } else {
                previews.add(new thunder.hack.features.cosmetics.render.CosmeticPreviewGui.Card(
                        entry, x + 8f, y + 7f, cardW - 16f, COS_PREVIEW_H - 4f, 1f));
            }
            if (selected) {
                Render2DEngine.drawRound(context, x + cardW - 17f, y + 9f, 10f, 10f, 3f, accent());
            }

            // text is not scissor-clipped: only draw it while the line is inside the grid
            float nameY = y + COS_PREVIEW_H + 12f, actionY = y + COS_PREVIEW_H + 24f;
            String name = entry == null ? "None" : entry.name();
            if (nameY >= cosGridTop && nameY + 8f <= cosGridBottom)
                FontRenderers.sf_medium.drawString(context, trim(FontRenderers.sf_medium, name, cardW - 14f), x + 7f, nameY, TEXT.getRGB());
            String action = selected ? (entry == null ? "Selected" : "Click to remove") : "Click to equip";
            if (actionY >= cosGridTop && actionY + 7f <= cosGridBottom)
                FontRenderers.sf_medium_mini.drawString(context, action, x + 7f, actionY,
                        (selected ? accentText() : TEXT_MUTED).getRGB());
        }
        Render2DEngine.popWindow();

        thunder.hack.features.cosmetics.render.CosmeticPreviewGui.submit(context, previews,
                (int) Math.floor(gx - 2f), (int) Math.ceil(cosGridTop), (int) Math.ceil(gx + gw + 2f), (int) Math.floor(cosGridBottom));

        // scrollbar
        if (maxScroll > 0f) {
            float trackH = viewH - 4f;
            float thumbH = Math.max(18f, trackH * (viewH / totalH));
            float thumbY = cosGridTop + 2f + (trackH - thumbH) * (-cosScroll / maxScroll);
            Render2DEngine.drawRound(context, cx + cw - 7f, thumbY, 3f, thumbH, 1.5f, new Color(255, 255, 255, 50));
        }

        String footer = manager.persistenceError() != null ? manager.persistenceError()
                : entries.size() + " in collection";
        FontRenderers.sf_medium_mini.drawString(context, footer, gx, py + panelH - 12f,
                (manager.persistenceError() != null ? new Color(0xFFB454) : TEXT_MUTED).getRGB());
    }

    /** Left click on the cosmetics page; true when it was consumed. */
    private boolean cosmeticsClick(int mx, int my) {
        for (CosmeticChip chip : cosmeticChips) {
            if (!Render2DEngine.isHovered(mx, my, chip.x(), chip.y(), chip.w(), chip.h())) continue;
            if (chip.slot() != cosmeticSlot) {
                cosmeticSlot = chip.slot();
                cosScroll = cosScrollTarget = 0f;
                thunder.hack.utility.UiSounds.play(thunder.hack.utility.UiSounds.Sound.TAP, 0.5f);
            }
            return true;
        }
        if (my < cosGridTop || my > cosGridBottom) return false;
        var manager = thunder.hack.features.cosmetics.CosmeticManager.getInstance();
        for (CosmeticCard card : cosmeticCards) {
            if (!Render2DEngine.isHovered(mx, my, card.x(), card.y(), card.w(), card.h())) continue;
            boolean remove = card.entry() == null || manager.isEquipped(card.entry());
            if (remove) manager.unequip(cosmeticSlot);
            else manager.equip(card.entry());
            thunder.hack.utility.UiSounds.play(thunder.hack.utility.UiSounds.Sound.TAP, 0.5f);
            return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ helpers

    private List<Module> filteredModules() {
        if (searchActive && !searchText.isEmpty())
            return Managers.MODULE.getModulesSearch(searchText);
        return Managers.MODULE.getModulesByCategory(selectedCategory);
    }

    private List<AbstractElement> getElements(Module module) {
        return elementCache.computeIfAbsent(module, ElementFactory::build);
    }

    /** When each settings row started (or will start) revealing its text - see renderSettings. */
    private final java.util.Map<AbstractElement, Long> revealedAt = new java.util.HashMap<>();
    private static final float REVEAL_MS = 240f;
    private static final long REVEAL_STAGGER_MS = 28L;

    private void openSettings(Module module) {
        if (settingsModule == null)
            thunder.hack.utility.UiSounds.play(thunder.hack.utility.UiSounds.Sound.SLIDE_IN);
        else if (settingsModule != module) // switching straight to another module's settings opens them too
            thunder.hack.utility.UiSounds.play(thunder.hack.utility.UiSounds.Sound.SLIDE_IN);
        // every row of the newly opened module reveals again
        revealedAt.clear();
        settingsModule = module;
        settingsShown = module;
        scrollSettings = scrollSettingsTarget = 0f;
    }

    /** Dev hook (screenshot checks): open the settings panel of a module. */
    public void devOpenSettings(Module module) {
        openSettings(module);
    }

    /** The module the settings panel last showed - drawn while it animates closed. */
    private Module settingsShown;

    private void closeSettings() {
        if (settingsModule != null)
            thunder.hack.utility.UiSounds.play(thunder.hack.utility.UiSounds.Sound.SLIDE_OUT);
        settingsModule = null;
    }

    private String shortBind(String b) {
        if (b == null || b.equalsIgnoreCase("none")) return "";
        return switch (b) {
            case "LEFT_CONTROL" -> "LCtrl";
            case "RIGHT_CONTROL" -> "RCtrl";
            case "LEFT_SHIFT" -> "LShift";
            case "RIGHT_SHIFT" -> "RShift";
            case "LEFT_ALT" -> "LAlt";
            case "RIGHT_ALT" -> "RAlt";
            default -> b;
        };
    }

    private String trim(FontRenderer fr, String s, float maxW) {
        if (s == null) return "";
        if (fr.getStringWidth(s) <= maxW) return s;
        while (s.length() > 1 && fr.getStringWidth(s + "...") > maxW)
            s = s.substring(0, s.length() - 1);
        return s + "...";
    }

    /** Keeps the END of the text (what you are typing) visible in the search pill. */
    private String trimLeft(FontRenderer fr, String s, float maxW) {
        while (s.length() > 1 && fr.getStringWidth(s) > maxW) s = s.substring(1);
        return s;
    }

    // ------------------------------------------------------------------ input

    @Override
    public boolean mouseClicked(net.minecraft.client.gui.Click click, boolean doubled) {
        int mx = (int) (click.x() / guiSize());
        int my = (int) (click.y() / guiSize());
        int button = click.button();

        // binding mode (entered via middle-click on a card): next mouse-button sets a mouse bind
        if (bindingModule != null) {
            bindingModule.setBind(button, true, false);
            bindingModule = null;
            return true;
        }

        // settings panel (topmost)
        if (settingsModule != null && settingsAnim > 0.5f) {
            if (Render2DEngine.isHovered(mx, my, spCloseX - 4f, spCloseY - 4f, 16f, 16f)) {
                closeSettings();
                return true;
            }
            if (Render2DEngine.isHovered(mx, my, spSwitchX - 2f, spSwitchY - 2f, 26f, 16f)) {
                if (settingsModule.isToggleable()) settingsModule.toggle();
                return true;
            }
            if (settingsModule instanceof thunder.hack.features.modules.render.LyricsText text
                    && Render2DEngine.isHovered(mx, my, editorBtnX, editorBtnY, editorBtnW, editorBtnH)) {
                thunder.hack.utility.UiSounds.play(thunder.hack.utility.UiSounds.Sound.TAP, 0.5f);
                mc.setScreen(new TextEditorScreen(this, text));
                return true;
            }
            if (settingsModule instanceof thunder.hack.features.modules.render.ESP esp
                    && Render2DEngine.isHovered(mx, my, editorBtnX, editorBtnY, editorBtnW, editorBtnH)) {
                thunder.hack.utility.UiSounds.play(thunder.hack.utility.UiSounds.Sound.TAP, 0.5f);
                mc.setScreen(new EspEditorScreen(this, esp));
                return true;
            }
            if (settingsModule instanceof thunder.hack.features.modules.misc.Emotes
                    && Render2DEngine.isHovered(mx, my, editorBtnX, editorBtnY, editorBtnW, editorBtnH)) {
                thunder.hack.utility.UiSounds.play(thunder.hack.utility.UiSounds.Sound.TAP, 0.5f);
                mc.setScreen(new EmoteEditorScreen(this));
                return true;
            }
            if (settingsModule instanceof thunder.hack.features.modules.misc.AutoMine mine
                    && Render2DEngine.isHovered(mx, my, editorBtnX, editorBtnY, editorBtnW, editorBtnH)) {
                thunder.hack.utility.UiSounds.play(thunder.hack.utility.UiSounds.Sound.TAP, 0.5f);
                mc.setScreen(new AutoMineScreen(this, mine));
                return true;
            }
            if (Render2DEngine.isHovered(mx, my, spX, spY, spW, spH)) {
                for (AbstractElement el : getElements(settingsModule))
                    if (el.isVisible())
                        el.mouseClicked(mx, my, button);
                return true;
            }
        }

        // search pill
        if (Render2DEngine.isHovered(mx, my, searchX, searchY, searchW, searchH)) {
            if (button == 1) searchText = "";
            searchActive = true;
            return true;
        }

        for (float[] r : paletteRects) {
            if (!Render2DEngine.isHovered(mx, my, r[0], r[1], r[2], r[3])) continue;
            int index = (int) r[4];
            if (index < 0) ColorPalette.reset();
            else ColorPalette.apply(ColorPalette.SWATCHES.get(index));
            thunder.hack.utility.UiSounds.play(thunder.hack.utility.UiSounds.Sound.TAP, 0.5f);
            return true;
        }

        for (Row r : sidebarRows) {
            if (!Render2DEngine.isHovered(mx, my, r.x(), r.y(), r.w(), r.h())) continue;
            // a light tick on every sidebar click: switching category, Configs, Friends, Edit HUD
            boolean changes = r.cat() == null || r.cat() != selectedCategory || cosmeticsOpen;
            if (changes) thunder.hack.utility.UiSounds.play(thunder.hack.utility.UiSounds.Sound.TAP, 0.5f);
            if (r.cat() != null) {
                selectedCategory = r.cat();
                cosmeticsOpen = false;
                page = null;
                scrollGrid = scrollGridTarget = 0f;
                searchActive = false;
                searchText = "";
                closeSettings();
            } else if ("cosmetics".equals(r.action()) || "gui".equals(r.action()) || "rynek".equals(r.action()) || "configs".equals(r.action())) {
                // tabs inside the window
                cosmeticsOpen = "cosmetics".equals(r.action());
                page = cosmeticsOpen ? null : r.action();
                searchActive = false;
                searchText = "";
                closeSettings();
            } else {
                handleOtherAction(r.action());
            }
            return true;
        }

        if (cosmeticsOpen && !(searchActive && !searchText.isEmpty()) && button == 0 && cosmeticsClick(mx, my))
            return true;
        if ("gui".equals(page) && !(searchActive && !searchText.isEmpty())) {
            editGui.click(mx, my, button);
            return true;
        }
        if ("rynek".equals(page) && !(searchActive && !searchText.isEmpty())) {
            rynekClick(mx, my, button);
            return true;
        }
        if ("configs".equals(page) && !(searchActive && !searchText.isEmpty())) {
            if (cfgWin.contains(mx, my)) cfgWin.mouseClicked(mx, my, button);
            if (frWin.contains(mx, my)) frWin.mouseClicked(mx, my, button);
            return true;
        }

        if (button == 0 && wpPlus != null && my >= gridTop && my <= gridBottom
                && Render2DEngine.isHovered(mx, my, wpPlus[0], wpPlus[1], wpPlus[2], wpPlus[3])) {
            if (mc.player != null && mc.world != null)
                mc.setScreen(new thunder.hack.features.modules.waypoints.WaypointScreen(ModuleManager.waypoints, this));
            return true;
        }
        if (my >= gridTop && my <= gridBottom) {
            for (Card c : cards) {
                if (!Render2DEngine.isHovered(mx, my, c.x, c.y, c.w, c.h)) continue;
                float swX = c.x + c.w - 22f - 9f;
                boolean switchZone = Render2DEngine.isHovered(mx, my, swX - 3f, c.y + 8f, 28f, 22f);
                boolean gearZone = Render2DEngine.isHovered(mx, my, swX - 18f, c.y + 8f, 15f, 22f);
                if (button == 2) {
                    bindingModule = c.module;
                } else if (button == 1 && c.module == ModuleManager.autoRynek) {
                    // AutoRynek (BK) is set up in its own tab
                    page = "rynek";
                } else if (button == 1 || (button == 0 && gearZone && !switchZone)) {
                    if (settingsModule == c.module) closeSettings();
                    else openSettings(c.module);
                } else if (button == 0) {
                    if (c.module.isToggleable()) {
                        c.module.toggle();
                        ripples.put(c.module, new Ripple(System.nanoTime(), (float) mx - c.x, (float) my - c.y));
                    }
                }
                return true;
            }
        }

        // a click on empty space ends an empty search
        if (searchActive && searchText.isEmpty()) searchActive = false;
        return true;
    }

    private void handleOtherAction(String action) {
        // Windows opens its screen directly: routing it through enable() did nothing whenever the
        // module was left flagged as enabled in the config.
        if ("configs".equals(action) || "friends".equals(action)) {
            ModuleManager.windows.open(action);
            return;
        }
        Module m = "hud".equals(action) ? Managers.MODULE.get("HudEditor") : null;
        if (m != null && !m.isEnabled())
            m.enable();
    }

    @Override
    public boolean mouseReleased(net.minecraft.client.gui.Click click) {
        int mx = (int) (click.x() / guiSize());
        int my = (int) (click.y() / guiSize());
        int button = click.button();
        editGui.release();
        marketPage.release();
        cfgWin.mouseReleased(mx, my, button);
        frWin.mouseReleased(mx, my, button);
        if (settingsModule != null)
            for (AbstractElement el : getElements(settingsModule))
                el.mouseReleased(mx, my, button);
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        float amt = (float) (verticalAmount * 18D);
        // the Target ESP preview zooms with the wheel (it keeps its rectangle in the raw coordinates used here)
        if ((settingsModule != null ? settingsModule : settingsShown) instanceof thunder.hack.features.modules.render.TargetESP
                && targetEspPreview.scroll(mouseX, mouseY, verticalAmount))
            return true;
        mouseX /= guiSize();
        mouseY /= guiSize();
        if ("rynek".equals(page) && !(searchActive && !searchText.isEmpty()) && marketPage.scroll(mouseX, mouseY, verticalAmount))
            return true;
        if ("configs".equals(page) && !(searchActive && !searchText.isEmpty())) {
            int step = (int) Math.round(verticalAmount * 8);
            cfgWin.scrollBy(step);
            frWin.scrollBy(step);
            return true;
        }
        if (settingsModule != null && settingsAnim > 0.5f
                && Render2DEngine.isHovered(mouseX, mouseY, spX, spY, spW, spH))
            scrollSettingsTarget += amt;
        else if (cosmeticsOpen && !(searchActive && !searchText.isEmpty()))
            cosScrollTarget += amt * 2f;
        else
            scrollGridTarget += amt;
        return true;
    }

    @Override
    public boolean charTyped(net.minecraft.client.input.CharInput input) {
        char key = (char) input.codepoint();
        // the key that just set a bind also arrives here as a character - it belongs to the bind, not the search
        if (swallowChar) {
            swallowChar = false;
            return true;
        }
        if ("rynek".equals(page) && marketPage.anyFocused()) {
            marketPage.charTyped(key);
            return true;
        }
        if ("configs".equals(page) && (cfgWin.typing() || frWin.typing())) {
            if (cfgWin.typing()) cfgWin.charTyped(key, input.modifiers());
            if (frWin.typing()) frWin.charTyped(key, input.modifiers());
            return true;
        }
        if (searchActive) {
            if (key >= ' ') {
                searchText += key;
                scrollGrid = scrollGridTarget = 0f;
            }
            return true;
        }
        if (settingsModule != null) {
            for (AbstractElement el : getElements(settingsModule))
                el.charTyped(key, input.modifiers());
            return true;
        }
        // nothing focused: just start typing to search
        if (bindingModule == null && Character.isLetterOrDigit(key)) {
            searchActive = true;
            searchText = String.valueOf(key);
            scrollGrid = scrollGridTarget = 0f;
        }
        return true;
    }

    @Override
    public boolean keyPressed(net.minecraft.client.input.KeyInput input) {
        int keyCode = input.key();
        if ("rynek".equals(page) && marketPage.anyFocused()) {
            marketPage.keyPressed(keyCode, input.modifiers());
            return true;
        }
        if ("configs".equals(page) && (cfgWin.typing() || frWin.typing())) {
            if (cfgWin.typing()) cfgWin.keyPressed(keyCode, input.scancode(), input.modifiers());
            if (frWin.typing()) frWin.keyPressed(keyCode, input.scancode(), input.modifiers());
            return true;
        }

        if (bindingModule != null) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE || keyCode == GLFW.GLFW_KEY_DELETE)
                bindingModule.setBind(-1, false, false);
            else
                bindingModule.setBind(keyCode, false, false);
            bindingModule = null;
            swallowChar = keyCode >= GLFW.GLFW_KEY_SPACE && keyCode <= GLFW.GLFW_KEY_GRAVE_ACCENT;   // only keys that also type a character
            return true;
        }

        if (searchActive) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                searchActive = false;
                searchText = "";
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_BACKSPACE) {
                if (!searchText.isEmpty())
                    searchText = searchText.substring(0, searchText.length() - 1);
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_ENTER && !searchText.isEmpty()) {
                // Enter toggles the top result
                List<Module> res = filteredModules();
                if (!res.isEmpty() && res.getFirst().isToggleable()) res.getFirst().toggle();
                return true;
            }
        }

        if (settingsModule != null)
            for (AbstractElement el : getElements(settingsModule))
                el.keyTyped(keyCode);

        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            if (settingsModule != null) {
                closeSettings();
                return true;
            }
            close();
            return true;
        }
        return false;
    }

    @Override
    public void close() {
        // Play the shrink/settle-out animation first, then actually close once it has finished.
        if (!closing) {
            closing = true;
            thunder.hack.utility.UiSounds.play(thunder.hack.utility.UiSounds.Sound.GUI_CLOSE);
            return;
        }
        reallyClose();
    }

    private void reallyClose() {
        for (List<AbstractElement> els : elementCache.values())
            els.forEach(AbstractElement::onClose);
        super.close();
    }

    /** How long the settings panel takes to slide in / out, in seconds. */
    private static final float SETTINGS_SLIDE = 0.45f;

    private static float easeInOutCubic(float x) {
        return x < 0.5f ? 4f * x * x * x : 1f - (float) Math.pow(-2f * x + 2f, 3) / 2f;
    }

    private static float easeOutCubic(float x) {
        float f = 1f - x;
        return 1f - f * f * f;
    }
}
