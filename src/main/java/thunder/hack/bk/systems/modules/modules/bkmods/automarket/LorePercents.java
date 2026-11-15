package thunder.hack.bk.systems.modules.modules.bkmods.automarket;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Percent stats in item lore - "Obrażenia: +12%", "Szansa na krytyka 7.5%" - read as label -> value, so an
 * Auto Rynek entry can require a minimum for each one (a sword bought only with at least N% of a stat).
 */
public final class LorePercents {
    private LorePercents() {
    }

    private static final Pattern CODES = Pattern.compile("(?i)§[0-9a-fk-orx]");
    private static final Pattern MARKS = Pattern.compile("\\p{M}+");
    /** label (anything before the number), then the number with an optional sign, then '%'. */
    private static final Pattern LINE = Pattern.compile("^(.*?)[\\s:=\\-»>]*([+\\-]?\\d+(?:[.,]\\d+)?)\\s*%");

    /** Lowercase, no colour codes, no diacritics, no decoration - the form labels are compared in. */
    public static String normalize(String line) {
        if (line == null) return "";
        String s = CODES.matcher(line).replaceAll("");
        s = MARKS.matcher(Normalizer.normalize(s, Normalizer.Form.NFD)).replaceAll("");
        return s.replace('ł', 'l').replace('Ł', 'L').replace(' ', ' ').toLowerCase(Locale.ROOT).trim();
    }

    /** Every "label ... N%" line, in lore order; the label is normalized, the first one wins when repeated. */
    public static Map<String, Double> read(List<String> loreLines) {
        Map<String, Double> out = new LinkedHashMap<>();
        if (loreLines == null) return out;
        for (String raw : loreLines) {
            String line = normalize(raw);
            Matcher m = LINE.matcher(line);
            if (!m.find()) continue;
            String label = m.group(1).replaceAll("[^a-z0-9 ]", " ").replaceAll("\\s+", " ").trim();
            if (label.length() < 2) continue;
            try {
                out.putIfAbsent(label, Double.parseDouble(m.group(2).replace(',', '.')));
            } catch (NumberFormatException ignored) {
            }
        }
        return out;
    }

    /** True when every required label is present with at least its minimum (no minimums = always true). */
    public static boolean meets(Map<String, Double> minimums, List<String> loreLines) {
        if (minimums == null || minimums.isEmpty()) return true;
        Map<String, Double> have = read(loreLines);
        for (Map.Entry<String, Double> need : minimums.entrySet()) {
            if (need.getValue() == null || need.getValue() <= 0) continue;
            Double value = have.get(need.getKey());
            if (value == null) {
                // a server may reword a label a little: accept one that contains the other
                for (Map.Entry<String, Double> h : have.entrySet())
                    if (h.getKey().contains(need.getKey()) || need.getKey().contains(h.getKey())) {
                        value = h.getValue();
                        break;
                    }
            }
            if (value == null || value < need.getValue()) return false;
        }
        return true;
    }

    public static List<String> describe(Map<String, Double> minimums) {
        List<String> out = new ArrayList<>();
        if (minimums != null) minimums.forEach((k, v) -> out.add(k + " >= " + v + "%"));
        return out;
    }
}
