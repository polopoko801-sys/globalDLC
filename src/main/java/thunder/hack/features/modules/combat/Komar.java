package thunder.hack.features.modules.combat;

import meteordevelopment.orbit.EventHandler;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.projectile.FireworkRocketEntity;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.HandSwingC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractItemC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateSelectedSlotC2SPacket;
import net.minecraft.util.Hand;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import thunder.hack.core.Managers;
import thunder.hack.events.impl.EventSync;
import thunder.hack.events.impl.PlayerUpdateEvent;
import thunder.hack.features.modules.Module;
import thunder.hack.setting.Setting;
import thunder.hack.utility.player.InventoryUtility;
import thunder.hack.utility.player.InteractionUtility;

/**
 * Komar ("mosquito"): elytra combat. While you glide it picks the nearest player, steers the flight at where that
 * player is about to be, fires a rocket from the hotbar when the target pulls away (or you slow down), and hits
 * whenever it is in reach and the attack cooldown is charged. Does nothing on foot.
 */
public final class Komar extends Module {
    public Komar() {
        super("Komar", Category.COMBAT);
    }

    private final Setting<Float> searchRange = new Setting<>("SearchRange", 48f, 8f, 128f);
    private final Setting<Float> attackRange = new Setting<>("AttackRange", 3.1f, 2f, 4.5f);
    private final Setting<Float> turnSpeed = new Setting<>("TurnSpeed", 25f, 5f, 180f);
    private final Setting<Boolean> predict = new Setting<>("Predict", true);
    private final Setting<Boolean> fireworks = new Setting<>("Fireworks", true);
    private final Setting<Integer> fireworkDelay = new Setting<>("FireworkDelay", 1100, 300, 4000, v -> fireworks.getValue());
    private final Setting<Float> boostDistance = new Setting<>("BoostDistance", 6f, 2f, 30f, v -> fireworks.getValue());
    private final Setting<Float> minSpeed = new Setting<>("MinSpeed", 1.2f, 0.3f, 3f, v -> fireworks.getValue());
    private final Setting<Float> cooldown = new Setting<>("Cooldown", 0.92f, 0.5f, 1f);
    private final Setting<Boolean> invisibles = new Setting<>("Invisibles", false);

    private PlayerEntity target;
    private long lastFirework;

    @Override
    public void onDisable() {
        target = null;
    }

    @Override
    public String getDisplayInfo() {
        return target == null ? null : target.getName().getString();
    }

    private boolean gliding() {
        return mc.player.isGliding() && mc.player.getEquippedStack(EquipmentSlot.CHEST).getItem() == Items.ELYTRA;
    }

    /** Start of the player's tick, before it moves: pick the target and turn the flight towards it. */
    @EventHandler
    public void onUpdate(PlayerUpdateEvent e) {
        if (fullNullCheck() || !gliding()) {
            target = null;
            return;
        }
        target = findTarget();
        if (target == null) return;

        Vec3d aim = aimPoint(target);
        float[] want = angles(mc.player.getEyePos(), aim);
        float step = turnSpeed.getValue();
        float yaw = mc.player.getYaw() + MathHelper.clamp(MathHelper.wrapDegrees(want[0] - mc.player.getYaw()), -step, step);
        float pitch = MathHelper.clamp(mc.player.getPitch() + MathHelper.clamp(want[1] - mc.player.getPitch(), -step, step), -90f, 90f);
        mc.player.setYaw(yaw);
        mc.player.setPitch(pitch);

        if (fireworks.getValue()) boostIfNeeded(aim);
    }

    /** The movement packet: hit first, so the attack goes out with the rotation it was aimed with. */
    @EventHandler
    public void onSync(EventSync e) {
        if (target == null || fullNullCheck() || !gliding()) return;
        if (!target.isAlive() || mc.player.distanceTo(target) > attackRange.getValue()) return;
        if (mc.player.getAttackCooldownProgress(0.5f) < cooldown.getValue()) return;
        mc.interactionManager.attackEntity(mc.player, target);
        mc.player.swingHand(Hand.MAIN_HAND);
    }

    private PlayerEntity findTarget() {
        PlayerEntity best = null;
        double bestDist = searchRange.getValue() * searchRange.getValue();
        for (PlayerEntity p : mc.world.getPlayers()) {
            if (p == mc.player || !p.isAlive() || p.isSpectator() || p.isCreative()) continue;
            if (Managers.FRIEND.isFriend(p)) continue;
            if (p.isInvisible() && !invisibles.getValue()) continue;
            if (thunder.hack.features.modules.render.Pets.isPet(p) || p.getId() == -1337420) continue;
            double d = mc.player.squaredDistanceTo(p);
            if (d < bestDist) {
                bestDist = d;
                best = p;
            }
        }
        return best;
    }

    /** The target's chest, moved ahead by its velocity for as many ticks as it takes us to get there. */
    private Vec3d aimPoint(PlayerEntity t) {
        Vec3d chest = t.getEntityPos().add(0, t.getHeight() * 0.6, 0);
        if (!predict.getValue()) return chest;
        Vec3d tv = t.getEntityPos().subtract(t.lastRenderX, t.lastRenderY, t.lastRenderZ);
        double closing = Math.max(0.5, mc.player.getVelocity().length());
        double ticks = MathHelper.clamp(mc.player.getEyePos().distanceTo(chest) / closing, 0, 10);
        return chest.add(tv.multiply(ticks));
    }

    /** A rocket when the target is far enough and we are slow, never while one of ours is still burning. */
    private void boostIfNeeded(Vec3d aim) {
        if (System.currentTimeMillis() - lastFirework < fireworkDelay.getValue()) return;
        double dist = mc.player.getEyePos().distanceTo(aim);
        double speed = mc.player.getVelocity().length();
        if (dist < boostDistance.getValue() && speed >= minSpeed.getValue()) return;
        if (speed >= minSpeed.getValue() * 1.6) return;
        for (var entity : mc.world.getEntities())
            if (entity instanceof FireworkRocketEntity rocket && rocket.getOwner() == mc.player && rocket.isAlive()) return;

        int slot = InventoryUtility.findItemInHotBar(Items.FIREWORK_ROCKET).slot();
        if (slot == -1) return;
        lastFirework = System.currentTimeMillis();
        int original = mc.player.getInventory().selectedSlot;
        if (slot != original) mc.player.networkHandler.sendPacket(new UpdateSelectedSlotC2SPacket(slot));
        float yaw = mc.player.getYaw(), pitch = mc.player.getPitch();
        InteractionUtility.sendSequencedPacket(id -> new PlayerInteractItemC2SPacket(Hand.MAIN_HAND, id, yaw, pitch));
        mc.player.networkHandler.sendPacket(new HandSwingC2SPacket(Hand.MAIN_HAND));
        if (slot != original) mc.player.networkHandler.sendPacket(new UpdateSelectedSlotC2SPacket(original));
    }

    private static float[] angles(Vec3d from, Vec3d to) {
        double dx = to.x - from.x, dy = to.y - from.y, dz = to.z - from.z;
        double h = Math.sqrt(dx * dx + dz * dz);
        float yaw = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90f;
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, h));
        return new float[]{yaw, pitch};
    }
}
