package thunder.hack.market.util;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * Tłumaczenia przeniesione razem z AutoMarket-em. Pliki .lang leżą w {@code assets/gombal/lang}, w tym
 * samym formacie co w BK, więc klucze z oryginalnego kodu działają bez zmian.
 */
public final class Localizator {
    private static final Language DEFAULT_LANG = Language.EN_US;
    private static final Map<String, String> translations = new HashMap<>();
    private static final Map<String, String> displayAliases = new HashMap<>();
    private static Language currentLanguage = DEFAULT_LANG;
    private static boolean loaded = false;

    public static synchronized void loadTranslations() {
        Map<String, String> english = readTranslations(DEFAULT_LANG);
        translations.clear();
        translations.putAll(english);
        if (currentLanguage != DEFAULT_LANG) {
            translations.putAll(readTranslations(currentLanguage));
        }
        displayAliases.clear();
        english.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry -> {
            String translated = translations.get(entry.getKey());
            if (translated != null && !translated.equals(entry.getValue())) {
                displayAliases.putIfAbsent(entry.getValue(), translated);
            }
        });
        loaded = true;
    }

    private static Map<String, String> readTranslations(Language language) {
        String langFile = "/assets/" + thunder.hack.market.MarketClient.MOD_ID + "/lang/" + language.getCode() + ".lang";
        InputStream stream = Localizator.class.getResourceAsStream(langFile);
        Map<String, String> result = new HashMap<>();
        if (stream == null) {
            return result;
        }
        try (stream; BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                line = removeComments(line).trim();
                if (line.isEmpty()) continue;
                int equalIndex = line.indexOf('=');
                if (equalIndex < 0) continue;
                String key = line.substring(0, equalIndex).trim();
                if (key.isEmpty()) continue;
                result.put(key, line.substring(equalIndex + 1).trim());
            }
        } catch (IOException ignored) {
        }
        return result;
    }

    public static void setLanguage(Language language) {
        currentLanguage = language == null ? DEFAULT_LANG : language;
        loadTranslations();
    }

    public static String translate(String key) {
        if (!loaded) loadTranslations();
        return key == null ? "" : translations.getOrDefault(key, displayAliases.getOrDefault(key, key));
    }

    public static String translate(String key, Object... args) {
        return String.format(translate(key), args);
    }

    public static String translateOrEmpty(String key) {
        if (!loaded) loadTranslations();
        return translations.getOrDefault(key, " ");
    }

    private static String removeComments(String line) {
        int commentIndex = line.indexOf('#');
        return commentIndex < 0 ? line : line.substring(0, commentIndex);
    }

    private Localizator() {
    }

    public static Language getCurrentLanguage() {
        return currentLanguage;
    }
}
