package thunder.hack.gui.font;

import com.mojang.blaze3d.systems.RenderSystem;
import it.unimi.dsi.fastutil.chars.Char2ObjectArrayMap;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;
import org.lwjgl.system.MemoryUtil;
import thunder.hack.injection.accesors.INativeImage;

import java.awt.*;
import java.awt.font.FontRenderContext;
import java.awt.geom.AffineTransform;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.awt.image.ColorModel;
import java.awt.image.DataBuffer;
import java.awt.image.WritableRaster;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.List;

class GlyphMap {
    /** Spare pixels round every glyph cell, so ink outside the logical box is kept (see generate). */
    static final int MARGIN = 2;
    /** Fractional metrics, for advances (the atlas cells stay whole pixels). */
    static final FontRenderContext FRACTIONAL = new FontRenderContext(new AffineTransform(), true, true);

    final char fromIncl, toExcl;
    final Font font;
    final Identifier bindToTexture;
    final int pixelPadding;
    private final Char2ObjectArrayMap<Glyph> glyphs = new Char2ObjectArrayMap<>();
    int width, height;

    boolean generated = false;

    public GlyphMap(char from, char to, Font font, Identifier identifier, int padding) {
        this.fromIncl = from;
        this.toExcl = to;
        this.font = font;
        this.bindToTexture = identifier;
        this.pixelPadding = padding;
    }

    public Glyph getGlyph(char c) {
        if (!generated) {
            generate();
        }
        return glyphs.get(c);
    }

    public void destroy() {
        MinecraftClient.getInstance().getTextureManager().destroyTexture(this.bindToTexture);
        this.glyphs.clear();
        this.width = -1;
        this.height = -1;
        generated = false;
    }

    public boolean contains(char c) {
        return c >= fromIncl && c < toExcl;
    }

    /**
     * System fonts tried, in order, for a character the client font has no glyph for. Track titles are the
     * usual victim - Polish diacritics, Cyrillic, Japanese - and without a fallback each one came out as a box.
     */
    private static final String[] FALLBACKS = {"Segoe UI", "Segoe UI Symbol", "Yu Gothic UI", "Microsoft YaHei UI",
            "Malgun Gothic", "Arial Unicode MS", "Noto Sans", "DejaVu Sans", Font.DIALOG};

    private final java.util.Map<String, Font> derived = new java.util.HashMap<>();

    private Font getFontForGlyph(char c) {
        if (font.canDisplay(c)) {
            return font;
        }
        for (String name : FALLBACKS) {
            Font f = derived.computeIfAbsent(name, n -> new Font(n, font.getStyle(), 1).deriveFont(font.getSize2D()));
            // An unknown family silently becomes Dialog; that is fine - Dialog is the last resort anyway.
            if (f.canDisplay(c)) return f;
        }
        return this.font; // nothing installed can draw it - it stays missing whichever font we pick
    }

    public void generate() {
        if (generated) {
            return;
        }
        int range = toExcl - fromIncl - 1;
        int charsVert = (int) (Math.ceil(Math.sqrt(range)) * 1.5);  // double as many chars wide as high
        glyphs.clear();
        int generatedChars = 0;
        int charNX = 0;
        int maxX = 0, maxY = 0;
        int currentX = 0, currentY = 0;
        int currentRowMaxY = 0;
        List<Glyph> glyphs1 = new ArrayList<>();
        AffineTransform af = new AffineTransform();
        FontRenderContext frc = new FontRenderContext(af, true, false);
        while (generatedChars <= range) {
            char currentChar = (char) (fromIncl + generatedChars);
            Font font = getFontForGlyph(currentChar);
            Rectangle2D stringBounds = font.getStringBounds(String.valueOf(currentChar), frc);
            float advance = (float) font.getStringBounds(String.valueOf(currentChar), FRACTIONAL).getWidth();

            int width = (int) Math.ceil(stringBounds.getWidth());
            int height = (int) Math.ceil(stringBounds.getHeight());
            generatedChars++;
            // the cell in the atlas is the logical box plus MARGIN on every side: ink that pokes out of the box
            // (Polish tails and accents, rounding at small baked sizes) used to be cut off at the cell edge
            int cellW = width + MARGIN * 2, cellH = height + MARGIN * 2;
            maxX = Math.max(maxX, currentX + cellW);
            maxY = Math.max(maxY, currentY + cellH);
            if (charNX >= charsVert) {
                currentX = 0;
                currentY += currentRowMaxY + pixelPadding; // add height of highest glyph, and reset
                charNX = 0;
                currentRowMaxY = 0;
            }
            currentRowMaxY = Math.max(currentRowMaxY, cellH); // calculate the highest glyph in this row
            glyphs1.add(new Glyph(currentX, currentY, width, height, currentChar, this, advance));
            currentX += cellW + pixelPadding;
            charNX++;
        }
        BufferedImage bi = new BufferedImage(Math.max(maxX + pixelPadding, 1), Math.max(maxY + pixelPadding, 1),
                BufferedImage.TYPE_INT_ARGB);
        width = bi.getWidth();
        height = bi.getHeight();
        Graphics2D g2d = bi.createGraphics();
        g2d.setColor(new Color(255, 255, 255, 0));
        g2d.fillRect(0, 0, width, height);
        g2d.setColor(Color.WHITE);

        g2d.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_OFF);
        g2d.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
        g2d.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        // best-quality glyph rasterisation with exact outlines (no stroke normalisation nudging edges around)
        g2d.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g2d.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g2d.setRenderingHint(RenderingHints.KEY_ALPHA_INTERPOLATION, RenderingHints.VALUE_ALPHA_INTERPOLATION_QUALITY);

        for (Glyph glyph : glyphs1) {
            g2d.setFont(getFontForGlyph(glyph.value()));
            FontMetrics fontMetrics = g2d.getFontMetrics();
            g2d.drawString(String.valueOf(glyph.value()), glyph.u() + MARGIN, glyph.v() + MARGIN + fontMetrics.getAscent());
            glyphs.put(glyph.value(), glyph);
        }
        registerBufferedImageTexture(bindToTexture, bi);
        generated = true;
    }

    /** Coverage -> alpha with a 1/1.35 gamma; 0 and 255 stay exact so solid stems and empty space are untouched. */
    private static final int[] ALPHA_GAMMA = new int[256];

    static {
        for (int i = 0; i < 256; i++)
            ALPHA_GAMMA[i] = (int) Math.round(255.0 * Math.pow(i / 255.0, 1.0 / 1.35));
    }

    public static void registerBufferedImageTexture(Identifier i, BufferedImage bi) {
        try {
            // argb from BufferedImage is little endian, alpha is actually where the `a` is in the label
            // rgba from NativeImage (and by extension opengl) is big endian, alpha is on the other side (abgr)
            // thank you opengl
            int ow = bi.getWidth();
            int oh = bi.getHeight();
            NativeImage image = new NativeImage(NativeImage.Format.RGBA, ow, oh, false);
            @SuppressWarnings("DataFlowIssue") long ptr = ((INativeImage) (Object) image).getPointer();
            IntBuffer backingBuffer = MemoryUtil.memIntBuffer(ptr, image.getWidth() * image.getHeight());
            int off = 0;
            Object _d;
            WritableRaster _ra = bi.getRaster();
            ColorModel _cm = bi.getColorModel();
            int nbands = _ra.getNumBands();
            int dataType = _ra.getDataBuffer().getDataType();
            _d = switch (dataType) {
                case DataBuffer.TYPE_BYTE -> new byte[nbands];
                case DataBuffer.TYPE_USHORT -> new short[nbands];
                case DataBuffer.TYPE_INT -> new int[nbands];
                case DataBuffer.TYPE_FLOAT -> new float[nbands];
                case DataBuffer.TYPE_DOUBLE -> new double[nbands];
                default -> throw new IllegalArgumentException("Unknown data buffer type: " +
                        dataType);
            };

            for (int y = 0; y < oh; y++) {
                for (int x = 0; x < ow; x++) {
                    _ra.getDataElements(x, y, _d);
                    // Java2D's grayscale AA writes linear coverage, but the GUI blends in sRGB space - edges come
                    // out too light and the text looks thin and soft. A gamma curve on the coverage (what
                    // FreeType / DirectWrite do) restores full-weight, crisp edges without touching the shapes.
                    int a = ALPHA_GAMMA[_cm.getAlpha(_d)];
                    int r = _cm.getRed(_d);
                    int g = _cm.getGreen(_d);
                    int b = _cm.getBlue(_d);
                    int abgr = a << 24 | b << 16 | g << 8 | r;
                    backingBuffer.put(abgr);
                }
            }
            NativeImageBackedTexture tex = new NativeImageBackedTexture(() -> "gombal", image);
            tex.upload();
            if (thunder.hack.utility.render.RSCompat.isOnRenderThread()) {
                MinecraftClient.getInstance().getTextureManager().registerTexture(i, tex);
            } else {
                thunder.hack.utility.render.RSCompat.recordRenderCall(() -> MinecraftClient.getInstance().getTextureManager().registerTexture(i, tex));
            }
        } catch (Throwable e) {
            e.printStackTrace();
        }
    }
}