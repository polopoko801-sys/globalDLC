package pl.globaldlc.bot;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/** The licence lengths /stworz and /przedluz offer. */
public enum Duration {
    DZIEN("dzien", "1 dzien", 1),
    TYDZIEN("tydzien", "7 dni", 7),
    MIESIAC("miesiac", "30 dni", 30),
    TRZY_MIESIACE("3miesiace", "90 dni", 90),
    ROK("rok", "365 dni", 365),
    LIFETIME("lifetime", "Lifetime (na zawsze)", 0);

    public final String id, label;
    public final int days;

    Duration(String id, String label, int days) {
        this.id = id;
        this.label = label;
        this.days = days;
    }

    public static Duration of(String id) {
        for (Duration d : values()) if (d.id.equalsIgnoreCase(id)) return d;
        return null;
    }

    /** The expiry for a licence starting {@code from}; 0 = lifetime. */
    public long expiryFrom(long from) {
        return days == 0 ? 0L : from + days * 86_400_000L;
    }

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(ZoneId.of("Europe/Warsaw"));

    /** "Lifetime", or the date plus Discord's live relative time (<t:..:R>). */
    public static String describe(long expires) {
        if (expires <= 0) return "Lifetime";
        return FMT.format(Instant.ofEpochMilli(expires)) + " (<t:" + expires / 1000 + ":R>)";
    }
}
