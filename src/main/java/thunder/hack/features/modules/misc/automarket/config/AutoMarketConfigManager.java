package thunder.hack.features.modules.misc.automarket.config;

import com.google.gson.JsonObject;
import thunder.hack.market.MarketClient;
import thunder.hack.market.config.ConfigManager;
import thunder.hack.market.file.FileManager;
import thunder.hack.market.file.SafeJsonFile;
import thunder.hack.market.util.Localizator;
import thunder.hack.features.modules.misc.AutoMarket;
import thunder.hack.market.setting.Setting;
import thunder.hack.market.util.ClientConstants;
import thunder.hack.market.util.ServerUtility;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public class AutoMarketConfigManager {
    private static final File DIRECTORY = new File(FileManager.DIRECTORY, ClientConstants.DIR_NAME);
    private static final int CLOUD_KEY_LENGTH = 12;
    private final List<ConfigInfo> configs = new ArrayList<>();

    public static class ConfigInfo {
        public String name;
        public String filename;
        public long date;
        public String server;
        public String favicon;

        public ConfigInfo(String name, String filename, long date, String server, String favicon) {
            this.name = name;
            this.filename = filename;
            this.date = date;
            this.server = server;
            this.favicon = favicon;
        }
    }

    private final AutoMarket autoMarket;

    public AutoMarketConfigManager(AutoMarket autoMarket) {
        this.autoMarket = autoMarket;
        if (!DIRECTORY.exists()) {
            DIRECTORY.mkdir();
        }
        refresh(false);
    }

    public static String sanitizeProfileName(String value) {
        return ConfigManager.sanitizeConfigName(value);
    }

    private static File getProfileFile(String name) {
        if (name != null && !name.isBlank()) {
            File exactFile = new File(DIRECTORY, name + ".json");
            if (exactFile.exists()) {
                return exactFile;
            }
        }
        return new File(DIRECTORY, sanitizeProfileName(name) + ".json");
    }

    public boolean profileExists(String name) {
        return getProfileFile(name).exists();
    }

    private File normalizeConfigFile(File file) {
        try { SafeJsonFile.read(file.toPath(), AutoMarketConfigManager::validProfile); }
        catch (IOException error) {
            MarketClient.LOGGER.warn("Preserving unreadable profile {}", file.getName(), error);
            return file;
        }
        String filename = file.getName().substring(0, file.getName().length() - ".json".length());
        String safeBase = sanitizeProfileName(filename);
        String finalName = safeBase;
        File targetFile = new File(DIRECTORY, finalName + ".json");
        int i = 1;

        while (!file.getName().equals(targetFile.getName()) && targetFile.exists()) {
            finalName = safeBase + "_" + i;
            targetFile = new File(DIRECTORY, finalName + ".json");
            i++;
        }

        File normalizedFile = file;
        if (!file.getName().equals(targetFile.getName())) {
            if (file.renameTo(targetFile)) {
                normalizedFile = targetFile;
            } else {
                finalName = filename;
            }
        }

        patchConfigName(normalizedFile, finalName);
        syncActiveProfileName(filename, finalName);
        return normalizedFile;
    }

    private void patchConfigName(File file, String name) {
        try {
            JsonObject json = SafeJsonFile.read(file.toPath(), AutoMarketConfigManager::validProfile);
            if (json.has(ClientConstants.JSON_NAME) && name.equals(json.get(ClientConstants.JSON_NAME).getAsString())) {
                return;
            }
            json.addProperty(ClientConstants.JSON_NAME, name);
            SafeJsonFile.write(file.toPath(), json, AutoMarketConfigManager::validProfile);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private void syncActiveProfileName(String oldName, String newName) {
        if (autoMarket == null || oldName.equals(newName)) {
            return;
        }
        String activeProfile = autoMarket.getActiveProfile();
        String configuredProfile = autoMarket.configName.getText();
        if ((activeProfile != null && oldName.equalsIgnoreCase(activeProfile))
                || (configuredProfile != null && oldName.equalsIgnoreCase(configuredProfile))) {
            autoMarket.setActiveProfile(newName);
            autoMarket.setLoadingProfile(true);
            try {
                autoMarket.configName.setText(newName);
            } finally {
                autoMarket.setLoadingProfile(false);
            }
        }
    }

    private static String sanitizeServer(String value) {
        if (value == null || value.isBlank() || value.replace("\u00A7", "").isBlank()) {
            return ClientConstants.DEFAULT_SERVER;
        }
        return value;
    }

    public void refresh() {
        refresh(true);
    }

    private void refresh(boolean normalizeNames) {
        configs.clear();
        File[] files = DIRECTORY.listFiles((dir, name) -> name.endsWith(".json")
                && !name.equals("autocfg-overrides.json"));
        if (files != null) {
            for (File file : files) {
                if (normalizeNames) {
                    file = normalizeConfigFile(file);
                }
                String filename = file.getName().replace(".json", "");
                try {
                    JsonObject json = SafeJsonFile.read(file.toPath(), AutoMarketConfigManager::validProfile);
                    String name = filename;
                    long date = json.has(ClientConstants.JSON_DATE) ? json.get(ClientConstants.JSON_DATE).getAsLong() : 0;
                    String server = json.has(ClientConstants.JSON_SERVER) ? sanitizeServer(json.get(ClientConstants.JSON_SERVER).getAsString())
                            : ClientConstants.DEFAULT_SERVER;
                    String favicon = json.has(ClientConstants.JSON_FAVICON) ? json.get(ClientConstants.JSON_FAVICON).getAsString() : null;
                    configs.add(new ConfigInfo(name, filename, date, server, favicon));
                } catch (Exception e) {
                    e.printStackTrace();
                    configs.add(new ConfigInfo(filename, filename, 0, ClientConstants.DEFAULT_SERVER, null));
                }
            }
        }
    }

    public void save(String name) {
        if (autoMarket == null || autoMarket.isLoading())
            return;
        String finalName = sanitizeProfileName(name);

        File file = new File(DIRECTORY, finalName + ".json");
        JsonObject json;
        try {
            json = file.exists() ? SafeJsonFile.read(file.toPath(), AutoMarketConfigManager::validProfile) : new JsonObject();
        } catch (IOException error) {
            MarketClient.LOGGER.error("Refusing to overwrite unreadable market profile {}", finalName, error);
            return;
        }
        json.addProperty(ClientConstants.JSON_NAME, finalName);
        json.addProperty(ClientConstants.JSON_DATE, System.currentTimeMillis());
        String currentServer = ServerUtility.getCurrentServerAddress(ClientConstants.DEFAULT_SERVER);
        if (!currentServer.equals(ClientConstants.DEFAULT_SERVER)) {
            json.addProperty(ClientConstants.JSON_SERVER, currentServer);
            String favicon = ServerUtility.getCurrentServerFaviconBase64();
            if (favicon != null) {
                json.addProperty(ClientConstants.JSON_FAVICON, favicon);
            }
        }

        JsonObject settings = json.has(ClientConstants.JSON_SETTINGS) ? json.getAsJsonObject(ClientConstants.JSON_SETTINGS).deepCopy() : new JsonObject();
        for (Setting setting : autoMarket.getMarketSettings()) {
            settings.add(setting.getName(), setting.save());
        }
        json.add(ClientConstants.JSON_SETTINGS, settings);

        if (!DIRECTORY.exists())
            DIRECTORY.mkdirs();
        try {
            SafeJsonFile.write(file.toPath(), json, AutoMarketConfigManager::validProfile);
        } catch (IOException e) {
            MarketClient.LOGGER.error("Failed to save market profile {}", finalName, e);
            return;
        }

    }

    private void resetToDefaults() {
        autoMarket.setLoading(true);
        try {
            autoMarket.refreshRate.setCurrentValue(77.0f);
            autoMarket.confirmDelay.setCurrentValue(173.0f);
            autoMarket.restartDelay.setCurrentValue(1500.0f);
            autoMarket.aggressiveMode.setEnabled(false);
            autoMarket.autoJump.setEnabled(false);
            autoMarket.autoSellEnabled.setEnabled(false);
            autoMarket.showHistory.setEnabled(true);
            autoMarket.sellCommand.text(ClientConstants.DEFAULT_SELL_CMD);
            autoMarket.marketCommand.text(ClientConstants.DEFAULT_MARKET_CMD);
            autoMarket.customMarketTitle.text("");
            autoMarket.confirmSlotSetting.setCurrentValue(11.0f);
            autoMarket.sortingSlotSetting.setCurrentValue(53.0f);
            autoMarket.refreshSlotSetting.setCurrentValue(0.0f);
            autoMarket.nextPageSlotSetting.setCurrentValue(26.0f);
            autoMarket.sortingKeyword.text(ClientConstants.DEFAULT_SORT_KW);
            autoMarket.confirmItemName.text("");
            autoMarket.loreRegex.text("(?i).*Koszt.*?([\\d.,]+(?:mld|[km])?).*");
            autoMarket.loreSellerRegex.text("");
            autoMarket.itemRegistry.getValue().clear();
            autoMarket.itemRegistry.notifyChanged();
        } finally {
            autoMarket.setLoading(false);
        }
    }

    public static boolean validProfile(JsonObject json) {
        return json.has(ClientConstants.JSON_SETTINGS) && json.get(ClientConstants.JSON_SETTINGS).isJsonObject();
    }

    public void load(String name) { loadProfile(name); }
    public boolean loadProfile(String name) {
        if (autoMarket == null)
            return false;
        File file = getProfileFile(name);
        if (!file.exists() && !java.nio.file.Files.exists(SafeJsonFile.backup(file.toPath()))) {
            MarketClient.LOGGER.warn("Market profile not found: {}", name);
            return false;
        }

        try {
            JsonObject json = SafeJsonFile.read(file.toPath(), AutoMarketConfigManager::validProfile);
            JsonObject settings = json.getAsJsonObject(ClientConstants.JSON_SETTINGS);

            if (settings != null) {
                boolean previousLoading = autoMarket.isLoading();
                boolean previousSuppress = thunder.hack.market.setting.impl.AbstractSetting.suppressSave;
                java.util.Map<Setting, com.google.gson.JsonElement> previous = new java.util.LinkedHashMap<>();
                for (Setting setting : autoMarket.getMarketSettings()) previous.put(setting, setting.save().deepCopy());
                autoMarket.setLoading(true);
                thunder.hack.market.setting.impl.AbstractSetting.suppressSave = true;
                try {
                    for (Setting setting : autoMarket.getMarketSettings()) {
                        String fullName = setting.getName();
                        if (settings.has(fullName)) {
                            setting.load(settings.get(fullName));
                        } else {
                            String shortName = fullName.substring(fullName.lastIndexOf('.') + 1);
                            if (settings.has(shortName)) {
                                setting.load(settings.get(shortName));
                            }
                        }
                    }
                } catch (RuntimeException invalid) {
                    for (var entry : previous.entrySet()) {
                        try { entry.getKey().load(entry.getValue()); }
                        catch (RuntimeException rollback) { invalid.addSuppressed(rollback); }
                    }
                    throw invalid;
                } finally {
                    autoMarket.setLoading(previousLoading);
                    thunder.hack.market.setting.impl.AbstractSetting.suppressSave = previousSuppress;
                }
            }

            if (autoMarket != null) {
                autoMarket.syncControllersConfig();
            }
            // Zamiast wyspy BK - nasze powiadomienie o wczytanym profilu.
            if (!autoMarket.isLoading()) {
                MarketClient.getInstance().getNotificationManager().addNotificationOther(
                        thunder.hack.market.notify.NotificationType.SUCCESS, "Auto-Market",
                        Localizator.translate("modules.notifications.auto_market.config_loaded", name));
            }
            return true;
        } catch (Exception e) {
            MarketClient.getInstance().getNotificationManager().addNotificationOther(
                    thunder.hack.market.notify.NotificationType.ERROR,
                    "Auto-Market", Localizator.translate("modules.notifications.auto_market.config_load_error", name));
            return false;
        }
    }

    public void delete(String name) {
        File file = new File(DIRECTORY, name + ".json");
        if (!file.exists()) {
            file = new File(DIRECTORY, sanitizeProfileName(name) + ".json");
        }
        if (file.exists() && file.delete() && autoMarket != null) {
            try { java.nio.file.Files.deleteIfExists(SafeJsonFile.backup(file.toPath())); }
            catch (IOException error) { MarketClient.LOGGER.warn("Could not remove market backup", error); }
            String deletedProfile = file.getName().replace(".json", "");
            String activeProfile = autoMarket.getActiveProfile();
            String configuredProfile = autoMarket.configName.getText();
            if ((activeProfile != null && deletedProfile.equalsIgnoreCase(activeProfile))
                    || (configuredProfile != null && deletedProfile.equalsIgnoreCase(configuredProfile))) {
                autoMarket.setActiveProfile("default");
                autoMarket.setLoadingProfile(true);
                try {
                    autoMarket.configName.setText("default");
                } finally {
                    autoMarket.setLoadingProfile(false);
                }
            }
        }
        refresh();
    }

    public boolean rename(String oldName, String newName) {
        if (newName == null || newName.trim().isEmpty())
            return false;
        final String trimmedName = sanitizeProfileName(newName);
        File oldFile = getProfileFile(oldName);
        File newFile = new File(DIRECTORY, trimmedName + ".json");
        if (!oldFile.exists() || newFile.exists())
            return false;
        try {
            JsonObject json = SafeJsonFile.read(oldFile.toPath(), AutoMarketConfigManager::validProfile);
            json.addProperty(ClientConstants.JSON_NAME, trimmedName);
            SafeJsonFile.write(newFile.toPath(), json, AutoMarketConfigManager::validProfile);
            java.nio.file.Files.delete(oldFile.toPath());
            java.nio.file.Files.deleteIfExists(SafeJsonFile.backup(oldFile.toPath()));
        } catch (Exception e) {
            MarketClient.LOGGER.error("Failed to rename market profile", e);
            return false;
        }
        // If this was the active profile, update activeProfile + configName without
        // triggering save/load
        if (autoMarket != null && oldName.equalsIgnoreCase(autoMarket.getActiveProfile())) {
            autoMarket.setActiveProfile(trimmedName);
            autoMarket.setLoadingProfile(true);
            try {
                autoMarket.configName.setText(trimmedName);
            } finally {
                autoMarket.setLoadingProfile(false);
            }
        }
        refresh();
        return true;
    }

    /** Katalog, w którym leżą profile udostępnione lokalnie (BK wysyłał je na swoje chmurowe API). */
    private static final File SHARED_DIRECTORY = new File(FileManager.DIRECTORY, "shared");

    public void exportToCloud(String name, boolean privateMode) {
        String finalName = sanitizeProfileName(name);
        save(finalName);
        File file = new File(DIRECTORY, finalName + ".json");
        if (!file.exists()) {
            MarketClient.getInstance().getNotificationManager().addNotificationOther(
                    thunder.hack.market.notify.NotificationType.ERROR, "Auto-Market",
                    Localizator.translate("modules.notifications.auto_market.config_file_missing"));
            return;
        }
        try {
            if (!SHARED_DIRECTORY.exists()) SHARED_DIRECTORY.mkdirs();
            File target = new File(SHARED_DIRECTORY, finalName + ".json");
            java.nio.file.Files.copy(file.toPath(), target.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            net.minecraft.client.MinecraftClient.getInstance().keyboard.setClipboard(target.getAbsolutePath());
            MarketClient.getInstance().getNotificationManager().addNotificationOther(
                    thunder.hack.market.notify.NotificationType.SUCCESS, "Auto-Market",
                    Localizator.translate("modules.notifications.auto_market.config_shared"));
        } catch (IOException e) {
            MarketClient.LOGGER.error("Failed to share market profile", e);
            MarketClient.getInstance().getNotificationManager().addNotificationOther(
                    thunder.hack.market.notify.NotificationType.ERROR, "Auto-Market",
                    Localizator.translate("modules.notifications.auto_market.config_cloud_error"));
        }
    }

    /** Import profilu z pliku w katalogu shared; argument to nazwa profilu lub ścieżka do pliku. */
    public void importFromCloud(String code) {
        if (code == null || code.isBlank()) return;
        File source = new File(code.trim());
        if (!source.isAbsolute()) source = new File(SHARED_DIRECTORY, code.trim() + ".json");
        if (!source.exists()) {
            MarketClient.getInstance().getNotificationManager().addNotificationOther(
                    thunder.hack.market.notify.NotificationType.ERROR, "Auto-Market",
                    Localizator.translate("modules.notifications.auto_market.config_not_found"));
            return;
        }
        try {
            String baseName = source.getName().replace(".json", "");
            File target = new File(DIRECTORY, sanitizeProfileName(baseName) + ".json");
            java.nio.file.Files.copy(source.toPath(), target.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            refresh();
            loadProfile(target.getName().replace(".json", ""));
            MarketClient.getInstance().getNotificationManager().addNotificationOther(
                    thunder.hack.market.notify.NotificationType.SUCCESS, "Auto-Market",
                    Localizator.translate("modules.notifications.auto_market.config_imported", baseName));
        } catch (IOException e) {
            MarketClient.LOGGER.error("Failed to import market profile", e);
        }
    }

    public List<ConfigInfo> getConfigs() {
        return configs;
    }
}
