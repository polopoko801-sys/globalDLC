package thunder.hack.bk.systems.file;

import java.io.File;

/** BK's data folder, here inside this client's own folder. */
public final class FileManager {
    public static final File DIRECTORY = new File(net.minecraft.client.MinecraftClient.getInstance().runDirectory,
            thunder.hack.core.manager.client.ConfigManager.CONFIG_FOLDER_NAME + File.separator + "bk");

    static {
        DIRECTORY.mkdirs();
    }

    private FileManager() {
    }
}
