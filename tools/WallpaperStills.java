import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import java.awt.image.BufferedImage;
import java.io.File;

/**
 * Renders the high-resolution still wallpapers the gallery ships with - natively, like {@link SceneGen} does
 * for the clips and {@link GifGen} for the animated ones.
 *
 * <p>Three scenes - dark dunes under a washed-out sky, an explosion of paint, pale silk - each in two tints,
 * written at {@link #W}x{@link #H} in full colour (no GIF palette, no dither). They exist because the menu
 * draws a wallpaper across the whole window and the animated set is 720p: on a 1080p or larger screen those
 * are upscaled, while a still at 4K is downscaled - which is invisible - and costs nothing per frame.
 *
 * <p>Everything here is a function of position, evaluated once: no time parameter, no frames, no noise
 * texture. The grain that keeps gradients from banding is a deterministic hash of the pixel coordinate, so
 * the same command always writes the same file.
 *     * <pre>
 *   java tools/WallpaperStills.java out-dir              # all six, at 4K
 *   java tools/WallpaperStills.java out-dir dunes        # one scene: dunes | paint | silk
 *   java tools/WallpaperStills.java out-dir dunes 1280x720   # a preview size
 * </pre>
 */
public final class WallpaperStills {

    /**
     * 4K, deliberately.
     *
     * <p>A wallpaper is drawn across the whole window, so its source should never be smaller than the screen:
     * at 2560x1440 a 1440p or 4K display still stretches it, and stretching is the one thing that makes a
     * background look cheap. 3840x2160 is at or above every common panel, so the only scaling left is a
     * downscale - a 1:1 pixel mapping on a 4K screen, and a shrink on anything smaller.
     *
     * <p>Not larger than this: the full-size texture lives in VRAM while it is on screen (33MB at 4K, and two
     * of them during the crossfade). 5K or 8K would put 60-130MB per wallpaper in the GPU for detail no panel
     * here can show.
     */
    static int W = 3840, H = 2160;

    /**
     * The set: scene, tint and the file it is written as.
     *
     * <p>The tint is the whole variation - the geometry, the lighting and the composition stay identical, so
     * the "dusk" dunes are the same ridges as the night ones with the sun still up. That is what makes them
     * read as a family instead of six unrelated pictures.
     */
    static final String[][] SET = {
            {"dunes", "night", "nature-dark-dunes.jpg"},
            {"dunes", "dusk", "nature-dusk-dunes.jpg"},
            {"paint", "fire", "abstract-paint-burst.jpg"},
            {"paint", "frost", "abstract-paint-frost.jpg"},
            {"silk", "blue", "abstract-silk-blue.jpg"},
            {"silk", "rose", "abstract-silk-rose.jpg"},
    };

    public static void main(String[] args) throws Exception {
        if (args.length == 0) {
            System.out.println("usage: WallpaperStills <out-dir> [dunes|paint|silk] [WxH]");
            return;
        }
        File dir = new File(args[0]);
        dir.mkdirs();

        // An optional WxH anywhere in the arguments overrides the size - handy for a fast preview pass.
        java.util.List<String> rest = new java.util.ArrayList<>();
        for (int i = 1; i < args.length; i++) {
            if (args[i].matches("[0-9]+x[0-9]+")) {
                String[] wh = args[i].split("x");
                W = Integer.parseInt(wh[0]);
                H = Integer.parseInt(wh[1]);
            } else rest.add(args[i]);
        }

        for (String[] entry : SET) {
            if (!rest.isEmpty() && !rest.contains(entry[0]) && !rest.contains(entry[1])) continue;

            File out = new File(dir, entry[2]);
            long start = System.currentTimeMillis();
            float[] rgb = switch (entry[0]) {
                case "dunes" -> dunes(entry[1]);
                case "paint" -> paint(entry[1]);
                case "silk" -> silk(entry[1]);
                default -> throw new IllegalArgumentException("unknown scene " + entry[0]);
            };
            write(out, rgb);
            System.out.printf("%-22s %6.1fs  %5.1f MB%n", entry[2],
                    (System.currentTimeMillis() - start) / 1000.0, out.length() / 1048576.0);
        }
    }

    /* ------------------------------------------------------------------ */
    /* Scenes                                                             */
    /* ------------------------------------------------------------------ */

    /**
     * Dark dunes under a pale sky.
     *
     * <p>Eight ridges, each a different noise frequency, drawn back to front: the far ones are hazier and
     * lighter, the near ones almost black, which is the whole of the depth here. Inside a ridge the colour
     * runs from a lit edge just under its crest to the flat body below, and the crest itself carries a one
     * pixel rim - that rim is what reads as the last of the daylight.
     *
     * @param mood {@code night} for the cold grey-blue original, {@code dusk} for the same ridges with the
     *             sun still on the horizon
     */
    static float[] dunes(String mood) {
        float[] out = new float[W * H * 3];
        boolean dusk = mood.equals("dusk");

        // Six layers, each a broad rolling ridge - three sines of a slowly warpED phase rather than one
        // noise sample per column. That is what keeps the crests long and rounded: sampling noise directly
        // gives jagged peaks, and jagged peaks are the one thing this picture must not have.
        int layers = 6;
        double[][] crest = new double[layers][W];
        double[] freq = {0.55, 0.85, 1.15, 1.55, 2.0, 2.45};
        for (int l = 0; l < layers; l++) {
            double amp = H * (0.045 + 0.03 * l);
            for (int x = 0; x < W; x++) {
                double u = x / (double) W;
                double warp = fbm(u * freq[l] * 0.9 + l * 7.3, 2.0 + l * 3.1, 3) - 0.5;
                double s1 = Math.sin(u * freq[l] * 2 * Math.PI + warp * 2.6 + l * 1.7);
                double s2 = Math.sin(u * freq[l] * 3.7 * Math.PI + warp * 1.3 + l * 3.1) * 0.26;
                double s3 = Math.sin(u * freq[l] * 5.3 * Math.PI + warp * 0.7 + l * 5.9) * 0.10;
                double shape = (s1 + s2 + s3) / 1.36;      // -1..1, smooth
                crest[l][x] = H * (0.30 + 0.105 * l) - amp * shape;
            }
        }

        // Sky: dim grey-blue at the top easing into a warm glow just above the first ridge. The warm band is
        // what makes the dunes read as dark rather than as blue shapes on black.
        double topR = dusk ? 46 : 168, topG = dusk ? 40 : 176, topB = dusk ? 84 : 186;
        double lowR = dusk ? 246 : 236, lowG = dusk ? 164 : 224, lowB = dusk ? 128 : 206;
        // the light source high on the left, the way the reference is lit
        double glowR = dusk ? 48 : 22, glowG = dusk ? 26 : 20, glowB = dusk ? 8 : 16;

        for (int y = 0; y < H; y++) {
            for (int x = 0; x < W; x++) {
                double u = x / (double) W, v = y / (double) H;

                double horizon = 0.40;
                double t = clamp01(v / horizon);
                double skyR = mix(topR, lowR, Math.pow(t, 1.35));
                double skyG = mix(topG, lowG, Math.pow(t, 1.35));
                double skyB = mix(topB, lowB, Math.pow(t, 1.35));
                double glow = Math.exp(-(Math.pow((u - 0.32) * 2.2, 2) + Math.pow((v - 0.02) * 3.4, 2)));
                skyR += glow * glowR; skyG += glow * glowG; skyB += glow * glowB;

                double r = skyR, g = skyG, b = skyB;

                for (int l = 0; l < layers; l++) {
                    double edge = y - crest[l][x];
                    // A soft edge instead of a cut: the picture reads as a long lens with the far ridges
                    // slightly out of focus, which is why the reference has no hard silhouette anywhere.
                    double cov = smooth(clamp01(edge / (H * 0.020) + 0.45));
                    if (cov <= 0.002) continue;

                    double depth = clamp01(Math.max(0, edge) / (H * 0.55));
                    // back layers sit in haze, front ones sink towards the darkest tone in the picture
                    double haze = 1.0 - l / (double) (layers - 1);
                    double bodyR = mix(dusk ? 16 : 6, dusk ? 74 : 44, haze * 0.55);
                    double bodyG = mix(dusk ? 8 : 13, dusk ? 44 : 58, haze * 0.55);
                    double bodyB = mix(dusk ? 26 : 30, dusk ? 72 : 84, haze * 0.55);

                    // lit flank: the crest catches the sky, the body falls away from it
                    double lit = Math.exp(-depth * 6.0);
                    double lr = bodyR + lit * (dusk ? 56 + 34 * haze : 34 + 24 * haze);
                    double lg = bodyG + lit * (dusk ? 30 + 22 * haze : 40 + 26 * haze);
                    double lb = bodyB + lit * (dusk ? 26 + 26 * haze : 52 + 28 * haze);

                    // the rim along the crest: wide and soft, so it looks like light on a curved surface.
                    // Fainter on the near ridges - they are the ones in shadow.
                    double rim = Math.exp(-Math.pow(edge / (H * 0.012), 2)) * (0.55 + 0.45 * haze);
                    lr += rim * (dusk ? 54 : 30);
                    lg += rim * (dusk ? 32 : 34);
                    lb += rim * (dusk ? 22 : 44);

                    r = mix(r, lr, cov);
                    g = mix(g, lg, cov);
                    b = mix(b, lb, cov);
                }

                // vignette, and a whisper of grain so the sky does not band in the JPEG
                double radial = Math.pow(clamp01(1 - Math.hypot((u - 0.5) * 1.25, (v - 0.5) * 1.25) * 0.9), 1.6);
                double k = 0.82 + 0.18 * radial;
                r *= k; g *= k; b *= k;

                put(out, x, y, r, g, b);
            }
        }
        return out;
    }

    /**
     * An explosion of paint.
     *
     * <p>Two rounds of domain warping: a noise field displaces the coordinates of the next one, and the
     * result displaces the last. That is what turns plain fbm - which looks like smoke - into the folded,
     * streaked structure of paint thrown outwards. The colours come from the warped field plus a separate
     * "heat" noise, so hot and cold patches are large and independent of the filaments.
     *
     * @param mood {@code fire} for the warm original, {@code frost} for the same burst in cobalt and ice
     */
    static float[] paint(String mood) {
        float[] out = new float[W * H * 3];
        double aspect = W / (double) H;
        boolean frost = mood.equals("frost");

        for (int y = 0; y < H; y++) {
            for (int x = 0; x < W; x++) {
                double u = (x / (double) W - 0.5) * aspect;
                double v = y / (double) H - 0.5;
                double rad = Math.hypot(u, v);
                double ang = Math.atan2(v, u);

                // Radial streaks: paint thrown outwards leaves filaments along the radius, so the warp is
                // stretched along the angle and compressed along the radius.
                double fu = Math.cos(ang) * Math.pow(rad, 0.72) * 3.0;
                double fv = Math.sin(ang) * Math.pow(rad, 0.72) * 3.0;

                double w1 = fbm(fu * 0.9 + 11.3, fv * 0.9 + 4.7, 5);
                double w2 = fbm(fu * 1.7 + w1 * 2.6, fv * 1.7 + w1 * 2.6, 5);
                double field = fbm(fu * 2.4 + w2 * 3.4, fv * 2.4 + w2 * 3.4, 6);

                // Ridged filaments: the absolute value of a signed field, inverted, is what gives the sharp
                // highlights that look like folded paint instead of cloud.
                double ridge = 1.0 - Math.abs(2.0 * field - 1.0);
                ridge = Math.pow(clamp01(ridge), 2.2);

                // Large-scale heat: hot in the middle, cooling towards the rim, with its own noise so the
                // boundary is ragged rather than a circle.
                double heatField = fbm(u * 1.35 + 21.7, v * 1.35 + 9.1, 4);
                double heat = clamp01(1.25 - rad * 1.35 + (heatField - 0.5) * 0.9);

                double r, g, b;
                if (frost) {
                    // Ice: white-blue at the centre, cobalt in the body, deep navy in the cold.
                    if (heat > 0.62) {
                        double t = (heat - 0.62) / 0.38;
                        r = mix(176, 252, t);
                        g = mix(226, 255, t);
                        b = mix(248, 255, t);
                    } else if (heat > 0.3) {
                        double t = (heat - 0.3) / 0.32;
                        r = mix(44, 176, t);
                        g = mix(96, 226, t);
                        b = mix(178, 248, t);
                    } else {
                        double t = heat / 0.3;
                        r = mix(12, 44, t);
                        g = mix(26, 96, t);
                        b = mix(78, 178, t);
                    }
                    // the folds carry a warm magenta cast, the way cold light on wet pigment does
                    double cool = clamp01((w1 - 0.45) * 1.9) * (1.0 - heat);
                    r = mix(r, 176, cool * 0.8);
                    g = mix(g, 78, cool * 0.8);
                    b = mix(b, 156, cool * 0.8);
                    r += ridge * 96; g += ridge * 110; b += ridge * 118;
                } else {
                    // The palette: deep crimson and violet in the cold parts, orange and gold in the hot ones,
                    // white on the very hottest filaments.
                    if (heat > 0.62) {
                        double t = (heat - 0.62) / 0.38;
                        r = mix(226, 255, t);
                        g = mix(96, 236, t);
                        b = mix(52, 200, t);
                    } else if (heat > 0.3) {
                        double t = (heat - 0.3) / 0.32;
                        r = mix(150, 226, t);
                        g = mix(26, 96, t);
                        b = mix(84, 52, t);
                    } else {
                        double t = heat / 0.3;
                        r = mix(28, 150, t);
                        g = mix(18, 26, t);
                        b = mix(96, 84, t);
                    }
                    // Cool patches: teal and cobalt thrown into the same frame, keyed off the other warp so
                    // they sit in the folds rather than on top of the fire. The reference is never one
                    // colour - the fire has blue-grey and teal running through its outer half.
                    double cool = clamp01((w1 - 0.4) * 1.9) * (1.15 - heat);
                    r = mix(r, 52, cool * 0.8);
                    g = mix(g, 132, cool * 0.8);
                    b = mix(b, 176, cool * 0.8);
                    r += ridge * 120; g += ridge * 96; b += ridge * 84;
                }

                // Soft edge: the picture dissolves into near-black at the corners instead of ending in a
                // hard crop, which is what makes it sit under the menu instead of on top of it.
                double edge = clamp01(1.08 - rad * 1.55);
                double k = 0.35 + 0.65 * smooth(edge);
                r *= k; g *= k; b *= k;

                put(out, x, y, r, g, b);
            }
        }
        return out;
    }

    /**
     * Silk: stacked, slowly twisting folds.
     *
     * <p>A single warp of the vertical coordinate folds straight bands into cloth. Each fold is shaded from
     * its lit crest to a darker valley, with a narrow specular line where it turns away - silk is glossy, so
     * the highlight is a line, not a gradient.
     *
     * @param mood {@code blue} for the pale original, {@code rose} for the same cloth in pink
     */
    static float[] silk(String mood) {
        float[] out = new float[W * H * 3];
        double aspect = W / (double) H;
        boolean rose = mood.equals("rose");
        double folds = 2.4;

        for (int y = 0; y < H; y++) {
            for (int x = 0; x < W; x++) {
                double u = (x / (double) W - 0.5) * aspect;
                double v = y / (double) H - 0.5;

                // Low frequencies only: the reference is a few very wide folds, not crumpled cloth.
                double warp = fbm(u * 0.55 + 3.7, v * 0.55 + 8.2, 4);
                double warp2 = fbm(u * 1.3 + warp * 1.6, v * 1.3 + warp * 1.6, 3);

                double t = v * folds + warp * 1.1 + warp2 * 0.22;
                double band = t - Math.floor(t);          // 0 at the crest, 0.5 in the valley

                // Cloth shading: bright near the crest, darker towards the base of the fold. Raised to a
                // soft power so the transition is a gradient rather than a pair of stripes with a seam.
                double lit = Math.cos(band * Math.PI * 2.0) * 0.5 + 0.5;
                lit = smooth(lit * 0.55 + lit * lit * 0.45);

                double r = mix(rose ? 176 : 96, rose ? 250 : 238, lit);
                double g = mix(rose ? 106 : 142, rose ? 210 : 244, lit);
                double b = mix(rose ? 136 : 176, rose ? 220 : 250, lit);

                // The specular line: wide and gentle, right where the fold turns away. Silk is glossy, but a
                // hairline highlight over a pastel band reads as a scratch - this is a wash of light.
                double spec = Math.exp(-Math.pow((band - 0.16) / 0.075, 2));
                r += spec * (rose ? 14 : 18);
                g += spec * (rose ? 20 : 22);
                b += spec * (rose ? 20 : 18);

                // A little colour in the valleys keeps the light bands from looking grey.
                double valley = Math.exp(-Math.pow((band - 0.52) / 0.17, 2));
                r -= valley * (rose ? 10 : 22);
                g -= valley * (rose ? 18 : 14);
                b -= valley * (rose ? 12 : 6);

                // Overall light: brighter towards the lower left, the way the reference is lit.
                double light = smooth(clamp01(0.75 - (u * 0.35 + v * 0.5)));
                r *= 0.82 + 0.3 * light;
                g *= 0.82 + 0.3 * light;
                b *= 0.82 + 0.3 * light;

                put(out, x, y, r, g, b);
            }
        }
        return out;
    }

    /* ------------------------------------------------------------------ */
    /* Writing                                                            */
    /* ------------------------------------------------------------------ */

    /** JPEG at a high quality: these are smooth gradients, so they compress small without showing it. */
    static void write(File out, float[] rgb) throws Exception {
        BufferedImage image = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < H; y++)
            for (int x = 0; x < W; x++) {
                int i = (y * W + x) * 3;
                image.setRGB(x, y, (clamp255(rgb[i]) << 16) | (clamp255(rgb[i + 1]) << 8) | clamp255(rgb[i + 2]));
            }

        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpg").next();
        try (ImageOutputStream ios = ImageIO.createImageOutputStream(out)) {
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(0.96f);
            writer.setOutput(ios);
            writer.write(null, new IIOImage(image, null, null), param);
        } finally {
            writer.dispose();
        }
    }

    private static void put(float[] rgb, int x, int y, double r, double g, double b) {
        // A deterministic grain, +-1.5/255, breaks the banding JPEG would otherwise show across a smooth sky
        // at this size. It is a hash of the coordinate, so it never crawls and never repeats visibly.
        int hash = x * 374761393 + y * 668265263;
        hash = (hash ^ (hash >>> 13)) * 1274126177;
        float grain = ((hash ^ (hash >>> 16)) & 0xFF) / 255f - 0.5f;

        int i = (y * W + x) * 3;
        rgb[i] = clamp255(r + grain * 3);
        rgb[i + 1] = clamp255(g + grain * 3);
        rgb[i + 2] = clamp255(b + grain * 3);
    }

    /* ------------------------------------------------------------------ */
    /* Maths                                                              */
    /* ------------------------------------------------------------------ */

    static int clamp255(double v) {
        return v < 0 ? 0 : v > 255 ? 255 : (int) Math.round(v);
    }

    static double clamp01(double v) {
        return v < 0 ? 0 : v > 1 ? 1 : v;
    }

    static double mix(double a, double b, double t) {
        return a + (b - a) * t;
    }

    static double smooth(double t) {
        t = clamp01(t);
        return t * t * (3 - 2 * t);
    }

    /** Deterministic 0..1 hash of a lattice point. */
    static double hash(int x, int y) {
        int h = x * 374761393 + y * 668265263;
        h = (h ^ (h >>> 13)) * 1274126177;
        return ((h ^ (h >>> 16)) & 0x7fffffff) / (double) 0x7fffffff;
    }

    /** Value noise on the integer lattice, smoothstep-interpolated. */
    static double noise(double x, double y) {
        int xi = (int) Math.floor(x), yi = (int) Math.floor(y);
        double fx = smooth(x - xi), fy = smooth(y - yi);
        double a = hash(xi, yi), b = hash(xi + 1, yi), c = hash(xi, yi + 1), d = hash(xi + 1, yi + 1);
        return mix(mix(a, b, fx), mix(c, d, fx), fy);
    }

    /** Fractal noise: octaves of {@link #noise}, each half the amplitude and twice the frequency. */
    static double fbm(double x, double y, int octaves) {
        double sum = 0, amp = 0.5, norm = 0;
        for (int i = 0; i < octaves; i++) {
            sum += noise(x, y) * amp;
            norm += amp;
            x *= 2.03;
            y *= 2.03;
            amp *= 0.5;
        }
        return sum / norm;
    }

    private WallpaperStills() {
    }
}
