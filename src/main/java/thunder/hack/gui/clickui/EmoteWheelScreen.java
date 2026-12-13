package thunder.hack.gui.clickui;

import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.client.input.KeyInput;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;
import thunder.hack.features.emotes.Emote;
import thunder.hack.features.emotes.EmoteManager;
import thunder.hack.gui.font.BkFonts;
import thunder.hack.gui.font.FontRenderer;
import thunder.hack.utility.render.Render2DEngine;

import java.awt.Color;
import java.util.List;

import static thunder.hack.features.modules.Module.mc;

/**
 * Koło emotek (jak w Fortnite): pierścień z ośmioma polami wokół kursora, w każdym żywy podgląd Twojej postaci
 * robiącej tę emotkę. Kierunek myszy od środka zaznacza pole; puszczenie klawisza (albo klik) odpala emotkę.
 * Środek koła zatrzymuje aktualną emotkę.
 */
public class EmoteWheelScreen extends Screen {
    private static final float OUTER = 122f, INNER = 50f, GAP = 2.2f;
    private static final Color TEXT = new Color(240, 241, 247), MUTED = new Color(160, 163, 180);

    private final int key;
    private final long opened = System.nanoTime();
    private int hovered = -1;
    private boolean centerHovered;
    /** Płynne podświetlenie: kąt środka zaznaczonego pola, gonący za kursorem. */
    private float hlAngle = Float.NaN, hlAlpha;
    private boolean done;

    public EmoteWheelScreen(int key) {
        super(Text.of("Emotki"));
        this.key = key;
    }

    private float openAnim() {
        float t = Math.min(1f, (System.nanoTime() - opened) / 1_000_000_000f / 0.22f);
        return 1f - (float) Math.pow(1f - t, 3);
    }

    @Override
    public void renderBackground(DrawContext ctx, int mouseX, int mouseY, float delta) {
        float a = openAnim();
        Render2DEngine.drawRect(ctx, 0, 0, width, height, new Color(4, 5, 10, (int) (110 * a)));
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        renderBackground(ctx, mouseX, mouseY, delta);
        List<Emote> list = EmoteManager.wheel();
        float a = openAnim();
        float cx = width / 2f, cy = height / 2f;
        float scale = Math.min(1f, Math.min(width, height) / (OUTER * 2f + 40f)) * (0.86f + 0.14f * a);

        // zaznaczenie z kierunku myszy
        float dx = (mouseX - cx) / scale, dy = (mouseY - cy) / scale;
        float dist = (float) Math.sqrt(dx * dx + dy * dy);
        centerHovered = dist < INNER - 6f;
        hovered = -1;
        if (dist > INNER * 0.55f) {
            float ang = (float) Math.toDegrees(Math.atan2(dx, -dy));
            if (ang < 0) ang += 360f;
            hovered = Math.round(ang / 45f) % EmoteManager.WHEEL_SLOTS;
        }

        var m = ctx.getMatrices();
        m.pushMatrix();
        m.translate(cx, cy);
        m.scale(scale, scale);
        try {
            drawWheel(ctx, list, a);
        } finally {
            m.popMatrix();
        }

        // puszczony klawisz = wybór (jak w Fortnite)
        if (!done && key > 0 && !InputUtil.isKeyPressed(mc.getWindow(), key) && System.nanoTime() - opened > 120_000_000L) choose(list);
    }

    private void drawWheel(DrawContext ctx, List<Emote> list, float a) {
        Color acc = ClickGUI.accent();
        float time = (System.nanoTime() - opened) / 1_000_000_000f;

        // tło: okrągła tafla liquid glass (jak panele ClickGUI), bez cienia pod spodem
        if (a > 0.05f) ClickGUI.glassPanel(ctx, -OUTER, -OUTER, OUTER * 2, OUTER * 2, OUTER, false);

        // płynnie dojeżdżające podświetlenie zaznaczonego pola
        if (hovered >= 0) {
            float target = hovered * 45f;
            if (Float.isNaN(hlAngle)) hlAngle = target;
            float diff = ((target - hlAngle + 540f) % 360f) - 180f;
            hlAngle = (hlAngle + diff * 0.35f + 360f) % 360f;
            hlAlpha = Math.min(1f, hlAlpha + 0.2f);
        } else {
            hlAlpha = Math.max(0f, hlAlpha - 0.2f);
        }
        if (hlAlpha > 0.01f && !Float.isNaN(hlAngle)) {
            Color c1 = Render2DEngine.injectAlpha(acc, (int) (190 * hlAlpha * a));
            Color c2 = Render2DEngine.injectAlpha(acc.darker(), (int) (150 * hlAlpha * a));
            Render2DEngine.drawArc(ctx, -OUTER - 3, -OUTER - 3, OUTER * 2 + 6, OUTER * 2 + 6, OUTER + 3, OUTER - INNER + 3,
                    hlAngle - 22.5f + GAP, hlAngle + 22.5f - GAP, c1, c2);
        }

        // przegródki między polami
        for (int i = 0; i < EmoteManager.WHEEL_SLOTS; i++) {
            float ang = i * 45f + 22.5f;
            Render2DEngine.drawArc(ctx, -OUTER, -OUTER, OUTER * 2, OUTER * 2, OUTER, OUTER - INNER, ang - GAP / 2f, ang + GAP / 2f,
                    new Color(255, 255, 255, (int) (26 * a)), new Color(255, 255, 255, (int) (26 * a)));
        }
        // obwódki pierścienia
        Render2DEngine.drawArc(ctx, -OUTER, -OUTER, OUTER * 2, OUTER * 2, OUTER, 1f, 0f, 360f,
                new Color(255, 255, 255, (int) (40 * a)), new Color(255, 255, 255, (int) (40 * a)));
        Render2DEngine.drawArc(ctx, -INNER, -INNER, INNER * 2, INNER * 2, INNER, 1f, 0f, 360f,
                new Color(255, 255, 255, (int) (40 * a)), new Color(255, 255, 255, (int) (40 * a)));

        // pola: żywa postać + nazwa
        float mid = (OUTER + INNER) / 2f;
        for (int i = 0; i < EmoteManager.WHEEL_SLOTS; i++) {
            double rad = Math.toRadians(i * 45f - 90f);
            float px = (float) Math.cos(rad) * mid, py = (float) Math.sin(rad) * mid;
            boolean hov = i == hovered;
            if (i < list.size()) {
                Emote e = list.get(i);
                drawPlayer(ctx, e, time, px, py - 4f, hov ? 21 : 18);
                FontRenderer f = BkFonts.SEMIBOLD.get(hov ? 6.6f : 6f);
                String name = e.name;
                f.drawString(ctx, name, px - f.getStringWidth(name) / 2f, py + 19f,
                        Render2DEngine.injectAlpha(hov ? TEXT : MUTED, (int) (255 * a)).getRGB());
            } else {
                FontRenderer f = BkFonts.MEDIUM.get(9f);
                f.drawString(ctx, "+", px - f.getStringWidth("+") / 2f, py - 6f, Render2DEngine.injectAlpha(MUTED, (int) (120 * a)).getRGB());
            }
        }

        // środek: nazwa zaznaczonej emotki albo podpowiedź
        Render2DEngine.drawRoundSmooth(ctx, -INNER + 4, -INNER + 4, INNER * 2 - 8, INNER * 2 - 8, INNER - 4,
                centerHovered ? new Color(255, 255, 255, (int) (22 * a)) : new Color(0, 0, 0, (int) (60 * a)));
        String title, sub;
        if (hovered >= 0 && hovered < list.size()) {
            title = list.get(hovered).name;
            sub = "puść, aby zatańczyć";
        } else if (hovered >= 0) {
            title = "Puste pole";
            sub = "dodaj w edytorze";
        } else if (EmoteManager.playing() != null) {
            title = "Stop";
            sub = "zakończ emotkę";
        } else {
            title = "Emotki";
            sub = "wskaż myszką";
        }
        FontRenderer tf = BkFonts.SEMIBOLD.get(8.5f), sf = BkFonts.REGULAR.get(5.6f);
        tf.drawString(ctx, title, -tf.getStringWidth(title) / 2f, -7f, Render2DEngine.injectAlpha(TEXT, (int) (255 * a)).getRGB());
        sf.drawString(ctx, sub, -sf.getStringWidth(sub) / 2f, 5f, Render2DEngine.injectAlpha(MUTED, (int) (255 * a)).getRGB());
    }

    /** Mała postać gracza robiąca emotkę, w punkcie (px, py) układu koła. */
    private void drawPlayer(DrawContext ctx, Emote e, float time, float px, float py, int size) {
        if (mc.player == null) return;
        // drawEntity bierze współrzędne ekranu - przeliczamy punkt koła przez bieżącą macierz
        org.joml.Vector2f p = ctx.getMatrices().transformPosition(px, py, new org.joml.Vector2f());
        float s = ctx.getMatrices().m00();
        int half = Math.round(26 * s);
        int x1 = Math.round(p.x) - half, y1 = Math.round(p.y) - half, x2 = Math.round(p.x) + half, y2 = Math.round(p.y) + half;
        var m = ctx.getMatrices();
        m.pushMatrix();
        m.identity();
        try {
            EmoteManager.withGuiPose(e, time, () -> InventoryScreen.drawEntity(ctx, x1, y1, x2, y2, Math.round(size * s), 0.0625f,
                    (x1 + x2) / 2f, (y1 + y2) / 2f, mc.player));
        } finally {
            m.popMatrix();
        }
    }

    private void choose(List<Emote> list) {
        done = true;
        if (hovered >= 0 && hovered < list.size()) EmoteManager.play(list.get(hovered));
        else if (centerHovered || hovered < 0) EmoteManager.stop(false);
        close();
    }

    @Override
    public boolean mouseClicked(Click click, boolean doubled) {
        if (click.button() == 1) {
            close();
            return true;
        }
        if (!done) choose(EmoteManager.wheel());
        return true;
    }

    @Override
    public boolean keyPressed(KeyInput input) {
        if (input.key() == GLFW.GLFW_KEY_ESCAPE) {
            done = true;
            close();
            return true;
        }
        return super.keyPressed(input);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
