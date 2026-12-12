package thunder.hack.market.util;

import net.minecraft.util.Identifier;

/**
 * W BK tryby ustawień mogły mieć animowane sprite'y. Nasz GUI rysuje tryby tekstem, więc klasa
 * istnieje tylko po to, żeby przeniesiony kod ustawień się kompilował.
 */
public class SpriteAnimationPlayer {
    private final Identifier animationId;
    private boolean playing = true;

    public SpriteAnimationPlayer(Identifier animationId) {
        this.animationId = animationId;
    }

    public Identifier getAnimationId() {
        return animationId;
    }

    public boolean isPlaying() {
        return playing;
    }

    public void setPlaying(boolean playing) {
        this.playing = playing;
    }

    public void reset() {
    }

    public void update() {
    }

    public boolean isFinished() {
        return !playing;
    }
}
