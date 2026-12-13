package thunder.hack.injection;

import net.minecraft.client.model.ModelPart;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.client.render.entity.state.PlayerEntityRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import thunder.hack.features.emotes.Emote;
import thunder.hack.features.emotes.IEmoteState;

/**
 * Emotki: po tym, jak gra ustawi pozę modelu (chód, machanie ręką...), nakładamy na nią pozę emotki - z wagą,
 * żeby wejście i wyjście z emotki było płynne, a nie przeskokiem.
 */
@Mixin(PlayerEntityModel.class)
public abstract class MixinEmoteModel {
    @Inject(method = "setAngles(Lnet/minecraft/client/render/entity/state/PlayerEntityRenderState;)V", at = @At("RETURN"))
    private void gombal$emote(PlayerEntityRenderState state, CallbackInfo ci) {
        float[] pose = ((IEmoteState) state).gombal$getEmotePose();
        if (pose == null) return;
        PlayerEntityModel model = (PlayerEntityModel) (Object) this;
        float w = pose[Emote.VALUES];
        ModelPart[] parts = {model.head, model.body, model.rightArm, model.leftArm, model.rightLeg, model.leftLeg};
        float dy = pose[Emote.Y_OFFSET] * w;
        for (int i = 0; i < parts.length; i++) {
            ModelPart p = parts[i];
            p.pitch = lerp(p.pitch, rad(pose[i * 3]), w);
            p.yaw = lerp(p.yaw, rad(pose[i * 3 + 1]), w);
            p.roll = lerp(p.roll, rad(pose[i * 3 + 2]), w);
            p.originY += dy;
        }
    }

    private static float rad(float deg) {
        return deg * 0.017453292f;
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }
}
