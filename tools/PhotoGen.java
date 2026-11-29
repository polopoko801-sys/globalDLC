import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Arrays;
import java.util.List;

/**
 * Renders the still wallpapers the gallery ships with - one 2560x1440 JPEG per scene, drawn from scratch so
 * there is no third-party photo in the jar and nothing to attribute.
 *
 * <p>The animated wallpapers come from {@link GifGen}, which has to cut every scene down to 256 colours. A
 * still has no such limit, so these are full-colour: smooth gradients, thin marble veins and a fine grain that
 * is added on purpose. Without the grain a JPEG quantises a long gradient into visible bands, which on a
 * wallpaper reads as a broken monitor rather than as a sky.
 *
 * <pre>
 *   java tools/PhotoGen.java out-dir                  # every scene
 *   java tools/PhotoGen.java out-dir dark-marble-vein # one scene
 * </pre>
 */
public final class PhotoGen {
    static final int W = 2560, H = 1440;
    private static final double TAU = Math.PI * 2.0;
    private static final float ASPECT = (float) W / H;

    /** One still: for every pixel, write its colour into {@code out} as three floats in [0,1]. */
    interface Photo {
        void sample(float u, float v, float[] out);
    }

    public static void main(String[] args) throws Exception {
        if (args.length == 0) {
            System.out.println("usage: PhotoGen <out-dir> [scene ...]");
            return;
        }
        File dir = new File(args[0]);
        dir.mkdirs();
        List<String> names = args.length > 1 ? Arrays.asList(args).subList(1, args.length) : scenes();
        for (String name : names) {
            File out = new File(dir, name + ".jpg");
            long start = System.currentTimeMillis();
            render(create(name), out);
            System.out.printf("%-26s %6.1fs %6.2f MB%n", name, (System.currentTimeMillis() - start) / 1000.0,
                    out.length() / 1048576.0);
        }
    }

    static List<String> scenes() {
        return List.of(
                "abstract-mac-monterey", "abstract-mac-ventura", "abstract-silk-ribbons",
                "abstract-mesh-gradient", "dark-velvet-fold", "dark-onyx-glow",
                "nature-alpine-dusk", "nature-desert-dawn", "nature-lake-dusk",
                "space-nebula-soft", "space-aurora-night", "city-night-rain");
    }

    static Photo create(String name) {
        return switch (name) {
            case "abstract-mac-monterey" -> new Monterey();
            case "abstract-mac-ventura" -> new Ventura();
            case "abstract-silk-ribbons" -> new SilkRibbons();
            case "abstract-mesh-gradient" -> new MeshGradient();
            case "dark-velvet-fold" -> new VelvetFold();
            case "dark-onyx-glow" -> new OnyxGlow();
            case "nature-alpine-dusk" -> new AlpineDusk();
            case "nature-desert-dawn" -> new DesertDawn();
            case "nature-lake-dusk" -> new LakeDusk();
            case "space-nebula-soft" -> new NebulaSoft();
            case "space-aurora-night" -> new AuroraNight();
            case "city-night-rain" -> new CityNight();
            default -> throw new IllegalArgumentException("unknown scene " + name);
        };
    }

    /* ------------------------------------------------------------------ */
    /* Render + encode                                                     */
    /* ------------------------------------------------------------------ */

    static void render(Photo photo, File out) throws Exception {
        BufferedImage image = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
        float[] rgb = new float[3];
        for (int y = 0; y < H; y++) {
            float v = (y + 0.5f) / H;
            for (int x = 0; x < W; x++) {
                float u = (x + 0.5f) / W;
                photo.sample(u, v, rgb);

                // Soft corner falloff - a wallpaper that is equally bright to the very edge reads as a flat fill.
                float dx = (u - 0.5f) * 2f, dy = (v - 0.5f) * 2f;
                float vignette = 1f - 0.16f * Math.min(1f, dx * dx * 0.55f + dy * dy * 0.55f);

                // Grain, deliberately: it dithers long gradients so the JPEG does not band them.
                float grain = (hash2(x, y) - 0.5f) * 0.012f;

                int r = clamp255(rgb[0] * 255f * vignette + grain * 255f);
                int g = clamp255(rgb[1] * 255f * vignette + grain * 255f);
                int b = clamp255(rgb[2] * 255f * vignette + grain * 255f);
                image.setRGB(x, y, (r << 16) | (g << 8) | b);
            }
        }

        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        ImageWriteParam param = writer.getDefaultWriteParam();
        param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
        param.setCompressionQuality(0.93f);
        try (ImageOutputStream stream = ImageIO.createImageOutputStream(out)) {
            writer.setOutput(stream);
            writer.write(null, new IIOImage(image, null, null), param);
        } finally {
            writer.dispose();
        }
    }

    /* ------------------------------------------------------------------ */
    /* Maths                                                               */
    /* ------------------------------------------------------------------ */

    static int clamp255(float v) {
        int i = Math.round(v);
        return i < 0 ? 0 : i > 255 ? 255 : i;
    }

    static float sat(float x) {
        return x < 0f ? 0f : x > 1f ? 1f : x;
    }

    static float mix(float a, float b, float t) {
        return a + (b - a) * t;
    }

    /** Hermite step, {@code e0} to {@code e1}. */
    static float smooth(float e0, float e1, float x) {
        float t = sat((x - e0) / (e1 - e0));
        return t * t * (3f - 2f * t);
    }

    static float hash2(int x, int y) {
        int h = x * 374761393 + y * 668265263;
        h = (h ^ (h >> 13)) * 1274126177;
        return ((h ^ (h >> 16)) & 0xffffff) / 16777216f;
    }

    /** Value noise: hashed lattice, smooth interpolation. */
    static float vnoise(float x, float y) {
        int xi = (int) Math.floor(x), yi = (int) Math.floor(y);
        float fx = x - xi, fy = y - yi;
        float ux = fx * fx * (3f - 2f * fx), uy = fy * fy * (3f - 2f * fy);
        float a = hash2(xi, yi), b = hash2(xi + 1, yi);
        float c = hash2(xi, yi + 1), d = hash2(xi + 1, yi + 1);
        return mix(mix(a, b, ux), mix(c, d, ux), uy);
    }

    static float fbm(float x, float y, int octaves) {
        float sum = 0f, amp = 0.5f, norm = 0f;
        for (int i = 0; i < octaves; i++) {
            sum += amp * vnoise(x, y);
            norm += amp;
            x = x * 2.03f + 11.3f;
            y = y * 2.01f + 7.7f;
            amp *= 0.5f;
        }
        return sum / norm;
    }

    /** Ridget noise: the folds of fbm turned into peaks, which is what mountain and dune lines need. */
    static float ridged(float x, float y, int octaves) {
        return 1f - Math.abs(2f * fbm(x, y, octaves) - 1f);
    }

    /** Equal-spaced colour ramp; {@code palette} holds {@code r,g,b} triples from 0 to 1. */
    static void ramp(float t, float[][] palette, float[] out) {
        t = sat(t) * (palette.length - 1);
        int i = Math.min(palette.length - 2, (int) t);
        float f = t - i;
        out[0] = mix(palette[i][0], palette[i + 1][0], f);
        out[1] = mix(palette[i][1], palette[i + 1][1], f);
        out[2] = mix(palette[i][2], palette[i + 1][2], f);
    }

    static void add(float[] out, float r, float g, float b, float amount) {
        out[0] += r * amount;
        out[1] += g * amount;
        out[2] += b * amount;
    }

    /** A star field: one jittered candidate per cell, faded by the cell hash. */
    static float stars(float u, float v, float cells, float seed) {
        float su = u * cells, sv = (v * cells) / ASPECT;
        int cx = (int) Math.floor(su), cy = (int) Math.floor(sv);
        float best = 0f;
        for (int oy = -1; oy <= 1; oy++) {
            for (int ox = -1; ox <= 1; ox++) {
                int gx = cx + ox, gy = cy + oy;
                float bright = hash2(gx * 3 + (int) seed, gy * 7 + (int) seed * 5);
                if (bright < 0.82f) continue;
                float px = gx + hash2(gx, gy * 13);
                float py = gy + hash2(gy * 17, gx);
                float d = (float) Math.hypot(su - px, (sv - py) * ASPECT);
                float size = 0.10f + (bright - 0.82f) * 0.9f;
                float dot = Math.max(0f, 1f - d / size);
                best = Math.max(best, dot * dot * (bright - 0.8f) * 6f);
            }
        }
        return best;
    }

    /* ------------------------------------------------------------------ */
    /* Scenes                                                              */
    /* ------------------------------------------------------------------ */

    /** Big Sur: layered navy ridges under a deep blue sky, each crest catching a thin line of light. */
    static final class Monterey implements Photo {
        private static final float[][] SKY = {
                {0.016f, 0.024f, 0.063f}, {0.043f, 0.075f, 0.16f},
                {0.075f, 0.14f, 0.29f}, {0.11f, 0.21f, 0.40f}};
        private static final float[][] LAYERS = {
                {0.16f, 0.36f, 0.55f}, {0.10f, 0.26f, 0.45f},
                {0.055f, 0.16f, 0.32f}, {0.02f, 0.07f, 0.16f}};
        private final float[] sky = new float[3];

        @Override
        public void sample(float u, float v, float[] out) {
            ramp(v * 1.25f, SKY, sky);
            out[0] = sky[0];
            out[1] = sky[1];
            out[2] = sky[2];

            // A slow glow low in the frame, the way a sunset behind the ridges would sit.
            float glow = smooth(0.55f, 1.05f, v) * (0.4f + 0.6f * smooth(0.15f, 0.55f, u));
            add(out, 0.35f, 0.55f, 0.62f, glow * 0.35f);
            add(out, 1f, 1f, 1f, stars(u, v, 420f, 7f) * 0.5f * smooth(0.5f, 0f, v));

            for (int k = 0; k < LAYERS.length; k++) {
                float base = 0.60f + 0.135f * k;
                float wave = 0.055f * (float) Math.sin(TAU * (u * 0.75f + 0.17f * k))
                        + 0.045f * (float) Math.sin(TAU * (u * 1.6f + 0.4f * k));
                float crest = base + wave - 0.10f * fbm(u * 2.4f + k * 9f, k * 4f, 4);
                if (v < crest) continue;

                float depth = sat((v - crest) / 0.42f);
                float[] c = LAYERS[k];
                float shade = 0.82f + 0.18f * depth;
                out[0] = c[0] * shade;
                out[1] = c[1] * shade;
                out[2] = c[2] * shade;

                // Rim light along the crest: a couple of pixels of brighter blue.
                float rim = Math.max(0f, 1f - (v - crest) / 0.006f);
                add(out, 0.45f, 0.72f, 0.85f, rim * (0.25f + 0.2f * k) * 0.5f);
            }
        }
    }

    /**
     * Ventura: separate lobes of light on near-black.
     *
     * <p>The lobes are small and spaced out on purpose - wide overlapping ones add up to one flat purple wash.
     * Each has a tight core so it reads as a lit surface with a hot spot rather than a soft round stain.
     */
    static final class Ventura implements Photo {
        private static final float[][] BLOBS = {
                // cx, cy, rx, ry, r, g, b, strength
                {0.20f, 0.28f, 0.32f, 0.42f, 0.98f, 0.30f, 0.58f, 1.05f},
                {0.40f, 0.66f, 0.30f, 0.38f, 0.62f, 0.26f, 0.98f, 0.95f},
                {0.57f, 0.33f, 0.27f, 0.36f, 0.28f, 0.48f, 0.98f, 0.90f},
                {0.76f, 0.62f, 0.32f, 0.40f, 0.96f, 0.48f, 0.32f, 0.72f},
                {0.87f, 0.25f, 0.24f, 0.32f, 0.32f, 0.86f, 0.88f, 0.55f},
                {0.10f, 0.78f, 0.27f, 0.32f, 0.55f, 0.34f, 0.95f, 0.50f}};

        @Override
        public void sample(float u, float v, float[] out) {
            out[0] = 0.012f;
            out[1] = 0.012f;
            out[2] = 0.022f;

            for (float[] b : BLOBS) {
                // Nudge the radius with noise so the lobes never read as perfect ellipses.
                float warp = 0.14f * (fbm(u * 3.2f + b[7] * 5f, v * 3.2f, 4) - 0.5f);
                float dx = (u - b[0]) / b[2];
                float dy = (v - b[1]) / b[3];
                float d = (float) Math.sqrt(dx * dx + dy * dy) + warp;
                float glow = (float) Math.exp(-d * d * 1.8f) * b[7];
                float core = (float) Math.exp(-d * d * 7f) * b[7];
                add(out, b[4], b[5], b[6], glow * 0.50f);
                add(out, Math.min(1f, b[4] + 0.40f), Math.min(1f, b[5] + 0.35f),
                        Math.min(1f, b[6] + 0.30f), core * 0.28f);
            }

            // A whisper of fine noise keeps the falloff from showing steps.
            float n = (fbm(u * 6f, v * 6f, 3) - 0.5f) * 0.02f;
            add(out, 1f, 1f, 1f, n);
        }
    }

    /**
     * Translucent pastel ribbons flowing across a midnight sky.
     *
     * <p>Each ribbon has an actual edge - a soft falloff with a brighter centre line - because a pure gaussian
     * reads as a blurred stripe of light, which is a sunset, not silk.
     */
    static final class SilkRibbons implements Photo {
        private static final float[][] RIBBON = {
                {0.86f, 0.80f, 0.98f}, {0.70f, 0.94f, 0.88f}, {0.99f, 0.86f, 0.74f},
                {0.72f, 0.85f, 0.99f}, {0.94f, 0.76f, 0.92f}, {0.80f, 0.97f, 0.78f}};

        @Override
        public void sample(float u, float v, float[] out) {
            out[0] = mix(0.028f, 0.055f, v);
            out[1] = mix(0.032f, 0.062f, v);
            out[2] = mix(0.062f, 0.110f, v);
            add(out, 1f, 1f, 1f, stars(u, v, 430f, 5f) * 0.45f);

            for (int k = 0; k < RIBBON.length; k++) {
                float centre = 0.14f + 0.145f * k
                        + 0.075f * (float) Math.sin(TAU * (u * 0.85f - 0.11f * k));
                float warp = 0.032f * (fbm(u * 3.4f + k * 7f, v * 1.8f, 4) - 0.5f);
                float half = 0.042f + 0.016f * hash2(k, 3);
                float d = Math.abs(v - centre - warp);

                float body = smooth(half, half * 0.15f, d);
                float core = (float) Math.exp(-Math.pow(d / (half * 0.55f), 2.0));
                float halo = (float) Math.exp(-Math.pow(d / (half * 3.6f), 2.0));
                float[] c = RIBBON[k];

                float alpha = body * 0.36f;
                out[0] = mix(out[0], c[0], alpha);
                out[1] = mix(out[1], c[1], alpha);
                out[2] = mix(out[2], c[2], alpha);
                add(out, c[0], c[1], c[2], core * 0.08f + halo * 0.13f);
            }
        }
    }

    /** A mesh gradient: cream paper with four blurred pastel washes, the trendy wallpaper look. */
    static final class MeshGradient implements Photo {
        private static final float[][] WASHES = {
                {0.18f, 0.14f, 0.80f, 0.55f, 0.82f, 0.92f},
                {0.82f, 0.22f, 0.52f, 0.72f, 0.92f, 0.66f},
                {0.26f, 0.86f, 0.62f, 0.90f, 0.98f, 0.86f},
                {0.74f, 0.84f, 0.62f, 0.42f, 0.42f, 0.86f}};

        @Override
        public void sample(float u, float v, float[] out) {
            out[0] = 0.975f;
            out[1] = 0.960f;
            out[2] = 0.935f;

            float total = 0f;
            for (float[] w : WASHES) {
                float dx = (u - w[0]) * 1.35f;
                float dy = (v - w[1]) * 1.1f;
                float d = dx * dx + dy * dy;
                float g = (float) Math.exp(-d * 4.4f);
                total += g;
                add(out, w[2] - out[0], w[3] - out[1], w[4] - out[2], g * 0.95f);
            }

            // A touch of paper tooth, so it is a printed gradient rather than a flat one.
            float tooth = (fbm(u * 220f, v * 220f, 2) - 0.5f) * 0.018f;
            add(out, 1f, 1f, 1f, tooth - total * 0.004f);
        }
    }

    /**
     * Dark velvet: folds of satin lit from the upper left, with the sheen that makes fabric read as fabric.
     *
     * <p>The shading is real - a height field evaluated twice for its slope, then lit like a surface - because
     * painted dark gradients always end up looking like fog. The hard specular highlight is the whole trick:
     * velvet is nearly black except exactly where it turns towards the light.
     */
    static final class VelvetFold implements Photo {
        private static float height(float u, float v) {
            return 0.42f * (float) Math.sin((u * 1.15f + v * 0.40f + 0.26f * fbm(u * 1.6f, v * 1.6f, 4)) * 9.0f)
                    + 0.30f * (float) Math.sin((u * 0.45f - v * 1.60f
                    + 0.38f * fbm(u * 2.2f + 3f, v * 2.2f, 3)) * 6.5f)
                    + 0.14f * (float) Math.sin((u * 2.1f + v * 1.10f) * 13.0f);
        }

        @Override
        public void sample(float u, float v, float[] out) {
            float e = 0.0012f;
            float h = height(u, v);
            float du = (height(u + e, v) - h) / e;
            float dv = (height(u, v + e) - h) / e;

            // Surface normal from the slope of the height field.
            float nx = -du * 0.030f, ny = -dv * 0.030f, nz = 1f;
            float len = (float) Math.sqrt(nx * nx + ny * ny + 1f);
            nx /= len;
            ny /= len;
            nz /= len;

            float lx = -0.42f, ly = -0.50f, lz = 0.76f;
            float diffuse = Math.max(0f, nx * lx + ny * ly + nz * lz);
            diffuse = (float) Math.pow(diffuse, 1.4);

            // Blinn-Phong with the eye straight on: the half vector is light + (0,0,1), normalised once.
            float hx = lx, hy = ly, hz = lz + 1f;
            float hl = (float) Math.sqrt(hx * hx + hy * hy + hz * hz);
            float spec = Math.max(0f, nx * hx / hl + ny * hy / hl + nz * hz / hl);
            spec = (float) Math.pow(spec, 64.0);

            out[0] = 0.028f + 0.36f * diffuse;
            out[1] = 0.018f + 0.20f * diffuse;
            out[2] = 0.058f + 0.50f * diffuse;

            add(out, 1f, 0.92f, 1f, spec * 1.5f);

            // Edge sheen: the steep faces catch a little cold light even when they face away.
            float rim = (float) Math.pow(1f - nz, 2.0);
            add(out, 0.40f, 0.34f, 0.80f, rim * 0.30f);
        }
    }

    /** Onyx: black stone with one deep teal glow rising from below and a violet counter-light. */
    static final class OnyxGlow implements Photo {
        @Override
        public void sample(float u, float v, float[] out) {
            out[0] = 0.016f + 0.020f * (1f - v);
            out[1] = 0.020f + 0.026f * (1f - v);
            out[2] = 0.034f + 0.055f * (1f - v);

            float dx = (u - 0.50f) / 0.62f;
            float dy = (v - 1.06f) / 0.42f;
            float d = dx * dx + dy * dy;
            add(out, 0.10f, 0.62f, 0.66f, (float) Math.exp(-d * 2.2f) * 0.95f);
            add(out, 0.42f, 0.22f, 0.85f, (float) Math.exp(-d * 6.0f) * 0.55f);

            float dx2 = (u - 0.86f) / 0.36f;
            float dy2 = (v - 0.18f) / 0.30f;
            add(out, 0.35f, 0.18f, 0.60f, (float) Math.exp(-(dx2 * dx2 + dy2 * dy2) * 4.0f) * 0.30f);

            // The stone itself: barely-there streaks so the black is not a dead fill.
            float stone = fbm(u * 4.5f, v * 9f, 4) - 0.5f;
            add(out, 0.6f, 0.7f, 0.75f, stone * 0.035f);
        }
    }

    /** Alpine dusk: four ridge lines receding into haze under a cold-to-warm sky. */
    static final class AlpineDusk implements Photo {
        private static final float[][] SKY = {
                {0.030f, 0.055f, 0.16f}, {0.10f, 0.13f, 0.33f}, {0.31f, 0.24f, 0.44f},
                {0.68f, 0.38f, 0.42f}, {0.94f, 0.62f, 0.42f}, {0.99f, 0.80f, 0.58f}};

        @Override
        public void sample(float u, float v, float[] out) {
            land(u, v, out);
        }

        /** The landscape on its own, so the lake can reflect exactly this and nothing else. */
        static void land(float u, float v, float[] out) {
            float horizon = 0.74f;
            ramp(v / horizon, SKY, out);
            if (v > horizon) {
                out[0] = SKY[SKY.length - 1][0] * 0.55f;
                out[1] = SKY[SKY.length - 1][1] * 0.5f;
                out[2] = SKY[SKY.length - 1][2] * 0.55f;
            }

            // Low sun, just off centre, washing the horizon.
            float sd = (float) Math.hypot((u - 0.60f) * 1.1f, v - horizon + 0.02f);
            add(out, 1f, 0.72f, 0.45f, (float) Math.exp(-sd * sd * 22f) * 0.55f);
            add(out, 1f, 0.86f, 0.66f, (float) Math.exp(-sd * sd * 120f) * 0.5f);

            for (int k = 0; k < 4; k++) {
                float base = 0.42f + 0.135f * k;
                float ridge = base - 0.19f * ridged(u * (2.3f + 0.7f * k) + k * 11f, k * 6f, 5)
                        - 0.03f * (float) Math.sin(TAU * (u * 1.1f + 0.2f * k));
                if (v < ridge) continue;

                // Near ridges are dark and cold; far ones dissolve into the sky they sit against.
                float depth = k / 3f;
                float haze = 0.55f * (1f - depth);
                float[] base1 = {0.075f - 0.02f * depth, 0.075f, 0.13f - 0.03f * depth};
                float[] sky = {out[0], out[1], out[2]};
                out[0] = mix(base1[0], sky[0], haze);
                out[1] = mix(base1[1], sky[1], haze);
                out[2] = mix(base1[2], sky[2], haze);

                float rim = Math.max(0f, 1f - (v - ridge) / 0.006f);
                add(out, 1f, 0.78f, 0.58f, rim * 0.13f * (1f - depth) * smooth(0.1f, 0.6f, u));
            }
        }
    }

    /** Desert dawn: warm dunes, each lit on the crest and dropping into its own shadow. */
    static final class DesertDawn implements Photo {
        private static final float[][] SKY = {
                {0.10f, 0.07f, 0.19f}, {0.26f, 0.14f, 0.30f}, {0.58f, 0.27f, 0.34f},
                {0.86f, 0.46f, 0.34f}, {0.97f, 0.68f, 0.42f}, {0.99f, 0.84f, 0.60f}};

        @Override
        public void sample(float u, float v, float[] out) {
            float horizon = 0.62f;
            ramp(v / horizon, SKY, out);
            if (v > horizon) {
                out[0] = 0.55f;
                out[1] = 0.38f;
                out[2] = 0.28f;
            }

            float sd = (float) Math.hypot((u - 0.72f) * 1.2f, v - horizon);
            add(out, 1f, 0.80f, 0.52f, (float) Math.exp(-sd * sd * 26f) * 0.5f);

            for (int k = 0; k < 5; k++) {
                float base = 0.60f + 0.085f * k;
                float dune = base - 0.10f * ridged(u * (1.3f + 0.35f * k) + k * 7f, k * 9f, 4);
                if (v < dune) continue;

                float depth = sat((v - dune) / 0.22f);
                float lit = 1f - 0.55f * depth;
                float warm = 1f - k * 0.10f;
                out[0] = mix(0.30f, 0.62f, lit) * warm;
                out[1] = mix(0.19f, 0.40f, lit) * warm;
                out[2] = mix(0.20f, 0.32f, lit) * warm;

                float crest = Math.max(0f, 1f - (v - dune) / 0.010f);
                add(out, 1f, 0.78f, 0.52f, crest * 0.30f);
            }
        }
    }

    /**
     * A still lake at dusk: the same ridge line as {@link AlpineDusk}, mirrored in water that is never quite
     * still. The reflection is the real landscape sampled below the waterline - not a blurred copy - so the
     * colours and the haze all line up.
     */
    static final class LakeDusk implements Photo {
        private static final float WATER = 0.615f;

        @Override
        public void sample(float u, float v, float[] out) {
            if (v <= WATER) {
                AlpineDusk.land(u, v, out);
                return;
            }

            float d = v - WATER;
            // Ripples grow towards the viewer, which is what sells the surface as water and not glass.
            float ripple = 0.011f * (float) Math.sin(TAU * (v * 26f + 0.35f * (float) Math.sin(u * 7f)))
                    * (0.25f + d * 2.4f);
            AlpineDusk.land(u, WATER - d * 0.82f + ripple, out);

            // Water swallows colour with distance and sits under a dark sheet near the shore.
            float depth = smooth(0f, 0.40f, d);
            float shade = 0.66f - 0.30f * depth;
            out[0] *= shade;
            out[1] *= shade * 1.02f;
            out[2] *= shade * 1.10f;

            // Horizontal glints: thin bright lines on the crests of the ripples.
            float glint = (float) Math.pow(Math.abs(Math.sin(v * 420f)), 24.0) * (0.30f - 0.22f * depth);
            add(out, 1f, 0.86f, 0.72f, glint * 0.22f);
        }
    }

    /** A nebula in soft colour with a dense star field behind it. */
    static final class NebulaSoft implements Photo {
        private static final float[][] CLOUD = {
                {0.04f, 0.05f, 0.14f}, {0.14f, 0.10f, 0.38f}, {0.33f, 0.15f, 0.52f},
                {0.58f, 0.26f, 0.56f}, {0.82f, 0.52f, 0.68f}};

        @Override
        public void sample(float u, float v, float[] out) {
            out[0] = 0.008f;
            out[1] = 0.010f;
            out[2] = 0.024f;

            // Wispy structure: ridged noise gives the filaments, plain fbm gives the body around them.
            float body = fbm(u * 2.1f + 3f, v * 2.1f + 1f, 5);
            float wisps = ridged(u * 3.4f - 1f, v * 3.4f + 2f, 5);
            float density = sat(0.55f * body + 0.45f * wisps * body * 1.4f);
            float shape = smooth(0.44f, 0.88f, density);

            // Concentrate the cloud towards one core: left alone it floods a corner and reads as pink smoke.
            float mask = (float) Math.exp(-Math.pow((u - 0.60f) / 0.52f, 2) - Math.pow((v - 0.44f) / 0.58f, 2));
            shape *= 0.45f + 0.55f * mask;

            float[] cloud = new float[3];
            ramp(shape, CLOUD, cloud);
            add(out, cloud[0], cloud[1], cloud[2], shape * 1.05f);

            // Cold blue plasma on the far side, kept dim so the frame is not one pink cloud.
            float blue = sat(fbm(u * 3.1f + 8f, v * 3.1f, 4) - 0.45f) * 1.5f;
            add(out, 0.10f, 0.22f, 0.62f, blue * 0.55f);

            // Dark dust lane across the middle - without it the nebula reads as fog, not as depth.
            float laneWarp = 0.12f * (fbm(u * 4f, v * 4f, 3) - 0.5f);
            float lane = (float) Math.exp(-Math.pow((v - 0.54f - 0.09f * (float) Math.sin(TAU * u) - laneWarp)
                    / 0.085f, 2));
            out[0] *= 1f - lane * 0.78f;
            out[1] *= 1f - lane * 0.78f;
            out[2] *= 1f - lane * 0.62f;

            add(out, 1f, 0.96f, 0.90f, stars(u, v, 340f, 11f) * 0.9f);
        }
    }

    /** Aurora over a dark ridge: curtains of green, cyan and violet, a star field, and a black hillside. */
    static final class AuroraNight implements Photo {
        private static final float[][] CURTAIN = {
                {0.20f, 0.92f, 0.58f}, {0.24f, 0.84f, 0.86f},
                {0.42f, 0.55f, 0.95f}, {0.62f, 0.40f, 0.92f}};

        @Override
        public void sample(float u, float v, float[] out) {
            out[0] = mix(0.012f, 0.05f, v);
            out[1] = mix(0.018f, 0.07f, v);
            out[2] = mix(0.045f, 0.14f, v);

            add(out, 1f, 0.98f, 0.94f, stars(u, v, 380f, 23f) * 0.75f * smooth(0.85f, 0.15f, v));

            for (int k = 0; k < CURTAIN.length; k++) {
                float anchor = 0.18f + 0.22f * k;
                float lean = 0.10f * (float) Math.sin(TAU * (v * 0.55f + 0.13f * k));
                float wobble = 0.10f * (fbm(v * 2.8f + k * 4f, u * 1.4f, 4) - 0.5f);
                float d = (u - anchor - lean - wobble) * (2.4f + 0.3f * k);
                float curtain = (float) Math.exp(-d * d * 9f);

                // Curtains reach up from the horizon and fade out near the top of the frame.
                float vertical = smooth(0.95f, 0.55f, v) * smooth(0.02f, 0.30f, v);
                float flicker = 0.75f + 0.25f * (float) Math.sin(TAU * (u * 3.1f + v * 1.7f + k));
                float[] c = CURTAIN[k];
                add(out, c[0], c[1], c[2], curtain * vertical * flicker * 0.55f);
            }

            // Hillside: a black ridge with a faint rim where the aurora catches it.
            float ridge = 0.88f - 0.06f * fbm(u * 2.2f, 3f, 4) - 0.02f * (float) Math.sin(TAU * u * 1.4f);
            if (v > ridge) {
                out[0] = 0.010f;
                out[1] = 0.014f;
                out[2] = 0.020f;
                float rim = Math.max(0f, 1f - (v - ridge) / 0.006f);
                add(out, 0.35f, 0.85f, 0.60f, rim * 0.22f);
            }
        }
    }

    /** A night skyline: lit windows, cold sky, and the haze a city throws up over itself. */
    static final class CityNight implements Photo {
        @Override
        public void sample(float u, float v, float[] out) {
            out[0] = mix(0.020f, 0.075f, smooth(0f, 1f, v));
            out[1] = mix(0.028f, 0.10f, smooth(0f, 1f, v));
            out[2] = mix(0.060f, 0.20f, smooth(0f, 1f, v));

            // The light dome of the city, sitting on the horizon.
            float dome = (float) Math.exp(-Math.pow((u - 0.5f) / 0.55f, 2) - Math.pow((v - 0.72f) / 0.28f, 2));
            add(out, 0.75f, 0.55f, 0.35f, dome * 0.22f);

            for (int i = 0; i < 34; i++) {
                float x0 = i / 34f;
                float width = 0.020f + 0.016f * hash2(i, 3);
                float height = 0.10f + 0.46f * (float) Math.pow(hash2(i * 5, 11), 1.6);
                float top = 0.93f - height;

                if (u < x0 || u > x0 + width || v < top) continue;

                float shade = 0.030f + 0.030f * hash2(i, 7);
                out[0] = shade;
                out[1] = shade * 1.05f;
                out[2] = shade * 1.30f;

                // Windows: a grid inside the tower, lit or dark per cell, warmer on the lower floors.
                float wx = (u - x0) / width;
                float wy = (v - top) / height;
                int col = (int) (wx * 4f), row = (int) (wy * 14f);
                float fx = wx * 4f - col, fy = wy * 14f - row;
                boolean lit = hash2(i * 97 + col, row * 13) > 0.55f;
                if (lit && fx > 0.22f && fx < 0.78f && fy > 0.22f && fy < 0.72f) {
                    float warm = 0.55f + 0.45f * hash2(col + i, row);
                    add(out, 1f, 0.82f, 0.52f, warm * 0.62f);
                }
            }

            // Haze and a foreground street shadow.
            add(out, 0.55f, 0.60f, 0.75f, smooth(0.55f, 0.95f, v) * 0.18f);
            float ground = smooth(0.955f, 1f, v);
            out[0] *= 1f - ground * 0.85f;
            out[1] *= 1f - ground * 0.85f;
            out[2] *= 1f - ground * 0.80f;
        }
    }
}
