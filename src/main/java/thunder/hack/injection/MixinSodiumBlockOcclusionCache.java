package thunder.hack.injection;

import net.minecraft.block.BlockState;
import net.minecraft.block.FireBlock;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.BlockView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import thunder.hack.core.manager.client.ModuleManager;
import thunder.hack.features.modules.render.XRay;

@SuppressWarnings("UnresolvedMixinReference")
@Pseudo
// old Sodium (me.jellysquid) only - Sodium 0.8 has MixinSodiumBlockRenderContext; without it @Pseudo skips this
@Mixin(targets = "me.jellysquid.mods.sodium.client.render.chunk.compile.pipeline.BlockOcclusionCache", remap = false)
public class MixinSodiumBlockOcclusionCache {
    // require = 0: if a Sodium update renames the method, XRay's wallhack just stops - the game still starts
    @Inject(method = "shouldDrawSide", at = @At("RETURN"), cancellable = true, require = 0)
    void shouldDrawSideHook(BlockState state, BlockView view, BlockPos pos, Direction facing, CallbackInfoReturnable<Boolean> cir) {
        if (ModuleManager.xray.isEnabled() && ModuleManager.xray.wallHack.getValue())
            cir.setReturnValue(XRay.isCheckableOre(state.getBlock()));
        if(ModuleManager.autoAnchor.isEnabled() && state.getBlock() instanceof FireBlock)
            cir.setReturnValue(false);
    }
}