package thunder.hack.utility.sounds;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.client.sound.SoundInstance;
import net.minecraft.sound.SoundCategory;
import net.minecraft.util.Identifier;

/**
 * A client sound played from the sound pack the ported client ships with.
 *
 * <p>It is a {@link PositionedSoundInstance} at the origin with no attenuation: a HUD click has no place in the
 * world, it must be audible wherever the player is. The original waits for the loading overlay to clear before
 * playing, so nothing queued during startup fires late; the same check is kept here, and the play itself is
 * marshalled onto the client thread because sounds can be triggered from settings or from a module toggle.
 */
public class ClientSoundInstance extends PositionedSoundInstance {
    private final String fileName;

    public ClientSoundInstance(String fileName, float volume) {
        this(fileName, volume, 1f);
    }

    public ClientSoundInstance(String fileName, float volume, float pitch) {
        super(Identifier.of("gombal_sounds", fileName), SoundCategory.MASTER, volume, pitch,
                SoundInstance.createRandom(), false, 0, AttenuationType.NONE, 0.0, 0.0, 0.0, true);
        this.fileName = fileName;
    }

    public void play(float volume) {
        play(volume, 1f);
    }

    public void play(float volume, float pitch) {
        if (volume <= 0f) return;
        MinecraftClient client = MinecraftClient.getInstance();
        Runnable playback = () -> {
            if (client.getOverlay() == null && client.getSoundManager() != null)
                client.getSoundManager().play(new ClientSoundInstance(fileName, volume, pitch));
        };
        if (client.isOnThread()) playback.run();
        else client.execute(playback);
    }
}
