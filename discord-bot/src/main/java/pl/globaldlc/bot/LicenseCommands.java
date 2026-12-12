package pl.globaldlc.bot;

import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.MessageEmbed;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.entities.emoji.Emoji;
import net.dv8tion.jda.api.interactions.components.buttons.Button;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;
import net.dv8tion.jda.api.interactions.commands.OptionMapping;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.CommandData;
import net.dv8tion.jda.api.interactions.commands.build.Commands;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.awt.Color;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * The licence commands. Everything but /pomoc is for the staff role (or administrators) only.
 * <ul>
 *     <li>/stworz [uid] ranga czas [uzytkownik] - a new licence (no UID = the next free one), DM to the user;</li>
 *     <li>/przedluz uid czas - more time (from the end, or from now if it already ran out - and unblocks it);</li>
 *     <li>/licencja uid, /lista [ranga], /ban uid powod, /unban uid, /usun uid, /panel-ticketow, /pomoc.</li>
 * </ul>
 */
public final class LicenseCommands extends ListenerAdapter {
    static final Color OK = new Color(0x57F287), INFO = new Color(0x5865F2), WARN = new Color(0xFEE75C), BAD = new Color(0xED4245);

    private final Config config;
    private final LicenseStore store;
    private final ModBuilder mods;

    LicenseCommands(Config config, LicenseStore store) {
        this.config = config;
        this.store = store;
        this.mods = new ModBuilder(config.dataDir());
    }

    static List<CommandData> definitions() {
        OptionData rank = new OptionData(OptionType.STRING, "ranga", "Ranga licencji", true);
        for (String r : LicenseStore.RANKS) rank.addChoice(r, r);
        OptionData time = new OptionData(OptionType.STRING, "czas", "Na jak długo", true);
        for (Duration d : Duration.values()) time.addChoice(d.label, d.id);
        OptionData time2 = new OptionData(OptionType.STRING, "czas", "O ile przedłużyć", true);
        for (Duration d : Duration.values()) time2.addChoice(d.label, d.id);
        OptionData filter = new OptionData(OptionType.STRING, "ranga", "Tylko ta ranga", false);
        for (String r : LicenseStore.RANKS) filter.addChoice(r, r);

        List<CommandData> out = new ArrayList<>();
        out.add(Commands.slash("stworz", "Tworzy licencję - UID nadaje się sam, po kolei")
                .addOption(OptionType.USER, "uzytkownik", "Komu - dostanie UID w wiadomości prywatnej", true)
                .addOptions(rank, time));
        // every other command: pick the member; the UID is only needed when they have several licences (or none is theirs)
        out.add(Commands.slash("przedluz", "Przedłuża licencję członka").addOptions(time2).addOptions(member(), uid()));
        out.add(Commands.slash("licencja", "Pokazuje licencje członka").addOptions(member(), uid()));
        out.add(Commands.slash("lista", "Lista licencji").addOptions(filter));
        out.add(Commands.slash("ban", "Blokuje licencję - wpisz UID albo nick gracza z Minecrafta")
                .addOption(OptionType.STRING, "gracz", "UID (np. 12) albo nick z Minecrafta", true)
                .addOption(OptionType.STRING, "powod", "Powód (widzi go gracz)", false));
        out.add(Commands.slash("unban", "Odblokowuje licencję - wpisz UID albo nick gracza z Minecrafta")
                .addOption(OptionType.STRING, "gracz", "UID (np. 12) albo nick z Minecrafta", true));
        out.add(Commands.slash("usun", "Usuwa licencję członka całkowicie").addOptions(member(), uid()));
        out.add(Commands.slash("mod", "Nowy link do pobrania moda dla licencji członka (wysyła mu też w DM)").addOptions(member(), uid()));
        out.add(Commands.slash("resethwid", "Resetuje HWID - licencja przypisze się do następnego komputera, na którym ją odpali")
                .addOptions(member(), uid()));
        out.add(Commands.slash("stworz-rangi", "Tworzy rangi serwera (Właściciel, Moderator, Support, Seller, Klient, Partner, Config, Media...)"));
        out.add(Announce.definition());
        out.add(Announce.editDefinition());
        out.add(Commands.slash("clean-kanaly", "Usuwa wszystkie kanały serwera (z potwierdzeniem; zostają logi bota i tickety)"));
        out.add(Commands.slash("stworz-kanaly", "Tworzy kategorie i kanały serwera (np. ticket・🎟️, czat・💬) - istniejące pomija"));
        out.add(Commands.slash("panel-ticketow", "Wysyła na ten kanał panel z przyciskiem do ticketów"));
        out.add(Commands.slash("download", "Pobierz moda GlobalDLC ze swoją licencją"));
        out.add(Opinions.definition());
        out.add(Suggestions.definition());
        out.add(Commands.slash("pomoc", "Wszystkie komendy bota"));
        // only /download, /opinie and /propozycje are for everyone; every other command is hidden from anyone who is
        // not an administrator (the server owner can still allow a role in Server Settings -> Integrations -> GlobalDLC)
        for (CommandData c : out)
            if (!List.of("download", "opinie", "propozycje").contains(c.getName()))
                c.setDefaultPermissions(net.dv8tion.jda.api.interactions.commands.DefaultMemberPermissions.enabledFor(Permission.ADMINISTRATOR));
        return out;
    }

    private static OptionData member() {
        return new OptionData(OptionType.USER, "uzytkownik", "Członek serwera", false);
    }

    private static OptionData uid() {
        return new OptionData(OptionType.STRING, "uid", "UID - tylko gdy ma kilka licencji albo licencja nie ma właściciela", false);
    }

    /**
     * The licence a command is about: the UID if one was given, else the chosen member's only licence. Replies with
     * what is wrong (no member, no licence, several - pick the UID) and returns null when it cannot tell.
     */
    private LicenseStore.License target(SlashCommandInteractionEvent e) {
        // /ban and /unban: one text field - a UID ("12", "CLOUDAN-...") or the Minecraft nick the licence plays as
        String who = opt(e, "gracz");
        if (!who.isEmpty()) {
            LicenseStore.License l = store.get(who);
            if (l == null) {
                String byNick = store.uidByNick(who);
                if (byNick != null) l = store.get(byNick);
            }
            if (l == null) e.replyEmbeds(embed(BAD, "Nie znaleziono", "Nie ma licencji z UID ani nickiem **" + who + "**.\nNick zna bot dopiero, gdy gracz choć raz odpalił moda.")).setEphemeral(true).queue();
            return l;
        }
        String uid = opt(e, "uid");
        if (!uid.isEmpty()) {
            LicenseStore.License l = store.get(uid);
            if (l == null) notFound(e);
            return l;
        }
        User user = e.getOption("uzytkownik", null, OptionMapping::getAsUser);
        if (user == null) {
            e.replyEmbeds(embed(WARN, "Kogo?", "Wybierz członka w opcji **uzytkownik** (albo wpisz **uid**).")).setEphemeral(true).queue();
            return null;
        }
        List<LicenseStore.License> owned = store.ownedBy(user.getIdLong());
        if (owned.isEmpty()) {
            e.replyEmbeds(embed(BAD, "Brak licencji", user.getAsMention() + " nie ma żadnej licencji.")).setEphemeral(true).queue();
            return null;
        }
        if (owned.size() > 1) {
            StringBuilder sb = new StringBuilder(user.getAsMention() + " ma kilka licencji - dopisz **uid**:\n");
            for (LicenseStore.License l : owned) sb.append("`").append(LicenseStore.display(l.uid())).append("` ").append(l.rank()).append('\n');
            e.replyEmbeds(embed(WARN, "Która licencja?", sb.toString())).setEphemeral(true).queue();
            return null;
        }
        return owned.getFirst();
    }

    static boolean isStaff(Member m, Config config) {
        if (m == null) return false;
        if (m.hasPermission(Permission.ADMINISTRATOR)) return true;
        return m.getRoles().stream().anyMatch(r -> r.getIdLong() == config.staffRoleId());
    }

    @Override
    public void onSlashCommandInteraction(SlashCommandInteractionEvent e) {
        if (e.getGuild() == null) return;
        // "did the command even arrive?" - without this line a timeout and a silent bug look identical in bot.log
        System.out.println("[Bot] /" + e.getName() + " od " + e.getUser().getName());
        if (e.getGuild().getIdLong() != config.guildId()) return;
        String name = e.getName();
        if (name.equals("download")) {
            // building the mod takes seconds (and waits for the tunnel): off the gateway thread, or Discord gives up
            offThread(() -> download(e));
            return;
        }
        if (name.equals("opinie")) {
            Opinions.open(e, isStaff(e.getMember(), config));
            return;
        }
        if (name.equals("propozycje")) {
            Suggestions.open(e, isStaff(e.getMember(), config));
            return;
        }
        if (!isStaff(e.getMember(), config)) {
            e.replyEmbeds(embed(BAD, "Brak uprawnień", "Ta komenda jest tylko dla administracji.")).setEphemeral(true).queue();
            return;
        }
        try {
            switch (name) {
                // these build a 60 MB mod per licence: off the gateway thread, answered the same way if they fail
                case "stworz" -> offThread(() -> answering(e, name, () -> create(e)));
                case "przedluz" -> extend(e);
                case "licencja" -> info(e);
                case "lista" -> list(e);
                case "ban" -> ban(e);
                case "unban" -> unban(e);
                case "usun" -> remove(e);
                case "resethwid" -> resetHwid(e);
                case "mod" -> offThread(() -> answering(e, name, () -> mod(e)));
                case "panel-ticketow" -> Tickets.postPanel(e);
                case "stworz-kanaly" -> ServerSetup.run(e, config);
                case "stworz-rangi" -> Roles.run(e);
                case "clean-kanaly" -> Cleanup.ask(e);
                case "write" -> Announce.open(e);
                case "pomoc" -> e.replyEmbeds(help(true)).setEphemeral(true).queue();
                // a command Discord knows but this build does not (an old jar left running after an update)
                default -> e.replyEmbeds(embed(WARN, "Nieznana komenda",
                                "Ta wersja bota nie obsługuje **/" + name + "** - zrestartuj bota po aktualizacji."))
                        .setEphemeral(true).queue();
            }
        } catch (IOException ex) {
            System.err.println("[Bot] /" + name + " nie zapisał plików: " + ex);
            fail(e, "Nie udało się zapisać plików licencji:\n`" + ex.getMessage() + "`");
        } catch (RuntimeException ex) {
            // an unanswered interaction shows the user only "Aplikacja nie reaguje" - always answer
            System.err.println("[Bot] /" + name + " się wywrócił:");
            ex.printStackTrace();
            fail(e, "Błąd bota: `" + (ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage())
                    + "` - szczegóły w bot.log.");
        }
    }

    /**
     * Runs slow work (dozens of sequential .complete() calls) off JDA's gateway thread. That thread dispatches
     * every event there is: blocking it is what leaves other interactions unanswered until Discord gives up and
     * prints "Aplikacja nie reaguje".
     */
    static void offThread(Runnable work) {
        Thread.ofVirtual().name("bot-work").start(() -> {
            try {
                work.run();
            } catch (RuntimeException ex) {
                System.err.println("[Bot] Praca w tle się wywróciła:");
                ex.printStackTrace();
            }
        });
    }

    /** A command's work that may throw the same two kinds of failure the gateway-thread path handles. */
    @FunctionalInterface
    private interface CommandWork {
        void run() throws IOException;
    }

    /**
     * Runs a command's work and answers it if it fails - the same two cases as the dispatch in
     * {@link #onSlashCommandInteraction}, for work that was moved off the gateway thread.
     */
    private void answering(SlashCommandInteractionEvent e, String name, CommandWork work) {
        try {
            work.run();
        } catch (IOException ex) {
            System.err.println("[Bot] /" + name + " nie zapisał plików: " + ex);
            fail(e, "Nie udało się zapisać plików licencji:\n`" + ex.getMessage() + "`");
        } catch (RuntimeException ex) {
            System.err.println("[Bot] /" + name + " się wywrócił:");
            ex.printStackTrace();
            fail(e, "Błąd bota: `" + (ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage())
                    + "` - szczegóły w bot.log.");
        }
    }

    /**
     * Answers a command that failed after it started. Whether it was already acknowledged decides how: replying
     * twice throws, and a silent failure is exactly what leaves the user staring at "Aplikacja nie reaguje".
     */
    private static void fail(SlashCommandInteractionEvent e, String text) {
        MessageEmbed card = embed(BAD, "Błąd", text);
        if (e.isAcknowledged())
            e.getHook().sendMessageEmbeds(card).setEphemeral(true).queue(null, err -> { });
        else
            e.replyEmbeds(card).setEphemeral(true).queue(null, err -> { });
    }

    /* ------------------------------------------------------------------ commands */

    private void create(SlashCommandInteractionEvent e) throws IOException {
        // UIDs are handed out in order - the next free number, never typed by hand
        String uid = store.nextUid();
        if (!LicenseStore.isValid(uid)) {
            e.replyEmbeds(embed(BAD, "Zły UID", "UID to liczba, np. `12`.")).setEphemeral(true).queue();
            return;
        }
        String rank = opt(e, "ranga");
        Duration d = Duration.of(opt(e, "czas"));
        if (d == null) d = Duration.LIFETIME;
        boolean existed = store.get(uid) != null;
        User user = e.getOption("uzytkownik", null, OptionMapping::getAsUser);
        long expires = d.expiryFrom(System.currentTimeMillis());
        store.put(uid, rank, expires, user == null ? 0L : user.getIdLong());
        if (user != null && e.getGuild() != null) {
            // a licence comes with its rank: every buyer is a Klient, a SELLER also gets Seller
            Roles.give(e.getGuild(), user.getIdLong(), Roles.CUSTOMER);
            if ("SELLER".equals(rank)) Roles.give(e.getGuild(), user.getIdLong(), Roles.SELLER);
            Roles.give(e.getGuild(), user.getIdLong(), Roles.VERIFIED);
        }

        // the mod itself as an attachment, not a link - a link only when the file is over this guild's upload
        // limit (a 58 MB client does not fit everywhere)
        e.deferReply(true).queue();
        ModBuilder.Built built = null;
        try {
            built = mods.buildWithFile(uid, rank, false);
        } catch (Exception ex) {
            System.err.println("[Bot] Mod dla " + uid + " się nie zbudował: " + ex);
        }
        long maxUpload = e.getGuild() != null ? e.getGuild().getMaxFileSize() : 10L * 1024 * 1024;
        long size = 0;
        if (built != null) {
            try {
                size = java.nio.file.Files.size(built.file());
            } catch (Exception ignored) {
            }
        }
        boolean attach = size > 0 && size <= maxUpload;
        String modField = built == null ? "Nie udało się przygotować moda - sprawdź bot.log"
                : attach ? "W załączniku: **GlobalDLC.jar** (" + (size / 1024 / 1024) + " MB) - wrzuć go do folderu `mods` (Fabric 1.21.11)."
                : "Plik ma " + (size / 1024 / 1024) + " MB, a Discord pozwala tu na " + (maxUpload / 1024 / 1024)
                + " MB - [Pobierz GlobalDLC.jar](" + built.link() + ") (link ważny 7 dni).";

        MessageEmbed card = Brand.embed()
                .setColor(OK)
                .setTitle(existed ? "Licencja zaktualizowana" : "Licencja utworzona")
                .addField("UID", "`" + LicenseStore.display(uid) + "`", true)
                .addField("Ranga", rank, true)
                .addField("Ważna do", Duration.describe(expires), false)
                .addField("Użytkownik", user == null ? "—" : user.getAsMention(), true)
                .addField("Utworzył", e.getUser().getAsMention(), true)
                .addField("Mod", modField, false)
                .build();
        var reply = e.getHook().sendMessageEmbeds(card);
        if (attach)
            reply = reply.addFiles(net.dv8tion.jda.api.utils.FileUpload.fromData(built.file().toFile(), "GlobalDLC.jar"));
        else if (built != null)
            reply = reply.addActionRow(Button.link(built.link(), "Pobierz moda").withEmoji(Emoji.fromUnicode("⬇️")));
        reply.queue(ok -> { }, err -> System.err.println("[Bot] /stworz nie wysłał moda: " + err));
        log(e.getJDA(), card);

        if (user != null) sendModDm(e, user, uid, rank, expires, built);
    }

    /** /download - anyone: the mod made for their own licence(s), only they see the link. */
    private void download(SlashCommandInteractionEvent e) {
        List<LicenseStore.License> owned = store.ownedBy(e.getUser().getIdLong());
        if (owned.isEmpty()) {
            e.replyEmbeds(embed(BAD, "Nie masz licencji", "Na Twoje konto nie ma żadnej licencji GlobalDLC. Kupisz ją przez ticket na kanale z panelem."))
                    .setEphemeral(true).queue();
            return;
        }
        e.deferReply(true).queue();
        long now = System.currentTimeMillis();
        long maxUpload = e.getGuild() != null ? e.getGuild().getMaxFileSize() : 10L * 1024 * 1024;
        EmbedBuilder b = Brand.embed().setColor(OK).setTitle("Pobierz GlobalDLC")
                .setDescription("Kliknij plik **GlobalDLC.jar** poniżej, żeby go pobrać, i wrzuć go do folderu `mods` (Fabric 1.21.11). "
                        + "Plik jest tylko dla Ciebie - jest w nim Twoja licencja.");
        List<Button> buttons = new ArrayList<>();
        List<net.dv8tion.jda.api.utils.FileUpload> files = new ArrayList<>();
        boolean tooBig = false;
        for (LicenseStore.License l : owned) {
            String uid = LicenseStore.display(l.uid());
            if (l.banned() || l.expired(now)) {
                b.addField("UID " + uid + " (" + l.rank() + ")", l.banned() ? "Zablokowana" + (l.banReason().isEmpty() ? "" : " - " + l.banReason())
                        : "Wygasła - przedłużysz ją przez ticket.", false);
                continue;
            }
            ModBuilder.Built built;
            try {
                built = mods.buildWithFile(l.uid(), l.rank(), false);
            } catch (Exception ex) {
                System.err.println("[Bot] Mod dla " + l.uid() + " się nie zbudował: " + ex);
                b.addField("UID " + uid + " (" + l.rank() + ")", "Nie udało się przygotować moda - napisz ticket.", false);
                continue;
            }
            long size = 0;
            try {
                size = java.nio.file.Files.size(built.file());
            } catch (Exception ignored) {
            }
            // the file itself, right in the message - while it fits Discord's upload limit for this server
            if (files.size() < 10 && size > 0 && size <= maxUpload) {
                String name = owned.size() > 1 ? "GlobalDLC-" + uid.replace("CLOUDAN-", "") + ".jar" : "GlobalDLC.jar";
                files.add(net.dv8tion.jda.api.utils.FileUpload.fromData(built.file().toFile(), name));
                b.addField("UID " + uid + " (" + l.rank() + ")", "Plik **" + name + "** jest w tej wiadomości - ważna do " + Duration.describe(l.expires()), false);
            } else {
                tooBig = true;
                b.addField("UID " + uid + " (" + l.rank() + ")", "[Pobierz GlobalDLC.jar](" + built.link() + ") - ważna do " + Duration.describe(l.expires()), false);
                if (buttons.size() < 5) buttons.add(Button.link(built.link(), "Pobierz (UID " + uid + ")").withEmoji(Emoji.fromUnicode("⬇️")));
            }
        }
        if (tooBig)
            b.addField("Czemu link?", "Plik moda (" + (maxUpload / 1024 / 1024) + " MB to limit tego serwera) jest za duży, żeby Discord pozwolił "
                    + "dołączyć go do wiadomości - potrzeba 3. poziomu boostów (100 MB). Link działa 7 dni, dopóki bot jest włączony; "
                    + "jeśli przestanie, wpisz /download jeszcze raz.", false);
        var msg = e.getHook().sendMessageEmbeds(b.build());
        if (!files.isEmpty()) msg = msg.addFiles(files);
        if (!buttons.isEmpty()) msg = msg.addActionRow(buttons);
        msg.queue(ok -> { }, err -> {
            System.err.println("[Bot] /download nie wysłał pliku: " + err);
            e.getHook().sendMessage("Nie udało się wysłać pliku: " + err.getMessage()).setEphemeral(true).queue();
        });
    }

    /** /mod: a fresh download link for a licence (after an update, or when the old link ran out). */
    private void mod(SlashCommandInteractionEvent e) {
        LicenseStore.License l = target(e);
        if (l == null) return;
        e.deferReply(true).queue();
        String link = buildLink(l.uid(), l.rank(), l.banned());
        if (link == null) {
            e.getHook().sendMessageEmbeds(embed(BAD, "Błąd", "Nie udało się przygotować moda - sprawdź bot.log.")).queue();
            return;
        }
        e.getHook().sendMessageEmbeds(embed(OK, "Mod gotowy", "UID `" + LicenseStore.display(l.uid()) + "` - [Pobierz GlobalDLC.jar](" + link + ") (link ważny 7 dni)"
                        + (l.ownerId() > 0 ? "\nWysłałem go też do <@" + l.ownerId() + "> w DM." : "")))
                .addActionRow(Button.link(link, "Pobierz moda").withEmoji(Emoji.fromUnicode("⬇️"))).queue();
        if (l.ownerId() > 0)
            e.getJDA().retrieveUserById(l.ownerId()).queue(u -> sendModDm(e, u, l.uid(), l.rank(), l.expires(), new ModBuilder.Built(null, link)), err -> { });
    }

    private String buildLink(String uid, String rank, boolean banned) {
        try {
            return mods.build(uid, rank, banned);
        } catch (Exception ex) {
            System.err.println("[Bot] Mod dla " + uid + " się nie zbudował: " + ex);
            return null;
        }
    }

    /**
     * The licence DM: the mod file when Discord takes it (a DM upload is capped at 10 MB) and a link only when it
     * does not - a file that is too big is refused outright, and then the buyer would get nothing at all.
     */
    private void sendModDm(SlashCommandInteractionEvent e, User user, String uid, String rank, long expires, ModBuilder.Built built) {
        long dmLimit = 10L * 1024 * 1024;
        long size = 0;
        if (built != null && built.file() != null) {
            try {
                size = java.nio.file.Files.size(built.file());
            } catch (Exception ignored) {
            }
        }
        boolean attach = size > 0 && size <= dmLimit;
        String link = built == null ? null : built.link();
        EmbedBuilder dm = Brand.embed()
                .setColor(OK)
                .setTitle("Twoja licencja GlobalDLC")
                .setDescription("Dziękujemy! Oto Twoja licencja - zachowaj UID dla siebie.\n"
                        + (attach ? "W załączniku jest **GlobalDLC.jar** - wrzuć go do folderu `mods` (Fabric 1.21.11)."
                                  : "Moda pobierzesz komendą **/download** na serwerze (plik wrzucasz do folderu `mods`, Fabric 1.21.11).")
                        + " Licencja przypisze się do komputera, na którym pierwszy raz uruchomisz grę.")
                .addField("UID", "`" + LicenseStore.display(uid) + "`", true)
                .addField("Ranga", rank, true)
                .addField("Ważna do", Duration.describe(expires), false);
        if (!attach && built == null) dm.addField("Mod", "Nie udało się przygotować moda - napisz ticket.", false);
        else if (!attach && link != null) dm.addField("Mod", "[Pobierz GlobalDLC.jar](" + link + ") (link ważny 7 dni)", false);
        var msg = new net.dv8tion.jda.api.utils.messages.MessageCreateBuilder().setEmbeds(dm.build());
        if (!attach && link != null) msg.addActionRow(Button.link(link, "Pobierz moda").withEmoji(Emoji.fromUnicode("⬇️")));
        if (attach) msg.addFiles(net.dv8tion.jda.api.utils.FileUpload.fromData(built.file().toFile(), "GlobalDLC.jar"));
        user.openPrivateChannel().flatMap(pc -> pc.sendMessage(msg.build())).queue(null,
                err -> e.getHook().sendMessage("Nie mogę wysłać wiadomości prywatnej do " + user.getAsMention()
                        + " (ma zablokowane DM) - przekaż mu moda sam.").setEphemeral(true).queue());
    }

    private void extend(SlashCommandInteractionEvent e) throws IOException {
        LicenseStore.License l = target(e);
        if (l == null) return;
        Duration d = Duration.of(opt(e, "czas"));
        if (d == null) d = Duration.LIFETIME;
        long now = System.currentTimeMillis();
        // lifetime stays lifetime; otherwise the time is added to the end, or to now if it already ran out
        long expires = d == Duration.LIFETIME || l.expires() == 0 ? 0L : d.expiryFrom(Math.max(now, l.expires()));
        store.setExpiry(l.uid(), expires);
        if (l.banned() && LicenseStore.EXPIRED_REASON.equals(l.banReason())) store.unban(l.uid());
        MessageEmbed card = embed(OK, "Licencja przedłużona", "`" + LicenseStore.display(l.uid()) + "` - ważna do " + Duration.describe(expires)
                + (l.banned() && LicenseStore.EXPIRED_REASON.equals(l.banReason()) ? "\nOdblokowana (była wygasła)." : ""));
        e.replyEmbeds(card).setEphemeral(true).queue();
        log(e.getJDA(), card);
    }

    private void info(SlashCommandInteractionEvent e) {
        LicenseStore.License l = target(e);
        if (l == null) return;
        long now = System.currentTimeMillis();
        String status = l.banned() ? "Zablokowana" + (l.banReason().isEmpty() ? "" : " - " + l.banReason())
                : l.expired(now) ? "Wygasła" : "Aktywna";
        e.replyEmbeds(Brand.embed()
                .setColor(l.banned() || l.expired(now) ? BAD : OK)
                .setTitle("Licencja UID `" + LicenseStore.display(l.uid()) + "`")
                .addField("Ranga", l.rank(), true)
                .addField("Status", status, true)
                .addField("Ważna do", Duration.describe(l.expires()), false)
                .addField("Właściciel", l.ownerId() > 0 ? "<@" + l.ownerId() + ">" : "—", true)
                .addField("HWID", store.hwidBound(l.uid()) ? "Przypisany do komputera" : "Wolny (przypisze się przy pierwszym uruchomieniu)", true)
                .build()).setEphemeral(true).queue();
    }

    private void list(SlashCommandInteractionEvent e) {
        String filter = opt(e, "ranga");
        long now = System.currentTimeMillis();
        StringBuilder sb = new StringBuilder();
        int count = 0, shown = 0;
        for (LicenseStore.License l : store.all()) {
            if (!filter.isEmpty() && !filter.equals(l.rank())) continue;
            count++;
            if (sb.length() > 3700) continue;
            shown++;
            String mark = l.banned() ? "⛔" : l.expired(now) ? "⌛" : "✅";
            sb.append(mark).append(" `").append(LicenseStore.display(l.uid())).append("` ").append(l.rank())
                    .append(" - ").append(l.expires() <= 0 ? "Lifetime" : "<t:" + l.expires() / 1000 + ":R>")
                    .append(l.ownerId() > 0 ? " - <@" + l.ownerId() + ">" : "").append('\n');
        }
        if (count == 0) sb.append("Brak licencji.");
        else if (shown < count) sb.append("… i ").append(count - shown).append(" więcej");
        e.replyEmbeds(Brand.embed().setColor(INFO)
                .setTitle("Licencje" + (filter.isEmpty() ? "" : " - " + filter) + " (" + count + ")")
                .setDescription(sb.toString()).build()).setEphemeral(true).queue();
    }

    private void ban(SlashCommandInteractionEvent e) throws IOException {
        LicenseStore.License l = target(e);
        if (l == null) return;
        String reason = opt(e, "powod");
        store.ban(l.uid(), reason);
        String nick = store.nickOf(l.uid());
        MessageEmbed card = embed(BAD, "Licencja zablokowana", "`" + LicenseStore.display(l.uid()) + "`" + (nick == null ? "" : " (" + nick + ")") + (reason.isEmpty() ? "" : " - " + reason)
                + "\nZablokował: " + e.getUser().getAsMention());
        e.replyEmbeds(card).setEphemeral(true).queue();
        log(e.getJDA(), card);
    }

    private void unban(SlashCommandInteractionEvent e) throws IOException {
        LicenseStore.License l = target(e);
        if (l == null) return;
        store.unban(l.uid());
        String note = l.expired(System.currentTimeMillis()) ? "\nUwaga: licencja jest wygasła - za minutę znów się zablokuje. Użyj /przedluz." : "";
        MessageEmbed card = embed(OK, "Licencja odblokowana", "`" + LicenseStore.display(l.uid()) + "`" + note);
        e.replyEmbeds(card).setEphemeral(true).queue();
        log(e.getJDA(), card);
    }

    private void remove(SlashCommandInteractionEvent e) throws IOException {
        LicenseStore.License l = target(e);
        if (l == null) return;
        String uid = l.uid();
        store.remove(uid);
        store.resetHwid(uid);
        MessageEmbed card = embed(WARN, "Licencja usunięta", "`" + LicenseStore.display(uid) + "`\nUsunął: " + e.getUser().getAsMention());
        e.replyEmbeds(card).setEphemeral(true).queue();
        log(e.getJDA(), card);
    }

    private void resetHwid(SlashCommandInteractionEvent e) throws IOException {
        LicenseStore.License l = target(e);
        if (l == null) return;
        boolean was = store.resetHwid(l.uid());
        MessageEmbed card = embed(OK, "HWID zresetowany", "UID `" + LicenseStore.display(l.uid()) + "`" + (l.ownerId() > 0 ? " - <@" + l.ownerId() + ">" : "")
                + (was ? "\nPrzy następnym uruchomieniu licencja przypisze się do tamtego komputera."
                       : "\nLicencja nie była jeszcze przypisana do żadnego komputera.")
                + "\nZresetował: " + e.getUser().getAsMention());
        e.replyEmbeds(card).setEphemeral(true).queue();
        log(e.getJDA(), card);
        if (l.ownerId() > 0)
            e.getJDA().retrieveUserById(l.ownerId()).flatMap(User::openPrivateChannel)
                    .flatMap(pc -> pc.sendMessageEmbeds(embed(OK, "HWID zresetowany",
                            "Twoja licencja (UID `" + LicenseStore.display(l.uid()) + "`) jest wolna. Uruchom grę na swoim komputerze - przypisze się do niego.")))
                    .queue(null, err -> { });
    }

    /* ------------------------------------------------------------------ expiry */

    /** Every minute: a licence past its time is blocked (reason "Licencja wygasla") and its owner told. */
    void checkExpired(JDA jda) {
        long now = System.currentTimeMillis();
        for (LicenseStore.License l : store.all()) {
            if (l.banned() || !l.expired(now)) continue;
            try {
                store.ban(l.uid(), LicenseStore.EXPIRED_REASON);
            } catch (IOException ex) {
                System.err.println("[Bot] Nie mogę zablokować wygasłej " + l.uid() + ": " + ex.getMessage());
                continue;
            }
            log(jda, embed(WARN, "Licencja wygasła", "`" + LicenseStore.display(l.uid()) + "` (" + l.rank() + ")"
                    + (l.ownerId() > 0 ? " - <@" + l.ownerId() + ">" : "")));
            if (l.ownerId() > 0)
                jda.retrieveUserById(l.ownerId())
                        .flatMap(User::openPrivateChannel)
                        .flatMap(pc -> pc.sendMessageEmbeds(embed(WARN, "Twoja licencja wygasła",
                                "`" + LicenseStore.display(l.uid()) + "` wygasła. Otwórz ticket, żeby ją przedłużyć.")))
                        .queue(null, err -> { });
        }
    }

    /* ------------------------------------------------------------------ helpers */

    private MessageEmbed help(boolean staff) {
        EmbedBuilder b = Brand.embed().setColor(INFO).setTitle("Pomoc - bot GlobalDLC")
                .addField("Tickety", "Kliknij **Stwórz ticket** na kanale z panelem, wybierz, w jakiej sprawie, i opisz ją. "
                        + "Powstanie prywatny kanał tylko dla Ciebie i administracji.", false)
                .addField("/download", "Pobierasz moda ze swoją licencją (link widzisz tylko Ty).", false)
                .addField("/opinie `typ` `gwiazdki` [autor]", "Na kanale opinii (dla ⭐ Klient): opinia o modzie albo o configu - przy configu wybierasz jego autora (ranga " + Roles.CONFIG + "), 1-5 gwiazdek i treść w okienku.", false)
                .addField("/propozycje", "Na kanale propozycji (dla ⭐ Klient): piszesz, co dodać, i opisujesz - inni głosują 👍 / 👎, administracja przyjmuje albo odrzuca.", false)
                .addField("/pomoc", "Ta wiadomość.", false);
        if (staff) {
            b.addField("Jak wskazać licencję", "Wybierasz **członka serwera** (opcja `uzytkownik`). UID wpisujesz tylko, "
                    + "gdy ktoś ma kilka licencji albo licencja nie ma właściciela.", false);
            b.addField("/stworz `uzytkownik` `ranga` `czas`",
                    "Tworzy licencję, UID nadaje się sam po kolei. Czas: 1 dzień, 7 dni, 30 dni, 90 dni, rok, lifetime. "
                            + "Członek dostaje UID w DM.", false);
            b.addField("/przedluz `czas` `uzytkownik`", "Dodaje czas (od końca licencji, albo od teraz, jeśli już wygasła - i ją odblokowuje).", false);
            b.addField("/licencja `uzytkownik`", "Ranga, status, do kiedy, właściciel, HWID.", false);
            b.addField("/mod `uzytkownik`", "Nowy link do pobrania moda z jego licencją (po aktualizacji albo gdy stary wygasł).", false);
            b.addField("/resethwid `uzytkownik`", "Zwalnia licencję z komputera - przypisze się do następnego, na którym ją odpali.", false);
            b.addField("/lista [ranga]", "Wszystkie licencje: ✅ aktywna, ⌛ wygasła, ⛔ zablokowana.", false);
            b.addField("/ban `gracz` [powod]  ·  /unban `gracz`", "Blokuje / odblokowuje licencję. `gracz` = UID (np. 12) albo nick z Minecrafta. Gracz widzi powód w kliencie.", false);
            b.addField("/usun `uzytkownik`", "Usuwa licencję całkowicie.", false);
            b.addField("/stworz-rangi", "Zakłada rangi z kolorami. Klient (i Seller) dostaje się sam przy /stworz, Zweryfikowany po weryfikacji.", false);
            b.addField("/write [kolor] [typ] [kanal] [ping] [obrazek]", "Bot pisze Twoją wiadomość jako ładne ogłoszenie - tytuł i treść wpisujesz w okienku. "
                    + "Poprawisz je: prawy klik na ogłoszenie → Aplikacje → **" + Announce.EDIT_COMMAND + "**.", false);
            b.addField("/clean-kanaly", "Usuwa wszystkie kanały i kategorie (po potwierdzeniu). Zostają #logi-bota i Tickety.", false);
            b.addField("/stworz-kanaly", "Zakłada kategorie i kanały (informacje, ticket, pobierz, społeczność, administracja). Istniejące pomija.", false);
            b.addField("/panel-ticketow", "Wysyła na bieżący kanał panel z przyciskiem do ticketów.", false);
            b.setFooter("Wygasłe licencje bot blokuje sam co minutę.", Brand.logo);
        }
        return b.build();
    }

    private void log(JDA jda, MessageEmbed embed) {
        TextChannel ch = jda.getTextChannelById(config.logChannelId());
        if (ch != null) ch.sendMessageEmbeds(embed).queue(null, err -> { });
    }

    private static void notFound(SlashCommandInteractionEvent e) {
        e.replyEmbeds(embed(BAD, "Nie ma takiej licencji", "Sprawdź UID (/lista).")).setEphemeral(true).queue();
    }

    private static String opt(SlashCommandInteractionEvent e, String name) {
        OptionMapping o = e.getOption(name);
        return o == null ? "" : o.getAsString().trim();
    }

    static MessageEmbed embed(Color c, String title, String text) {
        return Brand.embed(c).setTitle(Brand.titled(c, title)).setDescription(text).build();
    }
}
