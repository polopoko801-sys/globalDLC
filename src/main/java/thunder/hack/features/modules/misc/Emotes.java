package thunder.hack.features.modules.misc;

import org.lwjgl.glfw.GLFW;
import thunder.hack.features.emotes.EmoteManager;
import thunder.hack.features.modules.Module;
import thunder.hack.gui.clickui.EmoteWheelScreen;
import thunder.hack.setting.Setting;
import thunder.hack.setting.impl.Bind;

/**
 * Emotki jak w Fortnite: przytrzymaj klawisz (domyślnie B), wskaż emotkę na kole myszką i puść - postać tańczy,
 * a kamera przechodzi na widok z przodu. Ruch albo atak przerywa emotkę. Własne emotki i to, co jest na kole,
 * ustawia się w edytorze (przycisk "Otwórz edytor" w ustawieniach modułu).
 *
 * <p>Tylko po stronie klienta: serwer i inni gracze emotki nie widzą.
 */
public class Emotes extends Module {
    public final Setting<Bind> wheelKey = new Setting<>("WheelKey", new Bind(GLFW.GLFW_KEY_B, false, false));
    public final Setting<Boolean> camera = new Setting<>("FrontCamera", true);
    public final Setting<Boolean> stopOnMove = new Setting<>("StopOnMove", true);

    private boolean wasDown;

    public Emotes() {
        super("Emotes", Category.MISC);
        setEnabled(true); // od razu działa; zapisany config i tak ma pierwszeństwo
    }

    @Override
    public void onUpdate() {
        EmoteManager.camera = camera.getValue();
        EmoteManager.stopOnMove = stopOnMove.getValue();
        EmoteManager.tick();

        int key = wheelKey.getValue().getKey();
        boolean down = key > 0 && mc.currentScreen == null
                && net.minecraft.client.util.InputUtil.isKeyPressed(mc.getWindow(), key);
        if (down && !wasDown && mc.player != null) mc.setScreen(new EmoteWheelScreen(key));
        wasDown = down;
    }

    @Override
    public void onDisable() {
        EmoteManager.stop(true);
    }
}
