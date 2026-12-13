package thunder.hack.injection;

import net.minecraft.client.render.entity.state.PlayerEntityRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import thunder.hack.features.emotes.IEmoteState;

@Mixin(PlayerEntityRenderState.class)
public class MixinEmoteRenderState implements IEmoteState {
    @Unique
    private float[] gombal$emotePose;

    @Override
    public float[] gombal$getEmotePose() {
        return gombal$emotePose;
    }

    @Override
    public void gombal$setEmotePose(float[] pose) {
        gombal$emotePose = pose;
    }
}
