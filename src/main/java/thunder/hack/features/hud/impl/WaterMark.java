package thunder.hack.features.hud.impl;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.Formatting;
import thunder.hack.ThunderHack;
import thunder.hack.core.Managers;
import thunder.hack.core.manager.client.ModuleManager;
import thunder.hack.gui.font.FontRenderers;
import thunder.hack.features.hud.HudElement;
import thunder.hack.features.modules.client.HudEditor;
import thunder.hack.features.modules.client.Media;
import thunder.hack.features.modules.misc.NameProtect;
import thunder.hack.setting.Setting;
import thunder.hack.utility.render.Render2DEngine;
import thunder.hack.utility.render.TextureStorage;

import java.awt.*;
import java.text.SimpleDateFormat;
import java.util.Date;

public class WaterMark extends HudElement {
    public WaterMark() {
        super("WaterMark", 100, 35);
    }

    public static final Setting<Mode> mode = new Setting<>("Mode", Mode.GlassBlur);

    // what the GlassBlur bar shows — each part toggleable
    private final Setting<Boolean> showLogo = new Setting<>("Logo", true, v -> mode.getValue() == Mode.GlassBlur);
    private final Setting<Boolean> showName = new Setting<>("CheatName", true, v -> mode.getValue() == Mode.GlassBlur);
    private final Setting<Boolean> showNick = new Setting<>("Nick", true, v -> mode.getValue() == Mode.GlassBlur);
    private final Setting<Boolean> showUid = new Setting<>("UID", true, v -> mode.getValue() == Mode.GlassBlur);
    private final Setting<Boolean> showPing = new Setting<>("Ping", true, v -> mode.getValue() == Mode.GlassBlur);
    private final Setting<Boolean> showTime = new Setting<>("Time", true, v -> mode.getValue() == Mode.GlassBlur);
    private final Setting<Boolean> showUpdate = new Setting<>("UpdateNotice", true, v -> mode.getValue() == Mode.GlassBlur);

    /** Licence id from the card in the mods folder when there is one, else a stable per-account hash. */
    private static String uidOf(String name) {
        String licence = thunder.hack.core.manager.client.ClientUid.shortId();
        return licence != null ? licence : String.valueOf(Math.abs(name.hashCode()) % 100000);
    }

    private enum Mode {GlassBlur, Classic}

    private static final class Part {
        String key, text;
        boolean on;
        float t;
    }

    private static Part part(String key, String text, boolean on) {
        Part p = new Part();
        p.key = key;
        p.text = text;
        p.on = on;
        return p;
    }

    private final java.util.Map<String, thunder.hack.utility.render.core.Spring> springs = new java.util.HashMap<>();
    private long lastFrame;

    /** 0..1 (overshooting a touch) for one part; the first frame starts settled, so nothing animates on join. */
    private float spring(String key, boolean on, float step) {
        thunder.hack.utility.render.core.Spring s = springs.computeIfAbsent(key,
                k -> new thunder.hack.utility.render.core.Spring(260f, 22f, on ? 1f : 0f));
        return s.update(on ? 1f : 0f, step);
    }


    public void onRender2D(DrawContext context) {
        super.onRender2D(context);
        String username = ((ModuleManager.media.isEnabled() && Media.nickProtect.getValue()) || ModuleManager.nameProtect.isEnabled())
                ? (ModuleManager.nameProtect.isEnabled() ? NameProtect.getCustomName() : "Protected")
                : mc.getSession().getUsername();

        if (mode.getValue() == Mode.GlassBlur) {
            boolean nothing = !showName.getValue() && !showNick.getValue() && !showUid.getValue()
                    && !(showPing.getValue() && mc.world != null) && !showTime.getValue() && !(showUpdate.getValue() && ThunderHack.isOutdated);
            // every part has its own spring: switching one on or off slides it in / out and the bar stretches
            // with a little overshoot, like the Dynamic Island
            Part[] parts = {
                    part("name", "GlobalDLC", showName.getValue() || nothing),
                    part("nick", username, showNick.getValue()),
                    part("uid", "UID: " + uidOf(username), showUid.getValue()),
                    part("ping", (mc.isInSingleplayer() ? 0 : Managers.SERVER.getPing()) + " ms", showPing.getValue() && mc.world != null),
                    part("time", new SimpleDateFormat("h:mm a").format(new Date()), showTime.getValue()),
                    part("update", "UPDATE", showUpdate.getValue() && ThunderHack.isOutdated),
            };
            long now = System.currentTimeMillis();
            float step = lastFrame == 0L ? 16f : Math.min(100f, now - lastFrame);
            lastFrame = now;
            float logoT = spring("logo", showLogo.getValue(), step);

            var font = FontRenderers.sf_bold;
            float sepW = 7f, padX = 8f, boxH = 16f;
            float textW = 0f;
            for (Part p : parts) {
                p.t = spring(p.key, p.on, step);
                textW += (font.getStringWidth(p.text) + sepW) * Math.max(0f, p.t);
            }
            textW = Math.max(0f, textW - sepW);
            float logoW = 16f * Math.max(0f, logoT);
            float boxW = textW + padX * 2f + logoW;

            Render2DEngine.drawRoundedBlur(context, getPosX(), getPosY(), boxW, boxH, 4, HudEditor.blurColor.getValue().getColorObject());

            if (logoT > 0.02f) {
                float ls = 13f * Math.clamp(logoT, 0f, 1.1f);
                thunder.hack.utility.render.GombalLogo.draw(context, getPosX() + 3.5f + (13f - ls) / 2f, getPosY() + 1.5f + (13f - ls) / 2f, ls, 1f);
            }

            float tx = getPosX() + padX + logoW;
            float ty = getPosY() + 4.5f;
            int base = HudEditor.textColor.getValue().getColor();
            for (Part p : parts) {
                float t = Math.max(0f, p.t);
                if (t > 0.02f) {
                    float a = Math.clamp(t, 0f, 1f);
                    int alpha = Math.round(((base >>> 24) & 0xFF) * a * a);
                    // slides in from the left as it opens, and back out as it closes
                    font.drawString(context, p.text, tx - (1f - a) * 6f, ty, (alpha << 24) | (base & 0xFFFFFF));
                }
                tx += (font.getStringWidth(p.text) + sepW) * t;
            }
            setBounds(getPosX(), getPosY(), boxW, boxH);
        } else {
            // Classic: plain bar, gradient brand + server info
            String server = mc.world == null ? ""
                    : (mc.isInSingleplayer() ? "SinglePlayer"
                    : (mc.getNetworkHandler() != null && mc.getNetworkHandler().getServerInfo() != null
                    ? mc.getNetworkHandler().getServerInfo().address : "Server"));
            String info = Formatting.DARK_GRAY + "| " + Formatting.RESET + username
                    + Formatting.DARK_GRAY + " | " + Formatting.RESET + Managers.SERVER.getPing() + " ms"
                    + (server.isEmpty() ? "" : Formatting.DARK_GRAY + " | " + Formatting.RESET + server);
            float width = FontRenderers.sf_bold.getStringWidth("GlobalDLC " + info) + 5;
            Render2DEngine.drawHudBase(context, getPosX(), getPosY(), width, 10, 3);
            FontRenderers.sf_bold.drawGradientString(context, "GlobalDLC ", getPosX() + 2, getPosY() + 2.5f, 10);
            FontRenderers.sf_bold.drawString(context, info, getPosX() + 2 + FontRenderers.sf_bold.getStringWidth("GlobalDLC "), getPosY() + 2.5f, HudEditor.textColor.getValue().getColor());
            setBounds(getPosX(), getPosY(), width, 10);
        }
    }
}
