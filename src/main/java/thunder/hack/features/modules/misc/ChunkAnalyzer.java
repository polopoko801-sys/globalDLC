package thunder.hack.features.modules.misc;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.*;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.WorldChunk;
import thunder.hack.core.Managers;
import thunder.hack.features.modules.Module;
import thunder.hack.setting.Setting;
import thunder.hack.setting.impl.ColorSetting;
import thunder.hack.utility.Timer;
import thunder.hack.utility.render.Render2DEngine;
import thunder.hack.utility.render.Render3DEngine;
import thunder.hack.utility.render.core.CloudanTextRenderer;

import java.awt.Color;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Highlights the loaded chunks where a player may have a base.
 *
 * <p>It reads only chunks your client already has, exactly: every block entity in the chunk (chests, barrels,
 * shulkers, ender chests, hoppers, beds, furnaces, brewing stands, enchanting tables...) and, in every section
 * that has any, the blocks that never generate on their own (wool, concrete, glass, crafting tables, anvils,
 * blocks of iron / gold / diamond / emerald / netherite...). Dungeon chests next to a spawner count for little.
 * The chunk gets a score from that; above the threshold it is drawn as a box over the height range the finds
 * span, with what was found written on it, and the containers themselves are outlined.
 *
 * <p>The old version sampled one block in four along each axis, so a chest or a bed was only ever hit by luck.
 */
public class ChunkAnalyzer extends Module {
    public ChunkAnalyzer() {
        super("ChunkAnalyzer", Category.MISC);
    }

    private final Setting<Integer> radius = new Setting<>("Radius", 6, 1, 16);
    private final Setting<Integer> rescanSeconds = new Setting<>("RescanSeconds", 4, 1, 60);
    /** Only chunks at or above this score are drawn. */
    private final Setting<Integer> threshold = new Setting<>("Threshold", 30, 0, 100);
    private final Setting<Boolean> fill = new Setting<>("Fill", true);
    private final Setting<Boolean> label = new Setting<>("Label", true);
    private final Setting<Boolean> markContainers = new Setting<>("MarkContainers", true);
    private final Setting<ColorSetting> lowColor = new Setting<>("LowColor", new ColorSetting(0xFFFBBF24));
    private final Setting<ColorSetting> highColor = new Setting<>("HighColor", new ColorSetting(0xFFFF4D6D));

    /** One chunk's finds. */
    public record Analysis(int score, int storage, int beds, int utility, int valuables, int builtBlocks,
                           int minY, int maxY, List<BlockPos> containers) {
    }

    private volatile Map<Long, Analysis> cache = Map.of();
    private final Timer rescan = new Timer();
    private volatile boolean scanning;

    @Override
    public void onEnable() {
        cache = Map.of();
    }

    @Override
    public void onDisable() {
        cache = Map.of();
    }

    @Override
    public void onLogout() {
        cache = Map.of();
    }

    @Override
    public void onUpdate() {
        if (fullNullCheck() || scanning || !rescan.passedS(rescanSeconds.getValue())) return;
        rescan.reset();
        ChunkPos centre = mc.player.getChunkPos();
        int r = radius.getValue();
        List<WorldChunk> chunks = new ArrayList<>();
        for (int dx = -r; dx <= r; dx++)
            for (int dz = -r; dz <= r; dz++) {
                WorldChunk c = mc.world.getChunkManager().getWorldChunk(centre.x + dx, centre.z + dz);
                if (c != null) chunks.add(c);
            }
        scanning = true;
        Managers.ASYNC.run(() -> {
            Map<Long, Analysis> results = new LinkedHashMap<>();
            try {
                for (WorldChunk chunk : chunks) {
                    try {
                        Analysis a = analyse(chunk);
                        if (a.score() > 0) results.put(chunk.getPos().toLong(), a);
                    } catch (Throwable ignored) {
                        // a chunk unloading mid-scan - drop it
                    }
                }
            } finally {
                cache = results;
                scanning = false;
            }
        });
    }

    private Analysis analyse(WorldChunk chunk) {
        int storage = 0, beds = 0, utility = 0, spawners = 0;
        int minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
        List<BlockPos> containers = new ArrayList<>();

        for (Map.Entry<BlockPos, BlockEntity> e : new ArrayList<>(chunk.getBlockEntities().entrySet())) {
            BlockEntity be = e.getValue();
            BlockPos pos = e.getKey();
            boolean counted = true;
            if (be instanceof ChestBlockEntity || be instanceof BarrelBlockEntity || be instanceof ShulkerBoxBlockEntity
                    || be instanceof EnderChestBlockEntity || be instanceof HopperBlockEntity || be instanceof DispenserBlockEntity) {
                storage++;
                containers.add(pos.toImmutable());
            } else if (be instanceof BedBlockEntity) {
                beds++;
            } else if (be instanceof AbstractFurnaceBlockEntity || be instanceof BrewingStandBlockEntity
                    || be instanceof EnchantingTableBlockEntity || be instanceof BeaconBlockEntity) {
                utility++;
            } else if (be instanceof MobSpawnerBlockEntity) {
                spawners++;
                counted = false;
            } else counted = false;
            if (counted) {
                minY = Math.min(minY, pos.getY());
                maxY = Math.max(maxY, pos.getY());
            }
        }
        // a bed is two block entities (head and foot)
        beds = (beds + 1) / 2;

        // blocks that never generate on their own, counted exactly - only sections that hold any are walked
        int valuables = 0, built = 0;
        ChunkSection[] sections = chunk.getSectionArray();
        int bottomSection = chunk.getBottomSectionCoord();
        for (int i = 0; i < sections.length; i++) {
            ChunkSection s = sections[i];
            if (s == null || s.isEmpty() || !s.hasAny(st -> valuable(st) || built(st) || utilityBlock(st))) continue;
            int baseY = (bottomSection + i) << 4;
            for (int y = 0; y < 16; y++)
                for (int x = 0; x < 16; x++)
                    for (int z = 0; z < 16; z++) {
                        BlockState st = s.getBlockState(x, y, z);
                        boolean hit = true;
                        if (valuable(st)) valuables++;
                        else if (utilityBlock(st)) utility++;
                        else if (built(st)) built++;
                        else hit = false;
                        if (hit) {
                            minY = Math.min(minY, baseY + y);
                            maxY = Math.max(maxY, baseY + y);
                        }
                    }
        }

        // dungeon chests sit next to a spawner: mostly not a player's
        int playerStorage = Math.max(0, storage - spawners * 2);
        int score = Math.min(100, playerStorage * 9 + beds * 18 + utility * 6 + valuables * 12 + Math.min(30, built / 6));
        if (minY == Integer.MAX_VALUE) {
            minY = 0;
            maxY = 0;
        }
        return new Analysis(score, storage, beds, utility, valuables, built, minY, maxY, containers);
    }

    private static boolean valuable(BlockState st) {
        Block b = st.getBlock();
        return b == Blocks.DIAMOND_BLOCK || b == Blocks.EMERALD_BLOCK || b == Blocks.NETHERITE_BLOCK
                || b == Blocks.GOLD_BLOCK || b == Blocks.IRON_BLOCK || b == Blocks.BEACON;
    }

    private static boolean utilityBlock(BlockState st) {
        Block b = st.getBlock();
        return b == Blocks.CRAFTING_TABLE || b == Blocks.ANVIL || b == Blocks.CHIPPED_ANVIL || b == Blocks.DAMAGED_ANVIL
                || b == Blocks.ENDER_CHEST || b == Blocks.RESPAWN_ANCHOR;
    }

    /** Built-by-hand materials. Planks, fences and rails are left out: mineshafts are full of them. */
    private static boolean built(BlockState st) {
        String id = st.getBlock().getTranslationKey();
        return id.contains("wool") && !id.contains("carpet") || id.contains("concrete") || id.endsWith("glass")
                || id.contains("glass_pane") || id.contains("stained") || id.contains("quartz_block")
                || id.contains("bookshelf") || id.contains("lantern") || id.endsWith(".torch") || id.contains("item_frame");
    }

    /* ------------------------------------------------------------------ overlay */

    @Override
    public void onRender2D(DrawContext context) {
        if (fullNullCheck() || mc.options.hudHidden) return;
        Map<Long, Analysis> shown = cache;
        if (shown.isEmpty()) return;
        Color low = lowColor.getValue().getColorObject(), high = highColor.getValue().getColorObject();
        int floor = threshold.getValue();

        for (Map.Entry<Long, Analysis> entry : shown.entrySet()) {
            Analysis a = entry.getValue();
            if (a.score() < floor) continue;
            ChunkPos pos = new ChunkPos(entry.getKey());
            Color tint = Render2DEngine.interpolateColorC(low, high, Math.min(1f, a.score() / 100f));
            Box box = new Box(pos.getStartX(), a.minY() - 1, pos.getStartZ(), pos.getEndX() + 1, a.maxY() + 2, pos.getEndZ() + 1);
            try {
                Render3DEngine.drawProjectedBox(context, box, Render2DEngine.injectAlpha(tint, fill.getValue() ? 46 : 0),
                        Render2DEngine.injectAlpha(tint, fill.getValue() ? 12 : 0), Render2DEngine.injectAlpha(tint, 210),
                        1.4f, fill.getValue(), true);
                if (markContainers.getValue()) {
                    int n = 0;
                    for (BlockPos c : a.containers()) {
                        if (n++ > 48) break;
                        Render3DEngine.drawProjectedBox(context, new Box(c), Render2DEngine.injectAlpha(tint, 70),
                                Render2DEngine.injectAlpha(tint, 30), Render2DEngine.injectAlpha(tint, 255), 1.2f, true, true);
                    }
                }
            } catch (Exception ignored) {
            }
            if (label.getValue()) {
                Vec3d at = new Vec3d(pos.getStartX() + 8, a.maxY() + 2.5, pos.getStartZ() + 8);
                CloudanTextRenderer.draw(context, "Baza " + a.score() + "%  " + reasons(a), at, tint, 0.8f, true, 256);
            }
        }
    }

    private static String reasons(Analysis a) {
        List<String> r = new ArrayList<>();
        if (a.storage() > 0) r.add(a.storage() + (a.storage() == 1 ? " skrzynia" : a.storage() < 5 ? " skrzynie" : " skrzyń"));
        if (a.beds() > 0) r.add(a.beds() + (a.beds() == 1 ? " łóżko" : " łóżka"));
        if (a.utility() > 0) r.add(a.utility() + " stoły/piece");
        if (a.valuables() > 0) r.add(a.valuables() + " cenne bloki");
        if (a.builtBlocks() > 0) r.add(a.builtBlocks() + " budowa");
        return String.join(" · ", r);
    }

    @Override
    public String getDisplayInfo() {
        int floor = threshold.getValue(), n = 0;
        for (Analysis a : cache.values()) if (a.score() >= floor) n++;
        return n == 0 ? null : String.valueOf(n);
    }
}
