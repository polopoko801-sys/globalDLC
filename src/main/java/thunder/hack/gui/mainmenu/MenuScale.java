package thunder.hack.gui.mainmenu;

import net.minecraft.client.MinecraftClient;

/**
 * The main menu's own UI scale.
 *
 * <p>Vanilla's GUI scale shrinks the coordinate space, and the wallpaper menu grew with it: at scale 4 the
 * circle row, the clock and the Customize pill were twice the size they are designed for, and at scale 1
 * everything was half of it. The menu is a design of its own, so it is always laid out as if the GUI scale were
 * 2; the setting keeps affecting vanilla's screens only.
 *
 * <p>{@link #factor()} maps design units to the GUI units the caller is drawing in, which is what the menu
 * pushes onto its matrix. Mouse and click coordinates arrive in GUI units and are converted with
 * {@link #toDesign(double)}.
 */
public final class MenuScale {
    /** The GUI scale the menu is designed at. */
    public static final float DESIGN_SCALE = 2f;

    /** Matrix factor from design units to GUI units: 1 at GUI scale 2, 0.5 at 4, 2 at 1. */
    public static float factor() {
        int scale = MinecraftClient.getInstance().getWindow().getScaleFactor();
        return scale <= 0 ? 1f : DESIGN_SCALE / scale;
    }

    /** Window width in design units (device pixels / 2). */
    public static float width() {
        return MinecraftClient.getInstance().getWindow().getScaledWidth() / factor();
    }

    /** Window height in design units (device pixels / 2). */
    public static float height() {
        return MinecraftClient.getInstance().getWindow().getScaledHeight() / factor();
    }

    /** A GUI coordinate - mouse or click - in design units. */
    public static double toDesign(double value) {
        return value / factor();
    }

    private MenuScale() {
    }
}
