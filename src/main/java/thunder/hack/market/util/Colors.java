package thunder.hack.market.util;

import thunder.hack.features.modules.client.HudEditor;

import java.awt.Color;

/**
 * Kolory używane przez przeniesiony AutoMarket. Akcent jest naszym akcentem HUD (HudEditor), a nie
 * motywem BK, żeby panel rynku wyglądał jak resztа klienta.
 */
public final class Colors {
    public static final ColorRGBA RED = new ColorRGBA(255.0F, 0.0F, 0.0F);
    public static final ColorRGBA GREEN = new ColorRGBA(0.0F, 255.0F, 0.0F);
    public static final ColorRGBA BLUE = new ColorRGBA(0.0F, 0.0F, 255.0F);
    public static final ColorRGBA WHITE = new ColorRGBA(255.0F, 255.0F, 255.0F);
    public static final ColorRGBA BLACK = new ColorRGBA(0.0F, 0.0F, 0.0F);
    public static final ColorRGBA ACCENT = new ColorRGBA(20.0F, 100.0F, 255.0F);

    public static ColorRGBA getBackgroundColor() {
        return new ColorRGBA(20.0F, 21.0F, 27.0F, 235.0F);
    }

    public static ColorRGBA getAdditionalColor() {
        return new ColorRGBA(30.0F, 31.0F, 40.0F, 235.0F);
    }

    public static ColorRGBA getTextColor() {
        return new ColorRGBA(234.0F, 235.0F, 242.0F);
    }

    public static ColorRGBA getOutlineColor() {
        return new ColorRGBA(255.0F, 255.0F, 255.0F, 26.0F);
    }

    public static ColorRGBA getFlatColor() {
        return new ColorRGBA(255.0F, 255.0F, 255.0F, 12.0F);
    }

    public static ColorRGBA getAccent() {
        Color accent = HudEditor.getColor(0);
        return new ColorRGBA(accent.getRed(), accent.getGreen(), accent.getBlue(), accent.getAlpha());
    }

    public static ColorRGBA getAccentColor() {
        return getAccent();
    }

    public static ColorRGBA getIconsColor() {
        return new ColorRGBA(200.0F, 202.0F, 214.0F);
    }

    public static ColorRGBA getEnabledModulesColor() {
        return getAccent();
    }

    public static ColorRGBA getSeparatorColor() {
        return new ColorRGBA(255.0F, 255.0F, 255.0F, 20.0F);
    }

    private Colors() {
        throw new UnsupportedOperationException("This is a utility class and cannot be instantiated");
    }
}
