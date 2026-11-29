package thunder.hack.features.modules.combat;

import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Hand;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import thunder.hack.core.Managers;
import thunder.hack.core.manager.client.ModuleManager;
import thunder.hack.events.impl.EventSync;
import thunder.hack.utility.player.InventoryUtility;

import java.util.Comparator;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Predicate;

import static thunder.hack.features.modules.Module.mc;

/**
 * BKClient's {@code CombatKit} (BKClient, MIT, bkubiakdev) on this client: hotbar helpers, the nearest enemy,
 * random delays, and the silent aim of the BK crystal / anchor modules.
 *
 * <p>Silent aim: BK turns through its own rotation handler and acts a tick later once the server rotation points
 * at the target. Here it goes the way this client's auras do it - in {@link EventSync} the player is turned to the
 * target for the movement packet, the action runs right after that packet (so the server has the rotation) and the
 * camera is turned back.
 */
final class BkCombatKit {
    private BkCombatKit() {
    }

    static boolean ready() {
        return mc.player != null && mc.world != null && mc.interactionManager != null && mc.player.isAlive() && !mc.player.isSpectator();
    }

    /** In the world, no screen open, window focused - the modules only act when the player could. */
    static boolean canAct() {
        return ready() && mc.currentScreen == null && mc.isWindowFocused();
    }

    static int hotbar(Item item) {
        return hotbar(stack -> stack.isOf(item));
    }

    static int hotbar(Predicate<ItemStack> predicate) {
        for (int slot = 0; slot < 9; slot++)
            if (predicate.test(mc.player.getInventory().getStack(slot))) return slot;
        return -1;
    }

    static boolean holding(Item item) {
        return mc.player.getMainHandStack().isOf(item);
    }

    static void selectSlot(int slot) {
        if (slot < 0 || slot > 8) return;
        InventoryUtility.switchTo(slot);
    }

    static PlayerEntity nearestEnemy(double range) {
        return mc.world.getPlayers().stream()
                .filter(p -> p != mc.player && p.isAlive() && !p.isSpectator() && !Managers.FRIEND.isFriend(p)
                        && mc.player.squaredDistanceTo(p) <= range * range)
                .min(Comparator.comparingDouble(p -> mc.player.squaredDistanceTo(p)))
                .orElse(null);
    }

    static void attack(Entity entity) {
        mc.interactionManager.attackEntity(mc.player, entity);
        mc.player.swingHand(Hand.MAIN_HAND);
    }

    /** A random delay in milliseconds between the two values. */
    static long randomDelay(float a, float b) {
        long low = (long) Math.min(a, b), high = (long) Math.max(a, b);
        return low + (high > low ? ThreadLocalRandom.current().nextLong(high - low + 1L) : 0L);
    }

    /** {yaw, pitch} from the eyes to a point. */
    static float[] rotationTo(Vec3d point) {
        Vec3d eye = mc.player.getEyePos();
        double dx = point.x - eye.x, dy = point.y - eye.y, dz = point.z - eye.z;
        float yaw = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90f;
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
        return new float[]{MathHelper.wrapDegrees(yaw), MathHelper.clamp(pitch, -90f, 90f)};
    }

    /** Where the player looks now, out to {@code reach}. */
    static Vec3d lookEnd(double reach) {
        return mc.player.getEyePos().add(Vec3d.fromPolar(mc.player.getPitch(), mc.player.getYaw()).multiply(reach));
    }

    /**
     * One action that needs a silent rotation first. {@link #request} queues it; on the next {@link EventSync}
     * {@link #sync} turns the player to the point for the movement packet, runs the action after the packet and
     * turns the camera back.
     */
    static final class Aimed {
        private Vec3d point;
        private Runnable action;
        private int startedAge;

        boolean busy() {
            if (action != null && mc.player != null && mc.player.age - startedAge > 3) clear(); // gave up
            return action != null;
        }

        void request(Vec3d point, Runnable action) {
            this.point = point;
            this.action = action;
            this.startedAge = mc.player.age;
        }

        void sync(EventSync event) {
            if (action == null || mc.player == null) return;
            Runnable run = action;
            float[] rot = rotationTo(point);
            clear();
            float savedYaw = mc.player.getYaw(), savedPitch = mc.player.getPitch();
            mc.player.setYaw(rot[0]);
            mc.player.setPitch(rot[1]);
            ModuleManager.rotations.fixRotation = rot[0];
            event.addPostAction(() -> {
                try {
                    run.run();
                } finally {
                    mc.player.setYaw(savedYaw);
                    mc.player.setPitch(savedPitch);
                }
            });
        }

        void clear() {
            action = null;
            point = null;
        }
    }
}
