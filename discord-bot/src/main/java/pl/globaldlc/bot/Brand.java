package pl.globaldlc.bot;

import net.dv8tion.jda.api.EmbedBuilder;

import java.awt.Color;
import java.time.Instant;

/**
 * One look for every message the bot sends: the GlobalDLC logo and name on top, the colour bar, and a footer with
 * the logo and the time. {@link #logo} is the bot's avatar, set once the bot is logged in.
 */
final class Brand {
    private Brand() {
    }

    static volatile String logo;
    static final String NAME = "GlobalDLC";
    static final String FOOTER = "GlobalDLC  •  najlepszy klient";

    /** A branded embed: logo + name as the author, footer with the logo, the current time. */
    static EmbedBuilder embed() {
        return new EmbedBuilder()
                .setColor(LicenseCommands.INFO)
                .setAuthor(NAME, null, logo)
                .setFooter(FOOTER, logo)
                .setTimestamp(Instant.now());
    }

    static EmbedBuilder embed(Color c) {
        return embed().setColor(c);
    }

    /** The status icon for a colour (success / error / warning / info). */
    static String icon(Color c) {
        if (LicenseCommands.OK.equals(c)) return "✅";
        if (LicenseCommands.BAD.equals(c)) return "❌";
        if (LicenseCommands.WARN.equals(c)) return "⚠️";
        return "ℹ️";
    }

    /** The title with the status icon in front - unless it already starts with an emoji or symbol. */
    static String titled(Color c, String title) {
        if (title == null || title.isEmpty()) return title;
        int cp = title.codePointAt(0);
        if (!Character.isLetterOrDigit(cp)) return title;
        return icon(c) + "  " + title;
    }
}
