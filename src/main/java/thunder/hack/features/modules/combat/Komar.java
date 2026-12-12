package thunder.hack.features.modules.combat;

import meteordevelopment.orbit.EventHandler;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.projectile.FireworkRocketEntity;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.HandSwingC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractItemC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateSelectedSlotC2SPacket;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import thunder.hack.ThunderHack;
import thunder.hack.core.Managers;
import thunder.hack.core.manager.client.ModuleManager;
import thunder.hack.events.impl.EventSync;
import thunder.hack.events.impl.PlayerUpdateEvent;
import thunder.hack.features.modules.Module;
import thunder.hack.setting.Setting;
import thunder.hack.utility.player.InventoryUtility;
import thunder.hack.utility.player.InteractionUtility;

/**
 * Komar ("mosquito"): Kilaura on an elytra. While you glide it runs the real Kilaura - its targeting, rotations and
 * hits, with all of Kilaura's own settings - and flies the elytra itself:
 * <ul>
 *   <li>steers yaw AND pitch at an intercept point (the target's chest moved ahead by its velocity), from the whole
 *   search range - not only once Kilaura has the target in reach. The camera stays free; the server is sent the
 *   same rotation the elytra flies with, so movement and rotation agree.</li>
 *   <li>once Kilaura has the same target in reach, flies along Kilaura's own aim, so the hit and the flight match.</li>
 *   <li>pulls up when the flight path runs into terrain.</li>
 *   <li>fires rockets (off hand first, else the hotbar) when slow, far away, or climbing to the target.</li>
 * </ul>
 * On landing it turns Kilaura back off, but only if Komar was the one that turned it on. Its target shows in
 * Target ESP like Kilaura's. Does nothing on foot.
 */
public final class Komar extends Module {
    public Komar() {
        super("Komar", Category.COMBAT);
    }

    public enum Priority {Distance, Health, Angle}

    /** Chase: fly straight at the target. Orbit: fly in, then circle around it inside Kilaura's reach. */
    public enum FlyMode {Orbit, Chase}

    private final Setting<FlyMode> flyMode = new Setting<>("Mode", FlyMode.Orbit);
    private final Setting<Float> orbitRadius = new Setting<>("OrbitRadius", 2.8f, 1.0f, 8f, v -> flyMode.getValue() == FlyMode.Orbit);
    private final Setting<Float> orbitHeight = new Setting<>("OrbitHeight", 1.0f, -3f, 6f, v -> flyMode.getValue() == FlyMode.Orbit);
    /** How far ahead on the circle to aim, in degrees: more = faster, wider turning. */
    private final Setting<Float> orbitLead = new Setting<>("OrbitLead", 50f, 15f, 120f, v -> flyMode.getValue() == FlyMode.Orbit);
    private final Setting<Float> searchRange = new Setting<>("SearchRange", 48f, 8f, 128f);
    private final Setting<Priority> priority = new Setting<>("Priority", Priority.Distance);
    private final Setting<Boolean> stickTarget = new Setting<>("StickTarget", true);
    private final Setting<Boolean> invisibles = new Setting<>("Invisibles", false);
    private final Setting<Boolean> steer = new Setting<>("Steer", true);
    private final Setting<Float> turnSpeed = new Setting<>("TurnSpeed", 60f, 5f, 180f, v -> steer.getValue());
    private final Setting<Boolean> predict = new Setting<>("Predict", true);
    private final Setting<Boolean> avoidTerrain = new Setting<>("AvoidTerrain", true, v -> steer.getValue());
    private final Setting<Boolean> fireworks = new Setting<>("Fireworks", true);
    private final Setting<Integer> fireworkDelay = new Setting<>("FireworkDelay", 1100, 300, 4000, v -> fireworks.getValue());
    private final Setting<Float> boostDistance = new Setting<>("BoostDistance", 6f, 2f, 30f, v -> fireworks.getValue());
    private final Setting<Float> minSpeed = new Setting<>("MinSpeed", 1.2f, 0.3f, 3f, v -> fireworks.getValue());
    private final Setting<Boolean> climbBoost = new Setting<>("ClimbBoost", true, v -> fireworks.getValue());

    /** Who Komar flies at - read by Target ESP. */
    public static LivingEntity target;

    /** Komar turned Kilaura on itself, so it may turn it off again (one you enabled by hand is left alone). */
    private boolean startedKilaura;
    private long lastFirework;

    /** The rotation the elytra flies with this tick (read by Rotations during travel). */
    private boolean steering;
    private float steerYaw, steerPitch;
    private boolean steerInit;
    /** Kilaura aims at our target this tick (it sends its own rotation for the hit). */
    private boolean kilauraAims;
    /** Chase only: fly along Kilaura's aim instead of ours. */
    private boolean followKilaura;
    /** Orbit: +1 / -1 around the target, picked on entering the circle; 0 = not orbiting. */
    private int orbitDir;
    private boolean terrainDanger;

    @Override
    public void onDisable() {
        target = null;
        steering = false;
        steerInit = false;
        stopKilaura();
    }

    @Override
    public String getDisplayInfo() {
        return target == null ? null : target.getName().getString();
    }

    private boolean gliding() {
        return mc.player.isGliding() && mc.player.getEquippedStack(EquipmentSlot.CHEST).getItem() == Items.ELYTRA;
    }

    /**
     * Start of the player's tick, before it moves: Kilaura on while gliding (it does the hits), then pick the
     * target, work out where to fly and boost.
     */
    @EventHandler
    public void onUpdate(PlayerUpdateEvent e) {
        steering = false;
        followKilaura = false;
        kilauraAims = false;
        terrainDanger = false;
        if (fullNullCheck() || !gliding()) {
            target = null;
            steerInit = false;
            orbitDir = 0;
            stopKilaura();
            return;
        }
        startKilaura();

        target = pickTarget();
        if (target == null) {
            steerInit = false;
            return;
        }

        Vec3d aim = aimPoint(target);
        Vec3d flyTo = flyMode.getValue() == FlyMode.Orbit ? orbitPoint(aim) : aim;
        if (flyMode.getValue() != FlyMode.Orbit) orbitDir = 0;
        if (steer.getValue()) updateSteer(flyTo);
        if (fireworks.getValue()) boostIfNeeded(flyTo);
    }

    /**
     * Orbit: while still far, fly at the target; once near, aim at a point ahead on a circle around it
     * (radius / height / lead from the settings), so the elytra keeps circling inside Kilaura's reach.
     */
    private Vec3d orbitPoint(Vec3d aim) {
        double r = orbitRadius.getValue();
        Vec3d me = mc.player.getEntityPos();
        double dx = me.x - aim.x, dz = me.z - aim.z;
        double horiz = Math.sqrt(dx * dx + dz * dz);
        if (horiz > r + 8) {
            orbitDir = 0;
            return aim;
        }
        if (orbitDir == 0) {
            // keep turning the way we already fly: sign of (radial x velocity)
            Vec3d v = mc.player.getVelocity();
            orbitDir = dx * v.z - dz * v.x >= 0 ? 1 : -1;
        }
        double ang = Math.atan2(dz, dx) + orbitDir * Math.toRadians(orbitLead.getValue());
        return new Vec3d(aim.x + Math.cos(ang) * r, aim.y + orbitHeight.getValue(), aim.z + Math.sin(ang) * r);
    }

    // =====================================================================================
    // steering
    // =====================================================================================

    private void updateSteer(Vec3d aim) {
        if (!steerInit) {
            steerYaw = mc.player.getYaw();
            steerPitch = mc.player.getPitch();
            steerInit = true;
        }
        Vec3d eye = mc.player.getEyePos();
        Vec3d d = aim.subtract(eye);
        float wantYaw = (float) Math.toDegrees(Math.atan2(d.z, d.x)) - 90f;
        float wantPitch = (float) -Math.toDegrees(Math.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z)));

        // gliding upward without a rocket bleeds speed until the elytra stalls: climb gently unless boosted
        if (!rocketActive() && mc.player.getVelocity().length() < minSpeed.getValue())
            wantPitch = Math.max(wantPitch, -15f);

        if (avoidTerrain.getValue() && terrainAhead()) {
            terrainDanger = true;
            wantPitch = Math.min(wantPitch, -30f);
        }

        float step = turnSpeed.getValue();
        steerYaw += MathHelper.clamp(MathHelper.wrapDegrees(wantYaw - steerYaw), -step, step);
        steerPitch += MathHelper.clamp(wantPitch - steerPitch, -step, step);
        steerPitch = MathHelper.clamp(steerPitch, -90f, 90f);

        kilauraAims = kilauraAimsAt(target);
        // in Orbit the flight goes AROUND the target, so it never follows Kilaura's aim (that flies into it)
        followKilaura = !terrainDanger && kilauraAims && flyMode.getValue() == FlyMode.Chase;
        steering = true;
    }

    /** Kilaura has our target and rotates to it before the move (Packet / Client / Sunrise / ReallyWorld). */
    private boolean kilauraAimsAt(LivingEntity t) {
        Kilaura k = ModuleManager.kilaura;
        if (k == null || !k.isEnabled() || Kilaura.target != t) return false;
        Kilaura.RotationMode m = k.rotationMode.getValue();
        return m == Kilaura.RotationMode.Packet || m == Kilaura.RotationMode.Client
                || m == Kilaura.RotationMode.Sunrise || m == Kilaura.RotationMode.ReallyWorld;
    }

    /** The flight path of the next ~12 ticks (and the ground right below while diving) hits a block. */
    private boolean terrainAhead() {
        Vec3d pos = mc.player.getEntityPos();
        Vec3d vel = mc.player.getVelocity();
        if (hitsBlock(pos, pos.add(vel.multiply(12)))) return true;
        return vel.y < 0 && hitsBlock(pos, pos.add(0, -3, 0));
    }

    private boolean hitsBlock(Vec3d from, Vec3d to) {
        return mc.world.raycast(new RaycastContext(from, to, RaycastContext.ShapeType.COLLIDER,
                RaycastContext.FluidHandling.NONE, mc.player)).getType() == HitResult.Type.BLOCK;
    }

    /** Rotations.modifyVelocity asks this during travel: the rotation the elytra flies with, or null. */
    public float[] travelRotation() {
        if (!isEnabled() || !steering || mc.player == null || !gliding()) return null;
        if (followKilaura) return new float[]{Kilaura.packetYaw, Kilaura.packetPitch};
        return new float[]{steerYaw, steerPitch};
    }

    /** Send the server the rotation we fly with, unless Kilaura already sends its own aim this tick. */
    @EventHandler
    public void onSync(EventSync e) {
        // Kilaura sends its aim for the hit this tick - leave the packet to it
        if (fullNullCheck() || !steering || kilauraAims || !gliding()) return;
        float yaw = mc.player.getYaw(), pitch = mc.player.getPitch();
        mc.player.setYaw(steerYaw);
        mc.player.setPitch(steerPitch);
        e.addPostAction(() -> {
            mc.player.setYaw(yaw);
            mc.player.setPitch(pitch);
        });
    }

    // =====================================================================================
    // Kilaura
    // =====================================================================================

    /** Kilaura on, without the toggle notification and sound (it is Komar's doing, not a click). */
    private void startKilaura() {
        Kilaura k = ModuleManager.kilaura;
        if (k == null || k.isEnabled()) return;
        k.setEnabled(true);
        if (!fullNullCheck()) k.onEnable();
        ThunderHack.EVENT_BUS.subscribe(k);
        Managers.MODULE.sortModules();
        startedKilaura = true;
    }

    private void stopKilaura() {
        if (!startedKilaura) return;
        startedKilaura = false;
        Kilaura k = ModuleManager.kilaura;
        if (k == null || !k.isEnabled()) return;
        try {
            ThunderHack.EVENT_BUS.unsubscribe(k);
        } catch (Exception ignored) {
        }
        k.setEnabled(false);
        if (!fullNullCheck()) k.onDisable();
        Managers.MODULE.sortModules();
    }

    // =====================================================================================
    // targeting
    // =====================================================================================

    /** Kilaura's target once it has one in reach; else keep the current one; else the best player around. */
    private LivingEntity pickTarget() {
        LivingEntity inReach = Kilaura.target;
        if (inReach != null && inReach.isAlive()) return inReach;
        if (stickTarget.getValue() && target instanceof PlayerEntity p && valid(p)
                && mc.player.distanceTo(p) <= searchRange.getValue() + 8f) return p;
        return findTarget();
    }

    private boolean valid(PlayerEntity p) {
        if (p == mc.player || !p.isAlive() || p.isSpectator() || p.isCreative()) return false;
        if (Managers.FRIEND.isFriend(p)) return false;
        if (p.isInvisible() && !invisibles.getValue()) return false;
        return !thunder.hack.features.modules.render.Pets.isPet(p) && p.getId() != -1337420;
    }

    private PlayerEntity findTarget() {
        PlayerEntity best = null;
        double bestScore = Double.MAX_VALUE;
        double range = searchRange.getValue();
        for (PlayerEntity p : mc.world.getPlayers()) {
            if (!valid(p)) continue;
            double dist = mc.player.distanceTo(p);
            if (dist > range) continue;
            double score = switch (priority.getValue()) {
                case Distance -> dist;
                case Health -> p.getHealth() + p.getAbsorptionAmount();
                case Angle -> angleTo(p);
            };
            if (score < bestScore) {
                bestScore = score;
                best = p;
            }
        }
        return best;
    }

    /** Degrees between where we fly and the target. */
    private double angleTo(LivingEntity t) {
        Vec3d dir = mc.player.getVelocity().lengthSquared() > 1.0E-4 ? mc.player.getVelocity().normalize() : mc.player.getRotationVector();
        Vec3d to = t.getEyePos().subtract(mc.player.getEyePos()).normalize();
        return Math.toDegrees(Math.acos(MathHelper.clamp(dir.dotProduct(to), -1.0, 1.0)));
    }

    /**
     * The target's chest moved ahead by its velocity for as many ticks as it takes us to get there, solved a few
     * times over (the further the point moves, the longer the flight).
     */
    private Vec3d aimPoint(LivingEntity t) {
        Vec3d chest = t.getEntityPos().add(0, t.getHeight() * 0.6, 0);
        if (!predict.getValue()) return chest;
        Vec3d tv = t.getEntityPos().subtract(t.lastRenderX, t.lastRenderY, t.lastRenderZ);
        double closing = Math.max(0.6, mc.player.getVelocity().length());
        Vec3d aim = chest;
        for (int i = 0; i < 3; i++) {
            double ticks = MathHelper.clamp(mc.player.getEyePos().distanceTo(aim) / closing, 0, 20);
            aim = chest.add(tv.multiply(ticks));
        }
        return aim;
    }

    // =====================================================================================
    // fireworks
    // =====================================================================================

    private boolean rocketActive() {
        for (var entity : mc.world.getEntities())
            if (entity instanceof FireworkRocketEntity rocket && rocket.getOwner() == mc.player && rocket.isAlive()) return true;
        return false;
    }

    /**
     * A rocket when we are slow, when the target is still far and we are not already fast, or when the target is
     * well above us (gliding up alone stalls) - never while one of ours is still burning.
     */
    private void boostIfNeeded(Vec3d aim) {
        if (System.currentTimeMillis() - lastFirework < fireworkDelay.getValue()) return;
        double dist = mc.player.getEyePos().distanceTo(aim);
        double speed = mc.player.getVelocity().length();
        boolean slow = speed < minSpeed.getValue();
        boolean far = dist >= boostDistance.getValue() && speed < minSpeed.getValue() * 1.6;
        boolean climb = climbBoost.getValue() && aim.y - mc.player.getEyePos().y > 4 && speed < minSpeed.getValue() * 1.4;
        if (!slow && !far && !climb) return;
        if (rocketActive()) return;

        // the rocket pushes along the rotation the server has: ours while steering, else the camera
        float yaw = steering ? (followKilaura ? Kilaura.packetYaw : steerYaw) : mc.player.getYaw();
        float pitch = steering ? (followKilaura ? Kilaura.packetPitch : steerPitch) : mc.player.getPitch();

        if (mc.player.getOffHandStack().isOf(Items.FIREWORK_ROCKET)) {
            lastFirework = System.currentTimeMillis();
            InteractionUtility.sendSequencedPacket(id -> new PlayerInteractItemC2SPacket(Hand.OFF_HAND, id, yaw, pitch));
            mc.player.networkHandler.sendPacket(new HandSwingC2SPacket(Hand.OFF_HAND));
            return;
        }

        int slot = InventoryUtility.findItemInHotBar(Items.FIREWORK_ROCKET).slot();
        if (slot == -1) return;
        lastFirework = System.currentTimeMillis();
        int original = mc.player.getInventory().selectedSlot;
        if (slot != original) mc.player.networkHandler.sendPacket(new UpdateSelectedSlotC2SPacket(slot));
        InteractionUtility.sendSequencedPacket(id -> new PlayerInteractItemC2SPacket(Hand.MAIN_HAND, id, yaw, pitch));
        mc.player.networkHandler.sendPacket(new HandSwingC2SPacket(Hand.MAIN_HAND));
        if (slot != original) mc.player.networkHandler.sendPacket(new UpdateSelectedSlotC2SPacket(original));
    }
}
