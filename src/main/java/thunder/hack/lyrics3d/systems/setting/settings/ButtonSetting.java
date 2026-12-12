package thunder.hack.lyrics3d.systems.setting.settings;

import thunder.hack.lyrics3d.systems.setting.Setting;

import java.util.function.BooleanSupplier;

/** Action row: the presets and the replay button. */
public class ButtonSetting implements Setting {
    private final String name;
    private final BooleanSupplier visible;
    private Runnable action = () -> {
    };

    public ButtonSetting(Object parent, String name) {
        this(parent, name, () -> true);
    }

    public ButtonSetting(Object parent, String name, BooleanSupplier visible) {
        this.name = name;
        this.visible = visible;
    }

    public ButtonSetting action(Runnable action) {
        this.action = action;
        return this;
    }

    public void run() {
        action.run();
    }

    @Override
    public String getName() {
        return name;
    }

    public boolean visible() {
        return visible.getAsBoolean();
    }
}
