package thunder.hack.features.modules.render;

import meteordevelopment.orbit.EventHandler;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.network.packet.s2c.play.EntityAnimationS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityStatusS2CPacket;
import net.minecraft.sound.SoundEvent;
import net.minecraft.sound.SoundEvents;
import thunder.hack.events.impl.EventAttack;
import thunder.hack.events.impl.PacketEvent;
import thunder.hack.features.modules.Module;
import thunder.hack.setting.Setting;

/**
 * Nicer feedback sounds: a crisp ding on a critical hit and a soft sound when you finish eating / drinking.
 *
 * <p>Both come from what the server says, so they fire exactly when the game decides it happened: the crit
 * animation (EntityAnimation CRIT) on someone you just hit, and the "finished using the item" status (9) on you.
 * Guessing it on the client - fall distance and attack cooldown at the moment of the swing - missed nearly every
 * crit, because the cooldown is already reset by then. The sound is played straight to you (not as a world sound),
 * so nothing mutes or attenuates it.
 */
public final class BetterSound extends Module {
    public BetterSound() {
        super("BetterSound", Category.RENDER);
    }

    public enum Crit {Ding, Pling, Bell, Arcade, Off}
    public enum Eat {Chime, Pop, Burp, Off}

    private final Setting<Crit> critSound = new Setting<>("CritSound", Crit.Ding);
    private final Setting<Eat> eatSound = new Setting<>("EatSound", Eat.Chime);
    private final Setting<Float> volume = new Setting<>("Volume", 0.8f, 0.1f, 2f);
    private final Setting<Float> pitch = new Setting<>("Pitch", 1.3f, 0.5f, 2f);

    /** Who you hit last and when - only crits on them are yours. */
    private volatile int lastHitId = -1;
    private volatile long lastHitAt;

    @EventHandler
    public void onAttack(EventAttack e) {
        if (e.getEntity() == null) return;
        lastHitId = e.getEntity().getId();
        lastHitAt = System.currentTimeMillis();
    }

    @EventHandler
    public void onPacket(PacketEvent.Receive e) {
        if (mc.player == null) return;
        if (e.getPacket() instanceof EntityAnimationS2CPacket anim && anim.getAnimationId() == EntityAnimationS2CPacket.CRIT) {
            if (critSound.getValue() == Crit.Off) return;
            if (anim.getEntityId() != lastHitId || System.currentTimeMillis() - lastHitAt > 600) return;
            play(switch (critSound.getValue()) {
                case Ding -> SoundEvents.ENTITY_EXPERIENCE_ORB_PICKUP;
                case Pling -> SoundEvents.BLOCK_NOTE_BLOCK_PLING.value();
                case Bell -> SoundEvents.BLOCK_NOTE_BLOCK_BELL.value();
                case Arcade -> SoundEvents.ENTITY_ARROW_HIT_PLAYER;
                default -> null;
            });
        } else if (e.getPacket() instanceof EntityStatusS2CPacket status && status.getStatus() == 9) {
            // 9 = you finished using an item (eating / drinking)
            if (eatSound.getValue() == Eat.Off || mc.world == null || status.getEntity(mc.world) != mc.player) return;
            play(switch (eatSound.getValue()) {
                case Chime -> SoundEvents.BLOCK_NOTE_BLOCK_CHIME.value();
                case Pop -> SoundEvents.ENTITY_ITEM_PICKUP;
                case Burp -> SoundEvents.ENTITY_PLAYER_BURP;
                default -> null;
            });
        }
    }

    private void play(SoundEvent sound) {
        if (sound == null) return;
        float vol = volume.getValue(), pit = pitch.getValue();
        // packets arrive on the network thread - sounds are started on the game thread
        mc.execute(() -> mc.getSoundManager().play(PositionedSoundInstance.ui(sound, pit, vol)));
    }
}
