const fs = require('fs');
const p = 'src/main/java/thunder/hack/features/modules/misc/automarket/config/AutoMarketConfigManager.java';
let s = fs.readFileSync(p, 'utf8');

// 1) Dynamic Island + BK sound
const islandStart = s.indexOf('            // Dynamic Island: animacja "Config <nazwa> Loaded"');
if (islandStart >= 0) {
    const islandEndAnchor = '            return true;\n';
    const islandEnd = s.indexOf(islandEndAnchor, islandStart);
    s = s.slice(0, islandStart) +
        `            // Zamiast wyspy BK - nasze powiadomienie o wczytanym profilu.
            if (!autoMarket.isLoading()) {
                MarketClient.getInstance().getNotificationManager().addNotificationOther(
                        thunder.hack.market.notify.NotificationType.SUCCESS, "Auto-Market",
                        Localizator.translate("modules.notifications.auto_market.config_loaded", name));
            }
` + s.slice(islandEnd);
}

// 2) Cloud export -> local share file
const exportStart = s.indexOf('    public void exportToCloud(String name, boolean privateMode) {');
const importStart = s.indexOf('    public void importFromCloud(String bkCode) {');
if (exportStart >= 0 && importStart > exportStart) {
    const shareCode = `    /** Katalog, w którym leżą profile udostępnione lokalnie (BK wysyłał je na swoje chmurowe API). */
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

`;
    s = s.slice(0, exportStart) + shareCode + s.slice(importStart).replace(/    public void importFromCloud\(String bkCode\) \{[\s\S]*?\n    \}\n/, '');
}

fs.writeFileSync(p, s);
console.log('ok');
