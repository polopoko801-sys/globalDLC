package thunder.hack.gui.clickui;

import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.input.CharInput;
import net.minecraft.client.input.KeyInput;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import org.lwjgl.glfw.GLFW;
import thunder.hack.features.modules.misc.AutoMine;
import thunder.hack.gui.font.BkFonts;
import thunder.hack.gui.font.FontRenderer;
import thunder.hack.setting.Setting;
import thunder.hack.utility.render.Render2DEngine;
import thunder.hack.utility.render.ScreenCapture;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;

import static thunder.hack.features.modules.Module.mc;

/**
 * AutoMine's editor: the two corners of the box as X / Y / Z fields ("Tu" fills a corner with where you stand),
 * the box size, the options, and Start / Stop with the progress while it digs.
 */
public class AutoMineScreen extends Screen {
    private static final float W = 300, H = 334;
    private static final Color TEXT = new Color(238, 239, 245), MUTED = new Color(150, 153, 170);
    private static final Color FIELD = new Color(255, 255, 255, 16), FIELD_HOVER = new Color(255, 255, 255, 28);

    private final Screen parent;
    private final AutoMine mine;

    private final class Field {
        final Setting<Integer> setting;
        String text;
        float x, y, w, h;

        Field(Setting<Integer> s) {
            setting = s;
            text = String.valueOf(s.getValue());
        }

        void commit() {
            try {
                setting.setValue(Integer.parseInt(text.trim()));
            } catch (NumberFormatException e) {
                text = String.valueOf(setting.getValue());
            }
        }
    }

    private final List<Field> fields = new ArrayList<>();
    private Field focused;

    private record Hot(float x, float y, float w, float h, Runnable action) {
        boolean covers(double mx, double my) {
            return mx >= x && mx <= x + w && my >= y && my <= y + h;
        }
    }

    private final List<Hot> hots = new ArrayList<>();

    public AutoMineScreen(Screen parent, AutoMine mine) {
        super(Text.of("AutoMine"));
        this.parent = parent;
        this.mine = mine;
        for (Setting<Integer> s : List.of(mine.x1, mine.y1, mine.z1, mine.x2, mine.y2, mine.z2)) fields.add(new Field(s));
    }

    private void setHere(int corner) {
        if (mc.player == null) return;
        BlockPos p = mc.player.getBlockPos();
        int base = corner * 3;
        fields.get(base).text = String.valueOf(p.getX());
        fields.get(base + 1).text = String.valueOf(p.getY());
        fields.get(base + 2).text = String.valueOf(p.getZ());
        for (int i = base; i < base + 3; i++) fields.get(i).commit();
    }

    /** Fit-to-screen scale and the scroll offset (when even the scaled window is taller than the screen). */
    private float scale = 1f, scroll, scrollTarget;

    private double lx(double mx) {
        return mx / scale;
    }

    private double ly(double my) {
        return my / scale - scroll;
    }

    @Override
    public void render(DrawContext ctx, int mouseXRaw, int mouseYRaw, float delta) {
        ScreenCapture.captureFrame();
        hots.clear();
        scale = Math.max(0.6f, Math.min(1f, Math.min((height - 16f) / H, (width - 16f) / W)));
        float viewH = height / scale;
        scrollTarget = Math.clamp(scrollTarget, Math.min(0f, viewH - H - 16f), 0f);
        scroll += (scrollTarget - scroll) * 0.3f;
        int mouseX = (int) lx(mouseXRaw), mouseY = (int) ly(mouseYRaw);
        var mat = ctx.getMatrices();
        mat.pushMatrix();
        mat.scale(scale, scale);
        mat.translate(0f, scroll);
        try {
            renderBody(ctx, mouseX, mouseY);
        } finally {
            mat.popMatrix();
        }
    }

    private void renderBody(DrawContext ctx, int mouseX, int mouseY) {
        float x = Math.round((width / scale - W) / 2f), y = Math.max(8f, Math.round((height / scale - H) / 2f));
        ClickGUI.glassPanel(ctx, x, y, W, H, 10f, true);
        Color acc = ClickGUI.accent();
        BkFonts.SEMIBOLD.get(10f).drawString(ctx, "AutoMine", x + 14, y + 12, TEXT.getRGB());
        BkFonts.REGULAR.get(6.5f).drawString(ctx, "Wpisz dwa rogi obszaru - wykopie wszystko pomiędzy", x + 14, y + 26, MUTED.getRGB());

        float cy = y + 44;
        for (int corner = 0; corner < 2; corner++) {
            FontRenderer lf = BkFonts.MEDIUM.get(7f);
            lf.drawString(ctx, corner == 0 ? "Róg 1" : "Róg 2", x + 14, cy + 5, TEXT.getRGB());
            float fx = x + 56;
            String[] axes = {"X", "Y", "Z"};
            for (int i = 0; i < 3; i++) {
                Field f = fields.get(corner * 3 + i);
                BkFonts.MEDIUM.get(6f).drawString(ctx, axes[i], fx, cy + 5.5f, MUTED.getRGB());
                f.x = fx + 8;
                f.y = cy;
                f.w = 52;
                f.h = 16;
                boolean focus = focused == f, hov = Render2DEngine.isHovered(mouseX, mouseY, f.x, f.y, f.w, f.h);
                if (focus) Render2DEngine.drawRoundSmooth(ctx, f.x - 0.6f, f.y - 0.6f, f.w + 1.2f, f.h + 1.2f, 4.6f, acc);
                Render2DEngine.drawRoundSmooth(ctx, f.x, f.y, f.w, f.h, 4, hov || focus ? new Color(30, 30, 36, 240) : new Color(20, 20, 26, 225));
                FontRenderer vf = BkFonts.MEDIUM.get(7f);
                float tw = vf.getStringWidth(f.text);
                vf.drawString(ctx, f.text, f.x + (f.w - tw) / 2f, f.y + (f.h - vf.getFontHeight("0")) / 2f, TEXT.getRGB());
                if (focus && (System.currentTimeMillis() / 500) % 2 == 0)
                    Render2DEngine.drawRect(ctx, f.x + (f.w + tw) / 2f + 0.5f, f.y + 3.5f, 0.6f, f.h - 7f, TEXT);
                final Field ff = f;
                hots.add(new Hot(f.x, f.y, f.w, f.h, () -> focus(ff)));
                fx += 64;
            }
            final int c = corner;
            button(ctx, mouseX, mouseY, x + W - 46, cy, 32, 16, "Tu", false, () -> setHere(c));
            cy += 24;
        }

        BlockPos a = mine.min(), b = mine.max();
        String size = (b.getX() - a.getX() + 1) + " x " + (b.getY() - a.getY() + 1) + " x " + (b.getZ() - a.getZ() + 1)
                + "  =  " + mine.volume() + " bloków";
        BkFonts.MEDIUM.get(6.5f).drawString(ctx, "Rozmiar: " + size, x + 14, cy + 2, MUTED.getRGB());
        cy += 16;

        cy = toggle(ctx, mouseX, mouseY, x + 14, cy, "Najlepsze narzędzie z hotbara", mine.autoTool);
        cy = toggle(ctx, mouseX, mouseY, x + 14, cy, "Omijaj lawę", mine.avoidLava);
        cy = toggle(ctx, mouseX, mouseY, x + 14, cy, "Pokaż ramkę obszaru", mine.showBox);
        cy = toggle(ctx, mouseX, mouseY, x + 14, cy, "Podbudowuj się w górę (z dziury)", mine.pillar);
        cy = toggle(ctx, mouseX, mouseY, x + 14, cy, "Auto Repair (butelki expa, Mending, przy " + mine.repairAt.getValue() + ")", mine.autoRepair);
        cy = toggle(ctx, mouseX, mouseY, x + 14, cy, "Auto Eat (je przy głodzie " + mine.eatAt.getValue() + ")", mine.autoEat);
        cy = choiceRow(ctx, mouseX, mouseY, x + 14, cy, "Kolejność", mine.order.getValue() == AutoMine.Order.Nearest ? "Najbliższe" : "Od góry",
                () -> mine.order.setValue(mine.order.getValue() == AutoMine.Order.Nearest ? AutoMine.Order.TopDown : AutoMine.Order.Nearest));
        cy = stepper(ctx, mouseX, mouseY, x + 14, cy, "Stop przy wytrzymałości", mine.minDurability, 5);

        // progress while digging
        cy += 4;
        float pw = W - 28;
        Render2DEngine.drawRoundSmooth(ctx, x + 14, cy, pw, 4, 2, new Color(255, 255, 255, 25));
        if (mine.isEnabled() && mine.total() > 0) {
            float t = Math.clamp((mine.total() - mine.remaining()) / (float) mine.total(), 0f, 1f);
            Render2DEngine.drawRoundSmooth(ctx, x + 14, cy, Math.max(4, pw * t), 4, 2, acc);
        }
        boolean why = !mine.isEnabled() && !mine.lastStop.isEmpty();
        String status = mine.isEnabled() ? "Kopie... zostało " + mine.remaining() + " z " + mine.total()
                : why ? "Zatrzymano: " + mine.lastStop : "Zatrzymany";
        Color statusCol = mine.isEnabled() ? TEXT : why && !mine.lastStop.startsWith("Gotowe") ? new Color(255, 110, 110) : MUTED;
        BkFonts.MEDIUM.get(6.5f).drawString(ctx, status, x + 14, cy + 8, statusCol.getRGB());

        float by = y + H - 30;
        float bw = (W - 28 - 8) / 2f;
        button(ctx, mouseX, mouseY, x + 14, by, bw, 20, mine.isEnabled() ? "Kopie..." : "Start", true, () -> {
            commitAll();
            if (!mine.isEnabled()) mine.enable();
        });
        button(ctx, mouseX, mouseY, x + 14 + bw + 8, by, bw, 20, "Stop", false, () -> {
            if (mine.isEnabled()) mine.disable();
        });
    }

    private float choiceRow(DrawContext ctx, int mx, int my, float x, float y, String label, String value, Runnable flip) {
        float w = W - 28, h = 16;
        Render2DEngine.drawRoundSmooth(ctx, x, y, w, h, 4, Render2DEngine.isHovered(mx, my, x, y, w, h) ? FIELD_HOVER : FIELD);
        FontRenderer f = BkFonts.MEDIUM.get(6.5f);
        f.drawString(ctx, label, x + 6, y + (h - f.getFontHeight(label)) / 2f, TEXT.getRGB());
        float vw = f.getStringWidth(value) + 14;
        Render2DEngine.drawRoundSmooth(ctx, x + w - vw - 3, y + 2, vw, h - 4, 4, Render2DEngine.injectAlpha(ClickGUI.accent(), 90));
        f.drawString(ctx, value, x + w - vw - 3 + 7, y + (h - f.getFontHeight(value)) / 2f, TEXT.getRGB());
        hots.add(new Hot(x, y, w, h, flip));
        return y + h + 3;
    }

    private float stepper(DrawContext ctx, int mx, int my, float x, float y, String label, Setting<Integer> s, int step) {
        float w = W - 28, h = 16;
        Render2DEngine.drawRoundSmooth(ctx, x, y, w, h, 4, FIELD);
        FontRenderer f = BkFonts.MEDIUM.get(6.5f);
        f.drawString(ctx, label, x + 6, y + (h - f.getFontHeight(label)) / 2f, TEXT.getRGB());
        String v = String.valueOf(s.getValue());
        float bx = x + w - 62;
        button(ctx, mx, my, bx, y + 2, 14, h - 4, "-", false, () -> s.setValue(Math.max(s.getMin(), s.getValue() - step)));
        f.drawString(ctx, v, bx + 14 + (30 - f.getStringWidth(v)) / 2f, y + (h - f.getFontHeight(v)) / 2f, TEXT.getRGB());
        button(ctx, mx, my, bx + 44, y + 2, 14, h - 4, "+", false, () -> s.setValue(Math.min(s.getMax(), s.getValue() + step)));
        return y + h + 3;
    }

    private float toggle(DrawContext ctx, int mx, int my, float x, float y, String label, Setting<Boolean> s) {
        float w = W - 28, h = 16;
        boolean on = s.getValue(), hov = Render2DEngine.isHovered(mx, my, x, y, w, h);
        Render2DEngine.drawRoundSmooth(ctx, x, y, w, h, 4, hov ? FIELD_HOVER : FIELD);
        FontRenderer f = BkFonts.MEDIUM.get(6.5f);
        f.drawString(ctx, label, x + 6, y + (h - f.getFontHeight(label)) / 2f, (on ? TEXT : MUTED).getRGB());
        float sw = 20, sh = 10, sx = x + w - sw - 4, sy = y + 3;
        Render2DEngine.drawRoundSmooth(ctx, sx, sy, sw, sh, sh / 2, on ? ClickGUI.accent() : new Color(255, 255, 255, 34));
        Render2DEngine.drawRoundSmooth(ctx, on ? sx + sw - 9 : sx + 1, sy + 1, 8, 8, 4, TEXT);
        hots.add(new Hot(x, y, w, h, () -> s.setValue(!s.getValue())));
        return y + h + 3;
    }

    private void button(DrawContext ctx, int mx, int my, float x, float y, float w, float h, String label, boolean primary, Runnable action) {
        boolean hov = Render2DEngine.isHovered(mx, my, x, y, w, h);
        Color acc = ClickGUI.accent();
        Render2DEngine.drawRoundSmooth(ctx, x, y, w, h, 6, primary ? (hov ? acc.brighter() : acc) : (hov ? FIELD_HOVER : FIELD));
        FontRenderer f = BkFonts.MEDIUM.get(7f);
        f.drawString(ctx, label, x + (w - f.getStringWidth(label)) / 2f, y + (h - f.getFontHeight(label)) / 2f, TEXT.getRGB());
        hots.add(new Hot(x, y, w, h, action));
    }

    private void focus(Field f) {
        if (focused != null && focused != f) focused.commit();
        focused = f;
    }

    private void commitAll() {
        for (Field f : fields) f.commit();
    }

    @Override
    public boolean mouseClicked(Click click, boolean doubled) {
        if (click.button() != 0) return true;
        for (int i = hots.size() - 1; i >= 0; i--) {
            Hot h = hots.get(i);
            if (h.covers(lx(click.x()), ly(click.y()))) {
                thunder.hack.utility.UiSounds.play(thunder.hack.utility.UiSounds.Sound.TAP, 0.5f);
                h.action().run();
                return true;
            }
        }
        if (focused != null) focused.commit();
        focused = null;
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        scrollTarget += (float) vertical * 24f;
        return true;
    }

    @Override
    public boolean keyPressed(KeyInput input) {
        int key = input.key();
        if (key == GLFW.GLFW_KEY_ESCAPE) {
            close();
            return true;
        }
        if (focused == null) return true;
        if (key == GLFW.GLFW_KEY_BACKSPACE && !focused.text.isEmpty()) focused.text = focused.text.substring(0, focused.text.length() - 1);
        else if (key == GLFW.GLFW_KEY_TAB || key == GLFW.GLFW_KEY_ENTER) {
            focused.commit();
            focused = fields.get((fields.indexOf(focused) + 1) % fields.size());
        }
        return true;
    }

    @Override
    public boolean charTyped(CharInput input) {
        if (focused == null) return true;
        for (char ch : Character.toChars(input.codepoint()))
            if ((Character.isDigit(ch) || ch == '-' && focused.text.isEmpty()) && focused.text.length() < 9) focused.text += ch;
        return true;
    }

    @Override
    public void close() {
        commitAll();
        mc.setScreen(parent);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
