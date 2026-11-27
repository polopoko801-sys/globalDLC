package pl.globaldlc.bot;

import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.JDABuilder;
import net.dv8tion.jda.api.entities.Activity;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.requests.GatewayIntent;
import net.dv8tion.jda.api.utils.MemberCachePolicy;

import java.nio.file.Path;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * GlobalDLC's Discord bot: tickets (a panel with a "Create ticket" button, a menu for what it is about, a private
 * channel per ticket, claim / close with a saved transcript) and the licence commands (/stworz, /przedluz,
 * /licencja, /lista, /ban, /unban, /usun, /pomoc) working on the GlobalDLC panel's own UID files.
 *
 * <p>Runs as long as its process runs - Start-Bot.bat restarts it if it ever stops, and JDA reconnects on its own
 * after a network drop. For 24/7 it has to live on a machine that is always on (see README.md).
 */
public final class Main {
    public static void main(String[] args) throws Exception {
        Config config = Config.load(Path.of(args.length > 0 ? args[0] : "bot.properties"));
        LicenseStore store = new LicenseStore(config.dataDir());
        System.out.println("[Bot] Pliki licencji: " + config.dataDir());

        Tickets tickets = new Tickets(config);
        LicenseCommands commands = new LicenseCommands(config, store);

        JDA jda;
        try {
            jda = connect(config, tickets, commands, true);
        } catch (IllegalStateException e) {
            // "Message Content Intent" is off in the Developer Portal: run without it - everything works, only the
            // ticket transcripts lose the text of the messages
            System.err.println("[Bot] UWAGA: Message Content Intent jest wyłączony w Developer Portal (Bot -> Privileged Gateway Intents).");
            System.err.println("[Bot] Bot działa bez niego, ale zapisy zamkniętych ticketów nie będą zawierać treści wiadomości.");
            jda = connect(config, tickets, commands, false);
        }

        Guild guild = jda.getGuildById(config.guildId());
        if (guild == null) {
            System.err.println("[Bot] Bot nie jest na serwerze o ID " + config.guildId() + " - zaproś go (README.md).");
            jda.shutdown();
            System.exit(1);
            return;
        }
        // guild commands show up at once (global ones can take an hour)
        guild.updateCommands().addCommands(LicenseCommands.definitions()).queue(
                ok -> System.out.println("[Bot] Komendy zarejestrowane: " + ok.size()),
                err -> System.err.println("[Bot] Nie udało się zarejestrować komend: " + err));

        // every minute: licences past their time are blocked (the panel's LinkServer tells the client)
        var timer = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "licence-expiry");
            t.setDaemon(true);
            return t;
        });
        final JDA live = jda;
        timer.scheduleAtFixedRate(() -> commands.checkExpired(live), 10, 60, TimeUnit.SECONDS);

        System.out.println("[Bot] Działa jako " + jda.getSelfUser().getAsTag() + " na " + guild.getName());
    }

    private static JDA connect(Config config, Tickets tickets, LicenseCommands commands, boolean messageContent)
            throws InterruptedException {
        JDABuilder b = messageContent
                ? JDABuilder.createDefault(config.token(), GatewayIntent.GUILD_MESSAGES, GatewayIntent.MESSAGE_CONTENT)
                : JDABuilder.createDefault(config.token(), GatewayIntent.GUILD_MESSAGES);
        return b.setMemberCachePolicy(MemberCachePolicy.NONE)
                .disableCache(net.dv8tion.jda.api.utils.cache.CacheFlag.VOICE_STATE, net.dv8tion.jda.api.utils.cache.CacheFlag.EMOJI,
                        net.dv8tion.jda.api.utils.cache.CacheFlag.STICKER, net.dv8tion.jda.api.utils.cache.CacheFlag.SCHEDULED_EVENTS)
                .setActivity(Activity.watching("tickety | /pomoc"))
                .addEventListeners(tickets, commands)
                .setAutoReconnect(true)
                .build()
                .awaitReady();
    }
}
