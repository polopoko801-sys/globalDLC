package thunder.hack.lyrics3d.systems.setting.settings;

import thunder.hack.lyrics3d.systems.setting.Setting;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

/** One-of-many choice. Values are created by the owner and one of them is selected. */
public class ModeSetting implements Setting {
    private final String name;
    private final BooleanSupplier visible;
    private final List<Value> values = new ArrayList<>();
    private Value value;

    public ModeSetting(Object parent, String name) {
        this(parent, name, () -> true);
    }

    public ModeSetting(Object parent, String name, BooleanSupplier visible) {
        this.name = name;
        this.visible = visible;
    }

    public List<Value> getValues() {
        return values;
    }

    public Value getValue() {
        return value;
    }

    @Override
    public String getName() {
        return name;
    }

    public boolean visible() {
        return visible.getAsBoolean();
    }

    public static final class Value {
        private final ModeSetting parent;
        private final String name;
        private boolean selected;

        public Value(ModeSetting parent, String name) {
            this.parent = parent;
            this.name = name;
            parent.values.add(this);
        }

        public void select() {
            for (Value other : parent.values) other.selected = false;
            selected = true;
            parent.value = this;
        }

        public boolean isSelected() {
            return selected;
        }

        public String getName() {
            return name;
        }
    }
}
