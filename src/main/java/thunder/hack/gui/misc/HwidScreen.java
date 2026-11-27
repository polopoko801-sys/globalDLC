package thunder.hack.gui.misc;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;
import thunder.hack.core.manager.client.ClientUid;
import thunder.hack.gui.font.FontRenderers;
import thunder.hack.utility.render.Render2DEngine;

import java.awt.Color;

/**
 * Shown when this UID is locked to another computer (see {@code AppLink}: the GlobalDLC server remembers the first
 * computer a UID runs on). It cannot be closed; it goes away by itself once the HWID is reset (Discord: /resethwid)
 * - then this computer becomes the UID's one.
 */
public class HwidScreen extends Screen {
    public HwidScreen() {
        super(Text.literal("HWID"));
    }

    @Override
    protected void init() {
        addDrawableChild(ButtonWidget.builder(Text.literal("Wyjdź z gry"), b -> client.scheduleStop())
                .dimensions(width / 2 - 75, height / 2 + 58, 150, 20).build());
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        context.fill(0, 0, width, height, 0xF00B0B10);
        super.render(context, mouseX, mouseY, delta);
        float pw = 340, ph = 128, px = width / 2f - pw / 2, py = height / 2f - 84;
        Render2DEngine.drawRound(context, px, py, pw, ph, 8, new Color(30, 22, 10, 240));
        Render2DEngine.drawRound(context, px, py, pw, 3, 1.5f, new Color(245, 170, 50));
        FontRenderers.sf_bold.drawCenteredString(context, "ZRESETUJ HWID", width / 2f, py + 22, new Color(255, 190, 80).getRGB());
        String uid = ClientUid.shortId();
        FontRenderers.sf_medium.drawCenteredString(context, "UID " + (uid == null ? "?" : uid) + " jest przypisany do innego komputera.",
                width / 2f, py + 48, new Color(225, 218, 205).getRGB());
        FontRenderers.sf_medium.drawCenteredString(context, "Otwórz ticket „Reset HWID” na Discordzie GlobalDLC.",
                width / 2f, py + 64, new Color(255, 215, 150).getRGB());
        FontRenderers.sf_medium_mini.drawCenteredString(context, "Po resecie uruchom grę ponownie - UID przypisze się do tego komputera.",
                width / 2f, py + 86, new Color(165, 158, 148).getRGB());
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return false;
    }
}
