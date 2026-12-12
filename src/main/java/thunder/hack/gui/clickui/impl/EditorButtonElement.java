package thunder.hack.gui.clickui.impl;

import net.minecraft.client.gui.DrawContext;
import thunder.hack.gui.clickui.AbstractElement;
import thunder.hack.gui.font.FontRenderers;
import thunder.hack.setting.Setting;
import thunder.hack.utility.render.Render2DEngine;

import java.awt.Color;

/**
 * Wiersz "Otwórz edytor" w ustawieniach modułu - otwiera dedykowany ekran (ESP, Lyrics 3D)
 * tak jak przycisk edytora w BK.
 */
public class EditorButtonElement extends AbstractElement {
    private final Runnable action;
    private final String label;

    public EditorButtonElement(Setting setting, String label, Runnable action) {
        super(setting);
        this.label = label;
        this.action = action;
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);

        // A dark glass button, not a bare blur: the blur alone took the colour of whatever was behind the
        // panel (green over grass), which is why the row looked like a tinted strip with a stray chevron.
        // The base keeps it a button; the glass adds the refraction and the rim on top of it.
        // The radius has to fit the row: a corner radius larger than half the height makes the two end arcs
        // overlap, and the shape's own edges cross over there - which is what left the dark smudges on the
        // left and right caps of the button.
        float h = height - 3f, r = Math.min(8f, h / 2f);
        // Liquid glass, like every other pane: a solid #111217 pill under a glass window read as a grey blob.
        Render2DEngine.drawLiquidGlass(context, x, y, width, h, r, 0.85f);
        Render2DEngine.drawGlassRim(context, x, y, width, h, r, 1f, 0.5f);
        Render2DEngine.drawLiquidGlass(context, x, y, width, h, r, hovered ? 0.75f : 0.4f);
        Render2DEngine.drawGlassRim(context, x, y, width, h, r, 1f, hovered ? 0.8f : 0.45f);
        if (hovered) Render2DEngine.drawRound(context, x, y, width, h, r, new Color(255, 255, 255, 10));

        FontRenderers.sf_medium_mini.drawString(context, label, x + 12f, y + h / 2f - 3f,
                hovered ? Color.WHITE : new Color(236, 236, 240));
        // chevron inside the padding, so it cannot sit on the rounded edge
        FontRenderers.sf_medium_mini.drawString(context, ">", x + width - 13f, y + h / 2f - 3f,
                new Color(155, 120, 255));
    }

    @Override
    public void mouseClicked(int mouseX, int mouseY, int button) {
        if (hovered && button == 0) action.run();
    }
}
