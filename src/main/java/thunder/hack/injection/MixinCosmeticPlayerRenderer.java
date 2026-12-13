package thunder.hack.injection;

import net.minecraft.client.render.entity.PlayerEntityRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import thunder.hack.features.cosmetics.render.CosmeticFeatureRenderer;
import thunder.hack.injection.accesors.ILivingEntityRendererFeatures;

/** Backpacks and wings ride on the player model as one extra feature (ported from BKClient, MIT). */
@Mixin(PlayerEntityRenderer.class)
public abstract class MixinCosmeticPlayerRenderer {
    /**
     * NameTags on (with HideVanillaNames): no vanilla nick over players - and none of the server's score line
     * under it either. The player renderer has its own renderLabelIfPresent, so the hook on the base
     * EntityRenderer did not cover it.
     */
    @Inject(method = "renderLabelIfPresent(Lnet/minecraft/client/render/entity/state/PlayerEntityRenderState;Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/command/OrderedRenderCommandQueue;Lnet/minecraft/client/render/state/CameraRenderState;)V",
            at = @At("HEAD"), cancellable = true)
    private void hideVanillaPlayerName(net.minecraft.client.render.entity.state.PlayerEntityRenderState state,
                                       net.minecraft.client.util.math.MatrixStack matrices,
                                       net.minecraft.client.render.command.OrderedRenderCommandQueue queue,
                                       net.minecraft.client.render.state.CameraRenderState camera, CallbackInfo ci) {
        if (thunder.hack.core.manager.client.ModuleManager.nameTags.isEnabled()
                && thunder.hack.core.manager.client.ModuleManager.nameTags.hideVanillaNames.getValue())
            ci.cancel();
    }

    /** Emotki: poza liczona teraz (także dla podglądów w GUI, które rysują się później) jedzie razem ze stanem. */
    @Inject(method = "updateRenderState(Lnet/minecraft/entity/PlayerLikeEntity;Lnet/minecraft/client/render/entity/state/PlayerEntityRenderState;F)V", at = @At("TAIL"))
    private void gombal$emotePose(net.minecraft.entity.PlayerLikeEntity entity, net.minecraft.client.render.entity.state.PlayerEntityRenderState state, float tickProgress, CallbackInfo ci) {
        ((thunder.hack.features.emotes.IEmoteState) state).gombal$setEmotePose(thunder.hack.features.emotes.EmoteManager.poseFor(entity));
    }

    @Inject(method = "<init>", at = @At("TAIL"))
    private void gombal$cosmetics(CallbackInfo ci) {
        ((ILivingEntityRendererFeatures) (Object) this).gombal$addFeature(new CosmeticFeatureRenderer((PlayerEntityRenderer<?>) (Object) this));
    }
}
