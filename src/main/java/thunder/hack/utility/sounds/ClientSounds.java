package thunder.hack.utility.sounds;

/**
 * The sound pack, one constant per event - the same names BK's client uses.
 *
 * <p>The files and the event table live in the {@code gombal_sounds} namespace, which is BK's own sounds.json
 * with only the namespace renamed: every event keeps its original name and file, including the click sets, the
 * chat sounds, the kill effects and the hit sounds.
 */
public final class ClientSounds {
    public static final ClientSoundInstance CLICKGUI_OPEN = new ClientSoundInstance("clickgui_open", 1f);
    public static final ClientSoundInstance MODULE = new ClientSoundInstance("toggle", 1f);
    public static final ClientSoundInstance APPLEPAY = new ClientSoundInstance("applepay", 1f);
    public static final ClientSoundInstance WELCOME = new ClientSoundInstance("welcome", 1f);
    public static final ClientSoundInstance CRITICAL = new ClientSoundInstance("critical", 1f);
    public static final ClientSoundInstance TYPING = new ClientSoundInstance("typing", 1f);
    public static final ClientSoundInstance CHAT_SEND = new ClientSoundInstance("chat_send", 1f);
    public static final ClientSoundInstance CHAT_REMOVE = new ClientSoundInstance("chat/remove", 1f);
    public static final ClientSoundInstance SPOTLIGHT_CLOSE = new ClientSoundInstance("spotclose", 1f);
    public static final ClientSoundInstance KILL_PULSE = new ClientSoundInstance("kill_pulse", 1f);
    public static final ClientSoundInstance KILL_KNOCK = new ClientSoundInstance("kill_knock", 1f);
    public static final ClientSoundInstance KILL_SPARKS = new ClientSoundInstance("kill_sparks", 1f);
    public static final ClientSoundInstance KILL_ECHO = new ClientSoundInstance("kill_echo", 1f);
    public static final ClientSoundInstance MOAN1 = new ClientSoundInstance("moan1", 1f);
    public static final ClientSoundInstance MOAN2 = new ClientSoundInstance("moan2", 1f);
    public static final ClientSoundInstance MOAN3 = new ClientSoundInstance("moan3", 1f);
    public static final ClientSoundInstance MOAN4 = new ClientSoundInstance("moan4", 1f);
    public static final ClientSoundInstance CRIME = new ClientSoundInstance("crime", 1f);
    public static final ClientSoundInstance METALLIC = new ClientSoundInstance("metallic", 1f);

    private ClientSounds() {
    }
}
