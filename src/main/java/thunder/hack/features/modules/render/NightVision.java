package thunder.hack.features.modules.render;

import thunder.hack.features.modules.Module;
import thunder.hack.setting.Setting;

/**
 * See in the dark: drives the lightmap's night-vision factor (the same value the Night Vision potion sets),
 * client-side only - no effect is added to the player, so the server sees nothing.
 */
public class NightVision extends Module {
    public NightVision() {
        super("NightVision", Category.RENDER);
    }

    public final Setting<Float> strength = new Setting<>("Strength", 1f, 0.1f, 1f);
}
