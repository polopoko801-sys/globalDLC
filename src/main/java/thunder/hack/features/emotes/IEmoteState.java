package thunder.hack.features.emotes;

/** Poza emotki doczepiona do stanu renderu gracza (wartości z {@code Emote} + waga na końcu), albo null. */
public interface IEmoteState {
    float[] gombal$getEmotePose();

    void gombal$setEmotePose(float[] pose);
}
