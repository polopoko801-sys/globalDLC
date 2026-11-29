package thunder.hack.utility.render;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.Identifier;
import thunder.hack.core.manager.client.ClientUid;

import java.awt.Color;

/** Draws the current licence's avatar in the menu corner. Resolved once and kept. */
public final class UserAvatarCorner {

    private UserAvatarCorner() {}

    /**
     * Draws the avatar disc (or nothing) for the active UID, next to the UID label.
     *
     * @param context draw context
     * @param cx      centre x of the UID text; the avatar is drawn above-left of it
     * @param cy      baseline y of the UID text
     * @param scale   text scale in use
     * @param alpha   overall alpha for the menu
     * @param accent  theme colour used for the rim
     */
    public static void draw(DrawContext context, float cx, float cy, float scale, float alpha, Color accent) {
        Identifier avatar = ClientUid.avatar();
        if (avatar == null || alpha <= 0.01f) return;

        float dia = 18f * scale;
        Color tint = new Color(255, 255, 255, Math.round(255 * alpha));
        AvatarRing.draw(context, avatar, cx, cy, dia, tint);
        AvatarRing.drawRim(context, cx, cy, dia, dia * 0.08f,
                Render2DEngine.injectAlpha(accent, Math.round(255 * alpha)), 0.55f);
    }
}
