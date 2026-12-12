package thunder.hack.features.modules.render;

import thunder.hack.core.manager.client.ModuleManager;
import thunder.hack.features.modules.Module;
import thunder.hack.setting.Setting;
import thunder.hack.utility.sounds.ClientSoundInstance;
import thunder.hack.utility.sounds.ClientSounds;

/**
 * BK's sound pack, switched on from one module.
 *
 * <p>The pack is ported whole - 124 files and its own sounds.json in the {@code gombal_sounds} namespace, so
 * every event keeps its original name and file: the click sets, the chat sounds, the kill effects, the hit
 * sounds. This module decides what the client actually plays from it: the module toggle chime, the critical
 * hit, and the chat sounds. With the module off nothing is replaced and the client keeps the sounds it had.
 */
public class BkSounds extends Module {
    public BkSounds() {
        super("BkSounds", Category.MISC);
    }

    private final Setting<Float> volume = new Setting<>("Volume", 1f, 0.1f, 2f);
    private final Setting<Boolean> toggle = new Setting<>("Toggle", true);
    private final Setting<Boolean> critical = new Setting<>("Critical", true);
    private final Setting<Boolean> chat = new Setting<>("Chat", true);

    /** The module, when it is on; null otherwise, which is what callers use to keep their own sound. */
    public static BkSounds active() {
        BkSounds module = ModuleManager.bkSounds;
        return module != null && module.isOn() ? module : null;
    }

    /** The module-toggle chime, where the client would otherwise play its own enable/disable sound. */
    public static boolean playToggle(boolean enabled) {
        BkSounds module = active();
        if (module == null || !module.toggle.getValue()) return false;
        ClientSounds.MODULE.play(module.volume.getValue(), enabled ? 1.1f : 1f);
        return true;
    }

    public static boolean playCritical() {
        BkSounds module = active();
        if (module == null || !module.critical.getValue()) return false;
        ClientSounds.CRITICAL.play(module.volume.getValue());
        return true;
    }

    public static boolean playChat(ClientSoundInstance sound, float gain) {
        BkSounds module = active();
        if (module == null || !module.chat.getValue()) return false;
        sound.play(module.volume.getValue() * gain);
        return true;
    }
}
