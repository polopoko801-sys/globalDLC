package pl.globaldlc.bot;

import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.entities.UserSnowflake;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;

/**
 * The server's ranks (/stworz-rangi): created once with their colours, top to bottom in this order, and the ones
 * the bot hands out by itself - Zweryfikowany after the verification, Klient (and Seller) with a licence.
 */
final class Roles {
    private Roles() {
    }

    static final String OWNER = "👑 Właściciel", MOD = "🔨 Moderator", SUPPORT = "🎧 Support", SELLER = "💎 Seller",
            CUSTOMER = "⭐ Klient", PARTNER = "🤝 Partner", MEDIA = "🎥 Media", VERIFIED = "✅ Zweryfikowany",
            CONFIG = "⚙️ Config";

    private record Def(String name, int color, boolean hoist) {
    }

    /** Highest first. */
    private static final List<Def> RANKS = List.of(
            new Def(OWNER, 0xF1C40F, true),
            new Def(MOD, 0xE67E22, true),
            new Def(SUPPORT, 0x3498DB, true),
            new Def(SELLER, 0x9B59B6, true),
            new Def(CUSTOMER, 0x2ECC71, true),
            new Def(PARTNER, 0x1ABC9C, true),
            new Def(CONFIG, 0x00BCD4, true),
            new Def(MEDIA, 0xE91E63, true),
            new Def(VERIFIED, 0x95A5A6, false));

    static Role find(Guild g, String name) {
        return g.getRolesByName(name, true).stream().findFirst().orElse(null);
    }

    /** The role, created (with its colour) if the server does not have it yet. */
    static Role ensure(Guild g, String name) {
        Role r = find(g, name);
        if (r != null) return r;
        for (Def d : RANKS)
            if (d.name().equals(name))
                return g.createRole().setName(d.name()).setColor(new Color(d.color())).setHoisted(d.hoist()).setMentionable(true).complete();
        return g.createRole().setName(name).complete();
    }

    /** Gives a role if the server has it (never fails the caller - a missing role or permission is just skipped). */
    static void give(Guild g, long userId, String name) {
        Role r = find(g, name);
        if (r == null) return;
        g.addRoleToMember(UserSnowflake.fromId(userId), r).queue(null, err -> { });
    }

    /** /stworz-rangi */
    static void run(SlashCommandInteractionEvent e) {
        Guild g = e.getGuild();
        if (g == null) return;
        e.deferReply(true).queue();
        LicenseCommands.offThread(() -> build(e, g));
    }

    /** The roles themselves - runs on a worker thread, never on JDA's event thread. */
    private static void build(SlashCommandInteractionEvent e, Guild g) {
        List<String> made = new ArrayList<>(), had = new ArrayList<>();
        try {
            for (Def d : RANKS) {
                if (find(g, d.name()) != null) had.add(d.name());
                else {
                    ensure(g, d.name());
                    made.add(d.name());
                }
            }
            // the owner gets the crown
            g.retrieveOwner().queue(owner -> give(g, owner.getIdLong(), OWNER), err -> { });
        } catch (Exception ex) {
            e.getHook().sendMessageEmbeds(LicenseCommands.embed(LicenseCommands.BAD, "Nie wszystko się udało",
                    "Bot potrzebuje uprawnienia **Zarządzanie rolami**.\n`" + ex.getMessage() + "`")).queue();
            return;
        }
        StringBuilder sb = new StringBuilder();
        if (!made.isEmpty()) sb.append("**Utworzono:**\n").append(String.join("\n", made));
        if (!had.isEmpty()) sb.append(sb.length() > 0 ? "\n\n" : "").append("**Już były:** ").append(String.join(", ", had));
        sb.append("\n\nNowe rangi są na dole listy ról - przeciągnij je w Ustawieniach serwera → Role w tej kolejności, "
                + "a rolę bota **GlobalDLC** zostaw nad nimi, żeby mógł je nadawać.");
        e.getHook().sendMessageEmbeds(LicenseCommands.embed(LicenseCommands.OK, "Rangi gotowe", sb.toString())).queue();
    }
}
