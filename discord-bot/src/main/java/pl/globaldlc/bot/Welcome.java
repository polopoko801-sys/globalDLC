package pl.globaldlc.bot;

import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.events.guild.member.GuildMemberJoinEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;

/**
 * #powitania・👋 - the bot greets every newcomer with a card: their avatar, a hello, where to start, and which
 * member of the server they are.
 *
 * <p>Seeing someone join needs the "Server Members Intent" (Developer Portal -> Bot). With it the greeting is
 * posted when they join; without it ({@link #onJoin} false) it is posted when they pass verification instead.
 */
final class Welcome extends ListenerAdapter {
    /** Whether the bot gets join events (the members intent is on). */
    static volatile boolean onJoin;

    @Override
    public void onGuildMemberJoin(GuildMemberJoinEvent e) {
        if (e.getUser().isBot()) return;
        greet(e.getGuild(), e.getUser());
    }

    static TextChannel channel(Guild g) {
        return g.getTextChannels().stream()
                .filter(c -> c.getName().toLowerCase().startsWith("powitani") || c.getName().contains("👋"))
                .findFirst().orElse(null);
    }

    static void greet(Guild g, User user) {
        TextChannel ch = channel(g);
        if (ch == null) return;
        String verify = g.getTextChannels().stream().filter(c -> c.getName().startsWith("weryfikacja"))
                .findFirst().map(TextChannel::getAsMention).orElse("#weryfikacja");
        String rules = g.getTextChannels().stream().filter(c -> c.getName().startsWith("regulamin"))
                .findFirst().map(TextChannel::getAsMention).orElse("#regulamin");
        String tickets = g.getTextChannels().stream().filter(c -> c.getName().startsWith("ticket"))
                .findFirst().map(TextChannel::getAsMention).orElse("#ticket");
        int count = g.getMemberCount();
        ch.sendMessage(user.getAsMention())
                .addEmbeds(Brand.embed(new java.awt.Color(0xF1C40F))
                        .setTitle("👋  Witaj na GlobalDLC, " + user.getEffectiveName() + "!")
                        .setThumbnail(user.getEffectiveAvatarUrl())
                        .setDescription("Hej " + user.getAsMention() + ", miło Cię widzieć! 🎉\n\n"
                                + "**Od czego zacząć?**\n"
                                + "✅  Zweryfikuj się na " + verify + "\n"
                                + "📜  Przeczytaj " + rules + "\n"
                                + "🎫  Chcesz licencję albo masz pytanie? Otwórz ticket na " + tickets)
                        .addField("👥 Członek", "Jesteś naszym **" + count + ".** członkiem!", true)
                        .addField("📅 Na Discordzie od", "<t:" + user.getTimeCreated().toEpochSecond() + ":D>", true)
                        .build())
                .queue(ok -> { }, err -> System.err.println("[Bot] Nie mogę napisać powitania: " + err.getMessage()));
    }
}
