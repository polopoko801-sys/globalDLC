package thunder.hack.market.config;

import com.google.gson.JsonObject;
import thunder.hack.market.MarketClient;
import thunder.hack.market.file.FileManager;

import java.io.File;
import java.io.IOException;

public class WebhookConfig {
    private static final File FILE = new File(FileManager.DIRECTORY, "webhooks.json");
    private static String webhookUrl = "";

    public static void load() {
        if (!FILE.exists())
            return;
        try {
            JsonObject json = thunder.hack.market.file.SafeJsonFile.read(FILE.toPath());
            if (json.has("webhookUrl")) {
                webhookUrl = json.get("webhookUrl").getAsString();
            }
        } catch (IOException e) {
            MarketClient.LOGGER.error("Failed to load webhook config", e);
        }
    }

    public static void save(String url) {
        webhookUrl = url;
        JsonObject json = new JsonObject();
        json.addProperty("webhookUrl", url);
        try {
            thunder.hack.market.file.SafeJsonFile.write(FILE.toPath(), json);
        } catch (IOException e) {
            MarketClient.LOGGER.error("Failed to save webhook config", e);
        }
    }

    public static String getUrl() {
        return webhookUrl;
    }
}

