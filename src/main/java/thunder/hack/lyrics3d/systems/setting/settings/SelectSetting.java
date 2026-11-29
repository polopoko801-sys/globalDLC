package thunder.hack.lyrics3d.systems.setting.settings;

import thunder.hack.lyrics3d.systems.setting.Setting;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

/** Multi-choice list; the "mix effects" stacks select several effects at once. */
public class SelectSetting implements Setting {
    private final String name;
    private final BooleanSupplier visible;
    private final List<Value> values = new ArrayList<>();
    private final List<Value> selected = new ArrayList<>();
    private int min;

    public SelectSetting(Object parent, String name, BooleanSupplier visible) {
        this.name = name;
        this.visible = visible;
    }

    public SelectSetting min(int min) {
        this.min = min;
        return this;
    }

    public int min() {
        return min;
    }

    public List<Value> getValues() {
        return values;
    }

    public List<Value> getSelectedValues() {
        return selected;
    }

    public void setSelectedValues(List<Value> next) {
        selected.clear();
        selected.addAll(next);
        for (Value v : values) v.selected = selected.contains(v);
    }

    @Override
    public String getName() {
        return name;
    }

    public boolean visible() {
        return visible.getAsBoolean();
    }

    public static final class Value {
        private final SelectSetting parent;
        private final String name;
        private boolean selected;

        public Value(SelectSetting parent, String name) {
            this.parent = parent;
            this.name = name;
            parent.values.add(this);
        }

        public void select() {
            selected = true;
            if (!parent.selected.contains(this)) parent.selected.add(this);
        }

        public boolean isSelected() {
            return selected;
        }

        public String getName() {
            return name;
        }
    }
}
