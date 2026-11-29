import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;

/**
 * Paints the texture the Ghosts effect draws its trails with: a soft band of light, brightest along its
 * centre line, with a wide falloff either side and nothing at the edges.
 *
 * <p>Why a texture at all: a glowing streak is a gradient, and a gradient painted once at 128x128 and
 * stretched is smoother than any number of quads trying to fake the falloff with vertex colours - the
 * banding and the hard outline of the old sprite chain both came from there being no gradient to sample.
 *
 * <p>Uniform along X, so the caller can stretch it over any length of trail without the pattern repeating.
 */
public final class GhostStreak {
    private static final int W = 128, H = 128;

    public static void main(String[] args) throws Exception {
        BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB);

        for (int y = 0; y < H; y++) {
            // -1 at the top edge, 0 on the centre line, +1 at the bottom
            double v = (y + 0.5) / H * 2.0 - 1.0;
            // a hot narrow core inside a wide soft halo, both Gaussian
            double core = Math.exp(-(v * v) / (2 * 0.085 * 0.085));
            double halo = Math.exp(-(v * v) / (2 * 0.30 * 0.30));
            double a = 0.55 * core + 0.45 * halo;
            // white in the core, the faintest blue at the edges - light, not ink
            double blue = 1.0 - 0.10 * (1.0 - core);
            double red = 1.0 - 0.22 * (1.0 - core);

            int alpha = (int) Math.round(Math.clamp(a, 0, 1) * 255);
            int r = (int) Math.round(Math.clamp(red, 0, 1) * 255);
            int g = (int) Math.round(Math.clamp((red + blue) / 2, 0, 1) * 255);
            int b = (int) Math.round(Math.clamp(blue, 0, 1) * 255);
            for (int x = 0; x < W; x++) img.setRGB(x, y, (alpha << 24) | (r << 16) | (g << 8) | b);
        }

        File out = new File(args.length > 0 ? args[0]
                : "src/main/resources/assets/gombal/textures/particles/ghost_streak.png");
        out.getParentFile().mkdirs();
        ImageIO.write(img, "png", out);
        System.out.println("wrote " + out);
    }
}
