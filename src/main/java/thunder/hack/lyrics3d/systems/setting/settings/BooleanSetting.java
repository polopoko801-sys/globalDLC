package thunder.hack.lyrics3d.systems.setting.settings;

import thunder.hack.lyrics3d.systems.setting.Setting;

import java.util.function.BooleanSupplier;

/** On/off value with an optional visibility predicate. */
public class BooleanSetting implements Setting {
    private final String name;
    private final BooleanSupplier visible;
    private boolean enabled;

    public BooleanSetting(Object parent, String name) {
        this(parent, name, () -> true);
    }

    public BooleanSetting(Object parent, String name, BooleanSupplier visible) {
        this.name = name;
        this.visible = visible;
    }

    public BooleanSetting enabled(boolean value) {
        this.enabled = value;
        return this;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public boolean visible() {
        return visible.getAsBoolean();
    }

    @Override
    public String getName() {
        return name;
    }
}
