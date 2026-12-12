import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;

/**
 * Paints {@code wisp.png}: one soft flame tongue, white with alpha only.
 *
 * <p>Kept as a tiny generator rather than hand-drawn art so the texture can be regenerated or resized
 * later, but the game never draws this shape from code - it samples the PNG like any other sprite.
 */
public final class WispTexture {
    private static final int WIDTH = 128, HEIGHT = 256;

    public static void main(String[] args) throws Exception {
        BufferedImage img = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_ARGB);

        for (int y = 0; y < HEIGHT; y++) {
            double ny = 1.0 - (y + 0.5) / HEIGHT;          // 0 at the bottom, 1 at the top
            for (int x = 0; x < WIDTH; x++) {
                double nx = (x + 0.5) / WIDTH * 2.0 - 1.0; // -1 .. 1

                // A tongue: widest a third of the way up, pinched at the root, tapering to a tip.
                double fv = clamp((ny - 0.04) / 0.92);
                double halfW = 0.44 * Math.pow(Math.sin(Math.PI * Math.min(1, fv * 0.86 + 0.10)), 0.55);
                halfW *= 0.88 + 0.12 * Math.sin(fv * 7.0);
                halfW *= 1.0 - 0.22 * fv;                // the tip licks narrower than the body

                double d = Math.abs(nx) / Math.max(0.0001, halfW);
                double body = Math.pow(clamp(1.0 - d), 1.55);

                // Ends fade out, so a sprite never shows a cut edge.
                double ends = smooth(0.10, 0.34, fv) * smooth(0.06, 0.30, 1.0 - fv);
                double grain = 0.84 + 0.16 * noise(nx * 5.0, ny * 9.0);

                double a = body * ends * grain;
                if (a <= 0.004) continue;

                // A hotter core: bright in the middle, so the tint reads as light rather than paint.
                double core = Math.pow(clamp(1.0 - d * 1.9), 2.0) * ends;
                int rgb = (int) Math.round(232 + 23 * clamp(core));   // white-ish, never pure 255 everywhere
                int alpha = (int) Math.round(228 * clamp(a));
                img.setRGB(x, y, (alpha << 24) | (rgb << 16) | (rgb << 8) | rgb);
            }
        }

        File out = new File(args.length > 0 ? args[0] : "wisp.png");
        if (out.getParentFile() != null) out.getParentFile().mkdirs();
        ImageIO.write(img, "png", out);
        System.out.println("wrote " + out.getAbsolutePath() + " (" + out.length() + " bytes)");
    }

    private static double clamp(double v) {
        return v < 0 ? 0 : Math.min(v, 1);
    }

    private static double smooth(double edge0, double edge1, double x) {
        double t = clamp((x - edge0) / (edge1 - edge0));
        return t * t * (3 - 2 * t);
    }

    /** Smooth value noise, so the flame is irregular without being a checkerboard. */
    private static double noise(double x, double y) {
        int xi = (int) Math.floor(x), yi = (int) Math.floor(y);
        double fx = x - xi, fy = y - yi;
        fx = fx * fx * (3 - 2 * fx);
        fy = fy * fy * (3 - 2 * fy);
        double a = hash(xi, yi), b = hash(xi + 1, yi), c = hash(xi, yi + 1), d = hash(xi + 1, yi + 1);
        return (a + (b - a) * fx) * (1 - fy) + (c + (d - c) * fx) * fy;
    }

    private static double hash(int x, int y) {
        double v = Math.sin(x * 127.1 + y * 311.7) * 43758.5453;
        return v - Math.floor(v);
    }
}
