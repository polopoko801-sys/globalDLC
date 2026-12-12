package thunder.hack.gui.misc;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.input.KeyInput;
import net.minecraft.text.Text;
import org.jetbrains.annotations.NotNull;
import org.lwjgl.glfw.GLFW;
import thunder.hack.core.manager.client.ModuleManager;
import thunder.hack.gui.font.FontRenderers;

import java.awt.Color;

/**
 * Every dynamic island card on one plain backdrop, so the island can be looked at without a world.
 *
 * <p>The stills come from {@link thunder.hack.features.hud.impl.DynamicIsland#renderPreview}: fixed sizes, fixed
 * samples, no springs. This screen only supplies the backdrop and the way back. Open it from the main menu with
 * {@code I}.
 */
public class IslandPreviewScreen extends Screen {
    private final Screen parent;

    public IslandPreviewScreen(Screen parent) {
        super(Text.of("Dynamic Island"));
        this.parent = parent;
    }

    @Override
    public void render(@NotNull DrawContext context, int mouseX, int mouseY, float delta) {
        context.fill(0, 0, this.width, this.height, new Color(8, 9, 12, 238).getRGB());

        FontRenderers.sf_bold.drawString(context, "Dynamic Island", 16, 14, new Color(255, 255, 255).getRGB());
        String hint = "bubble, cards and the open panel - ESC closes";
        FontRenderers.sf_medium_mini.drawString(context, hint, 16f + FontRenderers.sf_bold.getStringWidth("Dynamic Island") + 8f,
                17, new Color(255, 255, 255, 130).getRGB());

        var island = ModuleManager.dynamicIsland;
        if (island != null) {
            float top = 40f;
            float used = island.renderPreview(context, this.width / 2f, top);
            if (top + used > this.height - 8f) {
                FontRenderers.sf_medium_mini.drawString(context, "window too short for the whole preview",
                        16, this.height - 18f, new Color(255, 120, 120).getRGB());
            }
        }
    }

    @Override
    public boolean keyPressed(KeyInput input) {
        if (input.key() == GLFW.GLFW_KEY_ESCAPE) {
            close();
            return true;
        }
        return super.keyPressed(input);
    }

    @Override
    public void close() {
        this.client.setScreen(parent);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
