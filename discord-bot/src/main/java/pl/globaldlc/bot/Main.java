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

        // Privileged intents (Developer Portal -> Bot -> Privileged Gateway Intents) are tried from "all" down to
        // "none": Server Members = greeting people when they join (#powitania), Message Content = ticket transcripts
        // with the text. Whatever is switched off there, the bot still runs.
        JDA jda = null;
        boolean[][] tries = {{true, true}, {true, false}, {false, true}, {false, false}};
        for (boolean[] t : tries) {
            try {
                jda = connect(config, tickets, commands, t[1], t[0]);
                Welcome.onJoin = t[0];
                if (!t[0]) System.err.println("[Bot] UWAGA: Server Members Intent jest wyłączony - bot wita nowe osoby dopiero po weryfikacji.");
                if (!t[1]) System.err.println("[Bot] UWAGA: Message Content Intent jest wyłączony - zapisy ticketów bez treści wiadomości.");
                break;
            } catch (IllegalStateException e) {
                // that intent is off in the Developer Portal - try with fewer
            }
        }
        if (jda == null) throw new IllegalStateException("Nie udało się połączyć z Discordem");

        Brand.logo = jda.getSelfUser().getEffectiveAvatarUrl();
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
        // the panel (GlobalDLC App) answers the client about bans / HWID and serves the download links - if it is down,
        // start it again (Windows scheduled task "GlobalDLC Panel")
        timer.scheduleAtFixedRate(Main::keepPanelUp, 30, 60, TimeUnit.SECONDS);

        System.out.println("[Bot] Działa jako " + jda.getSelfUser().getAsTag() + " na " + guild.getName());
    }

    private static JDA connect(Config config, Tickets tickets, LicenseCommands commands, boolean messageContent, boolean members)
            throws InterruptedException {
        java.util.List<GatewayIntent> intents = new java.util.ArrayList<>(java.util.List.of(GatewayIntent.GUILD_MESSAGES));
        if (messageContent) intents.add(GatewayIntent.MESSAGE_CONTENT);
        if (members) intents.add(GatewayIntent.GUILD_MEMBERS);
        JDABuilder b = JDABuilder.createDefault(config.token(), intents);
        return b.setMemberCachePolicy(MemberCachePolicy.NONE)
                .disableCache(net.dv8tion.jda.api.utils.cache.CacheFlag.VOICE_STATE, net.dv8tion.jda.api.utils.cache.CacheFlag.EMOJI,
                        net.dv8tion.jda.api.utils.cache.CacheFlag.STICKER, net.dv8tion.jda.api.utils.cache.CacheFlag.SCHEDULED_EVENTS)
                .setActivity(Activity.watching("tickety | /pomoc"))
                .addEventListeners(tickets, commands, new Verification(), new Cleanup(config), new Announce(config), Opinions.INSTANCE, new Suggestions(config), new Welcome())
                .setAutoReconnect(true)
                .build()
                .awaitReady();
    }

    private static void keepPanelUp() {
        try (java.net.Socket s = new java.net.Socket()) {
            s.connect(new java.net.InetSocketAddress("127.0.0.1", 7332), 1500);
            return;
        } catch (Exception down) {
            // not listening - start it below
        }
        try {
            System.out.println("[Bot] Panel nie odpowiada - uruchamiam go ponownie");
            new ProcessBuilder("schtasks", "/run", "/tn", "GlobalDLC Panel").inheritIO().start();
        } catch (Exception e) {
            System.out.println("[Bot] Nie moge uruchomic panelu: " + e);
        }
    }
}
