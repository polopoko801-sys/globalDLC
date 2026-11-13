package thunder.hack.bk.systems.config;

import com.google.gson.JsonObject;
import thunder.hack.bk.BKClientInit;
import thunder.hack.bk.systems.file.FileManager;

import java.io.File;
import java.io.IOException;

public class WebhookConfig {
    private static final File FILE = new File(FileManager.DIRECTORY, "webhooks.json");
    private static String webhookUrl = "";

    public static void load() {
        if (!FILE.exists())
            return;
        try {
            JsonObject json = thunder.hack.bk.systems.file.SafeJsonFile.read(FILE.toPath());
            if (json.has("webhookUrl")) {
                webhookUrl = json.get("webhookUrl").getAsString();
            }
        } catch (IOException e) {
            BKClientInit.LOGGER.error("Failed to load webhook config", e);
        }
    }

    public static void save(String url) {
        webhookUrl = url;
        JsonObject json = new JsonObject();
        json.addProperty("webhookUrl", url);
        try {
            thunder.hack.bk.systems.file.SafeJsonFile.write(FILE.toPath(), json);
        } catch (IOException e) {
            BKClientInit.LOGGER.error("Failed to save webhook config", e);
        }
    }

    public static String getUrl() {
        return webhookUrl;
    }
}

