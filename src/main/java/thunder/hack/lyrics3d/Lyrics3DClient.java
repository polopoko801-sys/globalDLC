package thunder.hack.lyrics3d;

import net.minecraft.util.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The namespace the ported engine lives under.
 *
 * <p>Resources were moved from {@code assets/lyrics3d} to {@code assets/gombal}, so every identifier the engine
 * builds has to carry this namespace; everything else about the engine is BK's own code.
 */
public final class Lyrics3DClient {
    public static final String MOD_ID = "gombal";
    public static final Logger LOGGER = LoggerFactory.getLogger("gombal-lyrics3d");

    private static final Lyrics3DClient INSTANCE = new Lyrics3DClient();

    private Lyrics3DClient() {
    }

    public static Lyrics3DClient getInstance() {
        return INSTANCE;
    }

    public static Identifier id(String path) {
        return Identifier.of(MOD_ID, path);
    }
}
