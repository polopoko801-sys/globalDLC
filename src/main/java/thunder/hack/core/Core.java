package thunder.hack.core;

import com.mojang.blaze3d.systems.RenderSystem;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.util.InputUtil;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.c2s.play.ClientCommandC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.network.packet.s2c.play.GameJoinS2CPacket;
import net.minecraft.network.packet.s2c.play.GameMessageS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerPositionLookS2CPacket;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec2f;
import org.jetbrains.annotations.NotNull;
import thunder.hack.ThunderHack;
import thunder.hack.features.cmd.Command;
import thunder.hack.core.manager.client.MacroManager;
import thunder.hack.core.manager.client.ModuleManager;
import thunder.hack.events.impl.*;
import thunder.hack.gui.font.FontRenderers;
import thunder.hack.gui.notification.Notification;
import thunder.hack.features.modules.client.HudEditor;
import thunder.hack.features.modules.client.ClientSettings;
import thunder.hack.utility.Timer;
import thunder.hack.utility.player.InteractionUtility;
import thunder.hack.utility.render.Render2DEngine;
import thunder.hack.utility.render.Render3DEngine;
import thunder.hack.utility.render.TextureStorage;
import thunder.hack.utility.render.animation.CaptureMark;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

import static thunder.hack.features.modules.Module.fullNullCheck;
import static thunder.hack.features.modules.Module.mc;
import static thunder.hack.features.modules.client.ClientSettings.isRu;

public final class Core {
    public static boolean lockSprint, serverSprint, hold_mouse0, showSkull;
    public static final Map<String, Identifier> HEADS = new ConcurrentHashMap<>();
    public ArrayList<Packet<?>> silentPackets = new ArrayList<>();
    private final Timer skullTimer = new Timer();
    private final Timer lastPacket = new Timer();
    private final Timer autoSave = new Timer();
    private final Timer setBackTimer = new Timer();

    @EventHandler
    @SuppressWarnings("unused")
    public void onTick(PlayerUpdateEvent event) {
        if (fullNullCheck()) return;
        StallWatchdog.beat();

        // Particle physics belongs on the tick, not the frame: the same motion at 60 fps and at 300.
        thunder.hack.utility.render.core.CloudanParticleRenderer.tick();

        Managers.NOTIFICATION.onUpdate();
        Managers.MODULE.onUpdate();

        // ClickGUI key is Right Shift, set silently (no chat / notification about it on joining a server);
        // the old default P saved in configs is moved over to Right Shift too
        int guiKey = ModuleManager.clickGui.getBind().getKey();
        if (guiKey == -1 || guiKey == org.lwjgl.glfw.GLFW.GLFW_KEY_P)
            ModuleManager.clickGui.setBind(org.lwjgl.glfw.GLFW.GLFW_KEY_RIGHT_SHIFT, false, false);

        for (PlayerEntity p : mc.world.getPlayers()) {
            if (p.isDead() || p.getHealth() == 0)
                ThunderHack.EVENT_BUS.post(new EventDeath(p));
        }

        if (!Objects.equals(Managers.COMMAND.getPrefix(), ClientSettings.prefix.getValue()))
            Managers.COMMAND.setPrefix(ClientSettings.prefix.getValue());

        new HashMap<>(InteractionUtility.awaiting).forEach((bp, time) -> {
            if (System.currentTimeMillis() - time > Managers.SERVER.getPing() * 2f)
                InteractionUtility.awaiting.remove(bp);
        });

        if (autoSave.every(600000) && !thunder.hack.features.modules.client.SelfDestruct.panic) {
            Managers.FRIEND.saveFriends();
            Managers.CONFIG.save(Managers.CONFIG.getCurrentConfig());
            Managers.WAYPOINT.saveWayPoints();
            Managers.MACRO.saveMacro();
            Managers.NOTIFICATION.publicity("AutoSave", isRu() ? "Сохраняю конфиг.." : "Saving config..", 3, Notification.Type.INFO);
        }
    }

    @EventHandler
    public void onPacketSend(PacketEvent.@NotNull Send e) {
        if (e.getPacket() instanceof PlayerMoveC2SPacket && !(e.getPacket() instanceof PlayerMoveC2SPacket.OnGroundOnly))
            lastPacket.reset();

        if (e.getPacket() instanceof ClientCommandC2SPacket c) {
            if (c.getMode() == ClientCommandC2SPacket.Mode.START_SPRINTING || c.getMode() == ClientCommandC2SPacket.Mode.STOP_SPRINTING) {
                if (lockSprint) {
                    e.cancel();
                    return;
                }

                switch (c.getMode()) {
                    case START_SPRINTING -> serverSprint = true;
                    case STOP_SPRINTING -> serverSprint = false;
                }
            }
        }
    }

    @EventHandler
    public void onSync(EventSync event) {
        if (fullNullCheck()) return;
        ModuleManager.timer.onEntitySync();
        CaptureMark.tick();
        Render3DEngine.updateTargetESP();
    }

    public void onRender2D(DrawContext e) {
        drawGps(e);
        drawSkull(e);
    }

    @EventHandler
    public void onPacketReceive(PacketEvent.Receive e) {
        if (fullNullCheck()) return;

        if (e.getPacket() instanceof GameMessageS2CPacket) {
            final GameMessageS2CPacket packet = e.getPacket();
            if (packet.content().getString().contains("skull")) {
                showSkull = true;
                skullTimer.reset();
                mc.world.playSound(mc.player, mc.player.getBlockPos(), SoundEvents.ENTITY_SKELETON_DEATH, SoundCategory.BLOCKS, 1f, 1f);
            }
        }

        if (e.getPacket() instanceof GameJoinS2CPacket)
            Managers.MODULE.onLogin();

        if (e.getPacket() instanceof PlayerPositionLookS2CPacket) {
            setBackTimer.reset();
        }
    }

    /*
    @EventHandler
    @SuppressWarnings("unused")
    public void onEntitySpawn(EventEntitySpawn e) {
        new ArrayList<>(InteractionUtility.awaiting.keySet()).forEach(bp -> {
            if (e.getEntity() != null && bp.getSquaredDistance(e.getEntity().getPos()) < 4.)
                InteractionUtility.awaiting.remove(bp);
        });
    }*/

    public void drawSkull(DrawContext e) {
        if (showSkull && !skullTimer.passedMs(3000) && ClientSettings.skullEmoji.getValue()) {
            int xPos = (int) (mc.getWindow().getScaledWidth() / 2f - 150);
            int yPos = (int) (mc.getWindow().getScaledHeight() / 2f - 150);
            float alpha = (1f - (skullTimer.getPassedTimeMs() / 3000f));
            thunder.hack.utility.render.RSCompat.setShaderColor(1f, 1f, 1f, alpha);
            e.drawTexture(net.minecraft.client.gl.RenderPipelines.GUI_TEXTURED, TextureStorage.skull, xPos, yPos, 0, 0, 300, 300, 300, 300);
            thunder.hack.utility.render.RSCompat.setShaderColor(1f, 1f, 1f, 1f);
        } else showSkull = false;
    }

    public void drawGps(DrawContext e) {
        if (ThunderHack.gps_position != null) {
            float dst = getDistance(ThunderHack.gps_position);
            float xOffset = mc.getWindow().getScaledWidth() / 2f;
            float yOffset = mc.getWindow().getScaledHeight() / 2f;
            float yaw = getRotations(new Vec2f(ThunderHack.gps_position.getX(), ThunderHack.gps_position.getZ())) - mc.player.getYaw();
            e.getMatrices().translate((float)(xOffset), (float)( yOffset));
            e.getMatrices().rotate((float) Math.toRadians(yaw));
            e.getMatrices().translate((float)(-xOffset), (float)( -yOffset));
            Render2DEngine.drawTracerPointer(e, xOffset, yOffset - 50, 12.5f, 0.5f, 3.63f, true, true, HudEditor.getColor(1).getRGB());
            e.getMatrices().translate((float)(xOffset), (float)( yOffset));
            e.getMatrices().rotate((float) Math.toRadians(-yaw));
            e.getMatrices().translate((float)(-xOffset), (float)( -yOffset));
            thunder.hack.utility.render.RSCompat.setShaderColor(1F, 1F, 1F, 1F);
            FontRenderers.modules.drawCenteredString(e.getMatrices(), "gps (" + dst + "m)", (float) (Math.sin(Math.toRadians(yaw)) * 50f) + xOffset, (float) (yOffset - (Math.cos(Math.toRadians(yaw)) * 50f)) - 23, -1);

            if (dst < 10)
                ThunderHack.gps_position = null;
        }
    }

    @EventHandler
    public void onKeyPress(EventKeyPress event) {
        if (event.getKey() == -1) return;
        for (MacroManager.Macro m : Managers.MACRO.getMacros())
            if (m.getBind() == event.getKey())
                m.runMacro();
    }

    @EventHandler
    public void onMouse(EventMouse event) {
        if (event.getAction() == 0) hold_mouse0 = false;
        if (event.getAction() == 1) hold_mouse0 = true;
    }

    public int getDistance(BlockPos bp) {
        double d0 = mc.player.getX() - bp.getX();
        double d2 = mc.player.getZ() - bp.getZ();
        return (int) (MathHelper.sqrt((float) (d0 * d0 + d2 * d2)));
    }

    public long getSetBackTime() {
        return setBackTimer.getPassedTimeMs();
    }

    public static float getRotations(Vec2f vec) {
        if (mc.player == null) return 0;
        double x = vec.x - mc.player.getEntityPos().x;
        double z = vec.y - mc.player.getEntityPos().z;
        return (float) -(Math.atan2(x, z) * (180 / Math.PI));
    }

    private float strideDistance, lastStrideDistance, bobDist, bobPrevDist;
    private int bobLastAge = Integer.MIN_VALUE;

    public void bobView(MatrixStack matrices, float tickDelta) {
        if (!(mc.getCameraEntity() instanceof PlayerEntity playerEntity)) {
            return;
        }

        // 1.21.11 fix: bobView runs every RENDER frame but distanceTraveled only advances per TICK.
        // Updating the "prev" values every frame made deltaSpeed jump real->0 within a tick, so the
        // hand/view jittered while walking. Advance the per-tick state only when the tick changes.
        if (playerEntity.age != bobLastAge) {
            bobLastAge = playerEntity.age;
            bobPrevDist = bobDist;
            bobDist = playerEntity.distanceTraveled;
            lastStrideDistance = strideDistance;
            strideDistance += (Math.min(bobDist - bobPrevDist, 1f) - strideDistance) * 0.4f;
        }

        float deltaSpeed = bobDist - bobPrevDist;
        float g = -(bobDist + deltaSpeed * tickDelta);
        float h = MathHelper.lerp(tickDelta, lastStrideDistance, strideDistance);
        matrices.translate(MathHelper.sin(g * (float) Math.PI) * h * 0.1f, -Math.abs(MathHelper.cos(g * (float) Math.PI) * h) * 0.3, 0.0f);
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(MathHelper.sin(g * (float) Math.PI) * h * 3.0f));
        matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(Math.abs(MathHelper.cos(g * (float) Math.PI - 0.2f) * h) * 0.3f));
    }
}