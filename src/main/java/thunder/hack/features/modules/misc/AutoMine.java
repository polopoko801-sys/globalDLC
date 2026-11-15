package thunder.hack.features.modules.misc;

import meteordevelopment.orbit.EventHandler;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import thunder.hack.core.Managers;
import thunder.hack.events.impl.PlayerUpdateEvent;
import thunder.hack.features.modules.Module;
import thunder.hack.features.modules.client.HudEditor;
import thunder.hack.gui.notification.Notification;
import thunder.hack.setting.Setting;
import thunder.hack.utility.player.InteractionUtility;
import thunder.hack.utility.player.PlayerUtility;
import thunder.hack.utility.render.Render2DEngine;
import thunder.hack.utility.render.Render3DEngine;

import java.util.HashMap;
import java.util.Map;

/**
 * Digs out a box between two corners. Set the corners in the editor (or "here" from where you stand), press Start:
 * it clears the box layer by layer from the top, always the nearest block of the highest layer left, walks to
 * blocks out of reach (jumping over steps), takes the best tool from the hotbar, and keeps the block it stands on
 * for last in each layer. Liquids and blocks next to lava are left alone; a block it cannot reach is skipped for a
 * while and tried again later. Stops by itself when the box is empty.
 */
public class AutoMine extends Module {
    public AutoMine() {
        super("AutoMine", Category.MISC);
    }

    // the corners, kept as settings so they are saved with the config (edited in the editor, not in the list)
    public final Setting<Integer> x1 = new Setting<>("X1", 0, -30_000_000, 30_000_000, v -> false);
    public final Setting<Integer> y1 = new Setting<>("Y1", 64, -64, 320, v -> false);
    public final Setting<Integer> z1 = new Setting<>("Z1", 0, -30_000_000, 30_000_000, v -> false);
    public final Setting<Integer> x2 = new Setting<>("X2", 0, -30_000_000, 30_000_000, v -> false);
    public final Setting<Integer> y2 = new Setting<>("Y2", 64, -64, 320, v -> false);
    public final Setting<Integer> z2 = new Setting<>("Z2", 0, -30_000_000, 30_000_000, v -> false);

    /** Nearest: always the closest block. TopDown: layer by layer from the top, the closest block of each layer. */
    public enum Order {Nearest, TopDown}

    public final Setting<Order> order = new Setting<>("Order", Order.Nearest);
    /** At 5+ layers of height, dig top-down layer by layer automatically (whatever Order is set to). */
    public final Setting<Boolean> autoTopDown = new Setting<>("AutoTopDown", true);
    public final Setting<Boolean> autoEat = new Setting<>("AutoEat", true);
    public final Setting<Integer> eatAt = new Setting<>("EatAtHunger", 14, 1, 19, v -> autoEat.getValue());
    public final Setting<Float> reach = new Setting<>("Reach", 4.5f, 2f, 6f);
    public final Setting<Boolean> autoTool = new Setting<>("AutoTool", true);
    public final Setting<Boolean> avoidLava = new Setting<>("AvoidLava", true);
    public final Setting<Boolean> showBox = new Setting<>("ShowBox", true);
    /** Stops using a tool with this much durability left (and stops digging when no other tool is left). */
    public final Setting<Integer> minDurability = new Setting<>("MinDurability", 20, 0, 300);
    /** With the inventory full, throws out digging junk (cobble, dirt, gravel...) to make room before stopping. */
    public final Setting<Boolean> dropJunk = new Setting<>("DropJunk", true);
    /** A Mending tool at or under RepairAt goes to the off hand and XP bottles are thrown until it is whole. */
    /** Builds itself up (jump + block underneath) when the blocks left are above it and out of reach. */
    public final Setting<Boolean> pillar = new Setting<>("Pillar", true);
    /** Place filler blocks across gaps so it can cross chasms instead of falling in. */
    public final Setting<Boolean> bridge = new Setting<>("Bridge", true);
    /** When the area is done, dig out the bridge blocks it placed. */
    public final Setting<Boolean> removeBridges = new Setting<>("RemoveBridges", true, v -> bridge.getValue());
    public final Setting<Boolean> autoRepair = new Setting<>("AutoRepair", true);
    public final Setting<Integer> repairAt = new Setting<>("RepairAt", 60, 5, 500, v -> autoRepair.getValue());
    public final Setting<Float> stopHealth = new Setting<>("StopHealth", 6f, 0f, 20f);
    /** How fast the camera turns towards a block, in degrees per tick. */
    public final Setting<Float> turnSpeed = new Setting<>("TurnSpeed", 40f, 5f, 180f);

    /** True while a block is being dug, so vanilla does not cancel the break (see the interaction manager mixin). */
    public static volatile boolean breaking;
    private net.minecraft.client.world.ClientWorld lastWorld;
    private BlockPos target;
    private Direction side = Direction.UP;
    private final Map<BlockPos, Long> skipped = new HashMap<>();
    private BlockPos walkTarget;
    /** The block whose approach is being timed (stuck detection). */
    private BlockPos progressTarget;
    private long walkStart;
    private double walkBestDist;
    private int total, remaining;

    public int total() {
        return total;
    }

    public int remaining() {
        return remaining;
    }

    public BlockPos min() {
        return new BlockPos(Math.min(x1.getValue(), x2.getValue()), Math.min(y1.getValue(), y2.getValue()), Math.min(z1.getValue(), z2.getValue()));
    }

    public BlockPos max() {
        return new BlockPos(Math.max(x1.getValue(), x2.getValue()), Math.max(y1.getValue(), y2.getValue()), Math.max(z1.getValue(), z2.getValue()));
    }

    public long volume() {
        BlockPos a = min(), b = max();
        return (long) (b.getX() - a.getX() + 1) * (b.getY() - a.getY() + 1) * (b.getZ() - a.getZ() + 1);
    }

    @Override
    public void onEnable() {
        lastWorld = null;
        lastStop = "";
        skipped.clear();
        bridges.clear();
        target = null;
        walkTarget = null;
        if (volume() > 200_000) {
            lastStop = "Obszar za duży (max 200 000 bloków)";
            Managers.NOTIFICATION.publicity("AutoMine", lastStop, 3, Notification.Type.ERROR);
            disable();
            return;
        }
        total = countRemaining();
    }

    @Override
    public void onDisable() {
        if (repairFrom != -1 && mc.player != null && mc.interactionManager != null) {
            mc.interactionManager.clickSlot(mc.player.playerScreenHandler.syncId, handlerSlot(repairFrom), 40,
                    net.minecraft.screen.slot.SlotActionType.SWAP, mc.player);
            repairFrom = -1;
        }
        breaking = false;
        releaseKeys();
        path = null;
        pathFor = null;
        navStart = 0;
        if (eatingNow && mc.options != null) mc.options.useKey.setPressed(false);
        eatingNow = false;
        target = null;
    }

    // the bot walks through the player's input, not the keys: with FreeCam on the keys fly the camera, and the
    // player still has to walk where the bot wants
    private boolean moveForward, moveJump;

    private void releaseKeys() {
        moveForward = false;
        moveJump = false;
    }

    @EventHandler(priority = meteordevelopment.orbit.EventPriority.LOW)
    public void onInput(thunder.hack.events.impl.EventKeyboardInput e) {
        if (mc.player == null || !moveForward && !moveJump) return;
        mc.player.input.playerInput = new net.minecraft.util.PlayerInput(moveForward, false, false, false, moveJump, false, false);
        mc.player.input.movementVector = new net.minecraft.util.math.Vec2f(0f, moveForward ? 1f : 0f);
    }

    private boolean minable(BlockPos pos) {
        BlockState s = mc.world.getBlockState(pos);
        if (s.isAir() || !s.getFluidState().isEmpty()) return false;
        if (s.getHardness(mc.world, pos) < 0 || s.isOf(Blocks.BEDROCK)) return false;
        if (avoidLava.getValue())
            for (Direction d : Direction.values())
                if (mc.world.getFluidState(pos.offset(d)).isIn(net.minecraft.registry.tag.FluidTags.LAVA)) return false;
        return true;
    }

    private int countRemaining() {
        BlockPos a = min(), b = max();
        int n = 0;
        for (BlockPos p : BlockPos.iterate(a, b)) if (minable(p)) n++;
        return n;
    }

    // ---------------------------------------------------------------- Pillar
    private static final java.util.Set<net.minecraft.item.Item> FILL = java.util.Set.of(
            net.minecraft.item.Items.COBBLESTONE, net.minecraft.item.Items.COBBLED_DEEPSLATE, net.minecraft.item.Items.DIRT,
            net.minecraft.item.Items.NETHERRACK, net.minecraft.item.Items.STONE, net.minecraft.item.Items.DEEPSLATE,
            net.minecraft.item.Items.ANDESITE, net.minecraft.item.Items.DIORITE, net.minecraft.item.Items.GRANITE,
            net.minecraft.item.Items.TUFF, net.minecraft.item.Items.BLACKSTONE, net.minecraft.item.Items.BASALT,
            net.minecraft.item.Items.COARSE_DIRT, net.minecraft.item.Items.CALCITE);

    /** A hotbar slot with a filler block, swapping one in from the backpack when needed; -1 when there is none. */
    private int fillerSlot() {
        var inv = mc.player.getInventory();
        for (int i = 0; i < 9; i++) if (FILL.contains(inv.getStack(i).getItem())) return i;
        if (mc.currentScreen != null) return -1;
        for (int i = 9; i < 36; i++)
            if (FILL.contains(inv.getStack(i).getItem())) {
                int slot = 8;
                mc.interactionManager.clickSlot(mc.player.playerScreenHandler.syncId, i, slot,
                        net.minecraft.screen.slot.SlotActionType.SWAP, mc.player);
                return slot;
            }
        return -1;
    }

    /**
     * One tick of building straight up: look down, jump, and once the feet are clear of the block below, put a
     * filler block there (against the top of the one under it). @return false when there is nothing to build with
     */
    private boolean pillarUp() {
        int slot = fillerSlot();
        if (slot == -1) return false;
        breaking = false;
        moveForward = false;
        mc.player.setPitch(90f);
        moveJump = mc.player.isOnGround();
        BlockPos below = BlockPos.ofFloored(mc.player.getX(), mc.player.getY() - 0.6, mc.player.getZ());
        BlockPos support = below.down();
        if (!mc.player.isOnGround() && mc.world.getBlockState(below).isReplaceable()
                && !mc.world.getBlockState(support).getCollisionShape(mc.world, support).isEmpty()
                && mc.player.getY() >= below.getY() + 1.0) {
            mc.player.getInventory().setSelectedSlot(slot);
            var hit = new net.minecraft.util.hit.BlockHitResult(Vec3d.ofCenter(support).add(0, 0.5, 0), Direction.UP, support, false);
            mc.interactionManager.interactBlock(mc.player, Hand.MAIN_HAND, hit);
            mc.player.swingHand(Hand.MAIN_HAND);
        }
        return true;
    }

    // ---------------------------------------------------------------- AutoRepair
    /** Inventory index the tool came from while it sits in the off hand (-1 = not repairing). */
    private int repairFrom = -1;

    private static int handlerSlot(int invIndex) {
        return invIndex < 9 ? 36 + invIndex : invIndex;
    }

    private boolean hasMending(ItemStack s) {
        try {
            var mending = mc.world.getRegistryManager().getOrThrow(net.minecraft.registry.RegistryKeys.ENCHANTMENT)
                    .getOrThrow(net.minecraft.enchantment.Enchantments.MENDING);
            return net.minecraft.enchantment.EnchantmentHelper.getLevel(mending, s) > 0;
        } catch (Throwable t) {
            return false;
        }
    }

    private int findBottle(boolean hotbarOnly) {
        for (int i = 0; i < (hotbarOnly ? 9 : 36); i++)
            if (mc.player.getInventory().getStack(i).isOf(net.minecraft.item.Items.EXPERIENCE_BOTTLE)) return i;
        return -1;
    }

    /**
     * AutoRepair: a damaged Mending tool at or under RepairAt (and XP bottles in the inventory) goes to the off hand,
     * bottles are thrown straight down until it is fully repaired or they run out, then it goes back where it was.
     * @return true while repairing (the digging waits)
     */
    private boolean repairing() {
        if (!autoRepair.getValue() || mc.currentScreen != null) return repairFrom != -1;
        var inv = mc.player.getInventory();
        if (repairFrom == -1) {
            if (findBottle(false) == -1) return false;
            for (int i = 0; i < 36; i++) {
                ItemStack s = inv.getStack(i);
                if (!s.isDamageable() || s.getDamage() == 0 || s.getMaxDamage() - s.getDamage() > repairAt.getValue() || !hasMending(s)) continue;
                // start: tool into the off hand
                breaking = false;
                mc.interactionManager.cancelBlockBreaking();
                releaseKeys();
                mc.interactionManager.clickSlot(mc.player.playerScreenHandler.syncId, handlerSlot(i), 40,
                        net.minecraft.screen.slot.SlotActionType.SWAP, mc.player);
                repairFrom = i;
                Managers.NOTIFICATION.publicity("AutoMine", "Naprawiam narzędzie butelkami expa", 2, Notification.Type.INFO);
                return true;
            }
            return false;
        }
        ItemStack tool = mc.player.getOffHandStack();
        int bottle = findBottle(true);
        if (bottle == -1) {
            int inBag = findBottle(false);
            if (inBag != -1) {
                mc.interactionManager.clickSlot(mc.player.playerScreenHandler.syncId, handlerSlot(inBag), inv.getSelectedSlot(),
                        net.minecraft.screen.slot.SlotActionType.SWAP, mc.player);
                return true;
            }
        }
        if (tool.isEmpty() || tool.getDamage() == 0 || bottle == -1) {
            // whole again (or no bottles left): back where it came from
            mc.interactionManager.clickSlot(mc.player.playerScreenHandler.syncId, handlerSlot(repairFrom), 40,
                    net.minecraft.screen.slot.SlotActionType.SWAP, mc.player);
            repairFrom = -1;
            if (!tool.isEmpty() && tool.getDamage() > 0)
                Managers.NOTIFICATION.publicity("AutoMine", "Skończyły się butelki expa", 3, Notification.Type.WARNING);
            return true;
        }
        breaking = false;
        inv.setSelectedSlot(bottle);
        mc.player.setPitch(90f);
        mc.interactionManager.interactItem(mc.player, Hand.MAIN_HAND);
        return true;
    }

    private boolean eatingNow;
    private int eatSlotBefore = -1;

    /**
     * AutoEat: below EatAtHunger the digging pauses, food is taken from the hotbar (or swapped in from the
     * backpack) and held until eaten, then the previous slot comes back. @return true while eating
     */
    private boolean eating() {
        if (!autoEat.getValue()) return false;
        var hunger = mc.player.getHungerManager();
        boolean hungry = hunger.getFoodLevel() <= eatAt.getValue();
        if (!hungry && !mc.player.isUsingItem()) {
            if (eatingNow) {
                mc.options.useKey.setPressed(false);
                if (eatSlotBefore != -1) mc.player.getInventory().setSelectedSlot(eatSlotBefore);
                eatingNow = false;
                eatSlotBefore = -1;
            }
            return false;
        }
        if (!hungry) return eatingNow;
        int food = -1;
        for (int i = 0; i < 9 && food == -1; i++)
            if (isFood(mc.player.getInventory().getStack(i))) food = i;
        if (food == -1 && mc.currentScreen == null) {
            for (int i = 9; i < 36; i++)
                if (isFood(mc.player.getInventory().getStack(i))) {
                    int slot = mc.player.getInventory().getSelectedSlot();
                    mc.interactionManager.clickSlot(mc.player.playerScreenHandler.syncId, i, slot,
                            net.minecraft.screen.slot.SlotActionType.SWAP, mc.player);
                    food = slot;
                    break;
                }
        }
        if (food == -1) return false; // nothing to eat: keep digging
        releaseKeys();
        breaking = false;
        mc.interactionManager.cancelBlockBreaking();
        if (!eatingNow) {
            eatSlotBefore = mc.player.getInventory().getSelectedSlot();
            eatingNow = true;
        }
        mc.player.getInventory().setSelectedSlot(food);
        mc.options.useKey.setPressed(true);
        return true;
    }

    private static boolean isFood(ItemStack s) {
        var food = s.get(net.minecraft.component.DataComponentTypes.FOOD);
        // no rotten flesh, spider eyes or chorus fruit - nothing that hurts or teleports
        return food != null && !s.isOf(net.minecraft.item.Items.ROTTEN_FLESH) && !s.isOf(net.minecraft.item.Items.SPIDER_EYE)
                && !s.isOf(net.minecraft.item.Items.POISONOUS_POTATO) && !s.isOf(net.minecraft.item.Items.CHORUS_FRUIT)
                && !s.isOf(net.minecraft.item.Items.PUFFERFISH);
    }

    private boolean isSkipped(BlockPos p) {
        Long until = skipped.get(p);
        return until != null && until > System.currentTimeMillis();
    }

    /** A block with at least one face open to air - one that can actually be seen and hit. */
    private boolean exposed(BlockPos p) {
        for (Direction d : Direction.values()) {
            BlockState n = mc.world.getBlockState(p.offset(d));
            if (n.isAir() || n.getCollisionShape(mc.world, p.offset(d)).isEmpty()) return true;
        }
        return false;
    }

    /**
     * The best block to dig without moving: in reach and exposed, the highest first (so it never digs out from
     * under a block it still has to take), then the nearest; the block under the feet only when nothing else is.
     */
    /** TopDown when the box is 5+ layers tall and AutoTopDown is on, otherwise whatever Order is set to. */
    private boolean topDown() {
        if (order.getValue() == Order.TopDown) return true;
        return autoTopDown.getValue() && (max().getY() - min().getY() + 1) >= 5;
    }

    /** The highest layer that still holds any minable block; {@code min().getY()-1} when the box is empty. */
    private int topLayerY() {
        BlockPos a = min(), b = max();
        for (int y = b.getY(); y >= a.getY(); y--)
            for (int x = a.getX(); x <= b.getX(); x++)
                for (int z = a.getZ(); z <= b.getZ(); z++)
                    if (minable(new BlockPos(x, y, z))) return y;
        return a.getY() - 1;
    }

    private BlockPos pickInReach() {
        BlockPos a = min(), b = max();
        double r = reach.getValue();
        Vec3d eyes = mc.player.getEyePos();
        BlockPos under = BlockPos.ofFloored(mc.player.getX(), mc.player.getY() - 0.2, mc.player.getZ());
        boolean top = topDown();
        int topY = top ? topLayerY() : 0;
        int rx = (int) Math.ceil(r);
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        int x0 = Math.max(a.getX(), (int) Math.floor(eyes.x) - rx), y0 = Math.max(a.getY(), (int) Math.floor(eyes.y) - rx), z0 = Math.max(a.getZ(), (int) Math.floor(eyes.z) - rx);
        int x1 = Math.min(b.getX(), (int) Math.floor(eyes.x) + rx), y1 = Math.min(b.getY(), (int) Math.floor(eyes.y) + rx), z1 = Math.min(b.getZ(), (int) Math.floor(eyes.z) + rx);
        // outside the box the range is empty - BlockPos.iterate with min > max would count a huge negative
        // product as millions of positions and freeze the game (that was the hang on joining a server)
        if (x0 > x1 || y0 > y1 || z0 > z1) return null;
        for (BlockPos p : BlockPos.iterate(x0, y0, z0, x1, y1, z1)) {
            if (p.equals(under) || !minable(p) || !exposed(p) || isSkipped(p)) continue;
            // top-down: only the current top layer, so a whole layer is cleared before the next one starts
            if (top && p.getY() != topY) continue;
            double d = eyes.squaredDistanceTo(p.toCenterPos());
            if (d > r * r) continue;
            if (d < bestDist) {
                bestDist = d;
                best = p.toImmutable();
            }
        }
        // the block we stand on - only when it is the last thing in reach (never while climbing to a block above)
        boolean climbing = walkTarget != null && walkTarget.getY() > under.getY();
        if (best == null && !climbing && minable(under) && under.getX() >= a.getX() && under.getX() <= b.getX() && under.getY() >= a.getY()
                && under.getY() <= b.getY() && under.getZ() >= a.getZ() && under.getZ() <= b.getZ() && !isSkipped(under)
                && (!top || under.getY() == topY))
            best = under;
        return best;
    }

    /** The nearest minable block of the highest layer that still has one; the block under the feet goes last. */
    private BlockPos pickTarget() {
        BlockPos a = min(), b = max();
        BlockPos under = BlockPos.ofFloored(mc.player.getX(), mc.player.getY() - 0.2, mc.player.getZ());
        Vec3d eyes = mc.player.getEyePos();
        boolean top = topDown();
        int count = 0, topY = a.getY() - 1;
        BlockPos best = null, underCandidate = null;
        double bestDist = Double.MAX_VALUE;
        for (int y = b.getY(); y >= a.getY(); y--)
            for (int x = a.getX(); x <= b.getX(); x++)
                for (int z = a.getZ(); z <= b.getZ(); z++) {
                    BlockPos p = new BlockPos(x, y, z);
                    if (!minable(p)) continue;
                    count++;
                    if (topY < a.getY()) topY = y; // the highest layer that has a block
                    boolean sk = isSkipped(p);
                    // top-down only looks at the top layer; nearest looks at the whole box
                    if (top && y != topY) continue;
                    if (sk) continue;
                    if (p.equals(under)) {
                        if (underCandidate == null) underCandidate = p;
                        continue;
                    }
                    double d = eyes.squaredDistanceTo(p.toCenterPos());
                    if (d < bestDist) {
                        bestDist = d;
                        best = p.toImmutable();
                    }
                }
        if (best == null) best = underCandidate;
        remaining = count;
        return best;
    }

    @EventHandler
    public void onPlayerUpdate(PlayerUpdateEvent e) {
        if (fullNullCheck()) return;
        // another server or world, or far from the box: stop instead of searching a box that is not here
        if (mc.world != lastWorld) {
            if (lastWorld != null) {
                lastWorld = mc.world;
                stop("Zmiana świata/serwera - zatrzymano");
                return;
            }
            lastWorld = mc.world;
        }
        BlockPos boxMin = min(), boxMax = max();
        double cx = MathHelper.clamp(mc.player.getX(), boxMin.getX(), boxMax.getX() + 1), cy = MathHelper.clamp(mc.player.getY(), boxMin.getY(), boxMax.getY() + 1),
                cz = MathHelper.clamp(mc.player.getZ(), boxMin.getZ(), boxMax.getZ() + 1);
        if (mc.player.squaredDistanceTo(cx, cy, cz) > 200 * 200) {
            stop("Za daleko od obszaru (ponad 200 bloków)");
            return;
        }
        breaking = false;
        if (stopHealth.getValue() > 0 && mc.player.getHealth() <= stopHealth.getValue()) {
            stop("Mało HP - zatrzymano");
            return;
        }
        if (eating()) return;
        if (repairing()) return;
        // a full inventory never stops the digging: junk is thrown out to keep room for the good drops, and
        // whatever still does not fit simply stays on the ground
        if (dropJunk.getValue() && !roomForDrops()) dropOneJunkStack();
        boolean targetInReach = target != null && minable(target) && exposed(target)
                && PlayerUtility.squaredDistanceFromEyes(target.toCenterPos()) <= reach.getPow2Value();
        if (!targetInReach) {
            // 1) anything already in reach: dig it from where we stand
            BlockPos near = pickInReach();
            if (near != null) {
                target = near;
                walkTarget = null;
            } else if (walkTarget != null && minable(walkTarget) && !isSkipped(walkTarget)) {
                // 2) still walking to the block chosen earlier: keep going to THAT one
                target = walkTarget;
            } else {
            BlockPos next = pickTarget();
            if (next == null) {
                if (remaining == 0) {
                    // area done: first dig out the bridges we laid, then stop
                    if (removeBridges.getValue() && cleanupBridges()) return;
                    lastStop = "Gotowe - obszar wykopany";
                    Managers.NOTIFICATION.publicity("AutoMine", "Gotowe - obszar wykopany", 3, Notification.Type.SUCCESS);
                    disable();
                } else {
                    releaseKeys(); // only skipped blocks left: wait for them to come off the skip list
                }
                return;
            }
            target = next;
            walkTarget = next;
            }
        }

        double distSq = PlayerUtility.squaredDistanceFromEyes(target.toCenterPos());
        if (distSq > reach.getPow2Value()) {
            if (pathfind.getValue()) navigate(target);
            else walkTowards(target);
            return;
        }
        releaseKeys();
        walkTarget = null;
        path = null;

        // face the block, take the best tool, break it
        Vec3d aim = target.toCenterPos();
        side = sideFacing(target);
        float[] angle = InteractionUtility.calculateAngle(aim);
        if (!turnTowards(angle[0], angle[1])) return; // still turning: hit once the block is in front
        BlockState state = mc.world.getBlockState(target);
        if (autoTool.getValue() && !selectTool(state)) return;
        breaking = true;
        mc.interactionManager.updateBlockBreakingProgress(target, side);
        mc.player.swingHand(Hand.MAIN_HAND);
    }

    // ---------------------------------------------------------------- Pathfinding (Baritone-style)
    /**
     * Plans a real route with A* (walk, step up, drop, dig through, pillar up, dig down) instead of walking in a
     * straight line - so a hole with a block over it is dug or built out of, not walked into forever.
     */
    public final Setting<Boolean> pathfind = new Setting<>("Pathfind", true);
    public final Setting<Boolean> showPath = new Setting<>("ShowPath", true, v -> pathfind.getValue());

    private java.util.List<thunder.hack.utility.player.BotPathfinder.Step> path;
    private int pathIdx;
    private BlockPos pathFor, pathPrev;
    private long pathStepAt, navStart, planFailAt;
    private double navBest;

    private BlockPos feet() {
        return BlockPos.ofFloored(mc.player.getX(), mc.player.getY() + 0.01, mc.player.getZ());
    }

    private boolean hasFiller() {
        var inv = mc.player.getInventory();
        for (int i = 0; i < 36; i++) if (FILL.contains(inv.getStack(i).getItem())) return true;
        return false;
    }

    private boolean plan(BlockPos goal) {
        var r = new thunder.hack.utility.player.BotPathfinder.Request();
        r.start = feet();
        r.target = goal;
        r.reach = reach.getValue();
        r.canPillar = pillar.getValue() && hasFiller();
        r.canBridge = bridge.getValue() && hasFiller();
        r.avoidLava = avoidLava.getValue();
        // never dig out chests, furnaces, spawners... on the way
        r.protectedBlock = p -> mc.world.getBlockEntity(p) != null;
        path = thunder.hack.utility.player.BotPathfinder.find(r);
        pathIdx = 0;
        pathFor = goal;
        pathPrev = r.start;
        pathStepAt = System.currentTimeMillis();
        return path != null && !path.isEmpty();
    }

    private void giveUp(BlockPos pos) {
        skipped.put(pos, System.currentTimeMillis() + 15_000);
        target = null;
        walkTarget = null;
        path = null;
        releaseKeys();
    }

    private void navigate(BlockPos pos) {
        long now = System.currentTimeMillis();
        Vec3d c0 = pos.toCenterPos();
        double dist = mc.player.getEyePos().distanceTo(c0);
        if (!pos.equals(pathFor) || navStart == 0) {
            navStart = now;
            navBest = dist;
        } else if (dist < navBest - 0.5) {
            navBest = dist;
            navStart = now;
        } else if (now - navStart > 5000) {
            // stuck: if the target is above us (we are in a pit), build up toward it before abandoning it
            if (pillar.getValue() && pos.getY() > feet().getY() + 1 && fillerSlot() != -1 && pillarUp()) {
                navStart = now - 4000;
                return;
            }
            // eight seconds without getting any closer: leave this block for a while
            navStart = 0;
            giveUp(pos);
            return;
        }

        if (path == null && pos.equals(pathFor) && now - planFailAt < 1000) {
            walkTowards(pos); // planned and failed a moment ago: do not run the search every tick
            return;
        }
        if (path == null || !pos.equals(pathFor)) {
            if (!plan(pos)) {
                planFailAt = now;
                // no route at all (or nothing to plan with): the old straight walk as a last resort
                path = null;
                pathFor = pos;
                // the target is above us (we fell into a hole / dug a column): build straight up toward it
                if (pillar.getValue() && pos.getY() > feet().getY() + 1 && fillerSlot() != -1 && pillarUp()) return;
                walkTowards(pos);
                return;
            }
        }
        if (pathIdx >= path.size()) {
            path = null; // walked the (partial) route: plan again from here next tick
            releaseKeys();
            return;
        }

        var step = path.get(pathIdx);
        BlockPos feet = feet();
        double hd = Math.hypot(mc.player.getX() - (step.pos().getX() + 0.5), mc.player.getZ() - (step.pos().getZ() + 0.5));
        boolean last = pathIdx == path.size() - 1;
        if (feet.equals(step.pos()) && mc.player.isOnGround() && hd < (last ? 0.35 : 0.65)) {
            pathPrev = step.pos();
            pathIdx++;
            pathStepAt = now;
            if (pathIdx >= path.size()) {
                path = null;
                releaseKeys();
            }
            return;
        }
        // one step taking more than 5 s, or standing somewhere the route does not go: plan again
        if (now - pathStepAt > 5000 || mc.player.isOnGround() && !feet.equals(pathPrev) && !feet.equals(step.pos())
                && !(step.move() == thunder.hack.utility.player.BotPathfinder.Move.Ascend && feet.equals(pathPrev.up()))) {
            path = null;
            releaseKeys();
            return;
        }

        // first clear whatever is in the way of this move
        java.util.List<BlockPos> clear = switch (step.move()) {
            case Traverse -> java.util.List.of(step.pos().up(), step.pos());
            case Ascend -> java.util.List.of(pathPrev.up(2), step.pos().up(), step.pos());
            case Pillar -> java.util.List.of(pathPrev.up(2));
            case DigDown -> java.util.List.of(step.pos());
            default -> java.util.List.of();
        };
        for (BlockPos b : clear)
            if (!thunder.hack.utility.player.BotPathfinder.passable(mc.world, b)) {
                releaseKeys();
                mineOnTheWay(b);
                return;
            }

        switch (step.move()) {
            case Pillar -> {
                if (!pillarUp()) {
                    path = null; // ran out of blocks: plan without pillaring
                    giveUp(pos);
                }
            }
            case DigDown -> releaseKeys(); // the floor is gone: just fall into it
            case Bridge -> {
                BlockPos support = step.pos().down();
                if (!thunder.hack.utility.player.BotPathfinder.floor(mc.world, support)) {
                    if (!bridgePlace(support)) { path = null; giveUp(pos); }
                    return;
                }
                Vec3d to = step.pos().toCenterPos();
                double dx = to.x - mc.player.getX(), dz = to.z - mc.player.getZ();
                turnTowards((float) (MathHelper.atan2(dz, dx) * 57.29577951308232) - 90f, 15f);
                moveForward = true;
                moveJump = false;
            }
            default -> {
                Vec3d to = step.pos().toCenterPos();
                double dx = to.x - mc.player.getX(), dz = to.z - mc.player.getZ();
                turnTowards((float) (MathHelper.atan2(dz, dx) * 57.29577951308232) - 90f, 15f);
                moveForward = true;
                // once up on the target block, stop jumping - just walk onto its centre, else it bounces on the edge
                boolean onTarget = feet.equals(step.pos());
                moveJump = mc.player.isOnGround() && !onTarget
                        && (step.move() == thunder.hack.utility.player.BotPathfinder.Move.Ascend || mc.player.horizontalCollision);
            }
        }
    }

    /** Blocks placed to bridge gaps, so they can be dug out again at the end. */
    private final java.util.Set<BlockPos> bridges = new java.util.HashSet<>();

    /** Puts one filler block at a gap floor by clicking the side of a solid block next to it. */
    private boolean bridgePlace(BlockPos support) {
        int slot = fillerSlot();
        if (slot == -1) return false;
        breaking = false;
        releaseKeys();
        Direction face = null;
        BlockPos against = null;
        for (Direction d : Direction.values()) {
            if (d == Direction.UP) continue;
            BlockPos nb = support.offset(d);
            if (thunder.hack.utility.player.BotPathfinder.floor(mc.world, nb)) {
                against = nb;
                face = d.getOpposite();
                break;
            }
        }
        if (against == null) return true;
        Vec3d hit = Vec3d.ofCenter(against).add(face.getOffsetX() * 0.5, face.getOffsetY() * 0.5, face.getOffsetZ() * 0.5);
        float[] angle = InteractionUtility.calculateAngle(hit);
        if (!turnTowards(angle[0], angle[1])) return true;
        mc.player.getInventory().setSelectedSlot(slot);
        mc.interactionManager.interactBlock(mc.player, Hand.MAIN_HAND, new net.minecraft.util.hit.BlockHitResult(hit, face, against, false));
        mc.player.swingHand(Hand.MAIN_HAND);
        bridges.add(support.toImmutable());
        return true;
    }

    /** Digs out the filler blocks placed to cross gaps, never knocking itself into a chasm. @return true while busy */
    private boolean cleanupBridges() {
        bridges.removeIf(p -> thunder.hack.utility.player.BotPathfinder.passable(mc.world, p));
        if (bridges.isEmpty()) return false;
        BlockPos feet = BlockPos.ofFloored(mc.player.getX(), mc.player.getY() + 0.01, mc.player.getZ());
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        for (BlockPos p : bridges) {
            boolean safe = !p.equals(feet) || thunder.hack.utility.player.BotPathfinder.floor(mc.world, p.down());
            if (!safe) continue;
            double d = PlayerUtility.squaredDistanceFromEyes(p.toCenterPos());
            if (d <= reach.getPow2Value() && exposed(p) && d < bestDist) {
                bestDist = d;
                best = p;
            }
        }
        if (best != null) {
            breaking = true;
            float[] angle = InteractionUtility.calculateAngle(best.toCenterPos());
            if (!turnTowards(angle[0], angle[1])) return true;
            mc.interactionManager.updateBlockBreakingProgress(best, sideFacing(best));
            mc.player.swingHand(Hand.MAIN_HAND);
            return true;
        }
        BlockPos nearest = null;
        double nd = Double.MAX_VALUE;
        for (BlockPos p : bridges) {
            double d = mc.player.squaredDistanceTo(p.toCenterPos());
            if (d < nd) { nd = d; nearest = p; }
        }
        if (nearest != null) {
            if (pathfind.getValue()) navigate(nearest);
            else walkTowards(nearest);
            return true;
        }
        return false;
    }

    /** Breaks a block that stands in the route (not one of the box's targets - just in the way). */
    private void mineOnTheWay(BlockPos b) {
        float[] angle = InteractionUtility.calculateAngle(b.toCenterPos());
        if (!turnTowards(angle[0], angle[1])) return;
        BlockState state = mc.world.getBlockState(b);
        if (autoTool.getValue() && !selectTool(state)) return;
        breaking = true;
        mc.interactionManager.updateBlockBreakingProgress(b, sideFacing(b));
        mc.player.swingHand(Hand.MAIN_HAND);
    }

    private Direction sideFacing(BlockPos pos) {
        Vec3d eyes = mc.player.getEyePos();
        Vec3d c = pos.toCenterPos();
        return Direction.getFacing(eyes.x - c.x, eyes.y - c.y, eyes.z - c.z);
    }

    private void walkTowards(BlockPos pos) {
        Vec3d to = pos.toCenterPos();
        double dx = to.x - mc.player.getX(), dz = to.z - mc.player.getZ();
        double horiz = Math.sqrt(dx * dx + dz * dz);
        long now = System.currentTimeMillis();
        // the block is above and close: walking will not get there (down a hole) - build up under ourselves instead
        double eyeGap = to.y - mc.player.getEyeY();
        if (pillar.getValue() && eyeGap > reach.getValue() - 1.0 && horiz < reach.getValue() + 1.5) {
            progressTarget = pos;
            walkStart = now;
            if (pillarUp()) return;
        }
        if (!pos.equals(progressTarget)) {
            progressTarget = pos;
            walkStart = now;
            walkBestDist = horiz;
        } else if (horiz < walkBestDist - 0.3) {
            walkBestDist = horiz;
            walkStart = now;
        } else if (now - walkStart > 3500) {
            // stuck under a block it cannot walk to (fell in a hole): build up first, skip only if that is impossible
            if (pillar.getValue() && to.y > mc.player.getY() + 1.5 && pillarUp()) return;
            // no progress for 3.5 s: leave this block for a while and take another one
            skipped.put(pos, now + 15_000);
            target = null;
            walkTarget = null;
            releaseKeys();
            return;
        }
        turnTowards((float) (MathHelper.atan2(dz, dx) * 57.29577951308232) - 90f, 20f);
        // a gap ahead (nothing to stand on 1 and 2 blocks down): bridge it instead of walking off
        Vec3d ahead = mc.player.getEntityPos().add(Vec3d.fromPolar(0, mc.player.getYaw()).multiply(0.8));
        BlockPos aheadFeet = BlockPos.ofFloored(ahead.x, mc.player.getY() - 0.5, ahead.z);
        boolean gap = thunder.hack.utility.player.BotPathfinder.passable(mc.world, aheadFeet.down())
                && thunder.hack.utility.player.BotPathfinder.passable(mc.world, aheadFeet.down(2));
        if (gap && mc.player.isOnGround()) {
            if (bridge.getValue() && fillerSlot() != -1 && bridgePlace(aheadFeet.down())) return;
            skipped.put(pos, now + 15_000);
            target = null;
            walkTarget = null;
            releaseKeys();
            return;
        }
        moveForward = true;
        moveJump = mc.player.horizontalCollision && mc.player.isOnGround();
    }

    /** Turns at most TurnSpeed degrees a tick; true once within a few degrees of the block. */
    private boolean turnTowards(float yaw, float pitch) {
        float dy = MathHelper.wrapDegrees(yaw - mc.player.getYaw()), dp = pitch - mc.player.getPitch();
        float step = turnSpeed.getValue();
        mc.player.setYaw(mc.player.getYaw() + MathHelper.clamp(dy, -step, step));
        mc.player.setPitch(MathHelper.clamp(mc.player.getPitch() + MathHelper.clamp(dp, -step, step), -90f, 90f));
        return Math.abs(dy) <= step + 6f && Math.abs(dp) <= step + 6f;
    }

    private boolean worn(ItemStack s) {
        return s.isDamageable() && s.getMaxDamage() - s.getDamage() <= minDurability.getValue();
    }

    /**
     * The fastest hotbar tool that still has more than MinDurability left. A worn tool is never used: when the
     * block needs a tool and only worn ones are left, digging stops instead of breaking the pickaxe.
     * @return false when it stopped
     */
    private boolean selectTool(BlockState state) {
        int best = -1;
        float bestSpeed = 1f;
        boolean wornOnly = false;
        for (int i = 0; i < 9; i++) {
            ItemStack s = mc.player.getInventory().getStack(i);
            float speed = s.getMiningSpeedMultiplier(state);
            if (speed <= 1f) continue;
            if (worn(s)) {
                wornOnly = true;
                continue;
            }
            if (speed > bestSpeed) {
                bestSpeed = speed;
                best = i;
            }
        }
        // a better tool (shovel for gravel, pickaxe for stone, axe for wood...) still in the backpack: swap it into
        // the hand slot; it is in hand from the next tick on
        int invBest = -1;
        for (int i = 9; i < 36; i++) {
            ItemStack s = mc.player.getInventory().getStack(i);
            float speed = s.getMiningSpeedMultiplier(state);
            if (speed <= 1f || worn(s)) continue;
            if (speed > bestSpeed) {
                bestSpeed = speed;
                invBest = i;
            }
        }
        if (invBest != -1 && mc.currentScreen == null) {
            int hand = best != -1 ? best : mc.player.getInventory().getSelectedSlot();
            mc.player.getInventory().setSelectedSlot(hand);
            mc.interactionManager.clickSlot(mc.player.playerScreenHandler.syncId, invBest, hand,
                    net.minecraft.screen.slot.SlotActionType.SWAP, mc.player);
            return true;
        }
        if (best != -1) {
            if (best != mc.player.getInventory().getSelectedSlot()) mc.player.getInventory().setSelectedSlot(best);
            return true;
        }
        if (wornOnly) {
            stop("Narzędzie ma " + minDurability.getValue() + " wytrzymałości - zatrzymano");
            return false;
        }
        // nothing helps (dirt by hand is fine) - but never swing a worn tool at it
        if (worn(mc.player.getMainHandStack())) {
            for (int i = 0; i < 9; i++)
                if (!worn(mc.player.getInventory().getStack(i))) {
                    mc.player.getInventory().setSelectedSlot(i);
                    return true;
                }
            stop("Narzędzie ma " + minDurability.getValue() + " wytrzymałości - zatrzymano");
            return false;
        }
        return true;
    }

    /** Why it last stopped by itself (shown in the editor, where the notification is hidden under the screen). */
    public String lastStop = "";

    private static final java.util.Set<net.minecraft.item.Item> JUNK = java.util.Set.of(
            net.minecraft.item.Items.COBBLESTONE, net.minecraft.item.Items.COBBLED_DEEPSLATE, net.minecraft.item.Items.DIRT,
            net.minecraft.item.Items.GRAVEL, net.minecraft.item.Items.TUFF, net.minecraft.item.Items.DIORITE, net.minecraft.item.Items.ANDESITE,
            net.minecraft.item.Items.GRANITE, net.minecraft.item.Items.NETHERRACK, net.minecraft.item.Items.STONE, net.minecraft.item.Items.DEEPSLATE,
            net.minecraft.item.Items.SAND, net.minecraft.item.Items.CALCITE, net.minecraft.item.Items.FLINT, net.minecraft.item.Items.BLACKSTONE,
            net.minecraft.item.Items.BASALT, net.minecraft.item.Items.SMOOTH_BASALT, net.minecraft.item.Items.COARSE_DIRT, net.minecraft.item.Items.SOUL_SOIL);

    /** Throws out one junk stack from the backpack (or the hotbar if needed). @return true when one went */
    private boolean dropOneJunkStack() {
        if (mc.currentScreen != null) return false;
        var inv = mc.player.getInventory();
        for (int pass = 0; pass < 2; pass++)
            for (int i = pass == 0 ? 9 : 0; i < (pass == 0 ? 36 : 9); i++) {
                if (i == inv.getSelectedSlot() || !JUNK.contains(inv.getStack(i).getItem())) continue;
                int handlerSlot = i < 9 ? 36 + i : i;
                mc.interactionManager.clickSlot(mc.player.playerScreenHandler.syncId, handlerSlot, 1,
                        net.minecraft.screen.slot.SlotActionType.THROW, mc.player);
                return true;
            }
        return false;
    }

    /** A free slot, or a stack the next drop can still go on (stone -> cobblestone, deepslate -> cobbled deepslate). */
    private boolean roomForDrops() {
        var inv = mc.player.getInventory();
        if (inv.getEmptySlot() != -1) return true;
        if (target == null) return true; // nothing picked yet: decide once there is a block
        net.minecraft.item.Item block = mc.world.getBlockState(target).getBlock().asItem();
        net.minecraft.item.Item drop = block == net.minecraft.item.Items.STONE ? net.minecraft.item.Items.COBBLESTONE
                : block == net.minecraft.item.Items.DEEPSLATE ? net.minecraft.item.Items.COBBLED_DEEPSLATE : block;
        for (int i = 0; i < 36; i++) {
            ItemStack s = inv.getStack(i);
            if ((s.isOf(drop) || s.isOf(block)) && s.getCount() < s.getMaxCount()) return true;
        }
        return false;
    }

    private void stop(String why) {
        lastStop = why;
        thunder.hack.ThunderHack.LOGGER.info("[AutoMine] stopped: {}", why);
        Managers.NOTIFICATION.publicity("AutoMine", why, 4, Notification.Type.WARNING);
        disable();
    }

    @Override
    public void onRender3D(MatrixStack stack) {
        if (!showBox.getValue() || fullNullCheck()) return;
        BlockPos a = min(), b = max();
        Box area = new Box(a.getX(), a.getY(), a.getZ(), b.getX() + 1, b.getY() + 1, b.getZ() + 1);
        java.awt.Color c = HudEditor.getColor(0);
        Render3DEngine.drawBoxOutline(area, c, 2f);
        if (target != null) {
            Render3DEngine.drawBoxOutline(new Box(target), java.awt.Color.WHITE, 2f);
            Render3DEngine.drawFilledBox(stack, new Box(target), Render2DEngine.injectAlpha(c, 70));
        }
        var p = path;
        if (showPath.getValue() && p != null)
            for (int i = pathIdx; i < p.size(); i++) {
                BlockPos s = p.get(i).pos();
                Render3DEngine.drawFilledBox(stack, new Box(s.getX() + 0.35, s.getY(), s.getZ() + 0.35, s.getX() + 0.65, s.getY() + 0.12, s.getZ() + 0.65),
                        Render2DEngine.injectAlpha(c, 160));
            }
    }

    @Override
    public String getDisplayInfo() {
        return isEnabled() && total > 0 ? (total - remaining) + "/" + total : null;
    }
}
