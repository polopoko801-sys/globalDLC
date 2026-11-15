package thunder.hack.injection;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.util.math.Rect2i;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import thunder.hack.utility.render.BkLiquidGlass;
import thunder.hack.utility.render.Render2DEngine;

import java.awt.Color;

/**
 * The chat's command suggestion list (/tpa, /tpaccept ...) on liquid glass instead of vanilla's black slab: a
 * rounded pane of glass under a light tint, a soft highlight on the selected row, the text left as vanilla draws it.
 */
@Mixin(targets = "net.minecraft.client.gui.screen.ChatInputSuggestor$SuggestionWindow")
public abstract class MixinChatSuggestionWindow {
    @Shadow
    @Final
    private Rect2i area;
    @Shadow
    private int selection;
    @Shadow
    private int inWindowIndex;

    @Inject(method = "render", at = @At("HEAD"))
    private void gombal$glass(DrawContext context, int mouseX, int mouseY, CallbackInfo ci) {
        // vanilla puts the list just above ITS input line; the custom chat's field sits higher, so the list moved
        // over what you type - lift it above that field (the area also drives the clicks, so they still land)
        float top = thunder.hack.features.hud.impl.CustomChat.inputTop();
        if (top > 0 && area.getY() + area.getHeight() > top - 4) area.setY(Math.round(top - 4 - area.getHeight()));
        float x = area.getX() - 2, y = area.getY() - 2, w = area.getWidth() + 4, h = area.getHeight() + 4;
        if (thunder.hack.gui.clickui.ClickGUI.matt()) {
            Render2DEngine.drawRoundSmooth(context, x - 0.5f, y - 0.5f, w + 1, h + 1, 5.5f, new Color(32, 32, 32));
            Render2DEngine.drawRoundSmooth(context, x, y, w, h, 5f, new Color(12, 12, 12, 220));
        } else {
            // pure liquid glass under a light tint (the HUD panel's half-strength dark backing made it look black)
            if (!BkLiquidGlass.glass(context, x, y, w, h, 5f, BkLiquidGlass.DISTORTION, 1f))
                Render2DEngine.drawRoundSmooth(context, x, y, w, h, 5f, new Color(20, 20, 26, 170));
            Render2DEngine.drawRoundSmooth(context, x, y, w, h, 5f, new Color(12, 12, 16, 60));
        }
        int row = selection - inWindowIndex;
        if (row >= 0 && row * 12 < area.getHeight())
            Render2DEngine.drawRoundSmooth(context, area.getX(), area.getY() + row * 12, area.getWidth(), 12, 3.5f,
                    new Color(255, 255, 255, 28));
    }

    /** Vanilla's black background and row fills: the glass above replaces them. */
    @WrapWithCondition(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/DrawContext;fill(IIIII)V"))
    private boolean gombal$noFill(DrawContext context, int x1, int y1, int x2, int y2, int color) {
        return false;
    }
}
