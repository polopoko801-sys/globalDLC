package thunder.hack.injection;

import net.minecraft.client.Mouse;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import thunder.hack.ThunderHack;
import thunder.hack.core.Managers;
import thunder.hack.events.impl.EventMouse;

import static thunder.hack.features.modules.Module.mc;

@Mixin(Mouse.class)
public class MixinMouse {
    // 1.21.11: onMouseButton(long, int button, int action, int mods) -> onMouseButton(long, MouseInput input, int action)
    @Inject(method = "onMouseButton", at = @At("HEAD"))
    public void onMouseButtonHook(long window, net.minecraft.client.input.MouseInput input, int action, CallbackInfo ci) {
        int button = input.button();
        if (window == mc.getWindow().getHandle()) {
            if (action == 0) Managers.MODULE.onMoseKeyReleased(button);
            if (action == 1) Managers.MODULE.onMoseKeyPressed(button);

            ThunderHack.EVENT_BUS.post(new EventMouse(button, action));
            // ChatScreen has no mouseReleased of its own: sliders in the chat HUD-settings panel let go here
            if (action == 0 && mc.currentScreen instanceof net.minecraft.client.gui.screen.ChatScreen)
                thunder.hack.gui.hud.HudEditorGui.getInstance().overlayRelease(
                        mc.mouse.getX() * mc.getWindow().getScaledWidth() / mc.getWindow().getWidth(),
                        mc.mouse.getY() * mc.getWindow().getScaledHeight() / mc.getWindow().getHeight(), button);
        }
    }

    @Inject(method = "onMouseScroll", at = @At("HEAD"))
    private void onMouseScrollHook(long window, double horizontal, double vertical, CallbackInfo ci) {
        if (window == mc.getWindow().getHandle()) {
            ThunderHack.EVENT_BUS.post(new EventMouse((int) vertical, 2));
        }
    }
}