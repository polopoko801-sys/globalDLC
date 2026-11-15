package thunder.hack.injection;

import net.minecraft.block.BlockState;
import net.minecraft.block.FireBlock;
import net.minecraft.util.math.Direction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import thunder.hack.core.manager.client.ModuleManager;
import thunder.hack.features.modules.render.XRay;

/**
 * XRay wallhack (and AutoAnchor's hidden fire) with Sodium 0.8, where face culling moved into
 * {@code AbstractBlockRenderContext.shouldDrawSide(Direction)}. Sodium is not on the compile classpath, so the
 * block being drawn is read from its {@code state} field reflectively. @Pseudo + require 0: without Sodium, or
 * after a Sodium update renames this, the hook is simply not there and the game starts as normal.
 */
@SuppressWarnings("UnresolvedMixinReference")
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.model.AbstractBlockRenderContext", remap = false)
public class MixinSodiumBlockRenderContext {
    @Unique
    private static java.lang.reflect.Field gombal$stateField;
    @Unique
    private static boolean gombal$lookedUp;

    @Unique
    private BlockState gombal$state() {
        try {
            if (!gombal$lookedUp) {
                gombal$lookedUp = true;
                Class<?> c = Class.forName("net.caffeinemc.mods.sodium.client.render.model.AbstractBlockRenderContext");
                gombal$stateField = c.getDeclaredField("state");
                gombal$stateField.setAccessible(true);
            }
            return gombal$stateField == null ? null : (BlockState) gombal$stateField.get(this);
        } catch (Throwable t) {
            gombal$stateField = null;
            return null;
        }
    }

    @Inject(method = "shouldDrawSide", at = @At("RETURN"), cancellable = true, require = 0)
    private void gombal$shouldDrawSide(Direction facing, CallbackInfoReturnable<Boolean> cir) {
        boolean xray = ModuleManager.xray.isEnabled() && ModuleManager.xray.wallHack.getValue();
        boolean anchor = ModuleManager.autoAnchor.isEnabled();
        if (!xray && !anchor) return;
        BlockState state = gombal$state();
        if (state == null) return;
        if (xray) cir.setReturnValue(XRay.isCheckableOre(state.getBlock()));
        if (anchor && state.getBlock() instanceof FireBlock) cir.setReturnValue(false);
    }
}
