package thunder.hack.utility.render;

/**
 * BK's colour helpers, ported as-is: the packed-ARGB accessors their renderers use everywhere
 * ({@code red(c)}, {@code alphaf(c)}, {@code getRGBA(c)}). Kept in one class so a ported renderer
 * does not have to be rewritten around a different colour convention.
 */
public final class ColorUtility {
    public static int red(int c) {
        return c >> 16 & 0xFF;
    }

    public static int green(int c) {
        return c >> 8 & 0xFF;
    }

    public static int blue(int c) {
        return c & 0xFF;
    }

    public static int alpha(int c) {
        return c >> 24 & 0xFF;
    }

    public static float redf(int c) {
        return red(c) / 255.0F;
    }

    public static float greenf(int c) {
        return green(c) / 255.0F;
    }

    public static float bluef(int c) {
        return blue(c) / 255.0F;
    }

    public static float alphaf(int c) {
        return alpha(c) / 255.0F;
    }

    public static int[] getRGBA(int c) {
        return new int[]{red(c), green(c), blue(c), alpha(c)};
    }

    public static int[] getRGB(int c) {
        return new int[]{red(c), green(c), blue(c)};
    }

    public static float[] getRGBAf(int c) {
        return new float[]{redf(c), greenf(c), bluef(c), alphaf(c)};
    }

    public static float[] getRGBf(int c) {
        return new float[]{redf(c), greenf(c), bluef(c)};
    }

    private ColorUtility() {
        throw new UnsupportedOperationException("This is a utility class and cannot be instantiated");
    }
}
