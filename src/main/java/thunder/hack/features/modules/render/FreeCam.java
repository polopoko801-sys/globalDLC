package thunder.hack.features.modules.render;

import meteordevelopment.orbit.EventHandler;
import meteordevelopment.orbit.EventPriority;
import net.minecraft.entity.LivingEntity;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import org.lwjgl.glfw.GLFW;
import thunder.hack.events.impl.*;
import thunder.hack.features.modules.Module;
import thunder.hack.setting.Setting;
import thunder.hack.utility.player.MovementUtility;
import thunder.hack.utility.render.Render2DEngine;
import thunder.hack.utility.render.Render3DEngine;

public class FreeCam extends Module {
    public FreeCam() {
        super("FreeCam", Category.RENDER);
    }

    private final Setting<Float> speed = new Setting<>("HSpeed", 1f, 0.1f, 3f);
    private final Setting<Float> hspeed = new Setting<>("VSpeed", 0.42f, 0.1f, 3f);
    private final Setting<Boolean> freeze = new Setting<>("Freeze", false);
    public final Setting<Boolean> track = new Setting<>("Track", false);

    private float fakeYaw, fakePitch, prevFakeYaw, prevFakePitch, prevScroll;
    private double fakeX, fakeY, fakeZ, prevFakeX, prevFakeY, prevFakeZ;
    public LivingEntity trackEntity;

    @Override
    public void onEnable() {
        // switched on from the saved config in the menu: no player, no position to start from
        if (mc.player == null || mc.world == null) {
            disable();
            return;
        }
        mc.chunkCullingEnabled = false;
        trackEntity = null;

        fakePitch = mc.player.getPitch();
        fakeYaw = mc.player.getYaw();

        prevFakePitch = fakePitch;
        prevFakeYaw = fakeYaw;

        fakeX = mc.player.getX();
        fakeY = mc.player.getY() + mc.player.getEyeHeight(mc.player.getPose());
        fakeZ = mc.player.getZ();

        prevFakeX = mc.player.getX();
        prevFakeY = mc.player.getY();
        prevFakeZ = mc.player.getZ();
    }

    @EventHandler
    public void onAttack(EventAttack e) {
        if (!e.isPre() && e.getEntity() instanceof LivingEntity entity && track.getValue())
            trackEntity = entity;
    }

    @Override
    public void onDisable() {
        mc.chunkCullingEnabled = true;
    }

    /**
     * Server or dimension change: the fake camera still sits at the old world's coordinates, chunks get built
     * around it instead of around the player, and "Loading terrain" never finishes. Turn off and give the
     * camera back to the player.
     */
    @Override
    public void onLogout() {
        trackEntity = null;
        mc.chunkCullingEnabled = true;
        if (isEnabled()) disable();
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onSync(EventSync e) {
        prevFakeYaw = fakeYaw;
        prevFakePitch = fakePitch;

        if (isKeyPressed(GLFW.GLFW_KEY_ESCAPE) || isKeyPressed(GLFW.GLFW_KEY_LEFT_SHIFT) || isKeyPressed(GLFW.GLFW_KEY_RIGHT_SHIFT))
            trackEntity = null;

        if (trackEntity != null) {
            fakeYaw = trackEntity.getYaw();
            fakePitch = trackEntity.getPitch();

            prevFakeX = fakeX;
            prevFakeY = fakeY;
            prevFakeZ = fakeZ;

            fakeX = trackEntity.getX();
            fakeY = trackEntity.getY() + trackEntity.getEyeHeight(trackEntity.getPose());
            fakeZ = trackEntity.getZ();
        } else if (!detached()) {
            fakeYaw = mc.player.getYaw();
            fakePitch = mc.player.getPitch();
        }
    }


    @EventHandler
    public void onKeyboardInput(EventKeyboardInput e) {
        if (mc.player == null) return;

        if (trackEntity == null) {
            double[] motion = detached() ? forward(speed.getValue(), fakeYaw) : MovementUtility.forward(speed.getValue());

            prevFakeX = fakeX;
            prevFakeY = fakeY;
            prevFakeZ = fakeZ;

            fakeX += motion[0];
            fakeZ += motion[1];

            if (mc.options.jumpKey.isPressed())
                fakeY += hspeed.getValue();

            if (mc.options.sneakKey.isPressed())
                fakeY -= hspeed.getValue();
        }

        mc.player.input.movementVector = new net.minecraft.util.math.Vec2f(mc.player.input.movementVector.x, (float)(0));
        mc.player.input.movementVector = new net.minecraft.util.math.Vec2f((float)(0), mc.player.input.movementVector.y);
        thunder.hack.utility.player.MovementUtility.setJumping(false);
        thunder.hack.utility.player.MovementUtility.setSneaking(false);
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onMove(EventMove e) {
        if (freeze.getValue()) {
            e.setX(0.);
            e.setY(0.);
            e.setZ(0.);
            e.cancel();
        }
    }

    @EventHandler
    public void onPacketSend(PacketEvent.Send e) {
        if (freeze.getValue() && e.getPacket() instanceof PlayerMoveC2SPacket)
            e.cancel();
    }

    @EventHandler
    public void onScroll(EventMouse e) {
        if (e.getAction() == 2) {
            if (e.getButton() > 0) speed.setValue(speed.getValue() + 0.05f);
            else speed.setValue(speed.getValue() - 0.05f);
            prevScroll = e.getButton();
        }
    }

    /**
     * While AutoMine digs, the camera is fully detached: the mouse turns the camera (not the player, whom the bot
     * is turning) and the keys fly it in the camera's own direction.
     */
    public static boolean detached() {
        return thunder.hack.core.manager.client.ModuleManager.autoMine != null && thunder.hack.core.manager.client.ModuleManager.autoMine.isEnabled();
    }

    /** Mouse look for the detached camera (Entity.changeLookDirection's maths). */
    public void look(double dx, double dy) {
        fakeYaw += (float) dx * 0.15f;
        fakePitch = net.minecraft.util.math.MathHelper.clamp(fakePitch + (float) dy * 0.15f, -90f, 90f);
    }

    private double[] forward(double d, float yaw) {
        float f = mc.player.input.movementVector.y, f2 = mc.player.input.movementVector.x, f3 = yaw;
        if (f != 0.0f) {
            if (f2 > 0.0f) f3 += f > 0.0f ? -45 : 45;
            else if (f2 < 0.0f) f3 += f > 0.0f ? 45 : -45;
            f2 = 0.0f;
            f = Math.signum(f);
        }
        double s = Math.sin(Math.toRadians(f3 + 90.0f)), c = Math.cos(Math.toRadians(f3 + 90.0f));
        return new double[]{f * d * c + f2 * d * s, f * d * s - f2 * d * c};
    }

    public float getFakeYaw() {
        return (float) Render2DEngine.interpolate(prevFakeYaw, fakeYaw, Render3DEngine.getTickDelta());
    }

    public float getFakePitch() {
        return (float) Render2DEngine.interpolate(prevFakePitch, fakePitch, Render3DEngine.getTickDelta());
    }

    public double getFakeX() {
        return Render2DEngine.interpolate(prevFakeX, fakeX, Render3DEngine.getTickDelta());
    }

    public double getFakeY() {
        return Render2DEngine.interpolate(prevFakeY, fakeY, Render3DEngine.getTickDelta());
    }

    public double getFakeZ() {
        return Render2DEngine.interpolate(prevFakeZ, fakeZ, Render3DEngine.getTickDelta());
    }
}
