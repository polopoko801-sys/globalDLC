package thunder.hack.lyrics3d.utility.colors;

import thunder.hack.features.modules.client.HudEditor;

import java.awt.Color;

/**
 * The handful of colours the lyrics engine reads. The original class is the client's whole theme; here the
 * accent has to be our HUD accent, so the text matches the rest of the GUI instead of the original client's blue.
 */
public final class Colors {
    public static final ColorRGBA WHITE = new ColorRGBA(255f, 255f, 255f);
    public static final ColorRGBA BLACK = new ColorRGBA(0f, 0f, 0f);

    public static ColorRGBA getAccentColor() {
        Color accent = HudEditor.getColor(0);
        return new ColorRGBA(accent.getRed(), accent.getGreen(), accent.getBlue(), accent.getAlpha());
    }

    private Colors() {
    }
}
