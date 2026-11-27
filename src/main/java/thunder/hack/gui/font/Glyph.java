package thunder.hack.gui.font;

/**
 * One baked glyph. {@code width} / {@code height} are its cell in the atlas (whole pixels); {@code advance} is how
 * far the pen moves after it, fractional - stepping by the rounded-up cell width spread letters unevenly.
 */
record Glyph(int u, int v, int width, int height, char value, GlyphMap owner, float advance) {
}
