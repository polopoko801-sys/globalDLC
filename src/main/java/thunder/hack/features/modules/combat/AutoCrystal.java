package thunder.hack.features.modules.combat;

import meteordevelopment.orbit.EventHandler;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.entity.decoration.EndCrystalEntity;
import net.minecraft.entity.mob.MagmaCubeEntity;
import net.minecraft.entity.mob.SlimeEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Items;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import thunder.hack.events.impl.EventSync;
import thunder.hack.features.modules.Module;
import thunder.hack.setting.Setting;

/**
 * BKClient's Auto Crystal (BKClient, MIT, bkubiakdev): places and breaks end crystals where you look - a crystal
 * on the obsidian / bedrock under the crosshair, and the crystal under the crosshair gets hit. The pace is a random
 * delay, so the clicks are not evenly spaced.
 */
public final class AutoCrystal extends Module {
    public AutoCrystal() {
        super("AutoCrystal", Category.COMBAT);
    }

    private final Setting<Float> minDelay = new Setting<>("Min Delay", 30f, 0f, 300f);
    private final Setting<Float> maxDelay = new Setting<>("Max Delay", 50f, 0f, 300f);
    private final Setting<Boolean> silentSwap = new Setting<>("Silent Swap", false);
    private final Setting<Boolean> headBob = new Setting<>("Head Bob", false);
    private final Setting<Boolean> inAir = new Setting<>("In Air", false);
    private final Setting<Boolean> switchOnEnable = new Setting<>("Switch", false);
    private final Setting<Boolean> damageTick = new Setting<>("Damage Tick", false);
    private final Setting<Boolean> pauseOnKill = new Setting<>("Pause On Kill", false);

    // Attempt tracking in CrystalManager: how many misses before a crystal or a spot counts as blocked.
    public final Setting<Boolean> breakFailsafe = new Setting<>("Break Failsafe", true);
    public final Setting<Boolean> placeFailsafe = new Setting<>("Place Failsafe", true);
    public final Setting<Integer> attempts = new Setting<>("Attempts", 3, 1, 10);
    /** Damage the last candidate was worth; Breaker reads it to pick the weakest obsidian. NaN until computed. */
    public float renderDamage = Float.NaN;

    private final BkCombatKit.Aimed aimed = new BkCombatKit.Aimed();
    private long nextAt;
    private BlockPos placedOn;
    /** The enemy the crystals are for (the nearest one) - read by TargetHud, HealthIndicator, SoundFX, PearlChaser. */
    public static PlayerEntity target;

    @Override
    public void onEnable() {
        nextAt = 0L;
        placedOn = null;
        aimed.clear();
        if (switchOnEnable.getValue() && BkCombatKit.ready()) BkCombatKit.selectSlot(BkCombatKit.hotbar(Items.END_CRYSTAL));
    }

    @Override
    public void onDisable() {
        target = null;
        placedOn = null;
        aimed.clear();
    }

    @Override
    public void onUpdate() {
        if (!BkCombatKit.canAct() || aimed.busy()) return;
        long now = System.currentTimeMillis();
        var player = mc.player;
        if (now < nextAt || player.isUsingItem() || (!player.isOnGround() && !inAir.getValue())) return;
        PlayerEntity enemy = BkCombatKit.nearestEnemy(10.0);
        target = enemy;
        if (pauseOnKill.getValue() && enemy != null && enemy.getHealth() <= 0f) return;

        boolean mayBreak = !damageTick.getValue() || enemy == null || enemy.hurtTime == 0;
        HitResult target = mc.crosshairTarget;
        if (mayBreak && target instanceof EntityHitResult entityHit && breakable(entityHit.getEntity())) {
            BkCombatKit.attack(entityHit.getEntity());
            placedOn = null;
            pace();
            return;
        }
        if (mayBreak && headBob.getValue() && !(target instanceof EntityHitResult) && headBob()) return;
        if (target instanceof BlockHitResult blockHit && place(blockHit)) pace();
    }

    @EventHandler
    public void onSync(EventSync event) {
        aimed.sync(event);
    }

    private boolean breakable(Entity entity) {
        return entity instanceof EndCrystalEntity || entity instanceof SlimeEntity || entity instanceof MagmaCubeEntity;
    }

    /** Silently turns to a crystal above the block under the crosshair (or the one just placed on) and hits it. */
    private boolean headBob() {
        BlockPos base = placedOn;
        if (base == null && mc.crosshairTarget instanceof BlockHitResult hit) base = hit.getBlockPos();
        if (base == null) return false;
        Box area = new Box(base.up()).expand(0.5);
        for (EndCrystalEntity crystal : mc.world.getEntitiesByClass(EndCrystalEntity.class, area, e -> true)) {
            if (mc.player.distanceTo(crystal) > 4.5f) continue;
            aimed.request(crystal.getBoundingBox().getCenter(), () -> {
                if (crystal.isAlive() && crystal.getBoundingBox().expand(0.1).raycast(mc.player.getEyePos(), BkCombatKit.lookEnd(4.5)).isPresent())
                    BkCombatKit.attack(crystal);
                placedOn = null;
            });
            pace();
            return true;
        }
        return false;
    }

    private boolean place(BlockHitResult hit) {
        var world = mc.world;
        var state = world.getBlockState(hit.getBlockPos());
        if ((!state.isOf(Blocks.OBSIDIAN) && !state.isOf(Blocks.BEDROCK)) || hit.getSide() != Direction.UP) return false;
        BlockPos above = hit.getBlockPos().up();
        if (!world.isAir(above) || !world.isAir(above.up())) return false;
        if (!world.getOtherEntities(null, new Box(above).stretch(0.0, 1.0, 0.0), e -> !e.isSpectator()).isEmpty()) return false;

        Hand hand;
        int restore = -1;
        if (mc.player.getOffHandStack().isOf(Items.END_CRYSTAL)) {
            hand = Hand.OFF_HAND;
        } else if (BkCombatKit.holding(Items.END_CRYSTAL)) {
            hand = Hand.MAIN_HAND;
        } else if (silentSwap.getValue() && BkCombatKit.hotbar(Items.END_CRYSTAL) >= 0) {
            hand = Hand.MAIN_HAND;
            restore = mc.player.getInventory().selectedSlot;
            BkCombatKit.selectSlot(BkCombatKit.hotbar(Items.END_CRYSTAL));
        } else {
            return false;
        }
        try {
            if (mc.interactionManager.interactBlock(mc.player, hand, hit).isAccepted()) {
                mc.player.swingHand(hand);
                placedOn = hit.getBlockPos();
            }
        } finally {
            if (restore >= 0) BkCombatKit.selectSlot(restore);
        }
        return true;
    }

    /** Holds off placing and breaking for a moment (Phase uses it while it pearls). */
    public void pause() {
        nextAt = System.currentTimeMillis() + 1000L;
    }

    /** True when an end crystal already occupies that block, so placing again would only waste the crystal. */
    public boolean isPositionBlockedByCrystal(BlockPos pos) {
        if (mc.world == null || pos == null) return false;
        Box box = new Box(pos);
        for (Entity entity : mc.world.getEntities())
            if (entity instanceof EndCrystalEntity && entity.isAlive() && box.contains(entity.getEntityPos()))
                return true;
        return false;
    }

    /**
     * The block hit for that spot, or null when the line from the eyes does not reach it (out of range, or
     * another block is in the way) - which is what Breaker asks before it simulates a block away.
     */
    public BlockHitResult getInteractResult(BlockPos pos, Vec3d hitVec) {
        if (mc.player == null || mc.world == null || pos == null || hitVec == null) return null;
        HitResult result = mc.world.raycast(new RaycastContext(mc.player.getEyePos(), hitVec,
                RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, mc.player));
        if (result.getType() != HitResult.Type.BLOCK) return null;
        BlockHitResult hit = (BlockHitResult) result;
        return pos.equals(hit.getBlockPos()) ? hit : null;
    }

    private void pace() {
        nextAt = System.currentTimeMillis() + BkCombatKit.randomDelay(minDelay.getValue(), maxDelay.getValue());
    }
}
