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
 * BKClient's "add waypoint here" window: nazwa, kordy X/Y/Z (od razu te, w których stoisz - można wpisać własne)
 * i kolor. Enter albo „Zapisz” zapisuje, Esc zamyka.
 */
public final class WaypointScreen extends Screen {
    private static final int[] COLORS = {0xFF8AB4FF, 0xFF6EE7B7, 0xFFFDE68A, 0xFFFCA5A5, 0xFFC4B5FD, 0xFFFFFFFF};
    private static final float W = 220, H = 104;

    private final Waypoints module;
    private final Screen parent;
    private final String scope = Waypoints.scope(), dimension = Waypoints.dimension();
    private final Vec3d position = mc.player.getEntityPos();
    private TextFieldWidget name, fx, fy, fz;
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
        float cw = (W - 16 - 8) / 3f;
        fx = coord((int) (x + 8), String.valueOf(Math.round(position.x)), fx);
        fy = coord((int) (x + 8 + cw + 4), String.valueOf(Math.round(position.y)), fy);
        fz = coord((int) (x + 8 + 2 * (cw + 4)), String.valueOf(Math.round(position.z)), fz);
        setInitialFocus(name);
    }

    private TextFieldWidget coord(int fxX, String def, TextFieldWidget old) {
        int cw = (int) ((W - 16 - 8) / 3f);
        TextFieldWidget w = new TextFieldWidget(textRenderer, fxX, (int) y + 40, cw, 16, Text.literal("coord"));
        w.setMaxLength(12);
        w.setText(old == null ? def : old.getText());
        addSelectableChild(w);
        return w;
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        Render2DEngine.drawLiquidGlass(context, x, y, W, H, 10, 1f);
        name.render(context, mouseX, mouseY, delta);
        float cw = (W - 16 - 8) / 3f;
        String[] axes = {"X", "Y", "Z"};
        for (int i = 0; i < 3; i++)
            FontRenderers.sf_medium_mini.drawString(context, axes[i], x + 8 + i * (cw + 4), y + 31, new Color(255, 255, 255, 140));
        fx.render(context, mouseX, mouseY, delta);
        fy.render(context, mouseX, mouseY, delta);
        fz.render(context, mouseX, mouseY, delta);
        // „Tutaj” wpisuje z powrotem kordy, w których stoisz
        boolean hereHov = mouseX >= x + W - 50 && mouseX <= x + W - 8 && mouseY >= y + 29 && mouseY <= y + 37;
        FontRenderers.sf_medium_mini.drawString(context, "Tutaj", x + W - 8 - FontRenderers.sf_medium_mini.getStringWidth("Tutaj"), y + 31,
                hereHov ? new Color(255, 255, 255, 230) : new Color(160, 180, 255, 200));
        for (int i = 0; i < COLORS.length; i++) {
            float cx = x + 8 + i * 16, cy = y + 66;
            if (COLORS[i] == color)
                Render2DEngine.drawRoundSmooth(context, cx - 1.5f, cy - 1.5f, 15, 15, 7.5f, new Color(255, 255, 255, 200));
            Render2DEngine.drawRoundSmooth(context, cx, cy, 12, 12, 6, new Color(COLORS[i], true));
        }
        // przycisk „Zapisz”
        float bx = x + W - 8 - 52, by = y + 62;
        boolean bh = mouseX >= bx && mouseX <= bx + 52 && mouseY >= by && mouseY <= by + 18;
        Render2DEngine.drawRoundSmooth(context, bx, by, 52, 18, 9, new Color(110, 140, 255, bh ? 255 : 210));
        FontRenderers.sf_medium_mini.drawCenteredString(context, "Zapisz", bx + 26, by + 6, Color.WHITE.getRGB());
        FontRenderers.sf_medium_mini.drawString(context, "Enter - zapisz   Esc - zamknij", x + 8, y + H - 14, new Color(255, 255, 255, 90));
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
            double px, py, pz;
            try {
                px = Double.parseDouble(fx.getText().strip().replace(',', '.'));
                py = Double.parseDouble(fy.getText().strip().replace(',', '.'));
                pz = Double.parseDouble(fz.getText().strip().replace(',', '.'));
            } catch (NumberFormatException bad) {
                error = "Kordy muszą być liczbami";
                return;
            }
            WaypointStore.INSTANCE.put(new WaypointStore.Point(UUID.randomUUID().toString(), scope, dimension, label,
                    px, py, pz, color, true));
            saved = true;
            module.refresh();
            if (!module.isEnabled()) module.enable();
            mc.setScreen(parent);
        } catch (IllegalArgumentException invalid) {
            error = invalid.getMessage();
        } catch (Exception failure) {
            error = "Could not save waypoint";
        }
    }

    @Override
    public boolean mouseClicked(Click click, boolean doubled) {
        if (click.x() >= x + W - 60 && click.x() <= x + W - 8 && click.y() >= y + 62 && click.y() <= y + 80) {
            save();
            return true;
        }
        if (click.x() >= x + W - 50 && click.x() <= x + W - 8 && click.y() >= y + 29 && click.y() <= y + 37) {
            fx.setText(String.valueOf(Math.round(mc.player.getX())));
            fy.setText(String.valueOf(Math.round(mc.player.getY())));
            fz.setText(String.valueOf(Math.round(mc.player.getZ())));
            return true;
        }
        for (int i = 0; i < COLORS.length; i++) {
            float cx = x + 8 + i * 16, cy = y + 66;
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
