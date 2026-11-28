package thunder.hack.gui.misc;

import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;
import thunder.hack.core.manager.client.AppLink;
import thunder.hack.core.manager.client.ClientUid;
import thunder.hack.gui.font.BkFonts;
import thunder.hack.gui.font.FontRenderer;
import thunder.hack.utility.render.Render2DEngine;

import java.awt.Color;

/**
 * The screen a banned UID is kept on (see {@code AppLink.tick}): it cannot be closed, and the only way out is
 * quitting the game. It goes away by itself once the ban is lifted.
 *
 * <p>A dark room with a slow red glow behind a card that rises in: a pulsing "no entry" badge, the title, the UID
 * and the reason in their own rows, and a red "Wyjdź z gry" button.
 */
public class BanScreen extends Screen {
    public BanScreen() {
        super(Text.literal("Ban"));
    }

    private static final Color RED = new Color(239, 68, 68), RED_SOFT = new Color(255, 120, 120);
    private final long opened = System.currentTimeMillis();
    private float btnX, btnY, btnW, btnH;
    private float hoverAnim;

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        float t = Math.min(1f, (System.currentTimeMillis() - opened) / 650f);
        float ease = 1f - (float) Math.pow(1f - t, 3);
        float time = (System.currentTimeMillis() - opened) / 1000f;
        float cx = width / 2f, cy = height / 2f;

        // background: near black, a breathing red glow in the middle, darker edges
        context.fill(0, 0, width, height, 0xFF07070A);
        float breathe = 0.75f + 0.25f * (float) Math.sin(time * 1.6f);
        Render2DEngine.drawBlurredShadow(context, cx - 190, cy - 120, 380, 240, 120,
                new Color(RED.getRed(), RED.getGreen(), RED.getBlue(), Math.round(70 * breathe * ease)));
        Render2DEngine.verticalGradient(context, 0, 0, width, height * 0.35f, new Color(0, 0, 0, 160), new Color(0, 0, 0, 0));
        Render2DEngine.verticalGradient(context, 0, height * 0.65f, width, height, new Color(0, 0, 0, 0), new Color(0, 0, 0, 170));

        // card
        String reason = AppLink.banReason();
        boolean hasReason = reason != null && !reason.isBlank();
        float pw = 300f, ph = hasReason ? 214f : 190f;
        float px = cx - pw / 2f, py = cy - ph / 2f + (1f - ease) * 18f;
        int a = Math.round(255 * ease);
        Render2DEngine.drawBlurredShadow(context, px, py + 6, pw, ph, 24, new Color(0, 0, 0, Math.round(180 * ease)));
        Render2DEngine.drawRound(context, px - 0.8f, py - 0.8f, pw + 1.6f, ph + 1.6f, 14.8f, new Color(255, 90, 90, Math.round(55 * ease)));
        Render2DEngine.drawRound(context, px, py, pw, ph, 14f, new Color(17, 14, 18, Math.round(250 * ease)));
        Render2DEngine.verticalGradient(context, px + 6, py + 1, px + pw - 6, py + 70,
                new Color(RED.getRed(), RED.getGreen(), RED.getBlue(), Math.round(34 * ease)), new Color(RED.getRed(), RED.getGreen(), RED.getBlue(), 0));

        // badge: pulsing halo, red disc, white "no entry" bar
        float bx = cx, by = py + 42f;
        float pulse = (time * 0.8f) % 1f;
        float haloR = 22f + pulse * 14f;
        Render2DEngine.drawRound(context, bx - haloR, by - haloR, haloR * 2, haloR * 2, haloR,
                new Color(RED.getRed(), RED.getGreen(), RED.getBlue(), Math.round(70 * (1f - pulse) * ease)));
        Render2DEngine.drawRound(context, bx - 22, by - 22, 44, 44, 22, new Color(RED.getRed(), RED.getGreen(), RED.getBlue(), Math.round(60 * ease)));
        Render2DEngine.drawRound(context, bx - 17, by - 17, 34, 34, 17, new Color(RED.getRed(), RED.getGreen(), RED.getBlue(), a));
        Render2DEngine.verticalGradient(context, bx - 12, by - 16, bx + 12, by - 2, new Color(255, 255, 255, Math.round(45 * ease)), new Color(255, 255, 255, 0));
        Render2DEngine.drawRound(context, bx - 10, by - 2.5f, 20, 5, 2.5f, new Color(255, 255, 255, a));

        // title + subtitle
        FontRenderer title = BkFonts.SEMIBOLD.get(15f), body = BkFonts.MEDIUM.get(7.5f), small = BkFonts.MEDIUM.get(6.5f),
                label = BkFonts.SEMIBOLD.get(6f), value = BkFonts.SEMIBOLD.get(8f);
        center(context, title, "ZOSTAŁEŚ ZBANOWANY", cx, py + 82f, new Color(255, 255, 255, a));
        center(context, body, "Twoja licencja GlobalDLC została zablokowana.", cx, py + 100f, new Color(200, 195, 200, a));

        // info rows
        float rx = px + 20f, rw = pw - 40f, ry = py + 116f;
        String uid = ClientUid.shortId();
        infoRow(context, rx, ry, rw, "UID", uid == null ? "?" : uid, Color.WHITE, label, value, ease);
        ry += 26f;
        if (hasReason) {
            infoRow(context, rx, ry, rw, "POWÓD", reason, RED_SOFT, label, value, ease);
            ry += 26f;
        }

        // button
        btnW = rw;
        btnH = 22f;
        btnX = rx;
        btnY = ry + 6f;
        boolean hov = mouseX >= btnX && mouseX <= btnX + btnW && mouseY >= btnY && mouseY <= btnY + btnH;
        hoverAnim += ((hov ? 1f : 0f) - hoverAnim) * 0.2f;
        Color bc = Render2DEngine.interpolateColorC(new Color(200, 50, 50), new Color(239, 68, 68), hoverAnim);
        if (hoverAnim > 0.02f)
            Render2DEngine.drawBlurredShadow(context, btnX, btnY + 2, btnW, btnH, 12, new Color(239, 68, 68, Math.round(90 * hoverAnim * ease)));
        Render2DEngine.drawRound(context, btnX, btnY, btnW, btnH, 11f, new Color(bc.getRed(), bc.getGreen(), bc.getBlue(), a));
        Render2DEngine.verticalGradient(context, btnX + 6, btnY + 1, btnX + btnW - 6, btnY + btnH / 2f,
                new Color(255, 255, 255, Math.round(40 * ease)), new Color(255, 255, 255, 0));
        center(context, BkFonts.SEMIBOLD.get(8f), "Wyjdź z gry", cx, btnY + btnH / 2f, new Color(255, 255, 255, a));

        center(context, small, "Jeśli to pomyłka, napisz ticket na Discordzie GlobalDLC.", cx, py + ph - 12f, new Color(140, 135, 142, a));
    }

    private static void infoRow(DrawContext c, float x, float y, float w, String key, String val, Color valColor,
                                FontRenderer label, FontRenderer value, float ease) {
        int a = Math.round(255 * ease);
        Render2DEngine.drawRound(c, x, y, w, 21f, 7f, new Color(255, 255, 255, Math.round(10 * ease)));
        label.drawString(c, key, x + 10f, y + 10.5f - label.getCapCenter(), new Color(150, 145, 152, a).getRGB());
        float maxW = w - 20f - label.getStringWidth(key) - 12f;
        String v = val;
        if (value.getStringWidth(v) > maxW) {
            while (v.length() > 1 && value.getStringWidth(v + "…") > maxW) v = v.substring(0, v.length() - 1);
            v = v + "…";
        }
        value.drawString(c, v, x + w - 10f - value.getStringWidth(v), y + 10.5f - value.getCapCenter(),
                new Color(valColor.getRed(), valColor.getGreen(), valColor.getBlue(), a).getRGB());
    }

    private static void center(DrawContext c, FontRenderer f, String s, float cx, float midY, Color col) {
        f.drawString(c, s, cx - f.getStringWidth(s) / 2f, midY - f.getCapCenter(), col.getRGB());
    }

    @Override
    public boolean mouseClicked(Click click, boolean doubled) {
        double mx = click.x(), my = click.y();
        if (click.button() == 0 && mx >= btnX && mx <= btnX + btnW && my >= btnY && my <= btnY + btnH) {
            client.scheduleStop();
            return true;
        }
        return false;
    }

    @Override
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return false;
    }
}
