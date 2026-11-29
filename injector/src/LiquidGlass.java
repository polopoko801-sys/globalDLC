import javax.swing.*;
import java.awt.*;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Point2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.Random;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Liquid glass for the desktop app.
 *
 * <p><b>What makes glass read as glass</b> is that it is a window onto something blurred, not a grey
 * rectangle with a border. So this class does the only thing that actually matters: it photographs the
 * desktop behind the window, blurs that photograph, and every pane in the app samples its own slice of
 * it. Change your wallpaper and the panels change colour; put the app over a photo and the photo shows
 * through, frosted, with the picture's own light in it.
 *
 * <p><b>Why a photograph and not a live filter.</b> Swing has no backdrop filter, and Windows only
 * offers one through an undocumented compositor call that needs a native library - which this build
 * cannot ship (it is compiled with plain {@code javac}). A screenshot, blurred once, is the same image
 * the compositor would hand back, minus the cost of doing it every frame. It is re-taken when a window
 * is moved, which is the only moment the picture behind it changes.
 *
 * <p><b>The layers</b>, bottom to top, are exactly what a real pane of frosted glass does to light:
 * <ol>
 *   <li>the blurred desktop, dimmed and cooled so text stays readable on any wallpaper;</li>
 *   <li>a slow wash of the theme colour, so panes belong to the app and not to the wallpaper;</li>
 *   <li>liquid caustics - broad, drifting highlights, the thing that makes it look wet rather than matte;</li>
 *   <li>a milky film that lifts the blacks, plus fine grain, which is what stops a flat blur from
 *       looking like a Photoshop filter;</li>
 *   <li>a specular sheen under the cursor and a bright rim on the top edge, the two cues that read as
 *       thickness and as a polished surface.</li>
 * </ol>
 */
public final class LiquidGlass {

    private LiquidGlass() {
    }

    // ---------------------------------------------------------------- sample

    /** The desktop as it looked behind the window, already blurred. Null until a capture succeeds. */
    private static volatile BufferedImage desktop;
    private static volatile Rectangle sampledAt;
    private static final AtomicBoolean sampling = new AtomicBoolean();

    /** Blur is computed on a copy shrunk by this factor: cheaper, and smoother than a big kernel. */
    private static final int DOWNSCALE = 3;

    /** Buckets of the cached backdrop for panes; keyed by size and age. */
    private static final long PANE_CACHE_MS = 120L;

    /**
     * Photographs the desktop before the window is on screen.
     *
     * <p>Must be called while the window is still invisible - once it is up, a screenshot contains the
     * window itself and the glass would be full of its own contents.
     */
    public static void prepare(Window window) {
        if (window == null || window.isVisible()) return;
        capture(window, 0);
    }

    /**
     * Re-photographs the desktop behind a window that is already visible.
     *
     * <p>The window is made fully transparent for a moment, the screenshot is taken, and it is put back.
     * That is the only way to see through it, and at ~90 ms it is short enough to read as nothing at all.
     * Runs off the EDT; every failure leaves the previous picture in place, so a compositor that refuses
     * transparency simply means the backdrop does not follow the window.
     */
    public static void refresh(Window window) {
        if (window == null || !window.isVisible() || !sampling.compareAndSet(false, true)) return;
        Thread t = new Thread(() -> {
            float old = 1f;
            boolean hidden = false;
            try {
                Rectangle b = window.getBounds();
                final float[] was = {1f};
                SwingUtilities.invokeAndWait(() -> {
                    was[0] = window.getOpacity();
                    window.setOpacity(0f);
                });
                old = was[0];
                hidden = true;
                Thread.sleep(90);
                capture(window, 0);
            } catch (Throwable ignored) {
                // no transparency, a locked screen, a headless JVM - keep what we have
            } finally {
                if (hidden) {
                    final float restore = old;
                    try {
                        SwingUtilities.invokeAndWait(() -> {
                            window.setOpacity(restore);
                            window.repaint();
                        });
                    } catch (Throwable ignored) {
                    }
                }
                sampling.set(false);
            }
        }, "liquid-glass-sample");
        t.setDaemon(true);
        t.start();
    }

    private static void capture(Window window, int attempt) {
        try {
            Rectangle b = window.getBounds();
            if (b.width <= 0 || b.height <= 0) return;
            // clamp to the screen: a window hanging off the edge would throw
            Rectangle screen = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
            Rectangle shotArea = b.intersection(screen);
            if (shotArea.width < 16 || shotArea.height < 16) shotArea = b;

            BufferedImage shot = new Robot().createScreenCapture(shotArea);
            int sw = Math.max(8, shotArea.width / DOWNSCALE);
            int sh = Math.max(8, shotArea.height / DOWNSCALE);

            BufferedImage small = new BufferedImage(sw, sh, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = small.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(shot, 0, 0, sw, sh, null);
            g.dispose();

            // Three box passes converge on a gaussian and cost nothing at this size.
            blur(small, 9);
            blur(small, 7);
            blur(small, 4);

            desktop = small;
            sampledAt = shotArea;
        } catch (Throwable e) {
            if (attempt == 0) {
                // the window may still be settling; one retry is enough
                try {
                    Thread.sleep(120);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
                capture(window, 1);
            }
        }
    }

    public static boolean hasSample() {
        return desktop != null;
    }

    /**
     * Uses an image as the thing behind the window instead of a screenshot.
     *
     * <p>Two honest uses: a wallpaper shipped with the app - which is what the app falls back to when the
     * screen cannot be photographed (a locked workstation, a remote session) - and rendering the glass
     * offscreen, where there is no desktop to sample at all.
     */
    public static void useImage(BufferedImage image) {
        desktop = image;
        sampledAt = null;
    }

    /**
     * The wallpaper the app wears when it cannot see the real one: a violet nebula, drawn once.
     *
     * <p>Better than a flat gradient for the same reason the real capture is better than a flat gradient:
     * glass needs something with structure behind it to look like glass.
     */
    private static BufferedImage wallpaper;

    private static BufferedImage wallpaper() {
        if (wallpaper != null) return wallpaper;
        int w = 640, h = 400;
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setPaint(new GradientPaint(0, 0, new Color(26, 20, 44), w, h, new Color(8, 9, 20)));
        g.fillRect(0, 0, w, h);
        radiance(g, w, h, w * 0.22f, h * 0.24f, w * 0.62f, new Color(150, 90, 230, 150));
        radiance(g, w, h, w * 0.78f, h * 0.72f, w * 0.70f, new Color(70, 120, 240, 140));
        radiance(g, w, h, w * 0.60f, h * 0.18f, w * 0.40f, new Color(230, 120, 200, 90));
        Random rnd = new Random(3);
        for (int i = 0; i < 260; i++) {
            float x = rnd.nextFloat() * w, y = rnd.nextFloat() * h;
            int a = 40 + rnd.nextInt(150);
            g.setColor(new Color(230, 225, 255, a));
            float s = 0.6f + rnd.nextFloat() * 1.6f;
            g.fill(new Ellipse2D.Float(x, y, s, s));
        }
        g.dispose();
        // softened, because the panes frost this and a sharp fallback would give the blur nothing to do
        blur(img, 3);
        wallpaper = img;
        return wallpaper;
    }

    /** The blurred desktop, or null when nothing could be captured. */
    public static BufferedImage sample() {
        return desktop;
    }

    // ------------------------------------------------------------- painting

    /**
     * Paints the backdrop of a window: the blurred desktop, or - if there is none - the app's own night
     * sky, because a black rectangle is worse than a plain gradient.
     */
    public static void paintBackdrop(Graphics2D g2, int w, int h, float time) {
        BufferedImage shot = desktop;
        g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);

        g2.drawImage(shot != null ? shot : wallpaper(), 0, 0, w, h, null);
        // Cool the picture and hold it down: text has to stay readable over any wallpaper. Not too far
        // down, though - a backdrop dimmed into near-black makes every pane look like a grey card, which
        // is the one thing glass must not look like.
        g2.setColor(new Color(10, 9, 16, 108));
        g2.fillRect(0, 0, w, h);
        // A violet cast ties a random desktop photo to the app's palette.
        g2.setColor(new Color(96, 60, 170, 40));
        g2.fillRect(0, 0, w, h);

        // Liquid: two broad bodies of colour drifting against each other. This is the layer that moves,
        // and it is deliberately slow - a fast one reads as a lava lamp, a slow one as depth.
        float t = time;
        float dx = (float) Math.sin(t * 0.19f) * w * 0.06f;
        float dy = (float) Math.cos(t * 0.15f) * h * 0.05f;
        radiance(g2, w, h, w * 0.30f + dx, h * 0.22f + dy, Math.max(w, h) * 0.46f,
                new Color(UI.ACCENT.getRed(), UI.ACCENT.getGreen(), UI.ACCENT.getBlue(), 52));
        radiance(g2, w, h, w * 0.76f - dx, h * 0.80f - dy, Math.max(w, h) * 0.52f,
                new Color(UI.ACCENT2.getRed(), UI.ACCENT2.getGreen(), UI.ACCENT2.getBlue(), 44));
    }

    /**
     * One pane of glass: the slice of backdrop behind {@code c}, frosted, with a film, caustics, a
     * cursor-following highlight and a rim.
     */
    public static void paintPane(Graphics2D g2, JComponent c, int arc, int film) {
        int w = c.getWidth(), h = c.getHeight();
        if (w <= 0 || h <= 0) return;

        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);

        RoundRectangle2D shape = new RoundRectangle2D.Float(0.5f, 0.5f, w - 1f, h - 1f, arc, arc);
        Shape oldClip = g2.getClip();
        g2.clip(shape);

        BufferedImage behind = behind(c, w, h);
        if (behind != null) {
            g2.drawImage(behind, 0, 0, w, h, null);
        } else {
            g2.setPaint(new GradientPaint(0, 0, UI.lighten(UI.CARD, 10), 0, h, UI.CARD));
            g2.fill(shape);
        }

        // Theme wash, so panes read as part of the app rather than as holes cut in the wallpaper.
        g2.setColor(new Color(UI.ACCENT.getRed(), UI.ACCENT.getGreen(), UI.ACCENT.getBlue(), 16));
        g2.fill(shape);

        // Milky film: lifts the blacks of the backdrop, which is what "frosted" means numerically - it
        // is also most of why a pane reads as a pane, so it is never allowed to be too thin.
        g2.setColor(new Color(255, 255, 255, Math.max(30, Math.min(70, film + 10))));
        g2.fill(shape);

        // Caustic: a very soft bright wave crossing the pane, so the surface has light moving in it.
        float phase = (float) ((System.currentTimeMillis() % 14000L) / 14000.0);
        float cx = (float) (Math.sin(phase * Math.PI * 2) * 0.5 + 0.5) * w;
        g2.setPaint(new RadialGradientPaint(new Point2D.Float(cx, -h * 0.15f), Math.max(w * 0.75f, 60f),
                new float[]{0f, 1f}, new Color[]{new Color(255, 255, 255, 18), new Color(255, 255, 255, 0)}));
        g2.fill(shape);

        // Specular that follows the pointer: the highlight is what says "this surface is glossy".
        Point mouse = pointer();
        if (mouse != null) {
            Point local = new Point(mouse);
            SwingUtilities.convertPointFromScreen(local, c);
            if (local.x > -80 && local.y > -80 && local.x < w + 80 && local.y < h + 80) {
                g2.setPaint(new RadialGradientPaint(new Point2D.Float(local.x, local.y), Math.max(w, h) * 0.55f,
                        new float[]{0f, 1f},
                        new Color[]{new Color(255, 255, 255, 26), new Color(255, 255, 255, 0)}));
                g2.fill(shape);
            }
        }

        // Top sheen: light falling down the face of the pane.
        int sheen = Math.min(h, 110);
        g2.setPaint(new GradientPaint(0, 0, new Color(255, 255, 255, 34), 0, sheen, new Color(255, 255, 255, 0)));
        g2.fillRect(0, 0, w, sheen);

        // Bottom shade: the pane's own weight, and what keeps it from floating away from the backdrop.
        int shade = Math.min(h, 90);
        g2.setPaint(new GradientPaint(0, h - shade, new Color(0, 0, 0, 0), 0, h, new Color(0, 0, 0, 26)));
        g2.fillRect(0, h - shade, w, shade);

        grain(g2, w, h);

        g2.setClip(oldClip);

        // Rim: a bright hairline just inside a dark one. That pair is the illusion of thickness.
        g2.setStroke(new BasicStroke(1f));
        g2.setColor(new Color(255, 255, 255, 58));
        g2.draw(new RoundRectangle2D.Float(0.5f, 0.5f, w - 1f, h - 1f, arc, arc));
        g2.setColor(new Color(0, 0, 0, 70));
        g2.draw(new RoundRectangle2D.Float(1.5f, 1.5f, w - 3f, h - 3f, Math.max(2, arc - 2), Math.max(2, arc - 2)));
    }

    /**
     * Where the cursor is, or null when there is no pointer to ask about.
     *
     * <p>A headless JVM - and a machine whose desktop is not answering - throws rather than returning
     * null, and a specular highlight is never worth taking the whole window down for.
     */
    private static Point pointer() {
        try {
            PointerInfo info = MouseInfo.getPointerInfo();
            return info == null ? null : info.getLocation();
        } catch (Throwable e) {
            return null;
        }
    }

    /** Rounded glass without a backdrop (badges, chips): just the film, rim and grain. */
    public static void paintChip(Graphics2D g2, int w, int h, int arc, Color tint, int alpha) {
        RoundRectangle2D shape = new RoundRectangle2D.Float(0.5f, 0.5f, w - 1f, h - 1f, arc, arc);
        g2.setColor(new Color(tint.getRed(), tint.getGreen(), tint.getBlue(), Math.min(255, alpha)));
        g2.fill(shape);
        g2.setPaint(new GradientPaint(0, 0, new Color(255, 255, 255, 34), 0, h * 0.6f, new Color(255, 255, 255, 0)));
        g2.fill(shape);
        g2.setColor(new Color(255, 255, 255, 52));
        g2.draw(shape);
    }

    // ---------------------------------------------------------------- helpers

    /**
     * The blurred backdrop behind a component, as a small image that can be stretched over it.
     *
     * <p>Rendered by asking the window's backdrop panel to paint only its background at one sixth the
     * size, then blurring that - cheap enough to rebuild a few times a second as the liquid layer drifts,
     * and soft enough that the stretch hides the low resolution.
     */
    private static BufferedImage behind(JComponent c, int w, int h) {
        UI.BackgroundPanel bg = null;
        for (Container p = c.getParent(); p != null; p = p.getParent())
            if (p instanceof UI.BackgroundPanel panel) {
                bg = panel;
                break;
            }
        if (bg == null || bg.getWidth() <= 0) return null;

        int sw = Math.max(2, w / 6), sh = Math.max(2, h / 6);
        Object[] hit = bg.paneCache(c);
        long now = System.currentTimeMillis();
        if (hit != null && (int) hit[0] == sw && (int) hit[1] == sh && now - (long) hit[2] < PANE_CACHE_MS)
            return (BufferedImage) hit[3];

        BufferedImage img = new BufferedImage(sw, sh, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.scale(1.0 / 6.0, 1.0 / 6.0);
        Point origin = SwingUtilities.convertPoint(c, 0, 0, bg);
        g.translate(-origin.x, -origin.y);
        bg.paintBackdrop(g, bg.getWidth(), bg.getHeight());
        g.dispose();

        blur(img, 5);
        bg.paneCache(c, new Object[]{sw, sh, now, img});
        return img;
    }

    /** Separable box blur, in place. Three passes of this read as a gaussian at this scale. */
    static void blur(BufferedImage img, int radius) {
        if (radius <= 0) return;
        int w = img.getWidth(), h = img.getHeight();
        int[] src = ((DataBufferInt) img.getRaster().getDataBuffer()).getData();
        int[] tmp = new int[src.length];

        for (int y = 0; y < h; y++) {
            int row = y * w;
            int r = 0, g = 0, b = 0, n = radius * 2 + 1;
            for (int i = -radius; i <= radius; i++) {
                int v = src[row + clamp(i, 0, w - 1)];
                r += (v >> 16) & 0xFF;
                g += (v >> 8) & 0xFF;
                b += v & 0xFF;
            }
            tmp[row] = ((r / n) << 16) | ((g / n) << 8) | (b / n);
            for (int x = 1; x < w; x++) {
                int add = src[row + clamp(x + radius, 0, w - 1)];
                int sub = src[row + clamp(x - radius - 1, 0, w - 1)];
                r += ((add >> 16) & 0xFF) - ((sub >> 16) & 0xFF);
                g += ((add >> 8) & 0xFF) - ((sub >> 8) & 0xFF);
                b += (add & 0xFF) - (sub & 0xFF);
                tmp[row + x] = ((r / n) << 16) | ((g / n) << 8) | (b / n);
            }
        }

        for (int x = 0; x < w; x++) {
            int r = 0, g = 0, b = 0, n = radius * 2 + 1;
            for (int i = -radius; i <= radius; i++) {
                int v = tmp[clamp(i, 0, h - 1) * w + x];
                r += (v >> 16) & 0xFF;
                g += (v >> 8) & 0xFF;
                b += v & 0xFF;
            }
            src[x] = ((r / n) << 16) | ((g / n) << 8) | (b / n);
            for (int y = 1; y < h; y++) {
                int add = tmp[clamp(y + radius, 0, h - 1) * w + x];
                int sub = tmp[clamp(y - radius - 1, 0, h - 1) * w + x];
                r += ((add >> 16) & 0xFF) - ((sub >> 16) & 0xFF);
                g += ((add >> 8) & 0xFF) - ((sub >> 8) & 0xFF);
                b += (add & 0xFF) - (sub & 0xFF);
                src[y * w + x] = ((r / n) << 16) | ((g / n) << 8) | (b / n);
            }
        }
    }

    private static int clamp(int v, int lo, int hi) {
        return v < lo ? lo : Math.min(v, hi);
    }

    /** A soft round pool of light, added over everything under it. */
    static void radiance(Graphics2D g2, int w, int h, float cx, float cy, float radius, Color c) {
        if (radius <= 1) return;
        g2.setPaint(new RadialGradientPaint(new Point2D.Float(cx, cy), radius, new float[]{0f, 1f},
                new Color[]{c, new Color(c.getRed(), c.getGreen(), c.getBlue(), 0)}));
        g2.fillRect(0, 0, w, h);
    }

    // ---------------------------------------------------------------- grain

    private static BufferedImage grainTile;
    private static BufferedImage grainMask;

    /**
     * Fine noise over a pane.
     *
     * <p>Small on purpose - an alpha of about four looks like a dirty nothing, which is exactly the point:
     * real glass is never perfectly smooth, and a perfectly smooth gradient is the one thing that makes a
     * render look synthetic.
     */
    static void grain(Graphics2D g2, int w, int h) {
        if (grainTile == null) {
            int size = 128;
            BufferedImage tile = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
            Random rnd = new Random(11);
            for (int y = 0; y < size; y++)
                for (int x = 0; x < size; x++) {
                    int v = 128 + rnd.nextInt(120) - 60;
                    tile.setRGB(x, y, (rnd.nextInt(26) << 24) | (v << 16) | (v << 8) | v);
                }
            grainTile = tile;
            grainMask = null;
        }
        Composite old = g2.getComposite();
        g2.setComposite(AlphaComposite.SrcOver.derive(0.5f));
        for (int y = 0; y < h; y += 128)
            for (int x = 0; x < w; x += 128) g2.drawImage(grainTile, x, y, null);
        g2.setComposite(old);
    }

    /** Circular avatar clipped into a ring of light - the app's profile card, and every list row. */
    public static void avatar(Graphics2D g2, Image image, int x, int y, int d, Color ring) {
        Ellipse2D circle = new Ellipse2D.Float(x, y, d, d);

        if (image != null) {
            Shape old = g2.getClip();
            g2.clip(circle);
            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g2.drawImage(image, x, y, d, d, null);
            g2.setClip(old);
        } else {
            g2.setColor(new Color(255, 255, 255, 22));
            g2.fill(circle);
            g2.setColor(new Color(255, 255, 255, 40));
            g2.setFont(new Font("Segoe UI", Font.BOLD, Math.max(12, d / 3)));
            String glyph = "DC";
            FontMetrics fm = g2.getFontMetrics();
            g2.drawString(glyph, x + (d - fm.stringWidth(glyph)) / 2f, y + (d + fm.getAscent() - fm.getDescent()) / 2f);
        }

        // A soft halo, then a hard rim: the halo is what makes a photo look lit rather than pasted on.
        g2.setPaint(new RadialGradientPaint(new Point2D.Float(x + d / 2f, y + d / 2f), d * 0.75f,
                new float[]{0.72f, 1f},
                new Color[]{new Color(ring.getRed(), ring.getGreen(), ring.getBlue(), 0),
                        new Color(ring.getRed(), ring.getGreen(), ring.getBlue(), 90)}));
        g2.setStroke(new BasicStroke(Math.max(2f, d * 0.06f)));
        g2.draw(new Ellipse2D.Float(x - 1, y - 1, d + 2, d + 2));

        g2.setColor(new Color(255, 255, 255, 150));
        g2.setStroke(new BasicStroke(1f));
        g2.draw(new Ellipse2D.Float(x + 0.5f, y + 0.5f, d - 1, d - 1));
    }
}
