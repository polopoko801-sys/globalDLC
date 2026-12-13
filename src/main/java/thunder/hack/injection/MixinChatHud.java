package thunder.hack.injection;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.hud.ChatHud;
import net.minecraft.client.gui.hud.ChatHudLine;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.util.math.MathHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import thunder.hack.features.modules.client.HudEditor;
import thunder.hack.utility.render.Render2DEngine;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;

/**
 * BK's chat, drawn instead of vanilla's.
 *
 * <p>The rules are BK's {@code CustomChat}, not an interpretation of them: each message is its own bubble sized to
 * its widest line plus {@code MSG_PADDING_H * 2}, messages sit {@code MSG_GAP} apart at radius {@code MSG_RADIUS},
 * your own lines are accent-coloured and pushed to the right edge, everyone else's stay left in a neutral grey, and
 * the glass over a bubble is a whisper - {@code 36/255} - because the solid bubble carries the contrast.
 *
 * <p>Vanilla's render is cancelled and redrawn from the same {@code visibleMessages} list, so wrapping, the fade
 * and the scroll position stay vanilla; only the surface and the layout are BK's.
 */
@Mixin(ChatHud.class)
public abstract class MixinChatHud {
    @Shadow
    private List<ChatHudLine.Visible> visibleMessages;
    @Shadow
    private int scrolledLines;
    @Shadow
    public abstract int getVisibleLineCount();

    /* BK's CustomChat constants, value for value. */
    @Unique
    private static final float LINE_H = 9f;
    @Unique
    private static final float MSG_PADDING_H = 6f;
    @Unique
    private static final float MSG_PADDING_V = 3f;
    @Unique
    private static final float MSG_GAP = 3f;
    @Unique
    private static final float MSG_RADIUS = 6f;
    @Unique
    private static final float INPUT_HEIGHT = 20f;
    @Unique
    private static final float CHAT_W = 320f;
    @Unique
    private static final int FADE_TICKS = 200;

    @Inject(method = "render(Lnet/minecraft/client/gui/DrawContext;Lnet/minecraft/client/font/TextRenderer;IIIZZ)V",
            at = @At("HEAD"), cancellable = true)
    private void thunderHack$chatBubbles(DrawContext context, TextRenderer font, int ticks, int mouseX, int mouseY,
                                         boolean focused, boolean hidden, CallbackInfo ci) {
        // czat BK (CustomChat) rysuje historię sam - tu nic, żeby dymki nie dublowały się pod nim
        if (thunder.hack.features.hud.impl.CustomChat.active()) return;
        if (hidden || visibleMessages == null || visibleMessages.isEmpty()) return;
        try {
            thunderHack$draw(context, font, focused);
            ci.cancel();
        } catch (Throwable ignored) {
            // A chat that fails to draw must never take the HUD down: vanilla's render stays as the fallback.
        }
    }

    @Unique
    private void thunderHack$draw(DrawContext context, TextRenderer font, boolean focused) {
        var client = net.minecraft.client.MinecraftClient.getInstance();
        if (client.inGameHud == null) return;

        int now = client.inGameHud.getTicks();
        float screenW = context.getScaledWindowWidth();
        float screenH = context.getScaledWindowHeight();
        float panelW = Math.min(CHAT_W, screenW * 0.55f);
        float panelX = 4f;
        // BK hangs the history above the input pill: height - height - INPUT_HEIGHT - 6.
        float bottom = screenH - INPUT_HEIGHT - 6f;

        String own = client.player == null ? null : client.player.getName().getString();

        // Vanilla keeps the newest line at index 0 and marks the bottom line of each message with endOfEntry,
        // so grouping walks the list once and each group is one bubble, also ordered newest line first.
        List<List<ChatHudLine.Visible>> entries = new ArrayList<>();
        List<ChatHudLine.Visible> group = new ArrayList<>();
        for (ChatHudLine.Visible line : visibleMessages) {
            group.add(line);
            if (line.endOfEntry()) {
                entries.add(group);
                group = new ArrayList<>();
            }
        }
        if (!group.isEmpty()) entries.add(group);

        float cursor = bottom;
        int drawn = 0;
        for (List<ChatHudLine.Visible> entry : entries) {
            int alpha = thunderHack$alpha(entry, now, focused);
            if (alpha <= 4) break;

            List<String> lines = new ArrayList<>();
            float maxLineW = 0f;
            for (int i = entry.size() - 1; i >= 0; i--) {
                String text = thunderHack$text(entry.get(i));
                lines.add(text);
                maxLineW = Math.max(maxLineW, font.getWidth(text));
            }

            float bubbleW = maxLineW + MSG_PADDING_H * 2f;
            float msgH = entry.size() * LINE_H + MSG_PADDING_V * 2f;
            float top = cursor - msgH;
            if (top < 4f) break;

            boolean mine = own != null && !lines.isEmpty()
                    && lines.get(lines.size() - 1).startsWith("<" + own + ">");
            float bubbleX = mine ? panelX + panelW - bubbleW - 4f : panelX + 4f;

            // The glass is a whisper over the bubble, like BK's 36/255: the solid fill is what carries contrast.
            Render2DEngine.drawHudGlass(context, bubbleX, top, bubbleW, msgH, MSG_RADIUS, 0.14f);
            Color bubble = mine
                    ? Render2DEngine.injectAlpha(HudEditor.getColor(0), Math.round(200 * alpha / 255f))
                    : new Color(40, 40, 45, Math.round(220 * alpha / 255f));
            Render2DEngine.drawRoundSmooth(context, bubbleX, top, bubbleW, msgH, MSG_RADIUS, bubble);

            int textColour = mine
                    ? (Math.round(230 * alpha / 255f) << 24) | 0xFFFFFF
                    : (Math.round(200 * alpha / 255f) << 24) | 0xFFFFFF;
            for (int i = 0; i < lines.size(); i++) {
                float lineY = top + MSG_PADDING_V + i * LINE_H;
                context.drawText(font, lines.get(i), (int) (bubbleX + MSG_PADDING_H), (int) lineY, textColour, false);
            }

            cursor = top - MSG_GAP;
            if (++drawn >= getVisibleLineCount() + 8) break;
        }

        if (focused) thunderHack$scrollbar(context, panelX, 4f, bottom - 4f);
    }

    /** The line as plain text - the only thing vanilla's visible entry still carries about its sender. */
    @Unique
    private static String thunderHack$text(ChatHudLine.Visible line) {
        StringBuilder sb = new StringBuilder();
        line.content().accept((index, style, codePoint) -> {
            sb.appendCodePoint(codePoint);
            return true;
        });
        return sb.toString();
    }

    /** Vanilla's fade, per message: the age of its bottom line decides how visible the whole bubble is. */
    @Unique
    private int thunderHack$alpha(List<ChatHudLine.Visible> entry, int now, boolean focused) {
        if (focused) return 255;
        int age = now - entry.get(0).addedTime();
        return MathHelper.clamp((int) (255f * (1f - age / (float) FADE_TICKS)), 0, 255);
    }

    /** A slim track on the panel's right edge, only while the chat is open and there is something to scroll. */
    @Unique
    private void thunderHack$scrollbar(DrawContext context, float x, float y, float h) {
        int total = visibleMessages.size();
        int visible = Math.max(1, getVisibleLineCount());
        if (total <= visible) return;

        float trackX = x + Math.min(CHAT_W, context.getScaledWindowWidth() * 0.55f) - 3.5f;
        Render2DEngine.drawRoundSmooth(context, trackX, y + 4f, 2f, h - 8f, 1f, new Color(255, 255, 255, 28));
        float knobH = Math.max(12f, (h - 8f) * (visible / (float) total));
        int max = Math.max(1, total - visible);
        float t = MathHelper.clamp(scrolledLines / (float) max, 0f, 1f);
        float knobY = y + 4f + (h - 8f - knobH) * (1f - t);
        Render2DEngine.drawRoundSmooth(context, trackX - 0.5f, knobY, 3f, knobH, 1.5f,
                Render2DEngine.injectAlpha(HudEditor.getColor(0), 220));
    }
}
