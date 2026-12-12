package thunder.hack.gui.clickui;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;
import thunder.hack.core.manager.client.ModuleManager;
import thunder.hack.features.modules.Module;
import thunder.hack.features.modules.client.ClickGui;
import thunder.hack.features.modules.client.HudEditor;
import thunder.hack.gui.font.FontRenderers;
import thunder.hack.utility.ColorPalette;
import thunder.hack.utility.render.Render2DEngine;

import java.awt.Color;
import java.util.List;

/**
 * "Edit GUI" - the whole look of the interface in one window.
 *
 * <p>This replaces the pile of scattered settings the client used to have: instead of hunting for
 * <i>LiquidGlass</i>, <i>GuiTransparency</i> and a palette bar in three different panels, everything that decides
 * how the GUI looks lives here, and every pane in the client reads it from here.
 *
 * <p><b>Colour tiles.</b> Each colour is not a plain chip but a miniature of the client drawn in that colour - a
 * window with a sidebar and switched-on module cards - so "pink" is recognised by eye as "the GUI in pink"
 * before it is clicked, which is the whole point of a colour picker for a whole interface.
 *
 * <p><b>Material.</b> Three controls, and the window itself is the preview because it paints itself with the very
 * same {@code Render2DEngine.drawLiquidGlass} every other pane uses: glass on/off, BK's matte black, and the
 * transparency slider.
 */
public final class GuiEditorScreen extends Screen {
    private static final Color TEXT = new Color(236, 236, 240);
    private static final Color TEXT_DIM = new Color(150, 150, 160);
    private static final Color HAIRLINE = new Color(255, 255, 255, 22);

    private static final int W = 1040;
    private static final int H = 600;

    /** BK's menu timings: 500 ms in, 300 ms out, linear - the same curve its MenuScreen runs on. */
    private static final long OPEN_MS = 500L, CLOSE_MS = 300L;
    /** How much bigger than rest the window starts: BK uses 2.0 - sizing, which is far too much here. */
    private static final float MENU_ZOOM = 0.12f;
    /** BK's dropdown: 250 ms, quintic-out. */
    private static final long DROPDOWN_MS = 250L;
    private static final float DROPDOWN_ITEM_H = 18f, DROPDOWN_PAD = 3f;

    private static final int COLS = 5;
    private static final float CELL_W = 70f;
    private static final float CELL_H = 52f;
    private static final float CELL_GAP = 6f;

    /** The two columns of the page, laid out from the shell's sidebar. */
    private float gridX, gridY, leftColW;

    private final Screen parent;

    private float scale = 1f;
    private float px, py;

    /** Matte shades: BK's black first, then graphite, midnight, plum, forest, espresso, slate and ash. */
    private static final Color[] MATTE_SHADES = {
            new Color(4, 4, 6), new Color(20, 20, 24), new Color(14, 18, 28), new Color(26, 16, 30),
            new Color(12, 24, 20), new Color(30, 24, 18), new Color(30, 30, 34), new Color(48, 44, 44)
    };

    private static final String[] MATTE_SHADE_NAMES = {
            "BK black", "Graphite", "Midnight", "Plum", "Forest", "Espresso", "Slate", "Ash"
    };

    private static final int SLIDER_TRANSPARENCY = 0, SLIDER_BLUR = 1, SLIDER_DARKNESS = 2,
            SLIDER_DISTORTION = 3, SLIDER_GLARE = 4, SLIDER_CHROMATIC = 5, SLIDER_SCALE = 6;

    private float[][] swatchRects = new float[0][];
    private float[][] matteChipRects = new float[0][];
    private float[] glassRect, matteRect, dropdownRect, sliderRect, blurRect, darknessRect, distortionRect,
            glareRect, chromaticRect, scaleRect, resetRect, closeRect;

    /** Which slider is being dragged, -1 for none: the three of them share one drag state. */
    private int draggingSlider = -1;
    private int hoveredSwatch = -1;

    /** BK's menu arrival: 0 on the first frame, 1 once it has settled. */
    private final long openedAt = System.currentTimeMillis();
    private boolean closing;
    private long closeStartedAt;
    private float menuAnim;

    /** BK's shade table: the list under the trigger row, expanded with their quintic-out. */
    private boolean shadeListOpen;
    private float dropdownAnim;
    private float dropdownTweenFrom;
    private long dropdownTweenStart = System.currentTimeMillis();

    private GuiEditorScreen(Screen parent) {
        super(Text.literal("Edit GUI"));
        this.parent = parent;
    }

    public static void open() {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null) return;
        client.setScreen(new GuiEditorScreen(client.currentScreen));
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    /* ------------------------------------------------------------------ */
    /* Layout                                                              */
    /* ------------------------------------------------------------------ */

    private void layout() {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null) return;
        int sw = client.getWindow().getScaledWidth();
        int sh = client.getWindow().getScaledHeight();
        scale = Math.max(0.1f, Math.min(1.15f, 0.9f * Math.min(sw / (float) W, sh / (float) H)));
        px = (sw / scale - W) / 2f;
        py = (sh / scale - H) / 2f;

        // Two columns inside the shell's content area: colour on the left, material on the right - the layout of
        // BK's Interface page, which is what this page is.
        float contentX = ClientShell.SIDEBAR_W + ClientShell.PAD;
        float contentW = W - ClientShell.SIDEBAR_W - ClientShell.PAD * 2f;
        float colW = (contentW - 24f) / 2f;
        float leftX = contentX;
        float rightX = contentX + colW + 24f;
        leftColW = colW;

        List<Color> swatches = ColorPalette.SWATCHES;
        gridX = leftX;
        gridY = ClientShell.BODY_Y + 22f;
        swatchRects = new float[swatches.size()][];
        for (int i = 0; i < swatchRects.length; i++) {
            int col = i % COLS, row = i / COLS;
            swatchRects[i] = new float[]{
                    gridX + col * (CELL_W + CELL_GAP),
                    gridY + row * (CELL_H + CELL_GAP),
                    CELL_W, CELL_H
            };
        }

        // Every row of the material column is one of BK's tables: same plate, same height, same chevrons.
        float ry = ClientShell.BODY_Y + 22f;
        glassRect = new float[]{rightX, ry, colW, 28f};
        ry += 34f;
        matteRect = new float[]{rightX, ry, colW, 28f};
        ry += 34f;
        // BK's table row, then the quick-pick chips under it.
        dropdownRect = new float[]{rightX, ry, colW, 28f};
        ry += 34f;

        matteChipRects = new float[MATTE_SHADES.length][];
        float chipW = 30f, chipGap = 6f;
        for (int i = 0; i < matteChipRects.length; i++)
            matteChipRects[i] = new float[]{rightX + i * (chipW + chipGap), ry, chipW, 20f};
        ry += 28f;

        sliderRect = new float[]{rightX, ry, colW, 28f};
        ry += 34f;
        darknessRect = new float[]{rightX, ry, colW, 28f};
        ry += 34f;
        blurRect = new float[]{rightX, ry, colW, 28f};
        ry += 34f;
        distortionRect = new float[]{rightX, ry, colW, 28f};
        ry += 34f;
        glareRect = new float[]{rightX, ry, colW, 28f};
        ry += 34f;
        chromaticRect = new float[]{rightX, ry, colW, 28f};
        ry += 34f;
        // The interface zoom sits with the material rows: it is the one control that changes the window itself.
        scaleRect = new float[]{rightX, ry, colW, 28f};

        resetRect = new float[]{leftX, gridY + 3f * (CELL_H + CELL_GAP) + 8f, 150f, 24f};
        closeRect = ClientShell.headerButtons(0, W)[2];
    }

    private static boolean hover(float mx, float my, float[] r) {
        return mx >= r[0] && mx <= r[0] + r[2] && my >= r[1] && my <= r[1] + r[3];
    }

    private float designX(double screenX) {
        return (float) (screenX / scale - px);
    }

    private float designY(double screenY) {
        return (float) (screenY / scale - py);
    }

    private static ClickGui clickGui() {
        return ModuleManager.clickGui;
    }

    private static Color accent() {
        return HudEditor.getColor(0);
    }

    /* ------------------------------------------------------------------ */
    /* Drawing                                                             */
    /* ------------------------------------------------------------------ */

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        layout();
        int sw = context.getScaledWindowWidth();
        int sh = context.getScaledWindowHeight();

        // BK's menu animation, whole: linear progress, 500 ms in and 300 ms out, the window starting at twice
        // its size in the middle of the screen and shrinking to its place (MenuScreen + MenuPanel#scale).
        long now = System.currentTimeMillis();
        // No arrival animation: BK's zoom-and-fade over the world was noise in a window this small.
        menuAnim = 1f;
        updateDropdown();

        Render2DEngine.drawBackdropBlur(context, 0, 0, sw, sh, 0f, 14f);
        context.fill(0, 0, sw, sh, new Color(8, 8, 12, 90).getRGB());

        // BK's curve, dialled down: their 2x arrival is enormous on a 520px window, so the same linear ramp only
        // lifts the window a little before it settles. The timing, the fade and the slide are still theirs.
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

            // the window is the client's frame: sidebar of categories and settings, then this page in the content
            ClientShell.render(context, (int) mx, (int) my, 0, 0, W, H, "Themes", "star", "themes", "", false);

            FontRenderers.sf_medium_mini.drawString(context, "COLOUR", gridX, ClientShell.BODY_Y, TEXT_DIM.getRGB());
            FontRenderers.sf_medium_mini.drawString(context, "MATERIAL", matteRect[0], ClientShell.BODY_Y,
                    TEXT_DIM.getRGB());

            drawPalette(context, mx, my);
            drawMaterial(context, mx, my);
            // the open table is drawn last so it overlays the rows underneath it
            drawDropdownList(context, mx, my);
        } finally {
            context.getMatrices().popMatrix();
        }
    }

    private void drawPalette(DrawContext context, float mx, float my) {
        int hovered = -1;
        for (int i = 0; i < swatchRects.length; i++) {
            if (hover(mx, my, swatchRects[i])) hovered = i;
        }
        hoveredSwatch = hovered;

        // the title follows the mouse, so a tile never needs a caption printed on it
        String caption = hovered >= 0 ? ColorPalette.NAMES.get(hovered) : "Pick a colour";
        FontRenderers.sf_medium_mini.drawString(context, caption,
                gridX + 52f, ClientShell.BODY_Y, hovered >= 0 ? TEXT.getRGB() : TEXT_DIM.getRGB());
        String activeName = activePaletteName();
        if (activeName != null) {
            String label = "Current: " + activeName;
            FontRenderers.sf_medium_mini.drawString(context, label,
                    gridX + leftColW - FontRenderers.sf_medium_mini.getStringWidth(label),
                    ClientShell.BODY_Y, TEXT_DIM.getRGB());
        }

        Color active = ColorPalette.getActive();
        for (int i = 0; i < swatchRects.length; i++) {
            Color colour = ColorPalette.SWATCHES.get(i);
            boolean selected = active != null
                    && active.getRed() == colour.getRed()
                    && active.getGreen() == colour.getGreen()
                    && active.getBlue() == colour.getBlue();
            drawMockup(context, swatchRects[i], colour, selected, hovered == i ? 1f : 0f);
        }
    }

    private static String activePaletteName() {
        Color active = ColorPalette.getActive();
        if (active == null) return null;
        for (int i = 0; i < ColorPalette.SWATCHES.size(); i++) {
            Color c = ColorPalette.SWATCHES.get(i);
            if (c.getRed() == active.getRed() && c.getGreen() == active.getGreen() && c.getBlue() == active.getBlue())
                return ColorPalette.NAMES.get(i);
        }
        return "Custom";
    }

    /**
     * One colour tile: a miniature of the client painted in that colour.
     *
     * <p>A few rounded rects are enough to read as the GUI - a sidebar with its rows, two module cards and their
     * switched-on pills - which is far more use than a flat square when the point is choosing how the whole
     * interface will look.
     */
    private void drawMockup(DrawContext context, float[] r, Color colour, boolean selected, float hover) {
        float x = r[0], y = r[1], w = r[2], h = r[3];

        Render2DEngine.drawRound(context, x - 1.5f, y - 1.5f, w + 3f, h + 3f, 8f,
                selected ? colour : HAIRLINE);
        Render2DEngine.drawRound(context, x, y, w, h, 7f, new Color(11, 11, 15, 240));

        float side = w * 0.30f;
        Render2DEngine.drawRound(context, x + 3f, y + 3f, side, h - 6f, 4f,
                Render2DEngine.injectAlpha(colour, selected ? 64 : 40));

        for (int i = 0; i < 3; i++) {
            float ry = y + 8f + i * 10f;
            float rw = Math.max(4f, side - 12f - (i == 1 ? 6f : 0f));
            Render2DEngine.drawRound(context, x + 8f, ry, rw, 3.2f, 1.6f,
                    i == 0 ? colour : Render2DEngine.injectAlpha(colour, 110));
        }

        float cardX = x + side + 8f;
        float cardW = w - side - 13f;
        for (int i = 0; i < 2; i++) {
            float cardY = y + 6f + i * 15f;
            Render2DEngine.drawRound(context, cardX, cardY, cardW, 12f, 3.5f, new Color(255, 255, 255, 13));
            Render2DEngine.drawRound(context, cardX + 4f, cardY + 3f,
                    Math.max(4f, Math.min(cardW * 0.45f, cardW - 20f)), 3f, 1.5f,
                    Render2DEngine.injectAlpha(colour, 160));
            // the on/off pill, in the tile's colour: "this is what an enabled module looks like"
            Render2DEngine.drawRound(context, cardX + cardW - 14f, cardY + 4f, 10f, 5f, 2.5f,
                    i == 0 ? colour : new Color(255, 255, 255, 40));
        }

        if (selected) {
            float tx = x + w - 13f, ty = y + 8f;
            Render2DEngine.drawThickLine(context, tx - 3f, ty, tx - 0.8f, ty + 2.4f, colour.getRGB(), 1.4f);
            Render2DEngine.drawThickLine(context, tx - 0.8f, ty + 2.4f, tx + 3.2f, ty - 2.6f, colour.getRGB(), 1.4f);
        }
        if (hover > 0.01f)
            Render2DEngine.drawRound(context, x, y, w, h, 7f, new Color(255, 255, 255, (int) (20 * hover)));
    }

    private void drawMaterial(DrawContext context, float mx, float my) {
        ClickGui cg = clickGui();
        boolean glass = cg == null || cg.liquidGlass.getValue();
        boolean matte = cg != null && cg.matte.getValue();

        drawToggleRow(context, glassRect, "Liquid glass", glass, hover(mx, my, glassRect));
        drawToggleRow(context, matteRect, "Matte (BK)", matte, hover(mx, my, matteRect));
        drawDropdownRow(context, dropdownRect, "Matte shade", currentShadeName(),
                hover(mx, my, dropdownRect), shadeListOpen);
        drawMatteShades(context, mx, my, matte);

        drawSliderRow(context, sliderRect, "Transparency", cg == null ? 55 : cg.guiTransparency.getValue(),
                0, 100, "%", hover(mx, my, sliderRect));
        drawSliderRow(context, darknessRect, "Glass darkness",
                cg == null ? 178 : cg.glassDarkness.getValue(), 0, 240, "", hover(mx, my, darknessRect));
        // BK's own glass controls, on BK's scale and with BK's defaults: 0.6 blur, 0.3 distortion, 0.2 glare,
        // 0.05 chromatic - the numbers its Interface module ships with.
        drawDecimalRow(context, blurRect, "Blur strength", cg == null ? 0.6f : cg.glassBlur.getValue(),
                0f, 3f, hover(mx, my, blurRect));
        drawDecimalRow(context, distortionRect, "Distortion",
                cg == null ? 0.3f : cg.glassDistortion.getValue(), 0f, 1f, hover(mx, my, distortionRect));
        drawDecimalRow(context, glareRect, "Glare", cg == null ? 0.2f : cg.glassGlare.getValue(),
                0f, 1f, hover(mx, my, glareRect));
        drawDecimalRow(context, chromaticRect, "Chromatic",
                cg == null ? 0.05f : cg.glassChromatic.getValue(), 0f, 0.3f, hover(mx, my, chromaticRect));
        drawDecimalRow(context, scaleRect, "GUI scale", cg == null ? 1f : cg.guiScale.getValue(),
                0.6f, 1.6f, hover(mx, my, scaleRect));

        boolean resetHover = hover(mx, my, resetRect);
        Render2DEngine.drawLiquidGlass(context, resetRect[0], resetRect[1], resetRect[2], resetRect[3],
                8f, resetHover ? 0.8f : 0.45f);
        FontRenderers.sf_medium_mini.drawCenteredString(context, "Default colours",
                resetRect[0] + resetRect[2] / 2f, resetRect[1] + 8f, resetHover ? Color.WHITE : TEXT_DIM);

        FontRenderers.sf_medium_mini.drawString(context, "Click a tile to repaint every window",
                resetRect[0] + resetRect[2] + 12f, resetRect[1] + 8f, TEXT_DIM);
    }

    private void drawToggleRow(DrawContext context, float[] r, String label, boolean on, boolean hover) {
        drawPlate(context, r, hover);
        FontRenderers.sf_medium_mini.drawString(context, label, r[0] + 10f, r[1] + r[3] / 2f - 4f, TEXT);
        drawSwitch(context, r[0] + r[2] - 32f, r[1] + r[3] / 2f - 6.5f, on);
    }

    /**
     * BK's row plate - drawn with the same surface the ClickGUI's cards use, so the material follows the same
     * switch as every other window: matte shade in matte mode, translucent black over glass.
     */
    private void drawPlate(DrawContext context, float[] r, boolean lit) {
        Render2DEngine.drawSurface(context, r[0], r[1], r[2], r[3], 7f, lit ? 1f : 0.72f);
        Render2DEngine.drawRoundSmooth(context, r[0], r[1], r[2], r[3], 7f,
                new Color(255, 255, 255, lit ? 12 : 6));
    }

    /**
     * One material row: BK's table - the label on the left, the value and a pair of chevrons on the right.
     *
     * <p>The whole width is still a track (drag anywhere to set the value, the hairline along the bottom shows
     * where it sits) and the two chevrons step it, so nothing that worked as a slider was lost.
     */
    private void drawValueRow(DrawContext context, float[] r, String label, String value, float ratio,
                              boolean hover, boolean dragging) {
        boolean lit = hover || dragging;
        drawPlate(context, r, lit);

        // BK's slider: the label and the value share the row's first line, the level is a real track with a knob
        FontRenderers.sf_medium_mini.drawString(context, label, r[0] + 10f, r[1] + 6f, TEXT);

        float valueW = FontRenderers.sf_medium_mini.getStringWidth(value);
        FontRenderers.sf_medium_mini.drawString(context, value, r[0] + r[2] - 30f - valueW,
                r[1] + 6f, lit ? TEXT : TEXT_DIM);
        drawChevrons(context, r[0] + r[2] - 20f, r[1] + 7f, false);

        float level = Math.clamp(ratio, 0f, 1f);
        float trackX = r[0] + 10f, trackW = r[2] - 20f, trackY = r[1] + r[3] - 10f;
        Render2DEngine.drawRound(context, trackX, trackY, trackW, 3f, 1.5f, new Color(255, 255, 255, 20));
        float fill = Math.max(3f, trackW * level);
        Render2DEngine.drawRound(context, trackX, trackY, fill, 3f, 1.5f, accent());
        // the knob: a bright pill on the filled part, so the row reads as a slider at a glance
        Render2DEngine.drawRound(context, trackX + fill - 4f, trackY - 2.5f, 8f, 8f, 4f, Color.WHITE);
        Render2DEngine.drawBlurredShadow(context, trackX + fill - 5.5f, trackY - 4f, 11f, 11f, 5,
                Render2DEngine.injectAlpha(accent(), lit ? 90 : 55));
    }

    /** One labelled row whose value is a percentage: transparency and glass darkness. */
    private void drawSliderRow(DrawContext context, float[] r, String label, int value, int min, int max,
                               String suffix, boolean hover) {
        float ratio = Math.clamp((value - min) / (float) Math.max(1, max - min), 0f, 1f);
        drawValueRow(context, r, label, value + suffix, ratio, hover, isDragging(r));
    }

    /** -1 = the lower chevron (step down), +1 = the upper one, 0 = anywhere else on the row. */
    private static int chevronZone(float[] r, float mx, float my) {
        if (!hover(mx, my, r)) return 0;
        if (mx < r[0] + r[2] - 26f || mx > r[0] + r[2] - 6f) return 0;
        return my < r[1] + r[3] / 2f ? 1 : -1;
    }

    /** Steps a material value by its own increment: 1 %, 4 darkness, 0.1 blur, 0.05 distortion/glare, 0.01 chromatic. */
    private void stepValue(ClickGui cg, int which, int direction) {
        if (cg == null) return;
        switch (which) {
            case SLIDER_TRANSPARENCY ->
                    cg.guiTransparency.setValue(Math.clamp(cg.guiTransparency.getValue() + direction, 0, 100));
            case SLIDER_DARKNESS ->
                    cg.glassDarkness.setValue(Math.clamp(cg.glassDarkness.getValue() + direction * 4, 0, 240));
            case SLIDER_BLUR -> cg.glassBlur.setValue(Math.clamp(
                    Math.round((cg.glassBlur.getValue() + direction * 0.1f) * 10f) / 10f, 0f, 3f));
            case SLIDER_DISTORTION -> cg.glassDistortion.setValue(Math.clamp(
                    round2(cg.glassDistortion.getValue() + direction * 0.05f), 0f, 1f));
            case SLIDER_GLARE -> cg.glassGlare.setValue(Math.clamp(
                    round2(cg.glassGlare.getValue() + direction * 0.05f), 0f, 1f));
            case SLIDER_CHROMATIC -> cg.glassChromatic.setValue(Math.clamp(
                    round2(cg.glassChromatic.getValue() + direction * 0.01f), 0f, 0.3f));
            case SLIDER_SCALE -> cg.guiScale.setValue(Math.clamp(
                    round2(cg.guiScale.getValue() + direction * 0.05f), 0.6f, 1.6f));
            default -> {
            }
        }
    }

    private static float round2(float value) {
        return Math.round(value * 100f) / 100f;
    }

    private boolean isDragging(float[] r) {
        return draggingSlider >= 0 && sliderRect(draggingSlider) == r;
    }

    /**
     * The matte's own shade. BK's interface is black, but a solid pane in graphite, midnight or plum is the same
     * material with a different tint - which is why the switch and the colour are two settings, and why the chosen
     * chip is ringed in the GUI's accent.
     */
    private void drawMatteShades(DrawContext context, float mx, float my, boolean matteOn) {
        ClickGui cg = clickGui();
        Color current = cg == null ? null : cg.matteColor.getValue().getColorObject();

        for (int i = 0; i < matteChipRects.length; i++) {
            float[] r = matteChipRects[i];
            Color shade = MATTE_SHADES[i];
            boolean selected = current != null && current.getRed() == shade.getRed()
                    && current.getGreen() == shade.getGreen() && current.getBlue() == shade.getBlue();
            // With the matte switched off the chips still work, they just read as "what it will be".
            Render2DEngine.drawRound(context, r[0] - 1f, r[1] - 1f, r[2] + 2f, r[3] + 2f, 6f,
                    selected ? accent() : HAIRLINE);
            Render2DEngine.drawRoundSmooth(context, r[0], r[1], r[2], r[3], 5f,
                    matteOn ? shade : Render2DEngine.injectAlpha(shade, 90));
            if (hover(mx, my, r))
                Render2DEngine.drawRoundSmooth(context, r[0], r[1], r[2], r[3], 5f,
                        new Color(255, 255, 255, 26));
        }
    }

    private void drawSwitch(DrawContext context, float x, float y, boolean on) {
        Render2DEngine.drawRound(context, x, y, 24, 13, 6.5f, on ? accent() : new Color(48, 48, 56));
        Render2DEngine.drawRound(context, on ? x + 12 : x + 1, y + 1, 11, 11, 5.5f, Color.WHITE);
    }

    /* ------------------------------------------------------------------ */
    /* Input                                                               */
    /* ------------------------------------------------------------------ */

    @Override
    public boolean mouseClicked(net.minecraft.client.gui.Click click, boolean doubled) {
        layout();
        float mx = designX(click.x()), my = designY(click.y());
        if (click.button() != 0) return super.mouseClicked(click, doubled);

        ClickGui cg = clickGui();

        // while BK's arrival is still running the window is scaled up, so a click would land on the wrong row

        if (hover(mx, my, closeRect)) {
            close();
            return true;
        }

        // the shared sidebar and header: another page, a category, the material switch, or the close button
        String shellAction = ClientShell.actionAt(mx, my, 0, 0, W, H);
        if (shellAction != null) {
            ClientShell.navigate(this, "focus-search".equals(shellAction) ? "search" : shellAction);
            return true;
        }

        // the open table owns the click, wherever it is
        if (dropdownAnim > 0.01f) {
            if (hover(mx, my, dropdownRect)) {
                tweenDropdown(false);
                return true;
            }
            if (dropdownAnim > 0.9f) {
                for (int i = 0; i < MATTE_SHADES.length; i++) {
                    float itemY = dropdownItemY(i);
                    if (mx >= dropdownRect[0] && mx <= dropdownRect[0] + dropdownRect[2]
                            && my >= itemY && my <= itemY + DROPDOWN_ITEM_H) {
                        if (cg != null) cg.matteColor.getValue().setColor(MATTE_SHADES[i].getRGB());
                        tweenDropdown(false);
                        return true;
                    }
                }
            }
            tweenDropdown(false);
            return true;
        }

        if (hover(mx, my, dropdownRect)) {
            tweenDropdown(true);
            return true;
        }

        for (int i = 0; i < swatchRects.length; i++) {
            if (!hover(mx, my, swatchRects[i])) continue;
            ColorPalette.apply(ColorPalette.SWATCHES.get(i));
            return true;
        }

        if (hover(mx, my, glassRect)) {
            if (cg != null) {
                boolean on = cg.liquidGlass.getValue();
                cg.liquidGlass.setValue(!on);
                // one material at a time: turning the glass on cannot leave the matte switch lit behind it
                if (!on) cg.matte.setValue(false);
            }
            return true;
        }

        if (hover(mx, my, matteRect)) {
            if (cg != null) {
                boolean on = cg.matte.getValue();
                cg.matte.setValue(!on);
                if (!on) cg.liquidGlass.setValue(false);
            }
            return true;
        }

        for (int i = 0; i < matteChipRects.length; i++) {
            if (!hover(mx, my, matteChipRects[i])) continue;
            if (cg != null) cg.matteColor.getValue().setColor(MATTE_SHADES[i].getRGB());
            return true;
        }

        // the chevrons step the value, the rest of the row still drags
        for (int which : new int[]{SLIDER_TRANSPARENCY, SLIDER_DARKNESS, SLIDER_BLUR, SLIDER_DISTORTION,
                SLIDER_GLARE, SLIDER_CHROMATIC, SLIDER_SCALE}) {
            int zone = chevronZone(sliderRect(which), mx, my);
            if (zone != 0) {
                stepValue(cg, which, zone);
                return true;
            }
        }

        if (grabSlider(cg, SLIDER_TRANSPARENCY, mx, my)) return true;
        if (grabSlider(cg, SLIDER_BLUR, mx, my)) return true;
        if (grabSlider(cg, SLIDER_DARKNESS, mx, my)) return true;
        if (grabSlider(cg, SLIDER_DISTORTION, mx, my)) return true;
        if (grabSlider(cg, SLIDER_GLARE, mx, my)) return true;
        if (grabSlider(cg, SLIDER_CHROMATIC, mx, my)) return true;
        if (grabSlider(cg, SLIDER_SCALE, mx, my)) return true;

        if (hover(mx, my, resetRect)) {
            ColorPalette.reset();
            return true;
        }

        return super.mouseClicked(click, doubled);
    }

    /** A row whose value is a decimal (BK's 0.0-3.0 blur, 0.3 distortion, ...) rather than a percentage. */
    private void drawDecimalRow(DrawContext context, float[] r, String label, float value, float min, float max,
                                boolean hover) {
        float ratio = Math.clamp((value - min) / Math.max(0.0001f, max - min), 0f, 1f);
        drawValueRow(context, r, label, String.format(java.util.Locale.US, "%.2f", value), ratio, hover,
                isDragging(r));
    }

    private float[] sliderRect(int which) {
        return switch (which) {
            case SLIDER_BLUR -> blurRect;
            case SLIDER_DARKNESS -> darknessRect;
            case SLIDER_DISTORTION -> distortionRect;
            case SLIDER_GLARE -> glareRect;
            case SLIDER_CHROMATIC -> chromaticRect;
            case SLIDER_SCALE -> scaleRect;
            default -> sliderRect;
        };
    }

    private boolean grabSlider(ClickGui cg, int which, float mx, float my) {
        if (!hover(mx, my, sliderRect(which))) return false;
        draggingSlider = which;
        applySlider(cg, which, mx);
        return true;
    }

    private void applySlider(ClickGui cg, int which, float mx) {
        if (cg == null) return;
        float[] r = sliderRect(which);
        float trackX = r[0] + 10f, trackW = r[2] - 20f;
        float ratio = Math.clamp((mx - trackX) / Math.max(1f, trackW), 0f, 1f);

        switch (which) {
            case SLIDER_BLUR -> cg.glassBlur.setValue(tenths(ratio, 3f));
            case SLIDER_DISTORTION -> cg.glassDistortion.setValue(hundredths(ratio, 1f));
            case SLIDER_GLARE -> cg.glassGlare.setValue(hundredths(ratio, 1f));
            case SLIDER_CHROMATIC -> cg.glassChromatic.setValue(hundredths(ratio, 0.3f));
            case SLIDER_SCALE -> cg.guiScale.setValue(0.6f + hundredths(ratio, 1f));
            case SLIDER_DARKNESS -> cg.glassDarkness.setValue(Math.round(ratio * 240f));
            default -> cg.guiTransparency.setValue(Math.round(ratio * 100f));
        }
    }

    /** BK's blur slider steps in tenths (0.0, 0.1, ... 3.0). */
    private static float tenths(float ratio, float max) {
        return Math.round(ratio * max * 10f) / 10f;
    }

    private static float hundredths(float ratio, float max) {
        return Math.round(ratio * max * 100f) / 100f;
    }

    @Override
    public boolean mouseDragged(net.minecraft.client.gui.Click click, double offsetX, double offsetY) {
        if (draggingSlider >= 0) {
            applySlider(clickGui(), draggingSlider, designX(click.x()));
            return true;
        }
        return super.mouseDragged(click, offsetX, offsetY);
    }

    @Override
    public boolean mouseReleased(net.minecraft.client.gui.Click click) {
        draggingSlider = -1;
        return super.mouseReleased(click);
    }

    /** BK closes over 300 ms instead of cutting; the screen hands back once the progress has run out. */
    @Override
    public void close() {
        shadeListOpen = false;
        MinecraftClient client = MinecraftClient.getInstance();
        if (client != null) client.setScreen(parent);
    }

    /* ------------------------------------------------------------------ */
    /* BK's table (dropdown)                                               */
    /* ------------------------------------------------------------------ */

    private static String currentShadeName() {
        ClickGui cg = clickGui();
        if (cg == null) return MATTE_SHADE_NAMES[0];
        Color current = cg.matteColor.getValue().getColorObject();
        for (int i = 0; i < MATTE_SHADES.length; i++) {
            Color s = MATTE_SHADES[i];
            if (current.getRed() == s.getRed() && current.getGreen() == s.getGreen() && current.getBlue() == s.getBlue())
                return MATTE_SHADE_NAMES[i];
        }
        return "Custom";
    }

    private void tweenDropdown(boolean open) {
        if (open == shadeListOpen) return;
        shadeListOpen = open;
        dropdownTweenFrom = dropdownAnim;
        dropdownTweenStart = System.currentTimeMillis();
    }

    /** BK's dropdown animation: quintic-out over 250 ms, in both directions. */
    private void updateDropdown() {
        float t = Math.clamp((System.currentTimeMillis() - dropdownTweenStart) / (float) DROPDOWN_MS, 0f, 1f);
        float eased = 1f - (float) Math.pow(1f - t, 5);
        float target = shadeListOpen ? 1f : 0f;
        dropdownAnim = dropdownTweenFrom + (target - dropdownTweenFrom) * eased;
    }

    private float dropdownListY() {
        return dropdownRect[1] + dropdownRect[3] + 2f;
    }

    private float dropdownItemY(int index) {
        return dropdownListY() + DROPDOWN_PAD + index * DROPDOWN_ITEM_H;
    }

    /** The trigger: BK's dark rounded plate, the label on the left, the value and a pair of chevrons on the right. */
    private void drawDropdownRow(DrawContext context, float[] r, String label, String value, boolean hover,
                                 boolean open) {
        Render2DEngine.drawSurface(context, r[0], r[1], r[2], r[3], 7f, open ? 0.98f : 0.75f);
        Render2DEngine.drawRound(context, r[0], r[1], r[2], r[3], 7f,
                new Color(255, 255, 255, hover || open ? 14 : 7));
        FontRenderers.sf_medium_mini.drawString(context, label, r[0] + 10f, r[1] + r[3] / 2f - 4f, TEXT);

        float valueW = FontRenderers.sf_medium_mini.getStringWidth(value);
        FontRenderers.sf_medium_mini.drawString(context, value, r[0] + r[2] - 30f - valueW,
                r[1] + r[3] / 2f - 4f, open ? TEXT : TEXT_DIM);
        drawChevrons(context, r[0] + r[2] - 20f, r[1] + r[3] / 2f - 5.5f, open);
    }

    /** The table itself: one dark rounded plate, one row per shade with its own colour swatch. */
    private void drawDropdownList(DrawContext context, float mx, float my) {
        if (dropdownAnim <= 0.01f) return;

        float[] t = dropdownRect;
        float x = t[0], y = dropdownListY(), w = t[2];
        float full = MATTE_SHADES.length * DROPDOWN_ITEM_H + DROPDOWN_PAD * 2f;
        float h = full * dropdownAnim;

        Render2DEngine.drawSurface(context, x, y, w, h, 7f, 0.9f);
        Render2DEngine.drawRoundSmooth(context, x, y, w, h, 7f, new Color(255, 255, 255, 8));
        if (dropdownAnim <= 0.9f) return;

        Color active = clickGui() == null ? null : clickGui().matteColor.getValue().getColorObject();
        for (int i = 0; i < MATTE_SHADES.length; i++) {
            float iy = dropdownItemY(i);
            Color shade = MATTE_SHADES[i];
            boolean selected = active != null && active.getRed() == shade.getRed()
                    && active.getGreen() == shade.getGreen() && active.getBlue() == shade.getBlue();
            boolean hovered = mx >= x && mx <= x + w && my >= iy && my <= iy + DROPDOWN_ITEM_H;

            if (hovered)
                Render2DEngine.drawRound(context, x + 2f, iy, w - 4f, DROPDOWN_ITEM_H, 5f,
                        new Color(255, 255, 255, 16));
            Render2DEngine.drawRound(context, x + 8f, iy + 5f, 8f, 8f, 2.5f,
                    selected ? accent() : new Color(255, 255, 255, 30));
            Render2DEngine.drawRound(context, x + 8.5f, iy + 5.5f, 7f, 7f, 2f, shade);
            FontRenderers.sf_medium_mini.drawString(context, MATTE_SHADE_NAMES[i], x + 22f, iy + 5f,
                    selected ? TEXT : TEXT_DIM);
        }
    }

    /** The up/down chevrons from BK's table rows. */
    private void drawChevrons(DrawContext context, float x, float y, boolean open) {
        int rgb = (open ? TEXT : TEXT_DIM).getRGB();
        Render2DEngine.drawThickLine(context, x, y + 3f, x + 3.5f, y, rgb, 1.2f);
        Render2DEngine.drawThickLine(context, x + 3.5f, y, x + 7f, y + 3f, rgb, 1.2f);
        Render2DEngine.drawThickLine(context, x, y + 8f, x + 3.5f, y + 11f, rgb, 1.2f);
        Render2DEngine.drawThickLine(context, x + 3.5f, y + 11f, x + 7f, y + 8f, rgb, 1.2f);
    }
}
