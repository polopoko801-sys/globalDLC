package thunder.hack.market.file;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.minecraft.client.MinecraftClient;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

/**
 * Katalog, w którym AutoMarket trzyma swoje profile i listę linków - w BK był to folder klienta, tutaj
 * jest osobny folder rynku, żeby przeniesione pliki nie mieszały się z konfiguracją GlobalDLC.
 */
public final class FileManager {
    public static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    public static final File DIRECTORY = new File(MinecraftClient.getInstance().runDirectory, "GlobalDLC/market");
    public static final String DEFAULT_FILE_TYPE = "bk";

    static {
        try {
            if (!DIRECTORY.exists()) {
                Files.createDirectories(DIRECTORY.toPath());
            }
        } catch (IOException error) {
            System.err.println("Error creating directory: " + error.getMessage());
        }
    }

    private FileManager() {
    }
}
