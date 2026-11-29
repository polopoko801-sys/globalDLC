package thunder.hack.features.modules.waypoints;

import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.client.input.KeyInput;
import net.minecraft.text.Text;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.glfw.GLFW;
import thunder.hack.gui.font.FontRenderers;
import thunder.hack.utility.render.Render2DEngine;

import java.awt.Color;
import java.util.UUID;

import static thunder.hack.features.modules.Module.mc;

/**
 * BKClient's "add waypoint here" window: a name field and a colour, saved at the spot where you stand.
 * Enter saves, Esc closes.
 */
public final class WaypointScreen extends Screen {
    private static final int[] COLORS = {0xFF8AB4FF, 0xFF6EE7B7, 0xFFFDE68A, 0xFFFCA5A5, 0xFFC4B5FD, 0xFFFFFFFF};
    private static final float W = 200, H = 58;

    private final Waypoints module;
    private final Screen parent;
    private final String scope = Waypoints.scope(), dimension = Waypoints.dimension();
    private final Vec3d position = mc.player.getEntityPos();
    private TextFieldWidget name;
    private int color = COLORS[0];
    private String error = "";
    private boolean saved;
    private float x, y;

    public WaypointScreen(Waypoints module, Screen parent) {
        super(Text.literal("Waypoint"));
        this.module = module;
        this.parent = parent;
    }

    @Override
    protected void init() {
        x = (width - W) / 2f;
        y = (height - H) / 2f;
        String typed = name == null ? "" : name.getText();
        name = new TextFieldWidget(textRenderer, (int) x + 8, (int) y + 8, (int) W - 16, 16, Text.literal("Name"));
        name.setMaxLength(48);
        name.setPlaceholder(Text.literal("Waypoint name..."));
        name.setText(typed);
        addSelectableChild(name);
        setInitialFocus(name);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        Render2DEngine.drawLiquidGlass(context, x, y, W, H, 10, 1f);
        name.render(context, mouseX, mouseY, delta);
        for (int i = 0; i < COLORS.length; i++) {
            float cx = x + 8 + i * 16, cy = y + 32;
            if (COLORS[i] == color)
                Render2DEngine.drawRoundSmooth(context, cx - 1.5f, cy - 1.5f, 15, 15, 7.5f, new Color(255, 255, 255, 200));
            Render2DEngine.drawRoundSmooth(context, cx, cy, 12, 12, 6, new Color(COLORS[i], true));
        }
        String coords = Math.round(position.x) + " " + Math.round(position.y) + " " + Math.round(position.z);
        FontRenderers.sf_medium_mini.drawString(context, coords, x + W - 8 - FontRenderers.sf_medium_mini.getStringWidth(coords), y + 36, new Color(255, 255, 255, 150));
        if (!error.isEmpty())
            FontRenderers.sf_medium_mini.drawString(context, error, x, y + H + 6, new Color(0xFFFCA5A5, true));
    }

    private void save() {
        if (saved) return;
        if (!scope.equals(Waypoints.scope()) || !dimension.equals(Waypoints.dimension())) {
            error = "World changed - reopen Waypoints";
            return;
        }
        try {
            String label = name.getText().strip();
            if (label.isEmpty()) label = "Waypoint";
            WaypointStore.INSTANCE.put(new WaypointStore.Point(UUID.randomUUID().toString(), scope, dimension, label,
                    position.x, position.y, position.z, color, true));
            saved = true;
            module.refresh();
            if (!module.isEnabled()) module.enable();
            mc.setScreen(null);
        } catch (IllegalArgumentException invalid) {
            error = invalid.getMessage();
        } catch (Exception failure) {
            error = "Could not save waypoint";
        }
    }

    @Override
    public boolean mouseClicked(Click click, boolean doubled) {
        for (int i = 0; i < COLORS.length; i++) {
            float cx = x + 8 + i * 16, cy = y + 32;
            if (click.x() >= cx && click.x() <= cx + 12 && click.y() >= cy && click.y() <= cy + 12) {
                color = COLORS[i];
                return true;
            }
        }
        return super.mouseClicked(click, doubled);
    }

    @Override
    public boolean keyPressed(KeyInput input) {
        int key = input.key();
        if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
            save();
            return true;
        }
        return super.keyPressed(input);
    }

    @Override
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
    }

    @Override
    public void close() {
        mc.setScreen(parent);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
