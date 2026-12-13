package thunder.hack.gui.clickui;

import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.client.input.CharInput;
import net.minecraft.client.input.KeyInput;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;
import thunder.hack.features.emotes.Emote;
import thunder.hack.features.emotes.EmoteManager;
import thunder.hack.gui.font.BkFonts;
import thunder.hack.gui.font.FontRenderer;
import thunder.hack.utility.render.Render2DEngine;
import thunder.hack.utility.render.ScreenCapture;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;

import static thunder.hack.features.modules.Module.mc;

/**
 * Edytor emotek: po lewej lista (gwiazdka = na kole pod B), na środku Twoja postać odtwarzająca emotkę, pod nią
 * oś czasu z klatkami kluczowymi, po prawej suwaki obrotów części ciała dla zaznaczonej klatki. Zmiany widać od
 * razu na podglądzie; zapis przy zamknięciu.
 */
public class EmoteEditorScreen extends Screen {
    private static final float W = 560, H = 340;
    private static final Color TEXT = new Color(238, 239, 245), MUTED = new Color(150, 153, 170);
    private static final Color FIELD = new Color(255, 255, 255, 16), FIELD_HOVER = new Color(255, 255, 255, 28);
    private static final String[] AXES = {"Pochylenie", "Obrót", "Przechył"};

    private final Screen parent;
    private Emote sel;
    private int selFrame = -1;
    private int part = 2;
    private boolean playingPreview = true;
    private float playhead;
    private long lastNanos = System.nanoTime();
    private boolean nameFocus;
    private String notice = "";
    private long noticeAt;

    /** Przeciąganie: suwak (indeks wartości) albo klatka na osi czasu. */
    private int dragValue = -1;
    private boolean dragFrame, dragPlayhead;
    private float sliderX, sliderW;
    private float timelineX, timelineW;

    private record Hot(float x, float y, float w, float h, Runnable action) {
        boolean covers(double mx, double my) {
            return mx >= x && mx <= x + w && my >= y && my <= y + h;
        }
    }

    private final List<Hot> hots = new ArrayList<>();
    private float scale = 1f;

    public EmoteEditorScreen(Screen parent) {
        super(Text.of("Edytor emotek"));
        this.parent = parent;
        List<Emote> all = EmoteManager.all();
        sel = all.isEmpty() ? null : all.get(0);
    }

    private double lx(double mx) {
        return mx / scale;
    }

    private double ly(double my) {
        return my / scale;
    }

    private void notice(String s) {
        notice = s;
        noticeAt = System.currentTimeMillis();
    }

    // ---------------------------------------------------------------- rysowanie

    @Override
    public void render(DrawContext ctx, int mouseXRaw, int mouseYRaw, float delta) {
        ScreenCapture.captureFrame();
        hots.clear();
        long now = System.nanoTime();
        float dt = Math.min(0.1f, (now - lastNanos) / 1_000_000_000f);
        lastNanos = now;
        if (sel != null && playingPreview && dragValue < 0 && !dragFrame && !dragPlayhead) {
            playhead += dt;
            if (sel.loop) playhead %= Math.max(0.05f, sel.length);
            else if (playhead > sel.length + 0.6f) playhead = 0f;
        }

        scale = Math.max(0.55f, Math.min(1f, Math.min((height - 16f) / H, (width - 16f) / W)));
        int mouseX = (int) lx(mouseXRaw), mouseY = (int) ly(mouseYRaw);
        if (dragValue >= 0) applySlider(mouseX);
        if (dragFrame || dragPlayhead) applyTimeline(mouseX);

        var mat = ctx.getMatrices();
        mat.pushMatrix();
        mat.scale(scale, scale);
        try {
            renderBody(ctx, mouseX, mouseY);
        } finally {
            mat.popMatrix();
        }
    }

    private void renderBody(DrawContext ctx, int mx, int my) {
        float x = Math.round((width / scale - W) / 2f), y = Math.round((height / scale - H) / 2f);
        ClickGUI.glassPanel(ctx, x, y, W, H, 12f, true);
        Color acc = ClickGUI.accent();
        BkFonts.SEMIBOLD.get(10f).drawString(ctx, "Edytor emotek", x + 14, y + 12, TEXT.getRGB());
        BkFonts.REGULAR.get(6.5f).drawString(ctx, "Przytrzymaj B w grze, żeby otworzyć koło. Złota kropka = emotka na kole (max 8).",
                x + 14, y + 26, MUTED.getRGB());
        button(ctx, mx, my, x + W - 34, y + 10, 22, 16, "x", false, this::close);

        listColumn(ctx, mx, my, x + 12, y + 42, 136, H - 54);
        if (sel == null) return;
        previewColumn(ctx, mx, my, x + 158, y + 42, 186, H - 54);
        partColumn(ctx, mx, my, x + 354, y + 42, W - 366, H - 54);

        if (!notice.isEmpty() && System.currentTimeMillis() - noticeAt < 2500) {
            FontRenderer f = BkFonts.MEDIUM.get(6.5f);
            float w = f.getStringWidth(notice) + 16;
            Render2DEngine.drawRoundSmooth(ctx, x + (W - w) / 2f, y + H - 22, w, 15, 5, Render2DEngine.injectAlpha(acc, 200));
            f.drawString(ctx, notice, x + (W - w) / 2f + 8, y + H - 18, TEXT.getRGB());
        }
    }

    private void listColumn(DrawContext ctx, int mx, int my, float x, float y, float w, float h) {
        Render2DEngine.drawRoundSmooth(ctx, x, y, w, h, 8, new Color(0, 0, 0, 50));
        List<Emote> all = EmoteManager.all();
        float ry = y + 6;
        float rowsBottom = y + h - 48;
        int onWheel = 0;
        for (Emote e : all) {
            if (ry + 16 > rowsBottom) break;
            boolean on = e == sel, hov = Render2DEngine.isHovered(mx, my, x + 4, ry, w - 8, 16);
            if (e.inWheel) onWheel++;
            Render2DEngine.drawRoundSmooth(ctx, x + 4, ry, w - 8, 16, 5,
                    on ? Render2DEngine.injectAlpha(acc(), 95) : hov ? FIELD_HOVER : FIELD);
            FontRenderer f = BkFonts.MEDIUM.get(6.6f);
            f.drawString(ctx, e.name, x + 10, ry + 5, (on ? TEXT : new Color(210, 212, 222)).getRGB());
            // gwiazdka: na kole czy nie
            float sx = x + w - 20;
            boolean starHov = Render2DEngine.isHovered(mx, my, sx - 2, ry, 16, 16);
            // kropka "na kole": pełna w kolorze złota, pusta jako obwódka
            if (e.inWheel) {
                Render2DEngine.drawRoundSmooth(ctx, sx + 1, ry + 4, 8, 8, 4, new Color(255, 200, 70));
            } else {
                Render2DEngine.drawRoundSmooth(ctx, sx + 1, ry + 4, 8, 8, 4, starHov ? TEXT : MUTED);
                Render2DEngine.drawRoundSmooth(ctx, sx + 2.2f, ry + 5.2f, 5.6f, 5.6f, 2.8f, on ? new Color(60, 70, 110) : new Color(32, 33, 42));
            }
            final Emote fe = e;
            hots.add(new Hot(x + 4, ry, w - 8, 16, () -> select(fe)));
            hots.add(new Hot(sx - 2, ry, 16, 16, () -> toggleWheel(fe)));
            ry += 18;
        }
        BkFonts.REGULAR.get(5.8f).drawString(ctx, "Na kole: " + onWheel + "/" + EmoteManager.WHEEL_SLOTS, x + 8, rowsBottom + 2, MUTED.getRGB());
        float bw = (w - 12) / 2f, by = y + h - 40;
        button(ctx, mx, my, x + 4, by, bw, 16, "Nowa", true, this::newEmote);
        button(ctx, mx, my, x + 8 + bw, by, bw, 16, "Kopia", false, () -> {
            if (sel == null) return;
            Emote c = sel.copy(sel.name + " 2");
            c.inWheel = false;
            EmoteManager.all().add(c);
            select(c);
        });
        button(ctx, mx, my, x + 4, by + 19, bw, 16, "Usuń", false, this::deleteEmote);
        button(ctx, mx, my, x + 8 + bw, by + 19, bw, 16, "Domyślne", false, () -> {
            EmoteManager.resetDefaults();
            select(EmoteManager.all().get(0));
            notice("Przywrócono domyślne emotki");
        });
    }

    private void previewColumn(DrawContext ctx, int mx, int my, float x, float y, float w, float h) {
        // nazwa
        boolean nh = Render2DEngine.isHovered(mx, my, x, y, w, 18);
        if (nameFocus) Render2DEngine.drawRoundSmooth(ctx, x - 0.6f, y - 0.6f, w + 1.2f, 19.2f, 5.6f, acc());
        Render2DEngine.drawRoundSmooth(ctx, x, y, w, 18, 5, nameFocus || nh ? new Color(30, 30, 36, 240) : new Color(20, 20, 26, 225));
        FontRenderer nf = BkFonts.SEMIBOLD.get(7.5f);
        nf.drawString(ctx, sel.name, x + 7, y + 5.5f, TEXT.getRGB());
        if (nameFocus && (System.currentTimeMillis() / 500) % 2 == 0)
            Render2DEngine.drawRect(ctx, x + 8 + nf.getStringWidth(sel.name), y + 4, 0.7f, 10, TEXT);
        hots.add(new Hot(x, y, w, 18, () -> nameFocus = true));

        // postać
        float py = y + 24, ph = h - 24 - 64;
        Render2DEngine.drawRoundSmooth(ctx, x, py, w, ph, 8, new Color(0, 0, 0, 55));
        Render2DEngine.drawRoundSmooth(ctx, x + w / 2f - 40, py + ph - 14, 80, 8, 4, new Color(0, 0, 0, 70));
        if (mc.player != null) {
            org.joml.Vector2f a = ctx.getMatrices().transformPosition(x, py, new org.joml.Vector2f());
            org.joml.Vector2f b = ctx.getMatrices().transformPosition(x + w, py + ph, new org.joml.Vector2f());
            float s = ctx.getMatrices().m00();
            var m = ctx.getMatrices();
            m.pushMatrix();
            m.identity();
            try {
                int x1 = Math.round(a.x), y1 = Math.round(a.y), x2 = Math.round(b.x), y2 = Math.round(b.y);
                EmoteManager.withGuiPose(sel, playhead, () -> InventoryScreen.drawEntity(ctx, x1, y1, x2, y2,
                        Math.round(52 * s), 0.0625f, (x1 + x2) / 2f, y1 + (y2 - y1) * 0.25f, mc.player));
            } finally {
                m.popMatrix();
            }
        }

        // sterowanie: odtwarzanie, długość, pętla
        float cy = py + ph + 6;
        button(ctx, mx, my, x, cy, 44, 16, playingPreview ? "Pauza" : "Graj", true, () -> playingPreview = !playingPreview);
        stepper(ctx, mx, my, x + 48, cy, 82, String.format("%.1fs", sel.length), () -> setLength(sel.length - 0.1f), () -> setLength(sel.length + 0.1f));
        toggleChip(ctx, mx, my, x + 134, cy, w - 134, "Pętla", sel.loop, () -> sel.loop = !sel.loop);

        // oś czasu
        timeline(ctx, mx, my, x, cy + 22, w);
    }

    private void timeline(DrawContext ctx, int mx, int my, float x, float y, float w) {
        float len = Math.max(0.05f, sel.length);
        timelineX = x + 6;
        timelineW = w - 12;
        Render2DEngine.drawRoundSmooth(ctx, x, y, w, 18, 5, FIELD);
        Render2DEngine.drawRoundSmooth(ctx, timelineX, y + 8, timelineW, 2, 1, new Color(255, 255, 255, 40));
        hots.add(new Hot(x, y, w, 18, () -> {
            dragPlayhead = true;
            playingPreview = false;
            selFrame = -1;
        }));
        // klatki
        for (int i = 0; i < sel.frames.size(); i++) {
            Emote.Keyframe k = sel.frames.get(i);
            float kx = timelineX + timelineW * Math.clamp(k.t / len, 0f, 1f);
            boolean on = i == selFrame, hov = Render2DEngine.isHovered(mx, my, kx - 4, y + 3, 8, 12);
            Color c = on ? acc() : hov ? TEXT : new Color(200, 202, 215);
            Render2DEngine.drawRoundSmooth(ctx, kx - (on ? 3.5f : 3f), y + 9 - (on ? 3.5f : 3f), on ? 7 : 6, on ? 7 : 6, 1.5f, c);
            final int fi = i;
            hots.add(new Hot(kx - 4, y + 2, 8, 14, () -> {
                selectFrame(fi);
                dragFrame = true;
            }));
        }
        // głowica
        float hx = timelineX + timelineW * Math.clamp(playhead / len, 0f, 1f);
        Render2DEngine.drawRoundSmooth(ctx, hx - 0.75f, y + 2, 1.5f, 14, 0.75f, new Color(255, 255, 255, 220));

        float by = y + 22;
        float bw = (w - 8) / 3f;
        button(ctx, mx, my, x, by, bw, 15, "+ Klatka", true, this::addFrame);
        button(ctx, mx, my, x + bw + 4, by, bw, 15, "Usuń klatkę", false, this::deleteFrame);
        button(ctx, mx, my, x + (bw + 4) * 2, by, bw, 15, "Zagraj w grze", false, () -> {
            EmoteManager.save();
            mc.setScreen(null);
            EmoteManager.play(sel);
        });
    }

    private void partColumn(DrawContext ctx, int mx, int my, float x, float y, float w, float h) {
        Render2DEngine.drawRoundSmooth(ctx, x, y, w, h, 8, new Color(0, 0, 0, 50));
        FontRenderer hf = BkFonts.SEMIBOLD.get(7f);
        hf.drawString(ctx, "Część ciała", x + 8, y + 8, TEXT.getRGB());
        float cx = x + 6, cy = y + 20;
        float cw = (w - 16) / 2f;
        for (int i = 0; i < Emote.PARTS; i++) {
            float bx = cx + (i % 2) * (cw + 4), by = cy + (i / 2) * 19f;
            boolean on = i == part, hov = Render2DEngine.isHovered(mx, my, bx, by, cw, 16);
            Render2DEngine.drawRoundSmooth(ctx, bx, by, cw, 16, 5, on ? Render2DEngine.injectAlpha(acc(), 110) : hov ? FIELD_HOVER : FIELD);
            FontRenderer f = BkFonts.MEDIUM.get(6.4f);
            String n = Emote.PART_NAMES[i];
            f.drawString(ctx, n, bx + (cw - f.getStringWidth(n)) / 2f, by + 5, (on ? TEXT : new Color(205, 207, 220)).getRGB());
            final int pi = i;
            hots.add(new Hot(bx, by, cw, 16, () -> part = pi));
        }

        float sy = cy + 64;
        Emote.Keyframe k = selFrame >= 0 && selFrame < sel.frames.size() ? sel.frames.get(selFrame) : null;
        if (k == null) {
            FontRenderer f = BkFonts.REGULAR.get(6.2f);
            f.drawString(ctx, "Kliknij klatkę na osi czasu", x + 8, sy + 4, MUTED.getRGB());
            f.drawString(ctx, "albo dodaj nową (+ Klatka),", x + 8, sy + 14, MUTED.getRGB());
            f.drawString(ctx, "żeby ustawić pozę.", x + 8, sy + 24, MUTED.getRGB());
            return;
        }
        BkFonts.MEDIUM.get(6.2f).drawString(ctx, String.format("Klatka %d z %d  ·  %.2fs", selFrame + 1, sel.frames.size(), k.t),
                x + 8, sy, MUTED.getRGB());
        sy += 12;
        sliderX = x + 8;
        sliderW = w - 16;
        for (int a = 0; a < 3; a++) sy = slider(ctx, mx, my, x + 8, sy, w - 16, AXES[a], part * 3 + a, k.v[part * 3 + a], -180f, 180f, "°");
        sy = slider(ctx, mx, my, x + 8, sy + 4, w - 16, "Przysiad", Emote.Y_OFFSET, k.v[Emote.Y_OFFSET], -4f, 8f, "");
        float bw = (w - 20) / 2f;
        button(ctx, mx, my, x + 8, sy + 4, bw, 15, "Zeruj część", false, () -> {
            for (int a = 0; a < 3; a++) k.v[part * 3 + a] = 0f;
        });
        button(ctx, mx, my, x + 12 + bw, sy + 4, bw, 15, "Lustro", false, () -> mirror(k));
    }

    private float slider(DrawContext ctx, int mx, int my, float x, float y, float w, String label, int index, float value,
                         float min, float max, String unit) {
        FontRenderer f = BkFonts.MEDIUM.get(6.2f);
        f.drawString(ctx, label, x, y, new Color(210, 212, 222).getRGB());
        String v = unit.isEmpty() ? String.format("%.1f", value) : Math.round(value) + unit;
        f.drawString(ctx, v, x + w - f.getStringWidth(v), y, TEXT.getRGB());
        float ty = y + 10;
        float t = Math.clamp((value - min) / (max - min), 0f, 1f);
        Render2DEngine.drawRoundSmooth(ctx, x, ty, w, 4, 2, new Color(255, 255, 255, 30));
        float zero = Math.clamp((0f - min) / (max - min), 0f, 1f);
        float from = Math.min(zero, t), to = Math.max(zero, t);
        Render2DEngine.drawRoundSmooth(ctx, x + w * from, ty, Math.max(2f, w * (to - from)), 4, 2, acc());
        boolean hov = Render2DEngine.isHovered(mx, my, x - 2, ty - 4, w + 4, 12);
        float r = hov || dragValue == index ? 4.5f : 3.8f;
        Render2DEngine.drawRoundSmooth(ctx, x + w * t - r, ty + 2 - r, r * 2, r * 2, r, TEXT);
        hots.add(new Hot(x - 2, ty - 4, w + 4, 12, () -> {
            dragValue = index;
            sliderX = x;
            sliderW = w;
        }));
        return ty + 12;
    }

    private void stepper(DrawContext ctx, int mx, int my, float x, float y, float w, String value, Runnable minus, Runnable plus) {
        Render2DEngine.drawRoundSmooth(ctx, x, y, w, 16, 5, FIELD);
        button(ctx, mx, my, x + 2, y + 2, 14, 12, "-", false, minus);
        FontRenderer f = BkFonts.MEDIUM.get(6.6f);
        f.drawString(ctx, value, x + (w - f.getStringWidth(value)) / 2f, y + 5, TEXT.getRGB());
        button(ctx, mx, my, x + w - 16, y + 2, 14, 12, "+", false, plus);
    }

    private void toggleChip(DrawContext ctx, int mx, int my, float x, float y, float w, String label, boolean on, Runnable flip) {
        boolean hov = Render2DEngine.isHovered(mx, my, x, y, w, 16);
        Render2DEngine.drawRoundSmooth(ctx, x, y, w, 16, 5, hov ? FIELD_HOVER : FIELD);
        FontRenderer f = BkFonts.MEDIUM.get(6.5f);
        f.drawString(ctx, label, x + 6, y + 5, (on ? TEXT : MUTED).getRGB());
        float sw = 18, sh = 9, sx = x + w - sw - 4, sy = y + 3.5f;
        Render2DEngine.drawRoundSmooth(ctx, sx, sy, sw, sh, sh / 2, on ? acc() : new Color(255, 255, 255, 34));
        Render2DEngine.drawRoundSmooth(ctx, on ? sx + sw - 8 : sx + 1, sy + 1, 7, 7, 3.5f, TEXT);
        hots.add(new Hot(x, y, w, 16, flip));
    }

    private void button(DrawContext ctx, int mx, int my, float x, float y, float w, float h, String label, boolean primary, Runnable action) {
        boolean hov = Render2DEngine.isHovered(mx, my, x, y, w, h);
        Color acc = acc();
        Render2DEngine.drawRoundSmooth(ctx, x, y, w, h, 5, primary ? (hov ? acc.brighter() : acc) : (hov ? FIELD_HOVER : FIELD));
        FontRenderer f = BkFonts.MEDIUM.get(6.6f);
        f.drawString(ctx, label, x + (w - f.getStringWidth(label)) / 2f, y + (h - f.getFontHeight(label)) / 2f, TEXT.getRGB());
        hots.add(new Hot(x, y, w, h, action));
    }

    private static Color acc() {
        return ClickGUI.accent();
    }

    // ---------------------------------------------------------------- edycja

    private void select(Emote e) {
        sel = e;
        selFrame = -1;
        playhead = 0f;
        playingPreview = true;
        nameFocus = false;
    }

    private void selectFrame(int i) {
        selFrame = i;
        playingPreview = false;
        playhead = sel.frames.get(i).t;
    }

    private void toggleWheel(Emote e) {
        if (!e.inWheel && EmoteManager.wheel().size() >= EmoteManager.WHEEL_SLOTS) {
            notice("Koło ma już 8 emotek - zdejmij którąś gwiazdkę");
            return;
        }
        e.inWheel = !e.inWheel;
    }

    private void newEmote() {
        Emote e = new Emote("Nowa emotka", 1.0f, true);
        e.inWheel = false;
        e.frames.add(new Emote.Keyframe(0f, new float[Emote.VALUES]));
        float[] up = new float[Emote.VALUES];
        up[2 * 3 + 2] = 120f; // prawa ręka w górę na start
        e.frames.add(new Emote.Keyframe(0.5f, up));
        EmoteManager.all().add(e);
        select(e);
        selectFrame(1);
        nameFocus = true;
    }

    private void deleteEmote() {
        List<Emote> all = EmoteManager.all();
        if (sel == null || all.size() <= 1) {
            notice("Musi zostać choć jedna emotka");
            return;
        }
        int i = all.indexOf(sel);
        if (EmoteManager.playing() == sel) EmoteManager.stop(true);
        all.remove(sel);
        select(all.get(Math.max(0, i - 1)));
    }

    private void setLength(float len) {
        float old = sel.length;
        sel.length = Math.clamp(Math.round(len * 10f) / 10f, 0.2f, 10f);
        // klatki przeskalowane razem z długością, żeby animacja nie straciła końcówki
        if (old > 0) for (Emote.Keyframe k : sel.frames) k.t = k.t * sel.length / old;
    }

    private void addFrame() {
        float t = Math.clamp(playhead, 0f, sel.length);
        for (int i = 0; i < sel.frames.size(); i++) {
            if (Math.abs(sel.frames.get(i).t - t) < 0.02f) {
                selectFrame(i);
                return;
            }
        }
        Emote.Keyframe k = new Emote.Keyframe(t, sel.sample(t));
        sel.frames.add(k);
        sel.sort();
        selectFrame(sel.frames.indexOf(k));
    }

    private void deleteFrame() {
        if (selFrame < 0 || selFrame >= sel.frames.size()) return;
        if (sel.frames.size() <= 1) {
            notice("Emotka potrzebuje choć jednej klatki");
            return;
        }
        sel.frames.remove(selFrame);
        selFrame = -1;
    }

    /** Zamienia lewą i prawą stronę pozy (ręce, nogi, obroty w bok). */
    private void mirror(Emote.Keyframe k) {
        float[] v = k.v.clone();
        int[][] pairs = {{2, 3}, {4, 5}};
        for (int[] p : pairs) {
            for (int a = 0; a < 3; a++) {
                float s = a == 0 ? 1f : -1f;
                k.v[p[0] * 3 + a] = v[p[1] * 3 + a] * s;
                k.v[p[1] * 3 + a] = v[p[0] * 3 + a] * s;
            }
        }
        for (int part : new int[]{0, 1}) {
            k.v[part * 3 + 1] = -v[part * 3 + 1];
            k.v[part * 3 + 2] = -v[part * 3 + 2];
        }
    }

    private void applySlider(int mx) {
        if (selFrame < 0 || selFrame >= sel.frames.size()) {
            dragValue = -1;
            return;
        }
        float t = Math.clamp((mx - sliderX) / sliderW, 0f, 1f);
        float min = dragValue == Emote.Y_OFFSET ? -4f : -180f, max = dragValue == Emote.Y_OFFSET ? 8f : 180f;
        float v = min + (max - min) * t;
        sel.frames.get(selFrame).v[dragValue] = dragValue == Emote.Y_OFFSET ? Math.round(v * 10f) / 10f : Math.round(v);
    }

    private void applyTimeline(int mx) {
        float t = Math.clamp((mx - timelineX) / timelineW, 0f, 1f) * sel.length;
        t = Math.round(t * 50f) / 50f;
        if (dragFrame && selFrame >= 0 && selFrame < sel.frames.size()) {
            Emote.Keyframe k = sel.frames.get(selFrame);
            k.t = t;
            sel.sort();
            selFrame = sel.frames.indexOf(k);
        }
        playhead = t;
    }

    // ---------------------------------------------------------------- wejście

    @Override
    public boolean mouseClicked(Click click, boolean doubled) {
        if (click.button() != 0) return true;
        boolean wasName = nameFocus;
        nameFocus = false;
        for (int i = hots.size() - 1; i >= 0; i--) {
            Hot h = hots.get(i);
            if (h.covers(lx(click.x()), ly(click.y()))) {
                thunder.hack.utility.UiSounds.play(thunder.hack.utility.UiSounds.Sound.TAP, 0.5f);
                h.action().run();
                if (dragValue >= 0) applySlider((int) lx(click.x()));
                if (dragPlayhead) applyTimeline((int) lx(click.x()));
                return true;
            }
        }
        if (wasName && sel != null && sel.name.isBlank()) sel.name = "Emotka";
        return true;
    }

    @Override
    public boolean mouseReleased(Click click) {
        dragValue = -1;
        dragFrame = false;
        dragPlayhead = false;
        return true;
    }

    @Override
    public boolean keyPressed(KeyInput input) {
        int key = input.key();
        if (nameFocus && sel != null) {
            if (key == GLFW.GLFW_KEY_BACKSPACE && !sel.name.isEmpty()) sel.name = sel.name.substring(0, sel.name.length() - 1);
            else if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_ESCAPE) {
                nameFocus = false;
                if (sel.name.isBlank()) sel.name = "Emotka";
            }
            return true;
        }
        if (key == GLFW.GLFW_KEY_ESCAPE) {
            close();
            return true;
        }
        if (key == GLFW.GLFW_KEY_SPACE) playingPreview = !playingPreview;
        if (key == GLFW.GLFW_KEY_DELETE) deleteFrame();
        return true;
    }

    @Override
    public boolean charTyped(CharInput input) {
        if (!nameFocus || sel == null) return true;
        for (char ch : Character.toChars(input.codepoint()))
            if (!Character.isISOControl(ch) && sel.name.length() < 20) sel.name += ch;
        return true;
    }

    @Override
    public void close() {
        if (sel != null && sel.name.isBlank()) sel.name = "Emotka";
        EmoteManager.save();
        mc.setScreen(parent);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
