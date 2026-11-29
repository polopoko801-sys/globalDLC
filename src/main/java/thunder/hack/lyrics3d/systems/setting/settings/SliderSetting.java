package thunder.hack.lyrics3d.systems.setting.settings;

import thunder.hack.lyrics3d.systems.setting.Setting;

import java.util.function.BooleanSupplier;

/** Numeric value with a range, a step and a unit suffix for display. */
public class SliderSetting implements Setting {
    private final String name;
    private final BooleanSupplier visible;
    private float min, max, step = 1f, value;
    private String suffix = "";

    public SliderSetting(Object parent, String name, BooleanSupplier visible) {
        this.name = name;
        this.visible = visible;
    }

    public SliderSetting min(float min) {
        this.min = min;
        return this;
    }

    public SliderSetting max(float max) {
        this.max = max;
        return this;
    }

    public SliderSetting step(float step) {
        this.step = step;
        return this;
    }

    public SliderSetting currentValue(float value) {
        this.value = value;
        return this;
    }

    public SliderSetting suffix(String suffix) {
        this.suffix = suffix;
        return this;
    }

    public float getCurrentValue() {
        return value;
    }

    public void setCurrentValue(float value) {
        this.value = Math.clamp(value, min, max);
    }

    public float getMin() {
        return min;
    }

    public float getMax() {
        return max;
    }

    public float getStep() {
        return step;
    }

    public String getSuffix() {
        return suffix;
    }

    @Override
    public String getName() {
        return name;
    }

    public boolean visible() {
        return visible.getAsBoolean();
    }
}
