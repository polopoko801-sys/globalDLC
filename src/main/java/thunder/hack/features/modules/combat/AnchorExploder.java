package thunder.hack.features.modules.combat;

import meteordevelopment.orbit.EventHandler;
import net.minecraft.block.Blocks;
import net.minecraft.block.RespawnAnchorBlock;
import net.minecraft.item.Items;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import thunder.hack.events.impl.EventSync;
import thunder.hack.features.modules.Module;
import thunder.hack.setting.Setting;

/**
 * BKClient's Anchor Exploder (BKClient, MIT, bkubiakdev): explodes the respawn anchors around you without having
 * to look at them - the nearest anchor in reach that you can see is turned to silently and used. With Auto Charge
 * an empty anchor (one you just placed) is first charged with glowstone from the hotbar; an anchor only explodes
 * when used with something other than glowstone, so after charging the hand goes back to the item held before.
 * Does nothing where anchors are spawn points (the Nether).
 */
public final class AnchorExploder extends Module {
    public AnchorExploder() {
        super("AnchorExploder", Category.COMBAT);
    }

    private final Setting<Float> minDelay = new Setting<>("Min Delay", 30f, 0f, 300f);
    private final Setting<Float> maxDelay = new Setting<>("Max Delay", 50f, 0f, 300f);
    private final Setting<Boolean> silentAim = new Setting<>("Silent Aim", true);
    private final Setting<Float> range = new Setting<>("Range", 4.5f, 2f, 5.5f, v -> silentAim.getValue());
    private final Setting<Boolean> autoCharge = new Setting<>("Auto Charge", true);

    private final BkCombatKit.Aimed aimed = new BkCombatKit.Aimed();
    private long nextAt;
    /** The slot held before glowstone was taken, so the hand goes back to it. */
    private int returnSlot = -1;

    @Override
    public void onDisable() {
        aimed.clear();
    }

    @Override
    public void onUpdate() {
        if (!BkCombatKit.canAct() || aimed.busy()) return;
        if (System.currentTimeMillis() < nextAt) return;
        var player = mc.player;
        if (player.isUsingItem() && BkCombatKit.holding(Items.SHIELD)) return;
        // anchors are spawn points (no explosion) in the Nether - 1.21.11 moved that flag into environment attributes
        if (mc.world.getRegistryKey() == net.minecraft.world.World.NETHER) return;
        BlockHitResult hit = silentAim.getValue() ? nearestVisibleAnchor() : crosshairAnchor();
        if (hit == null) return;

        boolean empty = mc.world.getBlockState(hit.getBlockPos()).get(RespawnAnchorBlock.CHARGES) == 0;
        if (empty && (!autoCharge.getValue() || BkCombatKit.hotbar(Items.GLOWSTONE) < 0)) return;
        if (!empty && BkCombatKit.holding(Items.GLOWSTONE)) {
            // glowstone would only charge it further: take a different item first, explode on the next pass
            BkCombatKit.selectSlot(explodeSlot());
            pace();
            return;
        }
        if (!silentAim.getValue()) {
            // without Silent Aim only the anchor under the crosshair is used, straight away
            interact(hit, empty);
            pace();
            return;
        }
        BlockPos pos = hit.getBlockPos();
        aimed.request(hit.getPos(), () -> use(pos, empty));
        pace();
    }

    @EventHandler
    public void onSync(EventSync event) {
        aimed.sync(event);
    }

    private void use(BlockPos pos, boolean empty) {
        if (!BkCombatKit.ready() || !mc.world.getBlockState(pos).isOf(Blocks.RESPAWN_ANCHOR)) return;
        // the block face the rotation sent to the server really points at
        Vec3d eye = mc.player.getEyePos();
        BlockHitResult hit = mc.world.raycast(new RaycastContext(eye, BkCombatKit.lookEnd(range.getValue() + 0.5),
                RaycastContext.ShapeType.OUTLINE, RaycastContext.FluidHandling.NONE, mc.player));
        if (hit.getType() != HitResult.Type.BLOCK || !hit.getBlockPos().equals(pos)) return;
        interact(hit, empty);
    }

    /** Charges an empty anchor with glowstone (then back to the earlier item) or explodes a charged one. */
    private void interact(BlockHitResult hit, boolean empty) {
        var player = mc.player;
        if (empty) {
            int glowstone = BkCombatKit.hotbar(Items.GLOWSTONE);
            if (glowstone < 0) return;
            if (!BkCombatKit.holding(Items.GLOWSTONE)) returnSlot = player.getInventory().selectedSlot;
            BkCombatKit.selectSlot(glowstone);
            mc.interactionManager.interactBlock(player, Hand.MAIN_HAND, hit);
            player.swingHand(Hand.MAIN_HAND);
            BkCombatKit.selectSlot(explodeSlot());
        } else {
            mc.interactionManager.interactBlock(player, Hand.MAIN_HAND, hit);
            player.swingHand(Hand.MAIN_HAND);
        }
    }

    private BlockHitResult crosshairAnchor() {
        return mc.crosshairTarget instanceof BlockHitResult hit
                && mc.world.getBlockState(hit.getBlockPos()).isOf(Blocks.RESPAWN_ANCHOR) ? hit : null;
    }

    /** The closest anchor in reach with a face you can see, as the hit to aim at. */
    private BlockHitResult nearestVisibleAnchor() {
        var player = mc.player;
        var world = mc.world;
        Vec3d eye = player.getEyePos();
        double reach = range.getValue();
        int r = (int) Math.ceil(reach);
        BlockPos center = player.getBlockPos();
        BlockHitResult best = null;
        double bestDistance = Double.MAX_VALUE;
        for (BlockPos pos : BlockPos.iterate(center.add(-r, -r, -r), center.add(r, r, r))) {
            if (!world.getBlockState(pos).isOf(Blocks.RESPAWN_ANCHOR)) continue;
            for (Direction face : Direction.values()) {
                Vec3d point = Vec3d.ofCenter(pos).add(Vec3d.of(face.getVector()).multiply(0.5));
                double distance = eye.distanceTo(point);
                if (distance > reach || distance >= bestDistance) continue;
                Vec3d beyond = point.add(point.subtract(eye).normalize().multiply(0.01));
                BlockHitResult seen = world.raycast(new RaycastContext(eye, beyond, RaycastContext.ShapeType.OUTLINE,
                        RaycastContext.FluidHandling.NONE, player));
                if (seen.getType() == HitResult.Type.BLOCK && seen.getBlockPos().equals(pos) && seen.getSide() == face) {
                    best = seen;
                    bestDistance = distance;
                }
            }
        }
        return best;
    }

    private void pace() {
        nextAt = System.currentTimeMillis() + BkCombatKit.randomDelay(minDelay.getValue(), maxDelay.getValue());
    }

    /** The slot to explode with: the one held before the glowstone, or the first hotbar slot that is not glowstone. */
    private int explodeSlot() {
        var inventory = mc.player.getInventory();
        if (returnSlot >= 0 && !inventory.getStack(returnSlot).isOf(Items.GLOWSTONE)) return returnSlot;
        int other = BkCombatKit.hotbar(stack -> !stack.isOf(Items.GLOWSTONE));
        return other >= 0 ? other : inventory.selectedSlot;
    }
}
