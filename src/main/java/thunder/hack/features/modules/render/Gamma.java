package thunder.hack.features.modules.render;

import thunder.hack.features.modules.Module;
import thunder.hack.setting.Setting;

/**
 * Celestial-style Gamma: while it is on, the light map's BrightnessFactor is pushed up, which is the same
 * lever the vanilla brightness slider pulls (in {@code lightmap.fsh} it mixes the lit colour towards its
 * {@code notGamma} form). The option itself is never touched, so options.txt stays as the user left it.
 *
 * <p>0 is the darkest the shader allows, 1 is exactly vanilla's maximum brightness, and anything above that
 * keeps extrapolating past it - which is what makes caves and the nether readable without night vision.
 */
public class Gamma extends Module {
    public Gamma() {
        super("Gamma", Category.RENDER);
    }

    public final Setting<Float> brightness = new Setting<>("Brightness", 2.0f, 0.0f, 5.0f);

    @Override
    public String getDisplayInfo() {
        return String.valueOf(Math.round(brightness.getValue() * 10f) / 10f);
    }
}
