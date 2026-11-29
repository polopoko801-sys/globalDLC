package thunder.hack.features.modules.render;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import thunder.hack.features.modules.Module;
import thunder.hack.setting.Setting;
import thunder.hack.setting.impl.ColorSetting;
import thunder.hack.utility.render.Render2DEngine;
import thunder.hack.utility.render.Render3DEngine;

import java.awt.*;
import java.util.ArrayList;
import java.util.List;

/**
 * Highlights dug tunnels: straight corridors one block wide, 1 or 2 high, with solid floor, ceiling and walls -
 * the shape players leave behind, which caves almost never have. Runs of at least {@code MinLength} blocks are
 * drawn as one box each.
 *
 * <p>Fixed: it only looked between y 0 and 120 (1.21 goes down to -64, where most tunnels are); it filled the
 * list on a background thread while the frame was drawing it, so drawing threw and nothing showed; and the list
 * only ever grew. Now every scan builds a fresh list and swaps it in whole.
 */
public class TunnelEsp extends Module {
    public TunnelEsp() {
        super("TunnelEsp", Category.RENDER);
    }

    private final Setting<ColorSetting> color = new Setting<>("Color", new ColorSetting(new Color(0xAE8A8AF6, true)));
    public Setting<Boolean> box = new Setting<>("Box", true);
    public Setting<Boolean> outline = new Setting<>("Outline", true);
    private final Setting<Integer> range = new Setting<>("Range", 96, 16, 192);
    private final Setting<Integer> minY = new Setting<>("MinY", -64, -64, 320);
    private final Setting<Integer> maxY = new Setting<>("MaxY", 80, -64, 320);
    private final Setting<Integer> minLength = new Setting<>("MinLength", 5, 3, 32);

    /** The last finished scan; replaced whole, never edited while it may be drawn. */
    private volatile List<Box> tunnels = List.of();
    private long lastScan;
    private volatile boolean scanning;

    public void onRender2D(DrawContext context) {
        if (mc.world == null || mc.options.hudHidden) return;
        Color base = color.getValue().getColorObject();
        Color top = Render2DEngine.injectAlpha(base, base.getAlpha());
        Color bottom = Render2DEngine.injectAlpha(base, (int) (base.getAlpha() * 0.25f));
        Color line = Render2DEngine.injectAlpha(base, 255);
        for (Box b : tunnels) {
            try {
                Render3DEngine.drawProjectedBox(context, b, top, bottom, line, 2f, box.getValue(), outline.getValue());
            } catch (Exception ignored) {
            }
        }
    }

    @Override
    public void onEnable() {
        tunnels = List.of();
        lastScan = 0;
    }

    @Override
    public void onThread() {
        if (mc.world == null || mc.player == null || scanning) return;
        if (System.currentTimeMillis() - lastScan < 2500) return;
        scanning = true;
        try {
            tunnels = scan();
        } catch (Exception ignored) {
            // a chunk unloading mid-scan - the next pass picks it up
        } finally {
            lastScan = System.currentTimeMillis();
            scanning = false;
        }
    }

    private List<Box> scan() {
        int r = range.getValue();
        int px = mc.player.getBlockX(), pz = mc.player.getBlockZ();
        int y0 = Math.max(minY.getValue(), mc.world.getBottomY() + 1);
        int y1 = Math.min(maxY.getValue(), mc.world.getTopYInclusive() - 2);
        int min = minLength.getValue();
        List<Box> out = new ArrayList<>();
        // straight runs along X and along Z, measured from where they start (the block before is not part of it)
        for (int y = y0; y <= y1; y++) {
            for (int x = px - r; x <= px + r; x++) {
                for (int z = pz - r; z <= pz + r; z++) {
                    BlockPos p = new BlockPos(x, y, z);
                    if (!mc.world.isChunkLoaded(x >> 4, z >> 4)) continue;
                    for (int axis = 0; axis < 2; axis++) {
                        int h = tunnelHeight(p, axis);
                        if (h == 0) continue;
                        BlockPos prev = axis == 0 ? p.west() : p.north();
                        if (tunnelHeight(prev, axis) == h) continue; // not the start of the run
                        int len = 1;
                        BlockPos q = axis == 0 ? p.east() : p.south();
                        while (len < 256 && tunnelHeight(q, axis) == h) {
                            len++;
                            q = axis == 0 ? q.east() : q.south();
                        }
                        if (len < min) continue;
                        out.add(axis == 0
                                ? new Box(x, y, z, x + len, y + h, z + 1)
                                : new Box(x, y, z, x + 1, y + h, z + len));
                    }
                }
            }
        }
        return out;
    }

    /**
     * How high the tunnel is at this block along the axis (0 = along X, 1 = along Z): 1 or 2 when it is a
     * one-wide corridor with a solid floor, ceiling and both side walls, 0 when it is not a tunnel.
     */
    private static int tunnelHeight(BlockPos p, int axis) {
        if (!air(p) || air(p.down())) return 0;
        int h = air(p.up()) ? 2 : 1;
        if (h == 2 && air(p.up(2))) return 0; // taller than 2: a cave or a shaft, not a tunnel
        for (int i = 0; i < h; i++) {
            BlockPos at = p.up(i);
            BlockPos s1 = axis == 0 ? at.north() : at.east();
            BlockPos s2 = axis == 0 ? at.south() : at.west();
            if (air(s1) || air(s2)) return 0;
        }
        return h;
    }

    private static boolean air(BlockPos p) {
        return mc.world.getBlockState(p).isAir();
    }
}
