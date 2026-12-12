import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;

/**
 * Reproduces MusicVideo.drawCover outside the game, at a real screen size, so the result can be looked at.
 *
 * <p>Two layers, exactly as the menu draws them. The backdrop is the cover reduced to {@code SOFT_SIZE}
 * (the same repeated halving {@link thunder.hack.utility.CoverArt} does) stretched over the square the
 * screen would crop, then dimmed by the same 96/255 wash. The sharp layer is the cover drawn at ONE texel
 * per screen pixel - no scaling at all - centred and cropped by the frame, which is why the arithmetic
 * below copies pixels instead of sampling them.
 */
public final class CoverFrame {
    static final int W = 2560, H = 1440;
    static final int SOFT_SIZE = 32;
    /** The wash drawn between the layers in MusicVideo: Color(6, 6, 10, 96). */
    static final int DIM_ALPHA = 96;

    public static void main(String[] args) throws Exception {
        File srcFile = new File(args[0]);
        String outPrefix = args[1];

        BufferedImage src = ImageIO.read(srcFile);
        if (src == null) throw new IllegalStateException("not an image: " + srcFile);

        float side = Math.max(W, H);
        int sharp = Math.min((int) side, src.getWidth());

        System.out.println(srcFile.getName() + ": " + src.getWidth() + "x" + src.getHeight()
                + " -> backdrop " + (int) side + "px from a " + SOFT_SIZE + "px reduction ("
                + String.format("%.1fx", side / SOFT_SIZE) + "), sharp layer " + sharp + "px ("
                + String.format("%.2fx", sharp / (double) src.getWidth()) + ")");

        BufferedImage frame = compose(src, sharp);
        ImageIO.write(frame, "png", new File(outPrefix + "-frame.png"));
        System.out.println("  " + stats(frame, sharp));

        BufferedImage crop = frame.getSubimage((W - 960) / 2, (H - 540) / 2, 960, 540);
        ImageIO.write(crop, "png", new File(outPrefix + "-crop.png"));

        BufferedImage backdropOnly = compose(src, 0);
        ImageIO.write(backdropOnly, "png", new File(outPrefix + "-backdrop.png"));
    }

    /** The whole frame; a {@code sharp} of 0 draws the backdrop alone. */
    static BufferedImage compose(BufferedImage src, int sharp) {
        BufferedImage out = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();

        BufferedImage soft = reduce(src);
        float side = Math.max(W, H);
        float x0 = (W - side) / 2f, y0 = (H - side) / 2f;
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(soft, (int) x0, (int) y0, (int) side, (int) side, null);

        // The dim wash, over the backdrop only.
        g.setColor(new java.awt.Color(6, 6, 10, DIM_ALPHA));
        g.fillRect(0, 0, W, H);

        if (sharp > 0) {
            // 1:1 - the source pixels go to the screen unchanged, centred, and the frame crops them.
            int x = (W - sharp) / 2, y = (H - sharp) / 2;
            g.drawImage(src, x, y, sharp, sharp, null);
        }

        g.dispose();
        return out;
    }

    /** The same repeated halving CoverArt.soft does, so the backdrop here is the texture the game gets. */
    static BufferedImage reduce(BufferedImage src) {
        BufferedImage small = src;
        while (small.getWidth() / 2 >= SOFT_SIZE) {
            int w = Math.max(SOFT_SIZE, small.getWidth() / 2);
            int h = Math.max(SOFT_SIZE, small.getHeight() / 2);
            BufferedImage next = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = next.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.drawImage(small, 0, 0, w, h, null);
            g.dispose();
            small = next;
        }
        return small;
    }

    /** Mean gradient inside the sharp square: the detail that survived, not a measure of the blur. */
    static String stats(BufferedImage img, int sharp) {
        double gradient = 0;
        long n = 0;
        int size = Math.min(sharp, H);
        int from = (H - size) / 2, to = from + size;
        for (int y = from; y < to; y++) {
            for (int x = (W - size) / 2; x < (W + size) / 2 - 1; x++) {
                int a = img.getRGB(x, y), b = img.getRGB(x + 1, y);
                gradient += Math.abs(((a >> 16) & 0xFF) - ((b >> 16) & 0xFF))
                        + Math.abs(((a >> 8) & 0xFF) - ((b >> 8) & 0xFF))
                        + Math.abs((a & 0xFF) - (b & 0xFF));
                n++;
            }
        }
        return String.format("sharp-square mean gradient %.1f", gradient / n);
    }
}
