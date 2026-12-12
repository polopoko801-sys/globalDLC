package thunder.hack.utility.render;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;
import thunder.hack.utility.ThunderUtility;

import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

/**
 * Small, filtered copies of the big PNGs that get drawn as tiny icons.
 *
 * <p>The interface icons ship at 512x512 but are drawn at eight or nine pixels. Bilinear sampling cannot
 * fix that on its own: the GPU gets no mipmaps for these textures, so shrinking 512 to 8 throws away
 * sixty-three of every sixty-four texels and the thin strokes in the artwork either vanish or shimmer as
 * the icon moves across the screen. That is the crunchy, broken look.
 *
 * <p>So the reduction is done once, here, by averaging every source texel that lands in a destination
 * pixel - a box filter, which is what a mipmap level is. A one pixel stroke stays visible as a soft grey
 * line instead of being dropped or aliased, and the texture the GPU samples is already about the size it
 * is drawn at.
 *
 * <p>The result is cached per source texture and registered as a dynamic texture; failures fall back to
 * the original image, because a slightly rougher icon is better than a missing one.
 */
public final class IconTextures {
    private IconTextures() {
    }

    /**
     * Longest edge of the cached copy. Icons are drawn at 8-16 scaled pixels, which at a GUI scale of four
     * is 32-64 real pixels, so this covers the sharpest case; going larger only costs more alias again.
     */
    public static final int EDGE = 64;

    private static final MinecraftClient mc = MinecraftClient.getInstance();
    private static final Map<Identifier, Identifier> CACHE = new HashMap<>();
    private static final Map<Identifier, Boolean> FAILED = new HashMap<>();

    /** A downscaled copy of {@code source} no bigger than {@link #EDGE}, or the source itself. */
    public static Identifier crisp(Identifier source) {
        return crisp(source, EDGE);
    }

    /**
     * As above, at a given edge length. Small sources are returned untouched - upscaling a 16x16 sprite to
     * a bigger cache would blur it for nothing.
     */
    public static Identifier crisp(Identifier source, int edge) {
        if (source == null) return null;

        Identifier cached = CACHE.get(source);
        if (cached != null) return cached;
        if (FAILED.containsKey(source)) return source;

        try {
            Identifier made = build(source, edge);
            CACHE.put(source, made);
            return made;
        } catch (Throwable t) {
            FAILED.put(source, true);
            return source;
        }
    }

    private static Identifier build(Identifier source, int edge) throws Exception {
        NativeImage out;
        try (InputStream in = mc.getResourceManager().getResourceOrThrow(source).getInputStream();
             NativeImage image = NativeImage.read(in)) {
            int w = image.getWidth(), h = image.getHeight();
            if (Math.max(w, h) <= edge) return source;

            float shrink = (float) edge / Math.max(w, h);
            int tw = Math.max(1, Math.round(w * shrink));
            int th = Math.max(1, Math.round(h * shrink));

            out = new NativeImage(NativeImage.Format.RGBA, tw, th, false);
            for (int y = 0; y < th; y++) {
                int y0 = y * h / th;
                int y1 = Math.max(y0 + 1, (y + 1) * h / th);
                for (int x = 0; x < tw; x++) {
                    int x0 = x * w / tw;
                    int x1 = Math.max(x0 + 1, (x + 1) * w / tw);

                    // Averaged premultiplied by alpha: averaging a transparent pixel's rgb into its
                    // neighbours would drag a dark fringe around every edge of the icon.
                    long sumA = 0, sumR = 0, sumG = 0, sumB = 0;
                    int n = 0;
                    for (int sy = y0; sy < y1; sy++)
                        for (int sx = x0; sx < x1; sx++) {
                            int p = image.getColorArgb(sx, sy);
                            int a = p >>> 24;
                            sumA += a;
                            sumR += (long) ((p >> 16) & 0xFF) * a;
                            sumG += (long) ((p >> 8) & 0xFF) * a;
                            sumB += (long) (p & 0xFF) * a;
                            n++;
                        }

                    if (n == 0 || sumA == 0) {
                        out.setColorArgb(x, y, 0);
                        continue;
                    }
                    int a = (int) (sumA / n);
                    int r = (int) (sumR / sumA);
                    int g = (int) (sumG / sumA);
                    int b = (int) (sumB / sumA);
                    out.setColorArgb(x, y, (a << 24) | (r << 16) | (g << 8) | b);
                }
            }
        }

        String name = "crisp_" + edge + "_" + source.getPath().replace('/', '_').replace(".png", "");
        return ThunderUtility.registerDynamicTexture(name, new NativeImageBackedTexture(() -> "gombal", out));
    }
}
