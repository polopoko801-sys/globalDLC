import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageTypeSpecifier;
import javax.imageio.ImageWriter;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.metadata.IIOMetadataNode;
import javax.imageio.stream.ImageOutputStream;
import java.awt.image.BufferedImage;
import java.awt.image.IndexColorModel;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Renders the animated GIF wallpapers the gallery ships with - natively, like {@link SceneGen} does for the
 * clips, so every one of them is ours and loops without a seam.
 *
 * <p>Each scene is a function of the loop parameter {@code t} in {@code [0,1)} built only from {@code sin}/
 * {@code cos} of {@code 2*pi*t} and from noise sampled at coordinates that move periodically, which is what
 * makes the last frame join the first.
 *
 * <p>A GIF holds 256 colours, and a pastel sky has thousands - so the palette is cut per wallpaper (median cut
 * over the whole clip, not per frame, or the colours would crawl between frames) and the frames are dithered
 * against it. Without the dither a gradient bands into visible steps; with it the steps trade for a fine grain
 * that reads as film grain on a wallpaper.
 *
 * <pre>
 *   java tools/GifGen.java out-dir                 # every scene
 *   java tools/GifGen.java out-dir pastel-mountains
 *   java tools/GifGen.java sheet out.png pastel-mountains marble   # contact sheet, for looking at it
 * </pre>
 */
public final class GifGen {
    /**
     * 1280x720, not the original 1024x576.
     *
     * <p>The menu draws a wallpaper across the whole window, and at 1080p the old size was stretched 1.9x
     * across the screen - soft everywhere, and visibly soft in the gradients. 720p is a straight or slight
     * downscale at every common window size, which is where the sharpness comes from; going further (1440p
     * frames) would double the file and the video memory of every frame for a difference nobody sees on a
     * 1080p screen. Frames stay at 16: this is about detail, not about buying smoothness with megabytes.
     */
    static final int W = 1280, H = 720, FPS = 16, FRAMES = 16;
    private static final double TAU = Math.PI * 2.0;

    public static void main(String[] args) throws Exception {
        if (args.length == 0) {
            System.out.println("usage: GifGen <out-dir> [scene ...] | GifGen sheet <out.png> [scene ...]");
            return;
        }
        if (args[0].equals("sheet")) {
            sheet(new File(args[1]), Arrays.copyOfRange(args, 2, args.length));
            return;
        }
        File dir = new File(args[0]);
        dir.mkdirs();
        List<String> names = args.length > 1 ? Arrays.asList(args).subList(1, args.length) : scenes();
        for (String name : names) {
            File out = new File(dir, name + ".gif");
            long start = System.currentTimeMillis();
            render(create(name), out);
            System.out.printf("%-18s %6.1fs  %5.1f MB%n", name, (System.currentTimeMillis() - start) / 1000.0,
                    out.length() / 1048576.0);
        }
    }

    static List<String> scenes() {
        return List.of("pastel-mountains", "dark-hexagons", "marble", "black-ribbon",
                "aurora", "neon-grid", "ocean-mist", "dusk-dunes", "silk-waves", "liquid-ink",
                "mac-flow", "mac-bloom", "mac-aurora", "mac-dusk");
    }

    static Scene create(String name) {
        return switch (name) {
            case "pastel-mountains" -> new PastelMountains();
            case "dark-hexagons" -> new DarkHexagons();
            case "marble" -> new Marble();
            case "black-ribbon" -> new BlackRibbon();
            case "aurora" -> new Aurora();
            case "neon-grid" -> new NeonGrid();
            case "ocean-mist" -> new OceanMist();
            case "dusk-dunes" -> new DuskDunes();
            case "silk-waves" -> new SilkWaves();
            case "liquid-ink" -> new LiquidInk();
            case "mac-flow" -> new MacFlow();
            case "mac-bloom" -> new MacBloom();
            case "mac-aurora" -> new MacAurora();
            case "mac-dusk" -> new MacDusk();
            default -> throw new IllegalArgumentException("unknown scene " + name);
        };
    }

    interface Scene {
        void render(float t, float[] rgb);
    }

    /* ------------------------------------------------------------------ */
    /* Render + encode                                                     */
    /* ------------------------------------------------------------------ */

    static void render(Scene scene, File out) throws Exception {
        List<float[]> frames = new ArrayList<>();
        for (int f = 0; f < FRAMES; f++) {
            float[] rgb = new float[W * H * 3];
            scene.render((float) f / FRAMES, rgb);
            frames.add(rgb);
        }
        Palette palette = Palette.cut(frames);
        writeGif(out, frames, palette);
    }

    /** A 256-colour table plus a 32k-entry lookup so a frame maps in one array read per pixel. */
    record Palette(byte[] rgb, short[] lut) {
        static Palette cut(List<float[]> frames) {
            int samples = 48000;
            int[] px = new int[samples];
            int stride = Math.max(1, frames.getFirst().length / 3 / samples);
            int n = 0;
            for (int f = 0; f < frames.size(); f += 4) {
                float[] rgb = frames.get(f);
                for (int i = 0; i < rgb.length / 3 && n < samples; i += stride) {
                    int r = (int) rgb[i * 3], g = (int) rgb[i * 3 + 1], b = (int) rgb[i * 3 + 2];
                    px[n++] = (clamp255(r) << 16) | (clamp255(g) << 8) | clamp255(b);
                }
            }
            px = Arrays.copyOf(px, n);
            List<int[]> boxes = new ArrayList<>();
            boxes.add(px);
            while (boxes.size() < 256) {
                int best = -1;
                double bestRange = 0;
                for (int i = 0; i < boxes.size(); i++) {
                    int[] box = boxes.get(i);
                    if (box.length < 2) continue;
                    int[] lo = {255, 255, 255}, hi = {0, 0, 0};
                    for (int c : box)
                        for (int k = 0; k < 3; k++) {
                            int v = (c >> (16 - k * 8)) & 0xff;
                            lo[k] = Math.min(lo[k], v);
                            hi[k] = Math.max(hi[k], v);
                        }
                    for (int k = 0; k < 3; k++) {
                        double range = (hi[k] - lo[k]) * (k == 1 ? 1.2 : 1.0);
                        if (range > bestRange) {
                            bestRange = range;
                            best = i;
                        }
                    }
                }
                if (best < 0) break;
                int[] box = boxes.get(best);
                int channel = widest(box);
                int[] sorted = box.clone();
                int shift = 16 - channel * 8;
                Arrays.sort(sorted);
                // sort by that channel only: a stable secondary sort keeps neighbouring colours together
                Integer[] order = new Integer[sorted.length];
                for (int i = 0; i < order.length; i++) order[i] = sorted[i];
                Arrays.sort(order, (a, b) -> Integer.compare((a >> shift) & 0xff, (b >> shift) & 0xff));
                for (int i = 0; i < order.length; i++) sorted[i] = order[i];
                int mid = sorted.length / 2;
                boxes.set(best, Arrays.copyOf(sorted, mid));
                boxes.add(Arrays.copyOfRange(sorted, mid, sorted.length));
            }

            byte[] table = new byte[768];
            int count = boxes.size();
            for (int i = 0; i < count; i++) {
                int[] box = boxes.get(i);
                long r = 0, g = 0, b = 0;
                for (int c : box) {
                    r += (c >> 16) & 0xff;
                    g += (c >> 8) & 0xff;
                    b += c & 0xff;
                }
                int size = Math.max(1, box.length);
                table[i * 3] = (byte) (r / size);
                table[i * 3 + 1] = (byte) (g / size);
                table[i * 3 + 2] = (byte) (b / size);
            }
            for (int i = count; i < 256; i++) {
                table[i * 3] = (byte) 0;
                table[i * 3 + 1] = (byte) 0;
                table[i * 3 + 2] = (byte) 0;
            }

            short[] lut = new short[32768];
            for (int key = 0; key < lut.length; key++) {
                int r = ((key >> 10) & 31) * 255 / 31, g = ((key >> 5) & 31) * 255 / 31, b = (key & 31) * 255 / 31;
                int bestI = 0;
                double bestD = Double.MAX_VALUE;
                for (int i = 0; i < count; i++) {
                    double dr = r - (table[i * 3] & 0xff);
                    double dg = g - (table[i * 3 + 1] & 0xff);
                    double db = b - (table[i * 3 + 2] & 0xff);
                    double d = dr * dr * 0.30 + dg * dg * 0.59 + db * db * 0.11;
                    if (d < bestD) {
                        bestD = d;
                        bestI = i;
                    }
                }
                lut[key] = (short) bestI;
            }
            return new Palette(table, lut);
        }

        private static int widest(int[] box) {
            int[] lo = {255, 255, 255}, hi = {0, 0, 0};
            for (int c : box)
                for (int k = 0; k < 3; k++) {
                    int v = (c >> (16 - k * 8)) & 0xff;
                    lo[k] = Math.min(lo[k], v);
                    hi[k] = Math.max(hi[k], v);
                }
            int channel = 0;
            double best = -1;
            for (int k = 0; k < 3; k++) {
                double range = (hi[k] - lo[k]) * (k == 1 ? 1.2 : 1.0);
                if (range > best) {
                    best = range;
                    channel = k;
                }
            }
            return channel;
        }

        int index(float r, float g, float b, int x, int y) {
            // 8x8 ordered dither: fine enough to read as grain instead of a dot screen, periodic enough that
            // LZW still compresses the frame
            float d = BAYER[(y & 7) * 8 + (x & 7)] / 64f - 0.5f;
            int ri = clamp255(Math.round(r + d * 14));
            int gi = clamp255(Math.round(g + d * 14));
            int bi = clamp255(Math.round(b + d * 14));
            return lut[((ri >> 3) << 10) | ((gi >> 3) << 5) | (bi >> 3)];
        }
    }

    private static final float[] BAYER = {
            0, 32, 8, 40, 2, 34, 10, 42,
            48, 16, 56, 24, 50, 18, 58, 26,
            12, 44, 4, 36, 14, 46, 6, 38,
            60, 28, 52, 20, 62, 30, 54, 22,
            3, 35, 11, 43, 1, 33, 9, 41,
            51, 19, 59, 27, 49, 17, 57, 25,
            15, 47, 7, 39, 13, 45, 5, 37,
            63, 31, 55, 23, 61, 29, 53, 21
    };

    static void writeGif(File out, List<float[]> frames, Palette palette) throws Exception {
        BufferedImage first = toImage(frames.getFirst(), palette);
        ImageWriter writer = ImageIO.getImageWritersByFormatName("gif").next();
        try (ImageOutputStream ios = ImageIO.createImageOutputStream(out)) {
            writer.setOutput(ios);
            writer.prepareWriteSequence(null);
            for (int f = 0; f < frames.size(); f++) {
                BufferedImage image = f == 0 ? first : toImage(frames.get(f), palette);
                ImageTypeSpecifier type = new ImageTypeSpecifier(image);
                IIOMetadata meta = writer.getDefaultImageMetadata(type, null);
                String format = meta.getNativeMetadataFormatName();
                IIOMetadataNode root = (IIOMetadataNode) meta.getAsTree(format);
                IIOMetadataNode gce = child(root, "GraphicControlExtension");
                gce.setAttribute("disposalMethod", "none");
                gce.setAttribute("userInputFlag", "FALSE");
                gce.setAttribute("transparentColorFlag", "FALSE");
                gce.setAttribute("delayTime", String.valueOf(Math.round(100f / FPS)));
                gce.setAttribute("transparentColorIndex", "0");
                IIOMetadataNode app = new IIOMetadataNode("ApplicationExtension");
                app.setAttribute("applicationID", "NETSCAPE");
                app.setAttribute("authenticationCode", "2.0");
                app.setUserObject(new byte[]{1, 0, 0}); // loop forever
                child(root, "ApplicationExtensions").appendChild(app);
                meta.setFromTree(format, root);
                writer.writeToSequence(new IIOImage(image, null, meta), null);
            }
            writer.endWriteSequence();
        } finally {
            writer.dispose();
        }
    }

    private static IIOMetadataNode child(IIOMetadataNode root, String name) {
        for (var n = root.getFirstChild(); n != null; n = n.getNextSibling())
            if (n.getNodeName().equalsIgnoreCase(name)) return (IIOMetadataNode) n;
        IIOMetadataNode node = new IIOMetadataNode(name);
        root.appendChild(node);
        return node;
    }

    private static BufferedImage toImage(float[] rgb, Palette palette) {
        byte[] table = palette.rgb();
        byte[] r = new byte[256], g = new byte[256], b = new byte[256];
        for (int i = 0; i < 256; i++) {
            r[i] = table[i * 3];
            g[i] = table[i * 3 + 1];
            b[i] = table[i * 3 + 2];
        }
        IndexColorModel model = new IndexColorModel(8, 256, r, g, b);
        BufferedImage image = new BufferedImage(W, H, BufferedImage.TYPE_BYTE_INDEXED, model);
        byte[] index = new byte[W * H];
        for (int y = 0; y < H; y++)
            for (int x = 0; x < W; x++) {
                int i = (y * W + x) * 3;
                index[y * W + x] = (byte) palette.index(rgb[i], rgb[i + 1], rgb[i + 2], x, y);
            }
        image.getRaster().setDataElements(0, 0, W, H, index);
        return image;
    }

    /* ------------------------------------------------------------------ */
    /* Shared maths                                                        */
    /* ------------------------------------------------------------------ */

    static int clamp255(float v) {
        return v < 0 ? 0 : v > 255 ? 255 : Math.round(v);
    }

    static float clamp01(float v) {
        return v < 0 ? 0 : v > 1 ? 1 : v;
    }

    static float mix(float a, float b, float t) {
        return a + (b - a) * t;
    }

    static float smooth(float t) {
        t = clamp01(t);
        return t * t * (3 - 2 * t);
    }

    /** Deterministic 0..1 hash of an integer lattice point. */
    static float hash(int x, int y) {
        int h = x * 374761393 + y * 668265263;
        h = (h ^ (h >>> 13)) * 1274126177;
        return ((h ^ (h >>> 16)) & 0x7fffffff) / (float) 0x7fffffff;
    }

    /** Value noise on the integer lattice, smoothstep-interpolated. */
    static float noise(float x, float y) {
        int xi = (int) Math.floor(x), yi = (int) Math.floor(y);
        float fx = smooth(x - xi), fy = smooth(y - yi);
        float a = hash(xi, yi), b = hash(xi + 1, yi), c = hash(xi, yi + 1), d = hash(xi + 1, yi + 1);
        return mix(mix(a, b, fx), mix(c, d, fx), fy);
    }

    static float fbm(float x, float y, int octaves) {
        float sum = 0, amp = 0.5f, norm = 0;
        for (int i = 0; i < octaves; i++) {
            sum += noise(x, y) * amp;
            norm += amp;
            x = x * 2.03f + 17.7f;
            y = y * 2.01f - 9.3f;
            amp *= 0.5f;
        }
        return sum / norm;
    }

    static void put(float[] rgb, int x, int y, float r, float g, float b) {
        int i = (y * W + x) * 3;
        rgb[i] = clamp01(r / 255f) * 255f;
        rgb[i + 1] = clamp01(g / 255f) * 255f;
        rgb[i + 2] = clamp01(b / 255f) * 255f;
    }

    /** Vertical gradient helper: colour at {@code t} 0..1 between two stops. */
    static float[] ramp(float[] a, float[] b, float t) {
        return new float[]{mix(a[0], b[0], t), mix(a[1], b[1], t), mix(a[2], b[2], t)};
    }

    /* ------------------------------------------------------------------ */
    /* Scenes                                                              */
    /* ------------------------------------------------------------------ */

    /** Pastel ridges in morning haze: the wallpaper family the user sent, drawn instead of photographed. */
    static final class PastelMountains implements Scene {
        private static final float[][] RIDGE = {
                {205, 203, 219}, {181, 181, 207}, {152, 155, 186}, {112, 118, 152}
        };

        @Override
        public void render(float t, float[] rgb) {
            float phase = (float) (TAU * t);
            float[] base = {0.60f, 0.69f, 0.78f, 0.88f};
            for (int y = 0; y < H; y++) {
                float v = y / (float) (H - 1);
                for (int x = 0; x < W; x++) {
                    float u = x / (float) (W - 1);
                    float r, g, b;
                    if (v < 0.55f) {
                        float k = v / 0.55f;
                        r = mix(247, 252, k);
                        g = mix(205, 228, k);
                        b = mix(216, 209, k);
                    } else {
                        float k = (v - 0.55f) / 0.45f;
                        r = mix(252, 234, k);
                        g = mix(228, 224, k);
                        b = mix(209, 240, k);
                    }

                    // low sun behind the haze, upper right
                    float dx = (u - 0.68f) * 1.6f, dy = (v - 0.30f) * 1.6f;
                    float glow = (float) Math.exp(-(dx * dx + dy * dy) * 26f);
                    r += glow * 34f;
                    g += glow * 22f;
                    b += glow * 6f;

                    for (int i = 0; i < 4; i++) {
                        float drift = (float) (Math.sin(phase * 0.35f + i) * 0.35f);
                        float ridge = base[i]
                                + 0.030f * (float) Math.sin(u * 7.0f + i * 2.3f + phase * 0.25f)
                                + 0.070f * (fbm(u * 2.2f + i * 13.7f + drift, i * 3.3f + 0.5f, 3) - 0.5f);
                        if (v <= ridge) continue;
                        float depth = smooth((v - ridge) / 0.22f);
                        float shade = 0.97f + 0.03f * (float) Math.sin(u * 9f + i * 1.7f + phase * 0.4f);
                        r = RIDGE[i][0] * shade - depth * (10f + i * 4f);
                        g = RIDGE[i][1] * shade - depth * (8f + i * 3f);
                        b = RIDGE[i][2] * shade - depth * (4f + i * 2f);
                    }

                    // mist gathering in the valleys, drifting sideways
                    float low = smooth((v - 0.48f) / 0.5f);
                    float mist = low * (0.30f + 0.34f * fbm(u * 3.4f + phase * 0.25f, v * 5.2f, 3));
                    r = mix(r, 246, mist * 0.55f);
                    g = mix(g, 244, mist * 0.55f);
                    b = mix(b, 246, mist * 0.60f);

                    put(rgb, x, y, r, g, b);
                }
            }
        }
    }

    /** Dark honeycomb: edges lit from the inside, one cell breathing at a time. */
    static final class DarkHexagons implements Scene {
        @Override
        public void render(float t, float[] rgb) {
            float size = 46f;
            float phase = (float) (TAU * t);
            for (int y = 0; y < H; y++) {
                for (int x = 0; x < W; x++) {
                    float u = x / (float) W, v = y / (float) H;
                    float dx = (u - 0.5f) * 1.15f, dy = v - 0.48f;
                    float d = (float) Math.sqrt(dx * dx + dy * dy);
                    float k = smooth(d * 1.35f);
                    float r = mix(17, 5, k), g = mix(23, 7, k), b = mix(38, 13, k);

                    // flat-top hex lattice: axial -> cube -> nearest cell, then the real centre of that cell
                    float s3 = (float) Math.sqrt(3.0);
                    float q = (0.66667f * x) / size;
                    float rr = (-0.33333f * x + 0.57735f * y) / size;
                    float rx = Math.round(q), rz = Math.round(rr), ry = Math.round(-q - rr);
                    float dq = Math.abs(rx - q), dr = Math.abs(ry + q + rr), ds = Math.abs(rz - rr);
                    if (dq > dr && dq > ds) rx = -ry - rz;
                    else if (dr > ds) ry = -rx - rz;
                    else rz = -rx - ry;
                    float cx = size * 1.5f * rx;
                    float cy = size * s3 * (rz + rx * 0.5f);
                    float dist = (float) Math.sqrt((x - cx) * (x - cx) + (y - cy) * (y - cy));
                    float inradius = size * s3 * 0.5f;

                    float cellHash = hash((int) rx, (int) rz);
                    float pulse = 0.5f + 0.5f * (float) Math.sin(phase + cellHash * TAU);
                    float edge = clamp01((inradius + 1.2f - dist) / 1.6f) * clamp01((dist - inradius + 6f) / 2f);
                    float rim = edge * (0.30f + 0.75f * pulse);
                    r += rim * mix(24, 74, u);
                    g += rim * mix(120, 34, u);
                    b += rim * mix(112, 158, u);

                    float inner = (1f - smooth(dist / inradius)) * 0.45f;
                    r += inner * (6 + 8 * pulse) * cellHash;
                    g += inner * (10 + 13 * pulse) * cellHash;
                    b += inner * (18 + 20 * pulse) * cellHash;

                    put(rgb, x, y, r, g, b);
                }
            }
        }
    }

    /** Warm marble: a slow domain-warped vein field, so the stone looks poured rather than tiled. */
    static final class Marble implements Scene {
        @Override
        public void render(float t, float[] rgb) {
            float wave = (float) Math.sin(TAU * t) * 0.55f, wave2 = (float) Math.cos(TAU * t) * 0.55f;
            for (int y = 0; y < H; y++) {
                float py = y / (float) H * 1.55f;
                for (int x = 0; x < W; x++) {
                    float px = x / (float) H * 1.55f;
                    float w1 = fbm(px * 1.30f + 3.1f + wave, py * 1.30f - wave, 4);
                    float w2 = fbm(px * 1.85f - 7.0f, py * 1.85f + wave2, 3);
                    float v = fbm(px * 0.85f + 2.4f * w1, py * 0.85f + 2.4f * w2, 4);
                    float vein = (float) Math.pow(Math.abs(Math.sin((px * 1.55f + py * 1.05f + v * 3.6f) * 3.2f)), 0.30f);

                    float r = mix(92, 240, vein), g = mix(86, 234, vein), b = mix(102, 227, vein);
                    // a second, finer family of veins crossing the first
                    float thin = (float) Math.pow(Math.abs(Math.sin((px * 2.6f - py * 1.9f + w1 * 2.2f) * 5.1f)), 0.18f);
                    r = mix(203, r, 0.25f + 0.75f * thin);
                    g = mix(186, g, 0.25f + 0.75f * thin);
                    b = mix(158, b, 0.25f + 0.75f * thin);
                    float sheen = (float) Math.exp(-Math.pow((x / (float) W - 0.30f) * 3.2f, 2)) * 16f;
                    put(rgb, x, y, r + sheen, g + sheen, b + sheen);
                }
            }
        }
    }

    /** Black silk: one heavy fold of fabric turning over itself, lit from above. */
    static final class BlackRibbon implements Scene {
        @Override
        public void render(float t, float[] rgb) {
            float phase = (float) (TAU * t);
            for (int y = 0; y < H; y++) {
                float v = y / (float) H;
                for (int x = 0; x < W; x++) {
                    float u = x / (float) W;
                    float centre = 0.50f + 0.155f * (float) Math.sin(u * 5.4f + phase * 0.55f)
                            + 0.045f * (float) Math.sin(u * 12.0f - phase);
                    float half = 0.165f + 0.045f * (float) Math.sin(u * 3.7f - phase * 0.9f);
                    float dy = (v - centre) / half;

                    float silhouette = clamp01((1.15f - Math.abs(dy)) * 3.0f);
                    float bg = 0.055f + 0.045f * (1f - Math.abs(v - 0.5f) * 2f);
                    float r = 8 + bg * 30, g = 8 + bg * 30, b = 11 + bg * 36;

                    if (silhouette > 0f) {
                        float texture = fbm(u * 14f + phase * 0.12f, dy * 4.2f + v * 5f, 3);
                        // the fabric is a surface turning away from the light: bright at the crest, falling to near
                        // black in the trough, with the weave showing as fine grain along the fold
                        float lit = clamp01(0.72f - dy * 0.55f + (texture - 0.5f) * 0.22f);
                        float body = 0.05f + 0.85f * lit * lit;
                        r = mix(r, 14 + body * 150, silhouette);
                        g = mix(g, 14 + body * 152, silhouette);
                        b = mix(b, 18 + body * 168, silhouette);
                        // a narrow specular line where the fold is tangent to the light
                        float spec = (float) Math.exp(-Math.pow((dy + 0.30f) / 0.10f, 2));
                        r += spec * 170;
                        g += spec * 168;
                        b += spec * 178;
                        float sheen = (float) Math.exp(-Math.pow((dy - 0.44f) / 0.16f, 2));
                        r += sheen * 26;
                        g += sheen * 28;
                        b += sheen * 34;
                        // a razor-thin lit edge on the fold's lip
                        float lip = clamp01(1f - Math.abs(Math.abs(dy) - 0.97f) / 0.035f);
                        r += lip * 150;
                        g += lip * 152;
                        b += lip * 162;
                    }

                    float halo = (float) Math.exp(-Math.pow((v - centre) / 0.32f, 2)) * 7f;
                    put(rgb, x, y, r + halo, g + halo, b + halo * 1.2f);
                }
            }
        }
    }

    /** Northern lights over a dark ridge: three curtains, each a different gas. */
    static final class Aurora implements Scene {
        private static final float[][] GAS = {{76, 236, 158}, {62, 214, 208}, {138, 112, 255}};

        @Override
        public void render(float t, float[] rgb) {
            float phase = (float) (TAU * t);
            for (int y = 0; y < H; y++) {
                float v = y / (float) H;
                for (int x = 0; x < W; x++) {
                    float u = x / (float) W;
                    float k = smooth(v / 0.9f);
                    float r = mix(4, 15, k), g = mix(7, 25, k), b = mix(16, 44, k);

                    float star = hash(x / 2, y / 2);
                    if (star > 0.9975f) {
                        float s = (star - 0.9975f) / 0.0025f;
                        float tw = 0.65f + 0.35f * (float) Math.sin(phase * 2f + star * 90f);
                        r += s * 150 * tw;
                        g += s * 165 * tw;
                        b += s * 190 * tw;
                    }

                    for (int c = 0; c < 3; c++) {
                        float base = 0.44f + c * 0.085f
                                + 0.050f * (float) Math.sin(u * 4.2f + phase * (0.5f + c * 0.12f) + c * 1.9f)
                                + 0.030f * (fbm(u * 3.1f + c * 7f, phase * 0.15f, 3) - 0.5f);
                        float band = (float) Math.exp(-Math.pow((v - base) / (0.095f + c * 0.025f), 2));
                        float streak = 0.35f + 0.65f * (0.5f + 0.5f * (float) Math.sin(u * 23f + c * 2.4f + phase * 1.3f));
                        streak *= 0.55f + 0.45f * fbm(u * 6f + c * 3f, phase * 0.2f, 3);
                        float glow = band * streak * (0.85f - c * 0.16f);
                        r += glow * GAS[c][0] * 0.42f;
                        g += glow * GAS[c][1] * 0.42f;
                        b += glow * GAS[c][2] * 0.42f;
                    }

                    float ridge = 0.88f + 0.030f * (fbm(u * 5.0f, 2.3f, 3) - 0.5f);
                    if (v > ridge) {
                        float depth = smooth((v - ridge) / 0.06f);
                        r = mix(r, 3, depth);
                        g = mix(g, 5, depth);
                        b = mix(b, 9, depth);
                    }
                    put(rgb, x, y, r, g, b);
                }
            }
        }
    }

    /** Sunset grid: a sliced sun over a road that never gets closer. */
    static final class NeonGrid implements Scene {
        @Override
        public void render(float t, float[] rgb) {
            float horizon = 0.58f;
            for (int y = 0; y < H; y++) {
                float v = y / (float) H;
                for (int x = 0; x < W; x++) {
                    float u = x / (float) W;
                    float r, g, b;
                    if (v < horizon) {
                        float k = smooth(v / horizon);
                        r = mix(12, 72, k);
                        g = mix(3, 11, k);
                        b = mix(32, 78, k);
                        float dx = (u - 0.5f) * 1.78f, dy = v - 0.40f;
                        float dist = (float) Math.sqrt(dx * dx + dy * dy);
                        if (dist < 0.20f) {
                            float sun = 1f - smooth(dist / 0.20f);
                            // the classic sliced sun: bands widen towards the bottom of the disc
                            float slice = 0.55f + 0.45f * (float) Math.sin((v - 0.40f) * 190f - t * 12f);
                            float mask = v > 0.40f ? smooth(slice * 1.4f) : 1f;
                            float s = sun * mask;
                            r = mix(r, 255, s);
                            g = mix(g, 120 + 60 * (1 - sun), s);
                            b = mix(b, 96, s);
                        }
                    } else {
                        float k = smooth((v - horizon) / (1f - horizon));
                        r = mix(28, 6, k);
                        g = mix(4, 4, k);
                        b = mix(44, 12, k);
                        float depth = Math.max(0.0015f, v - horizon);
                        float z = 0.55f / depth;
                        float rows = z * 0.9f - t * 3.0f;
                        float rowLine = Math.abs(rows - Math.round(rows));
                        float rowMask = clamp01((0.10f - rowLine) / 0.10f) * clamp01((depth - 0.004f) / 0.03f);
                        float cols = (u - 0.5f) * z * 2.2f;
                        float colLine = Math.abs(cols - Math.round(cols));
                        float colMask = clamp01((0.055f - colLine) / 0.055f);
                        float line = Math.max(rowMask, colMask);
                        float fade = 1f - smooth(k * 0.85f);
                        r += line * 90 * fade;
                        g += line * 210 * fade;
                        b += line * 230 * fade;
                    }
                    put(rgb, x, y, r, g, b);
                }
            }
        }
    }

    /** Cold sea in morning fog: long swells, no horizon to speak of. */
    static final class OceanMist implements Scene {
        @Override
        public void render(float t, float[] rgb) {
            float phase = (float) (TAU * t);
            for (int y = 0; y < H; y++) {
                float v = y / (float) H;
                for (int x = 0; x < W; x++) {
                    float u = x / (float) W;
                    float k = smooth(v / 0.62f);
                    float r = mix(196, 214, k), g = mix(210, 220, k), b = mix(222, 226, k);
                    if (v > 0.42f) {
                        float sea = smooth((v - 0.42f) / 0.30f);
                        float swell = fbm(u * 3.0f + phase * 0.08f, v * 9.0f - phase * 0.05f, 3);
                        // the swell lines have to wander in x, or a sine across y draws a barcode
                        float wander = (fbm(u * 5.5f + 11f, v * 3.4f + phase * 0.06f, 3) - 0.5f) * 9f;
                        float band = (float) Math.sin(v * 120f + swell * 6f + wander + phase * 0.4f);
                        float crest = clamp01((band - 0.55f) / 0.45f) * sea;
                        float deep = mix(0f, 1f, sea);
                        float rr = mix(120, 74, deep), gg = mix(146, 108, deep), bb = mix(163, 138, deep);
                        rr += crest * 96;
                        gg += crest * 92;
                        bb += crest * 84;
                        r = mix(r, rr, sea);
                        g = mix(g, gg, sea);
                        b = mix(b, bb, sea);
                    }
                    float fog = smooth((0.66f - v) / 0.34f) * 0.55f
                            + 0.25f * smooth((v - 0.30f) / 0.30f) * (1f - smooth((v - 0.62f) / 0.25f));
                    r = mix(r, 224, fog * 0.7f);
                    g = mix(g, 228, fog * 0.7f);
                    b = mix(b, 232, fog * 0.7f);
                    put(rgb, x, y, r, g, b);
                }
            }
        }
    }

    /** Warm dunes at dusk, the light going long across the crests. */
    static final class DuskDunes implements Scene {
        private static final float[][] SAND = {{232, 186, 138}, {206, 150, 116}, {168, 108, 100}, {112, 70, 84}};

        @Override
        public void render(float t, float[] rgb) {
            float phase = (float) (TAU * t);
            float[] base = {0.52f, 0.63f, 0.74f, 0.86f};
            for (int y = 0; y < H; y++) {
                float v = y / (float) H;
                for (int x = 0; x < W; x++) {
                    float u = x / (float) W;
                    float k = smooth(v / 0.9f);
                    float r = mix(250, 226, k), g = mix(210, 158, k), b = mix(178, 140, k);
                    float dx = (u - 0.58f) * 1.5f, dy = (v - 0.30f) * 1.5f;
                    float glow = (float) Math.exp(-(dx * dx + dy * dy) * 22f);
                    r += glow * 30;
                    g += glow * 16;
                    b += glow * 4;

                    for (int i = 0; i < 4; i++) {
                        float crest = base[i]
                                + 0.055f * (float) Math.sin(u * (5.5f + i) + i * 2.1f + phase * 0.2f)
                                + 0.055f * (fbm(u * 2.6f + i * 11f, i * 5.3f, 3) - 0.5f);
                        if (v <= crest) continue;
                        float slope = smooth((v - crest) / 0.16f);
                        float lit = 1f - slope * 0.30f;
                        r = SAND[i][0] * lit + 18f * (1f - lit);
                        g = SAND[i][1] * lit;
                        b = SAND[i][2] * lit;
                        // a thin blown-sand highlight on the crest edge
                        float edge = clamp01(1f - Math.abs(v - crest) / 0.006f);
                        r += edge * 40;
                        g += edge * 34;
                        b += edge * 26;
                    }
                    put(rgb, x, y, r, g, b);
                }
            }
        }
    }

    /** Pastel silk: broad flowing bands of blush, cream, mint and lilac. */
    static final class SilkWaves implements Scene {
        private static final float[][] BAND = {
                {247, 202, 214}, {253, 235, 220}, {203, 230, 222}, {203, 196, 240}, {238, 214, 244}
        };

        @Override
        public void render(float t, float[] rgb) {
            float phase = (float) (TAU * t);
            for (int y = 0; y < H; y++) {
                float v = y / (float) H;
                for (int x = 0; x < W; x++) {
                    float u = x / (float) W;
                    float w1 = fbm(u * 1.5f + phase * 0.10f, v * 1.5f, 4);
                    float w2 = fbm(u * 2.2f - 5.0f, v * 2.2f + phase * 0.07f, 3);
                    float field = (u * 0.9f + v * 1.7f + w1 * 2.6f + w2 * 0.9f) * 2.6f;
                    float band = (float) Math.sin(field * TAU * 0.5f);
                    int i = (int) Math.floor((band * 0.5f + 0.5f) * BAND.length) % BAND.length;
                    int j = (i + 1) % BAND.length;
                    float frac = (band * 0.5f + 0.5f) * BAND.length - (float) Math.floor((band * 0.5f + 0.5f) * BAND.length);
                    float f = smooth(frac);
                    float r = mix(BAND[i][0], BAND[j][0], f);
                    float g = mix(BAND[i][1], BAND[j][1], f);
                    float b = mix(BAND[i][2], BAND[j][2], f);
                    float sheen = (float) Math.pow(Math.abs(band), 6) * 24f;
                    float shade = 0.94f + 0.06f * (float) Math.sin(field * 9f + phase);
                    put(rgb, x, y, r * shade + sheen, g * shade + sheen, b * shade + sheen);
                }
            }
        }
    }

    /** Dark liquid: soft blobs merging and parting, with a cold rim where they catch light. */
    static final class LiquidInk implements Scene {
        @Override
        public void render(float t, float[] rgb) {
            float phase = (float) (TAU * t);
            int balls = 6;
            float[] cx = new float[balls], cy = new float[balls], rad = new float[balls];
            for (int i = 0; i < balls; i++) {
                cx[i] = 0.5f + 0.34f * (float) Math.sin(phase + i * 1.05f) * (0.6f + 0.4f * (i % 2));
                cy[i] = 0.52f + 0.26f * (float) Math.cos(phase * 0.8f + i * 1.7f);
                rad[i] = 0.16f + 0.07f * (float) Math.sin(phase * 1.3f + i * 2.2f);
            }
            for (int y = 0; y < H; y++) {
                float v = y / (float) H * 1.78f;
                for (int x = 0; x < W; x++) {
                    float u = x / (float) W * 1.78f;
                    float field = 0f;
                    for (int i = 0; i < balls; i++) {
                        float dx = u - cx[i] * 1.78f, dy = v - cy[i] * 1.78f;
                        field += rad[i] * rad[i] / (dx * dx + dy * dy + 0.0004f);
                    }
                    float ink = smooth((field - 1.0f) / 1.6f);
                    float rim = (float) Math.exp(-Math.pow((field - 1.10f) / 0.42f, 2));
                    float r = mix(4, 30, ink), g = mix(6, 36, ink), b = mix(11, 44, ink);
                    r += rim * 52;
                    g += rim * 82;
                    b += rim * 96;
                    // a soft specular bead where the liquid bulges towards the light
                    float bead = smooth((field - 1.35f) / 1.4f) * (1f - smooth((field - 2.4f) / 2f));
                    r += bead * 44;
                    g += bead * 52;
                    b += bead * 58;
                    put(rgb, x, y, r, g, b);
                }
            }
        }
    }

    /**
     * The flowing multicolour gradient the desktop wallpapers are known for: several saturated hues
     * drifting through each other on a slow loop, no hard edges, no focal object - just colour that keeps
     * moving. Domain-warped so the bands bend rather than slide as rigid stripes.
     */
    static abstract class MacGradient implements Scene {
        /** The hue stops, top to bottom in the flow field; each subclass supplies its own palette. */
        abstract float[][] palette();

        /** How many slow drift terms to layer - more means softer, less means a clearer banding. */
        int drifts() { return 3; }

        @Override
        public void render(float t, float[] rgb) {
            float[][] pal = palette();
            float phase = (float) (TAU * t);
            for (int y = 0; y < H; y++) {
                float v = y / (float) H;
                for (int x = 0; x < W; x++) {
                    float u = x / (float) W;
                    // warp the lookup coordinate with a couple of slow sine fields, so the colour bands
                    // curve and swirl instead of reading as a linear ramp
                    float wx = u, wy = v;
                    for (int d = 0; d < drifts(); d++) {
                        float f = 1.1f + d * 0.9f;
                        float amp = 0.16f / (d + 1);
                        wx += amp * (float) Math.sin(wy * f * TAU + phase * (0.6f + d * 0.3f) + d * 1.7f);
                        wy += amp * (float) Math.cos(wx * f * TAU - phase * (0.5f + d * 0.2f) + d * 2.3f);
                    }
                    float g = clamp01((wx * 0.55f + wy * 0.45f));
                    // wrap the gradient so the loop is seamless end to end
                    float w = 0.5f - 0.5f * (float) Math.cos(g * TAU);
                    float r = 0f, gg = 0f, b = 0f;
                    float pos = w * (pal.length - 1);
                    int i = Math.min(pal.length - 2, (int) pos);
                    float f = smooth(pos - i);
                    r = mix(pal[i][0], pal[i + 1][0], f);
                    gg = mix(pal[i][1], pal[i + 1][1], f);
                    b = mix(pal[i][2], pal[i + 1][2], f);
                    // a faint sheen that travels with the flow, giving the surface a lit, silky quality
                    float sheen = (float) Math.pow(0.5f + 0.5f * (float) Math.sin((wx + wy) * 3.0f + phase), 8f) * 22f;
                    put(rgb, x, y, r + sheen, gg + sheen, b + sheen);
                }
            }
        }
    }

    /** Deep blue into violet into magenta - the classic dark desktop gradient. */
    static final class MacFlow extends MacGradient {
        @Override
        float[][] palette() {
            return new float[][]{{18, 22, 60}, {44, 30, 110}, {96, 40, 150}, {170, 52, 130}, {232, 88, 120}};
        }
    }

    /** Warm bloom: sunrise over the horizon, peach into rose into deep indigo. */
    static final class MacBloom extends MacGradient {
        @Override
        float[][] palette() {
            return new float[][]{{255, 214, 170}, {255, 158, 130}, {236, 110, 140}, {150, 70, 160}, {40, 30, 90}};
        }
    }

    /** Cold aurora: teal into green into a violet night, the northern-lights desktop look. */
    static final class MacAurora extends MacGradient {
        @Override
        float[][] palette() {
            return new float[][]{{10, 40, 60}, {16, 120, 130}, {60, 190, 150}, {90, 150, 220}, {70, 60, 150}};
        }
    }

    /** Dusk silk: amber into plum into a deep blue night, soft and low-contrast. */
    static final class MacDusk extends MacGradient {
        @Override
        float[][] palette() {
            return new float[][]{{250, 190, 120}, {220, 120, 110}, {150, 70, 130}, {70, 40, 110}, {20, 20, 60}};
        }
    }

    /* ------------------------------------------------------------------ */
    /* Contact sheet (for looking at the result without the game)           */
    /* ------------------------------------------------------------------ */

    static void sheet(File out, String[] only) throws Exception {
        List<String> names = only.length > 0 ? Arrays.asList(only) : scenes();
        int cols = 4, rows = (names.size() + cols - 1) / cols;
        int cw = 480, ch = 270;
        BufferedImage sheet = new BufferedImage(cols * cw, rows * ch, BufferedImage.TYPE_INT_RGB);
        var g = sheet.createGraphics();
        for (int n = 0; n < names.size(); n++) {
            Scene scene = create(names.get(n));
            for (int k = 0; k < 2; k++) {
                float[] rgb = new float[W * H * 3];
                scene.render(k == 0 ? 0f : 0.5f, rgb);
                BufferedImage frame = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
                for (int y = 0; y < H; y++)
                    for (int x = 0; x < W; x++) {
                        int i = (y * W + x) * 3;
                        frame.setRGB(x, y, (clamp255(rgb[i]) << 16) | (clamp255(rgb[i + 1]) << 8) | clamp255(rgb[i + 2]));
                    }
                int cx = (n % cols) * cw + (k == 0 ? 0 : cw / 2) - (k == 0 ? 0 : 0);
                int cy = (n / cols) * ch;
                g.drawImage(frame, cx, cy, cw / 2, ch, null);
            }
            g.setColor(java.awt.Color.WHITE);
            g.drawString(names.get(n), (n % cols) * cw + 6, (n / cols) * ch + 14);
        }
        g.dispose();
        ImageIO.write(sheet, "png", out);
        System.out.println("wrote " + out);
    }
}
