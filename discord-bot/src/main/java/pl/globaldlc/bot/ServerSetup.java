package pl.globaldlc.bot;

import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.entities.channel.attribute.IPermissionContainer;
import net.dv8tion.jda.api.entities.channel.concrete.Category;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.entities.emoji.Emoji;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.interactions.components.buttons.Button;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

/**
 * /stworz-kanaly - lays out the server in one go: categories and channels named like {@code ticket・🎟️}
 * (Discord turns spaces in text channel names into dashes, so "・" is the separator).
 *
 * <p>Verification first: a newcomer sees only {@code weryfikacja・✅}; the button there (see {@link Verification})
 * gives "✅ Zweryfikowany", and only that role sees the rest. Information channels are read-only, the admin
 * category is the staff role's. Running it again creates what is missing and puts the permissions right on what
 * exists - nothing is deleted.
 */
final class ServerSetup {
    private ServerSetup() {
    }

    /**
     * READ_ONLY: verified members read it. CUSTOMER_*: only the ⭐ Klient rank (licence holders) sees it.
     * OPINIONS: verified members read it, the ⭐ Klient rank posts through /opinie (no plain messages).
     */
    private enum Kind {VERIFY, READ_ONLY, MEDIA, OPINIONS, CUSTOMER_READ, CHAT, FORUM, VOICE, STAFF}

    private record Ch(String name, Kind kind, String topic) {
    }

    private record Cat(String name, List<Ch> channels) {
    }

    private static final List<Cat> LAYOUT = List.of(
            new Cat("✅ WERYFIKACJA", List.of(
                    new Ch("weryfikacja・✅", Kind.VERIFY, "Kliknij przycisk, żeby zobaczyć resztę serwera"))),
            new Cat("📌 INFORMACJE", List.of(
                    new Ch("regulamin・📜", Kind.READ_ONLY, "Zasady serwera GlobalDLC"),
                    new Ch("powitania・👋", Kind.READ_ONLY, "Bot wita tu każdą nową osobę na serwerze"),
                    new Ch("ogloszenia・📢", Kind.READ_ONLY, "Najważniejsze informacje"),
                    new Ch("ticket・🎟️", Kind.READ_ONLY, "Kliknij przycisk, żeby otworzyć ticket"),
                    new Ch("media・📸", Kind.MEDIA, "Filmy i zrzuty - piszą tylko osoby z rangą 🎥 Media"),
                    new Ch("opinie・⭐", Kind.OPINIONS, "Opinie klientów - ⭐ Klient wystawia opinię komendą /opinie"))),
            // the community is for customers only - verified members without a licence do not see it
            new Cat("💬 SPOŁECZNOŚĆ", List.of(
                    new Ch("pobierz・⬇️", Kind.CUSTOMER_READ, "Pobieranie moda - wpisz /download"),
                    new Ch("aktualizacje・🔄", Kind.CUSTOMER_READ, "Nowe wersje klienta i zmiany"),
                    new Ch("czat・💬", Kind.CHAT, "Rozmowy o wszystkim"),
                    new Ch("propozycje・💡", Kind.CUSTOMER_READ, "Pomysły na nowe funkcje - wpisz /propozycje, głosujcie 👍 / 👎"),
                    new Ch("configi・📂", Kind.FORUM, "Dzielcie się swoimi configami GlobalDLC - jeden post na config, w załączniku plik .gl"),
                    new Ch("rozmowa・🔊", Kind.VOICE, null))),
            new Cat("🛡️ ADMINISTRACJA", List.of(
                    new Ch("admin・🛡️", Kind.STAFF, "Kanał administracji"))));

    private static final EnumSet<Permission> VIEW = EnumSet.of(Permission.VIEW_CHANNEL);
    private static final EnumSet<Permission> WRITE = EnumSet.of(Permission.VIEW_CHANNEL, Permission.MESSAGE_SEND,
            Permission.MESSAGE_HISTORY, Permission.MESSAGE_ATTACH_FILES, Permission.MESSAGE_EMBED_LINKS);
    /** Taken away on channels where only the staff (or one rank) writes: no messages, threads, files or commands. */
    private static final EnumSet<Permission> NO_WRITE = EnumSet.of(Permission.MESSAGE_SEND, Permission.CREATE_PUBLIC_THREADS,
            Permission.MESSAGE_ATTACH_FILES, Permission.USE_APPLICATION_COMMANDS);
    private static final EnumSet<Permission> TALK = EnumSet.of(Permission.VIEW_CHANNEL, Permission.VOICE_CONNECT, Permission.VOICE_SPEAK);
    private static final EnumSet<Permission> BOT = EnumSet.of(Permission.VIEW_CHANNEL, Permission.MESSAGE_SEND, Permission.MESSAGE_EMBED_LINKS,
            Permission.MANAGE_CHANNEL, Permission.MESSAGE_HISTORY);

    static void run(SlashCommandInteractionEvent e, Config config) {
        Guild g = e.getGuild();
        if (g == null) return;
        e.deferReply(true).queue();
        // a whole layout is dozens of sequential requests: off the gateway thread, or every other command
        // (e.g. /clean-kanaly) goes unanswered until it ends and Discord shows "Aplikacja nie reaguje"
        LicenseCommands.offThread(() -> build(e, config, g));
    }

    /** The layout itself - runs on a worker thread, never on JDA's event thread. */
    private static void build(SlashCommandInteractionEvent e, Config config, Guild g) {
        List<String> made = new ArrayList<>(), fixed = new ArrayList<>();
        try {
            Role verified = Roles.ensure(g, Roles.VERIFIED);
            Role customer = Roles.ensure(g, Roles.CUSTOMER);
            Role media = Roles.ensure(g, Roles.MEDIA);
            Role staff = g.getRoleById(config.staffRoleId());
            for (Cat cat : LAYOUT) {
                Category category = g.getCategoriesByName(cat.name(), true).stream().findFirst().orElse(null);
                if (category == null) {
                    category = g.createCategory(cat.name()).complete();
                    made.add("📁 " + cat.name());
                }
                // the category's own view rule, so channels added by hand later follow it too
                Kind catKind = cat.channels().getFirst().kind();
                apply(category, catKind == Kind.VOICE || catKind == Kind.CUSTOMER_READ ? Kind.CHAT : catKind, g, verified, customer, media, staff);
                for (Ch ch : cat.channels()) {
                    IPermissionContainer existing = ch.kind() == Kind.VOICE
                            ? g.getVoiceChannelsByName(ch.name(), true).stream().findFirst().orElse(null)
                            : ch.kind() == Kind.FORUM
                            ? g.getForumChannelsByName(ch.name(), true).stream().findFirst().orElse(null)
                            : g.getTextChannelsByName(ch.name(), true).stream().findFirst().orElse(null);
                    if (existing != null) {
                        // a channel from an older layout moves to where it belongs now
                        if (existing instanceof net.dv8tion.jda.api.entities.channel.attribute.ICategorizableChannel cc
                                && cc.getParentCategoryIdLong() != category.getIdLong())
                            cc.getManager().setParent(category).complete();
                        apply(existing, ch.kind(), g, verified, customer, media, staff);
                        fixed.add(ch.name());
                        continue;
                    }
                    if (ch.kind() == Kind.VOICE) {
                        apply(category.createVoiceChannel(ch.name()).complete(), ch.kind(), g, verified, customer, media, staff);
                        made.add("🔊 " + ch.name());
                        continue;
                    }
                    if (ch.kind() == Kind.FORUM) {
                        // a forum: every config is its own post, with tags to find the right one
                        var forum = category.createForumChannel(ch.name()).setTopic(ch.topic()).complete();
                        var tag = (java.util.function.BiFunction<String, String, net.dv8tion.jda.api.entities.channel.forums.ForumTagData>)
                                (n, em) -> new net.dv8tion.jda.api.entities.channel.forums.ForumTagData(n).setEmoji(Emoji.fromUnicode(em));
                        forum.getManager().setAvailableTags(java.util.List.of(tag.apply("PvP", "⚔️"), tag.apply("Legit", "🎯"),
                                tag.apply("Rage", "🔥"), tag.apply("Visuals", "✨"), tag.apply("Inne", "📦"))).queue(ok -> { }, err -> { });
                        apply(forum, ch.kind(), g, verified, customer, media, staff);
                        made.add("📂 " + ch.name());
                        continue;
                    }
                    var action = category.createTextChannel(ch.name());
                    if (ch.topic() != null) action = action.setTopic(ch.topic());
                    TextChannel created = action.complete();
                    apply(created, ch.kind(), g, verified, customer, media, staff);
                    made.add("#" + ch.name());
                    welcome(created, ch);
                }
            }
            // the old "🎫 POMOC" category, empty now that the ticket channel moved to INFORMACJE - but never the
            // category the tickets themselves are opened in
            for (Category old : g.getCategoriesByName("🎫 POMOC", true))
                if (old.getChannels().isEmpty() && old.getIdLong() != Tickets.categoryId) old.delete().complete();
        } catch (Exception ex) {
            e.getHook().sendMessageEmbeds(LicenseCommands.embed(LicenseCommands.BAD, "Nie wszystko się udało",
                    "Bot potrzebuje uprawnień **Zarządzanie kanałami** i **Zarządzanie rolami**, a jego rola musi być nad rolą Administracja.\n`"
                            + ex.getMessage() + "`" + (made.isEmpty() ? "" : "\n\nUtworzono: " + String.join(", ", made)))).queue();
            return;
        }
        StringBuilder sb = new StringBuilder();
        if (!made.isEmpty()) sb.append("**Utworzono:**\n").append(String.join("\n", made));
        if (!fixed.isEmpty()) sb.append(sb.length() > 0 ? "\n\n" : "").append("**Już były - poprawiono uprawnienia:** ").append(String.join(", ", fixed));
        sb.append("\n\nNowe osoby widzą tylko **#weryfikacja・✅**, zweryfikowani - INFORMACJE (z ticketami), "
                + "a SPOŁECZNOŚĆ (z pobieraniem) tylko ⭐ Klient. Stare kanały spoza tej listy dalej widzi każdy.");
        e.getHook().sendMessageEmbeds(LicenseCommands.embed(LicenseCommands.OK, "Kanały gotowe", sb.toString())).queue();
    }

    /** The permissions of one kind of channel (or category), replacing the bot's earlier ones for these roles. */
    private static void apply(IPermissionContainer ch, Kind kind, Guild g, Role verified, Role customer, Role media, Role staff) {
        var m = ch.getManager();
        var everyone = g.getPublicRole();
        long self = g.getSelfMember().getIdLong();
        m = m.putMemberPermissionOverride(self, BOT, null);
        switch (kind) {
            case VERIFY -> {
                // newcomers read it and press the button; verified members no longer see it
                m = m.putPermissionOverride(everyone, EnumSet.of(Permission.VIEW_CHANNEL, Permission.MESSAGE_HISTORY), EnumSet.of(Permission.MESSAGE_SEND))
                        .putPermissionOverride(verified, null, VIEW);
            }
            case READ_ONLY -> {
                // read only: only the staff writes (and no one else runs commands here)
                m = m.putPermissionOverride(everyone, null, EnumSet.of(Permission.VIEW_CHANNEL, Permission.MESSAGE_SEND))
                        .putPermissionOverride(verified, EnumSet.of(Permission.VIEW_CHANNEL, Permission.MESSAGE_HISTORY), NO_WRITE);
                if (staff != null) m = m.putPermissionOverride(staff, WRITE, null);
            }
            case MEDIA -> {
                // everyone verified watches; only the 🎥 Media rank (and the staff) posts
                m = m.putPermissionOverride(everyone, null, EnumSet.of(Permission.VIEW_CHANNEL, Permission.MESSAGE_SEND))
                        .putPermissionOverride(verified, EnumSet.of(Permission.VIEW_CHANNEL, Permission.MESSAGE_HISTORY), NO_WRITE)
                        .putPermissionOverride(media, WRITE, null);
                if (staff != null) m = m.putPermissionOverride(staff, WRITE, null);
            }
            case OPINIONS -> {
                // verified members only read; customers run /opinie here (the bot posts the opinion), nobody types
                m = m.putPermissionOverride(everyone, null, EnumSet.of(Permission.VIEW_CHANNEL, Permission.MESSAGE_SEND))
                        .putPermissionOverride(verified, EnumSet.of(Permission.VIEW_CHANNEL, Permission.MESSAGE_HISTORY), NO_WRITE)
                        .putPermissionOverride(customer, EnumSet.of(Permission.VIEW_CHANNEL, Permission.MESSAGE_HISTORY, Permission.USE_APPLICATION_COMMANDS),
                                EnumSet.of(Permission.MESSAGE_SEND, Permission.CREATE_PUBLIC_THREADS, Permission.MESSAGE_ATTACH_FILES));
                if (staff != null) m = m.putPermissionOverride(staff, WRITE, null);
            }
            // customers only: a verified member without the Klient rank sees nothing here (a role's allow beats another's deny)
            case CUSTOMER_READ -> {
                m = m.putPermissionOverride(everyone, null, EnumSet.of(Permission.VIEW_CHANNEL, Permission.MESSAGE_SEND))
                        .putPermissionOverride(verified, null, VIEW)
                        // customers can't write here - only run the bot's commands (/download)
                        .putPermissionOverride(customer, EnumSet.of(Permission.VIEW_CHANNEL, Permission.MESSAGE_HISTORY, Permission.USE_APPLICATION_COMMANDS),
                                EnumSet.of(Permission.MESSAGE_SEND, Permission.CREATE_PUBLIC_THREADS, Permission.MESSAGE_ATTACH_FILES));
                if (staff != null) m = m.putPermissionOverride(staff, WRITE, null);
            }
            case CHAT -> {
                m = m.putPermissionOverride(everyone, null, VIEW).putPermissionOverride(verified, null, VIEW).putPermissionOverride(customer, WRITE, null);
                if (staff != null) m = m.putPermissionOverride(staff, WRITE, null);
            }
            case FORUM -> {
                // customers only: open a post (MESSAGE_SEND on a forum), answer in posts, attach the config file
                EnumSet<Permission> post = EnumSet.of(Permission.VIEW_CHANNEL, Permission.MESSAGE_SEND, Permission.MESSAGE_SEND_IN_THREADS,
                        Permission.MESSAGE_HISTORY, Permission.MESSAGE_ATTACH_FILES, Permission.MESSAGE_EMBED_LINKS, Permission.MESSAGE_ADD_REACTION);
                m = m.putPermissionOverride(everyone, null, VIEW).putPermissionOverride(verified, null, VIEW).putPermissionOverride(customer, post, null);
                if (staff != null) m = m.putPermissionOverride(staff, post, null);
            }
            case VOICE -> {
                m = m.putPermissionOverride(everyone, null, VIEW).putPermissionOverride(verified, null, VIEW).putPermissionOverride(customer, TALK, null);
                if (staff != null) m = m.putPermissionOverride(staff, TALK, null);
            }
            case STAFF -> {
                m = m.putPermissionOverride(everyone, null, VIEW).putPermissionOverride(verified, null, VIEW);
                if (staff != null) m = m.putPermissionOverride(staff, WRITE, null);
            }
        }
        m.complete();
    }

    /** The first message of a new channel: verification, the ticket panel, the download note. */
    private static void welcome(TextChannel ch, Ch def) {
        if (def.kind() == Kind.VERIFY) {
            Verification.postPanel(ch);
        } else if (def.name().startsWith("ticket")) {
            ch.sendMessageEmbeds(Brand.embed()
                            .setColor(LicenseCommands.INFO)
                            .setTitle("🎫 Tickety - GlobalDLC")
                            .setDescription("Potrzebujesz pomocy, chcesz kupić licencję albo coś zgłosić?\n"
                                    + "Kliknij **Stwórz ticket**, wybierz, w jakiej sprawie, i krótko ją opisz.\n\n"
                                    + "Powstanie prywatny kanał tylko dla Ciebie i administracji.")
                            .setFooter("Jeden otwarty ticket na osobę", Brand.logo)
                            .build())
                    .setActionRow(Button.primary("ticket:create", "Stwórz ticket").withEmoji(Emoji.fromUnicode("🎫")))
                    .queue();
        } else if (def.kind() == Kind.OPINIONS) {
            ch.sendMessageEmbeds(Brand.embed()
                    .setColor(0xF1C40F)
                    .setTitle("⭐ Opinie o GlobalDLC")
                    .setDescription("Masz rangę **⭐ Klient**? Wpisz tu **/opinie**, wybierz od 1 do 5 gwiazdek "
                            + "i napisz w okienku, co myślisz - bot wstawi Twoją opinię na ten kanał.")
                    .build()).queue();
        } else if (def.name().startsWith("propozycj")) {
            ch.sendMessageEmbeds(Brand.embed()
                    .setColor(0x5865F2)
                    .setTitle("💡 Propozycje")
                    .setDescription("Chcesz, żeby coś pojawiło się w GlobalDLC? Wpisz tu **/propozycje**, napisz, co dodać, "
                            + "i opisz to w okienku.\n\nPod każdą propozycją głosujcie przyciskami 👍 Tak / 👎 Nie, a w wątku możecie o niej pogadać.")
                    .build()).queue();
        } else if (def.name().startsWith("pobierz")) {
            ch.sendMessageEmbeds(Brand.embed()
                    .setColor(LicenseCommands.OK)
                    .setTitle("⬇️ Pobierz GlobalDLC")
                    .setDescription("Masz licencję? Wpisz **/download** - bot da Ci link do moda z Twoją licencją (widzisz go tylko Ty).\n\n"
                            + "Wrzuć **GlobalDLC.jar** do folderu `mods` (Fabric 1.21.11). Licencja przypisze się do komputera, "
                            + "na którym pierwszy raz uruchomisz grę.\n\nNie masz licencji? Otwórz ticket.")
                    .build()).queue();
        }
    }
}
