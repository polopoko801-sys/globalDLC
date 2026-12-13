package thunder.hack.features.emotes;

import net.minecraft.client.model.ModelData;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.model.ModelPartBuilder;
import net.minecraft.client.model.ModelTransform;
import net.minecraft.client.model.TexturedModelData;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayers;
import net.minecraft.client.render.command.OrderedRenderCommandQueue;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.client.render.entity.state.PlayerEntityRenderState;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.player.PlayerSkinType;

/**
 * Wystający palec dla emotek z {@link Emote#finger}: model gracza nie ma palców, więc na czas emotki do prawej
 * dłoni dochodzi mały sześcian ze skórą ze skina. Leży z przodu dłoni i celuje w -Z ręki, czyli gdy ręka jest
 * wyciągnięta do przodu - pionowo w górę.
 */
public final class EmoteFinger {
    private EmoteFinger() {
    }

    private static ModelPart wide, slim;

    private static ModelPart build(float centerX) {
        ModelData data = new ModelData();
        // Palec z samego końca pięści (koniec ręki to y=10), sterczy 3.5 px z przodu dłoni (-Z ręki), czyli przy
        // ręce wyciągniętej do kamery - pionowo w górę. Tekstura: spód dłoni ze skina (u=48, v=16), czyli kolor skóry.
        data.getRoot().addChild("finger", ModelPartBuilder.create().uv(48, 16).cuboid(centerX - 0.75f, 8.4f, -5.5f, 1.5f, 1.5f, 3.6f),
                ModelTransform.NONE);
        return TexturedModelData.of(data, 64, 64).createModel();
    }

    /** Rysuje palec, jeśli poza emotki go chce (flaga za wagą w tablicy pozy). */
    public static void render(PlayerEntityModel model, PlayerEntityRenderState state, MatrixStack matrices,
                              OrderedRenderCommandQueue queue, int light) {
        float[] pose = ((IEmoteState) state).gombal$getEmotePose();
        if (pose == null || pose.length <= Emote.VALUES + 1 || pose[Emote.VALUES + 1] < 0.5f) return;
        if (state.skinTextures == null) return;
        boolean isSlim = state.skinTextures.model() == PlayerSkinType.SLIM;
        ModelPart finger;
        if (isSlim) {
            if (slim == null) slim = build(-0.5f);
            finger = slim;
        } else {
            if (wide == null) wide = build(-1f);
            finger = wide;
        }
        matrices.push();
        try {
            model.rightArm.applyTransform(matrices);
            queue.submitModelPart(finger, matrices, RenderLayers.entityCutout(state.skinTextures.body().texturePath()), light,
                    OverlayTexture.DEFAULT_UV, null);
        } finally {
            matrices.pop();
        }
    }
}
