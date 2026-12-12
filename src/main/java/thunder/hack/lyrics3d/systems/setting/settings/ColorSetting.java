package thunder.hack.lyrics3d.systems.setting.settings;

import thunder.hack.lyrics3d.systems.setting.Setting;
import thunder.hack.lyrics3d.utility.colors.ColorRGBA;

import java.util.function.BooleanSupplier;

/** Colour value with an optional visibility predicate. */
public class ColorSetting implements Setting {
    private final String name;
    private final BooleanSupplier visible;
    private ColorRGBA color = ColorRGBA.WHITE;

    public ColorSetting(Object parent, String name, BooleanSupplier visible) {
        this.name = name;
        this.visible = visible;
    }

    public ColorSetting color(ColorRGBA color) {
        this.color = color;
        return this;
    }

    public ColorRGBA getColor() {
        return color;
    }

    public void setColor(ColorRGBA color) {
        this.color = color;
    }

    @Override
    public String getName() {
        return name;
    }

    public boolean visible() {
        return visible.getAsBoolean();
    }
}
