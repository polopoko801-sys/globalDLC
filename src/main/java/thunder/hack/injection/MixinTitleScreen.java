package thunder.hack.injection;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.screen.ConfirmScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Util;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import thunder.hack.ThunderHack;
import thunder.hack.gui.misc.DialogScreen;
import thunder.hack.gui.mainmenu.MainMenuScreen;
import thunder.hack.utility.render.TextureStorage;
import thunder.hack.core.manager.client.ModuleManager;
import thunder.hack.features.modules.client.ClientSettings;

import java.net.URI;

import static thunder.hack.features.modules.Module.mc;
import static thunder.hack.features.modules.client.ClientSettings.isRu;

@Mixin(TitleScreen.class)
public class MixinTitleScreen extends Screen {
    protected MixinTitleScreen(Text title) {
        super(title);
    }

    @Inject(method = "init", at = @At("RETURN"))
    public void postInitHook(CallbackInfo ci) {
        // Inject mode (layer 1 only): no custom menu and no P bind until the injector wakes layer 2.
        if (!ThunderHack.active) return;

        // Outdated check first (blocks everything else).
        if (ThunderHack.isOutdated && !FabricLoader.getInstance().isDevelopmentEnvironment()) {
            mc.setScreen(new ConfirmScreen(
                    confirm -> {
                        // The client does not open a browser: the player decides what to do with the news that
                        // this build is old, and neither button launches anything.
                        if (!confirm) mc.stop();
                    },
                    Text.of(Formatting.RED + "You are using an outdated version of Gombal Recode"), Text.of("Please update to the latest release"), Text.of("Download"), Text.of("Quit Game")));
            return;
        }

        // First launch: bind Right Shift to the ClickGUI silently - the old "Thank you for downloading" dialog is gone.
        int guiKey = ModuleManager.clickGui.getBind().getKey();
        if (guiKey == -1) ClientSettings.language.setValue(ClientSettings.Language.ENG);
        // the old default P (saved in existing configs) becomes Right Shift as well
        if (guiKey == -1 || guiKey == org.lwjgl.glfw.GLFW.GLFW_KEY_P)
            ModuleManager.clickGui.setBind(org.lwjgl.glfw.GLFW.GLFW_KEY_RIGHT_SHIFT, false, false);

        // Show the custom GOMBAL main menu (unless the user clicked "Back to default menu").
        if (MainMenuScreen.enabled && !(mc.currentScreen instanceof MainMenuScreen))
            mc.setScreen(MainMenuScreen.getInstance());
    }
}
