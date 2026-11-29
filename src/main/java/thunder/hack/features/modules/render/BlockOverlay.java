package thunder.hack.features.modules.render;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import thunder.hack.features.modules.Module;
import thunder.hack.features.modules.client.HudEditor;
import thunder.hack.setting.Setting;
import thunder.hack.setting.impl.ColorSetting;
import thunder.hack.utility.render.Render2DEngine;
import thunder.hack.utility.render.Render3DEngine;
import thunder.hack.utility.render.TextureStorage;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;

/**
 * Podświetla blok pod krzyżykiem dymem, który płynie po jego ściankach, i ramką wciśniętą w jego wnętrze.
 *
 * <p>Moduł przepisany od zera, bo poprzednia wersja była zła w dwóch miejscach:
 *
 * <ul>
 *   <li><b>Rozmiar.</b> W 1.21.11 {@code AbstractBlock.getOutlineShape} zwraca {@code VoxelShapes.fullCube()},
 *       czyli kostkę 0..1 w <i>lokalnych</i> współrzędnych bloku - dlatego offset o pozycję jest potrzebny
 *       i został. To, co psuło rozmiar, to rysowanie {@code ThroughWalls} na stałe: wypełniona półprzezroczysta
 *       bryła widoczna przez teren wygląda o pół bloku (albo i więcej) większa niż sam blok. Domyślnie
 *       wyłączone, a wypełnienie trzyma się ścianek.</li>
 *   <li><b>Obrys.</b> Linia rysowana na krawędzi boxa wystaje z niego o połowę swojej grubości, czyli
 *       "wychodziła za blok". Teraz ramka jest cofnięta do środka o dokładnie tyle, ile wynosi połowa
 *       szerokości linii w jednostkach świata.</li>
 * </ul>
 *
 * <p>Napisy "wychodzi za blok" dotyczą obrysu, a "większe o 1.5 bloku" - wypełnienia widzianego przez ścianę.
 * Stąd dwa osobne zabiegi zamiast jednego "magicznego" rozszerzenia.
 */
public class BlockOverlay extends Module {
    public BlockOverlay() {
        super("BlockOverlay", Category.RENDER);
    }

    private final Setting<ColorSetting> color = new Setting<>("Color", new ColorSetting(new Color(0xFFBB33FF)));
    private final Setting<Boolean> sync = new Setting<>("SyncColor", false);
    public enum FillMode {Plasma, Glow, None}

    // Plasma = shader na ściankach bloku (block_plasma.fsh), inny wzór niż niebo: płynące komórki z żyłami energii
    private final Setting<FillMode> fillMode = new Setting<>("Fill", FillMode.Plasma);
    public enum PlasmaType {Veins, Liquid, Electric, Galaxy, Lava, Frost, Fire, Aurora, Hex, Rainbow, Storm, Toxic}

    private final Setting<PlasmaType> plasmaType = new Setting<>("PlasmaType", PlasmaType.Veins, v -> fillMode.is(FillMode.Plasma));
    private final Setting<ColorSetting> plasmaColor2 = new Setting<>("PlasmaColor2", new ColorSetting(0xFF22D3FF), v -> fillMode.is(FillMode.Plasma));
    private final Setting<Integer> plasmaAlpha = new Setting<>("PlasmaAlpha", 170, 20, 255, v -> fillMode.is(FillMode.Plasma));
    private final Setting<Float> plasmaSpeed = new Setting<>("PlasmaSpeed", 1f, 0f, 4f, v -> fillMode.is(FillMode.Plasma));
    private final Setting<Float> plasmaScale = new Setting<>("PlasmaScale", 1f, 0.3f, 4f, v -> fillMode.is(FillMode.Plasma));
    private final Setting<Float> plasmaIntensity = new Setting<>("PlasmaIntensity", 1f, 0.2f, 2f, v -> fillMode.is(FillMode.Plasma));
    private final Setting<Float> edgeGlow = new Setting<>("EdgeGlow", 0.8f, 0f, 2f, v -> fillMode.is(FillMode.Plasma));
    // Glow: a clean glassy wash of the colour - bright at the top, fading down the block, breathing gently
    private final Setting<Integer> glowAlpha = new Setting<>("GlowAlpha", 110, 20, 255, v -> glow());
    private final Setting<Boolean> glowPulse = new Setting<>("GlowPulse", true, v -> glow());
    private final Setting<ColorSetting> glowColor2 = new Setting<>("GlowColor2", new ColorSetting(0xFF22D3FF), v -> glow());
    private final Setting<Boolean> throughWalls = new Setting<>("ThroughWalls", false, v -> fillMode.is(FillMode.Plasma));

    private float plasmaPhase;
    private long plasmaLast;

    private boolean glow() {
        return fillMode.is(FillMode.Glow);
    }
    private final Setting<Boolean> outline = new Setting<>("Outline", true);
    private final Setting<Float> lineWidth = new Setting<>("LineWidth", 1.2f, 0.5f, 4f, v -> outline.getValue());

    // Płynne przejście: ramka i plazma suną do nowego bloku zamiast przeskakiwać, a po zejściu z bloku gasną.
    private final Setting<Boolean> smooth = new Setting<>("Smooth", true);
    private final Setting<Float> smoothSpeed = new Setting<>("SmoothSpeed", 14f, 2f, 40f, v -> smooth.getValue());

    /** Pokazywana (animowana) bryła - obrys w 2D rysuje się do tej samej, co wypełnienie. */
    private Box current;
    /** Parts of the target block's outline shape (stairs = slab + step) and the box they fill; drawn mapped onto {@link #current}. */
    private List<Box> parts = List.of();
    private Box partsBounds;
    /** 0..1 widoczność: rośnie na bloku, gaśnie po zejściu z niego. */
    private float fade;
    private long lastFrame;

    @Override
    public void onDisable() {
        current = null;
        fade = 0f;
    }

    @Override
    public void onRender3D(MatrixStack matrices) {
        if (mc.world == null || mc.player == null) return;
        long now0 = System.nanoTime();
        float dt = lastFrame == 0 ? 0f : Math.min(0.1f, (now0 - lastFrame) / 1e9f);
        lastFrame = now0;
        float k = smooth.getValue() ? 1f - (float) Math.exp(-dt * smoothSpeed.getValue()) : 1f;
        Box target = mc.crosshairTarget instanceof BlockHitResult bhr && mc.crosshairTarget.getType() == HitResult.Type.BLOCK
                ? blockBox(bhr) : null;
        if (target == null) {
            fade = smooth.getValue() ? Math.max(0f, fade - dt * smoothSpeed.getValue() * 0.6f) : 0f;
            if (fade <= 0.01f) {
                current = null;
                return;
            }
        } else {
            BlockHitResult hit = (BlockHitResult) mc.crosshairTarget;
            parts = blockParts(hit);
            partsBounds = target;
            current = current == null || fade <= 0.01f ? target : lerp(current, target, k);
            fade = smooth.getValue() ? Math.min(1f, fade + dt * smoothSpeed.getValue() * 0.6f) : 1f;
        }
        if (current == null) return;

        Color base = sync.getValue() ? HudEditor.getColor(0) : color.getValue().getColorObject();
        boolean shader = !thunder.hack.utility.render.BlockPlasmaRenderer.isBroken();
        // Obrys rysuje ten sam shader co plazmę (per piksel na tej samej bryle), więc nigdy nie odjeżdża od bloku.
        float lineW = outline.getValue() && !mc.options.hudHidden ? lineWidth.getValue() * (float) Render3DEngine.getScaleFactor() : 0f;
        if (fillMode.is(FillMode.None)) {
            if (shader && lineW > 0f) drawShader(base, 0f, lineW);
            return;
        }
        if (fillMode.is(FillMode.Plasma) && shader) {
            drawShader(base, plasmaAlpha.getValue() / 255f * fade, lineW);
            return;
        }

        // Glow: the fill is drawn on the HUD (onRender2D, projected onto the block); here only the shader's
        // crisp outline, on the same animated box so it never slides off the fill
        if (shader && lineW > 0f) drawShader(base, 0f, lineW);
    }

    /** Plazma (fillAlpha > 0) i/lub obrys jednym przebiegiem shadera na animowanej bryle. */
    private void drawShader(Color base, float fillAlpha, float lineW) {
        // zegar z realnego czasu klatki * prędkość - suwak nie przeskakuje wzoru
        long now = System.nanoTime();
        if (plasmaLast != 0) plasmaPhase += Math.min(0.1f, (now - plasmaLast) / 1e9f) * plasmaSpeed.getValue();
        plasmaLast = now;
        if (plasmaPhase > 10000f) plasmaPhase -= 10000f;
        thunder.hack.utility.render.BlockPlasmaRenderer.pattern = plasmaType.getValue().ordinal();
        for (Box part : shownParts())
            thunder.hack.utility.render.BlockPlasmaRenderer.render(part, base, plasmaColor2.getValue().getColorObject(),
                fillAlpha, plasmaScale.getValue(), plasmaPhase, plasmaIntensity.getValue(),
                edgeGlow.getValue(), lineW, fade, throughWalls.getValue());
    }

    @Override
    public void onRender2D(DrawContext context) {
        if (glow() && current != null && !mc.options.hudHidden) drawGlow(context);
        // zapasowy obrys 2D tylko gdy shader nie dziala - normalnie linie rysuje block_plasma.fsh
        if (!thunder.hack.utility.render.BlockPlasmaRenderer.isBroken()) return;
        if (!outline.getValue() || current == null || mc.options.hudHidden) return;
        Color base = sync.getValue() ? HudEditor.getColor(0) : color.getValue().getColorObject();

        // Ile pikseli ma blok w tym miejscu: rzutujemy punkt metr nad środkiem. Z tego liczymy, po ile
        // jednostek świata przypada piksel, i cofamy ramkę o połowę szerokości linii - inaczej linia
        // wychodzi o swoją połowę poza blok.
        for (Box part : shownParts()) drawFrame(context, part, base);
    }

    /**
     * Glow fill: every face washed in the colour - the main colour at the top blending into the second one at
     * the bottom and fading out there - so the block looks lit from within, glassy rather than smoky. A slow
     * breathing pulse keeps it alive.
     */
    private void drawGlow(DrawContext context) {
        Color base = sync.getValue() ? HudEditor.getColor(0) : color.getValue().getColorObject();
        Color second = sync.getValue() ? HudEditor.getColor(90) : glowColor2.getValue().getColorObject();
        float pulse = glowPulse.getValue() ? 0.8f + 0.2f * (float) Math.sin(System.currentTimeMillis() / 1000.0 * 2.2) : 1f;
        float a = glowAlpha.getValue() * fade * pulse;
        Color top = Render2DEngine.injectAlpha(base, Math.round(a));
        Color bottom = Render2DEngine.injectAlpha(Render2DEngine.interpolateColorC(base, second, 0.7f), Math.round(a * 0.3f));
        for (Box part : shownParts())
            Render3DEngine.drawProjectedBox(context, grow(part, 0.002), top, bottom, Render2DEngine.injectAlpha(base, 0),
                    0f, true, false);
    }

    private void drawFrame(DrawContext context, Box current, Color base) {
        Vec3d centre = current.getCenter();
        float pixelsPerBlock = Math.abs((float) Render3DEngine.worldSpaceToScreenSpace(centre.add(0, 1, 0)).y
                - (float) Render3DEngine.worldSpaceToScreenSpace(centre).y);

        float inset = pixelsPerBlock > 0.01f ? (lineWidth.getValue() / 2f) / pixelsPerBlock : 0f;
        Box frame = inset > 0.0001f ? shrink(current, Math.min(inset, 0.05f)) : current;

        Render3DEngine.drawProjectedBox(context, frame, Render2DEngine.injectAlpha(base, 0),
                Render2DEngine.injectAlpha(base, 0), Render2DEngine.injectAlpha(base, Math.round(255 * fade)),
                lineWidth.getValue(), false, true);
    }

    /** Bryła bloku w układzie świata. Kształt z getOutlineShape jest lokalny (0..1), więc offsetujemy. */
    private static Box blockBox(BlockHitResult hit) {
        var shape = mc.world.getBlockState(hit.getBlockPos()).getOutlineShape(mc.world, hit.getBlockPos());
        if (shape.isEmpty()) return new Box(hit.getBlockPos());
        return shape.getBoundingBox().offset(hit.getBlockPos());
    }

    /** Every box of the block's outline shape (not just its bounding box), in world coordinates. */
    private static List<Box> blockParts(BlockHitResult hit) {
        var shape = mc.world.getBlockState(hit.getBlockPos()).getOutlineShape(mc.world, hit.getBlockPos());
        if (shape.isEmpty()) return List.of(new Box(hit.getBlockPos()));
        List<Box> out = new ArrayList<>();
        for (Box b : shape.getBoundingBoxes()) out.add(b.offset(hit.getBlockPos()));
        return out;
    }

    /** The shape's parts carried along with the animated box: each part keeps its place inside {@link #current}. */
    private List<Box> shownParts() {
        if (parts.size() <= 1 || partsBounds == null) return List.of(current);
        double sx = (current.maxX - current.minX) / Math.max(1e-6, partsBounds.maxX - partsBounds.minX);
        double sy = (current.maxY - current.minY) / Math.max(1e-6, partsBounds.maxY - partsBounds.minY);
        double sz = (current.maxZ - current.minZ) / Math.max(1e-6, partsBounds.maxZ - partsBounds.minZ);
        List<Box> out = new ArrayList<>(parts.size());
        for (Box p : parts)
            out.add(new Box(current.minX + (p.minX - partsBounds.minX) * sx, current.minY + (p.minY - partsBounds.minY) * sy, current.minZ + (p.minZ - partsBounds.minZ) * sz,
                    current.minX + (p.maxX - partsBounds.minX) * sx, current.minY + (p.maxY - partsBounds.minY) * sy, current.minZ + (p.maxZ - partsBounds.minZ) * sz));
        return out;
    }

    /** Ściąga box symetrycznie z każdej osi, nigdy nie schodząc do zera. */
    /** Każda krawędź bryły z osobna sunie do celu - przy zmianie kształtu (płyta → blok) też płynnie. */
    private static Box lerp(Box a, Box b, float k) {
        return new Box(a.minX + (b.minX - a.minX) * k, a.minY + (b.minY - a.minY) * k, a.minZ + (b.minZ - a.minZ) * k,
                a.maxX + (b.maxX - a.maxX) * k, a.maxY + (b.maxY - a.maxY) * k, a.maxZ + (b.maxZ - a.maxZ) * k);
    }

    private static Box grow(Box box, double amount) {
        return box.expand(amount);
    }

    private static Box shrink(Box box, float amount) {
        float dx = Math.min(amount, (float) ((box.maxX - box.minX) * 0.05));
        float dy = Math.min(amount, (float) ((box.maxY - box.minY) * 0.05));
        float dz = Math.min(amount, (float) ((box.maxZ - box.minZ) * 0.05));
        return new Box(box.minX + dx, box.minY + dy, box.minZ + dz,
                box.maxX - dx, box.maxY - dy, box.maxZ - dz);
    }
}
