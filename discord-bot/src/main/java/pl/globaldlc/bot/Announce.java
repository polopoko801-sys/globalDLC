package pl.globaldlc.bot;

import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.MessageEmbed;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.events.interaction.ModalInteractionEvent;
import net.dv8tion.jda.api.events.interaction.command.MessageContextInteractionEvent;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;
import net.dv8tion.jda.api.interactions.commands.OptionMapping;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.CommandData;
import net.dv8tion.jda.api.interactions.commands.build.Commands;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;
import net.dv8tion.jda.api.interactions.components.text.TextInput;
import net.dv8tion.jda.api.interactions.components.text.TextInputStyle;
import net.dv8tion.jda.api.interactions.modals.Modal;

import java.time.Instant;

/**
 * /write - the bot posts your text as a neat announcement: the command takes the colour, the type (icon + label),
 * the channel, an @everyone ping and an image; a form then asks for the title and the text. The result is an embed
 * with the GlobalDLC logo as author and thumbnail, an icon in the title, a thin separator under the text, the image,
 * and a footer with who wrote it and when.
 *
 * <p>Right-click on one of the bot's announcements -> Apps -> "Edytuj ogłoszenie" opens the same form filled with
 * its title and text; saving edits the message in place (colour, image and the rest stay).
 */
final class Announce extends ListenerAdapter {
    static final String EDIT_COMMAND = "Edytuj ogłoszenie";
    private static final String SEPARATOR = "▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬";

    private final Config config;

    Announce(Config config) {
        this.config = config;
    }

    private enum Tone {
        ZOLTY("Żółty (GlobalDLC)", 0xF1C40F), NIEBIESKI("Niebieski", 0x5865F2), ZIELONY("Zielony", 0x57F287),
        CZERWONY("Czerwony", 0xED4245), FIOLETOWY("Fioletowy", 0x9B59B6), POMARANCZOWY("Pomarańczowy", 0xE67E22),
        ROZOWY("Różowy", 0xEB459E), TURKUSOWY("Turkusowy", 0x1ABC9C), BIALY("Biały", 0xFFFFFF), CZARNY("Czarny", 0x111214);

        final String label;
        final int rgb;

        Tone(String label, int rgb) {
            this.label = label;
            this.rgb = rgb;
        }
    }

    /** What the announcement is: an icon in front of the title and a small label above it. */
    private enum Kind {
        OGLOSZENIE("📢", "Ogłoszenie"), AKTUALIZACJA("🔄", "Aktualizacja"), NOWOSC("✨", "Nowość"),
        WAZNE("⚠️", "Ważne"), KONKURS("🎉", "Konkurs"), PROMOCJA("💸", "Promocja"), INFO("ℹ️", "Informacja"),
        BRAK("", "");

        final String icon, label;

        Kind(String icon, String label) {
            this.icon = icon;
            this.label = label;
        }
    }

    static CommandData definition() {
        OptionData color = new OptionData(OptionType.STRING, "kolor", "Kolor paska wiadomości", false);
        for (Tone t : Tone.values()) color.addChoice(t.label, t.name());
        OptionData kind = new OptionData(OptionType.STRING, "typ", "Rodzaj (ikonka przy tytule)", false);
        for (Kind k : Kind.values()) kind.addChoice(k == Kind.BRAK ? "Bez ikonki" : k.icon + " " + k.label, k.name());
        return Commands.slash("write", "Bot pisze Twoją wiadomość jako ładne ogłoszenie")
                .addOptions(color, kind)
                .addOption(OptionType.CHANNEL, "kanal", "Gdzie wysłać (puste = ten kanał)", false)
                .addOption(OptionType.BOOLEAN, "ping", "Oznaczyć @everyone?", false)
                .addOption(OptionType.ATTACHMENT, "obrazek", "Obrazek pod treścią", false);
    }

    /** The right-click (message) command that edits an announcement. */
    static CommandData editDefinition() {
        return Commands.message(EDIT_COMMAND);
    }

    /** The slash command: remember the options in the form's id, then ask for title and text. */
    static void open(SlashCommandInteractionEvent e) {
        String tone = e.getOption("kolor", Tone.ZOLTY.name(), OptionMapping::getAsString);
        String kind = e.getOption("typ", Kind.OGLOSZENIE.name(), OptionMapping::getAsString);
        long channel = e.getOption("kanal", e.getChannel().getIdLong(), o -> o.getAsChannel().getIdLong());
        boolean ping = e.getOption("ping", false, OptionMapping::getAsBoolean);
        Message.Attachment img = e.getOption("obrazek", null, OptionMapping::getAsAttachment);
        // the image URL is too long for a component id - it waits here until the form comes back
        String key = Long.toString(System.nanoTime(), 36);
        if (img != null && img.isImage()) IMAGES.put(key, img.getUrl());
        e.replyModal(Modal.create("write:" + tone + ":" + channel + ":" + (ping ? 1 : 0) + ":" + key + ":" + kind, "Nowa wiadomość")
                .addActionRow(titleInput(null)).addActionRow(bodyInput(null)).build()).queue();
    }

    private static TextInput titleInput(String value) {
        return TextInput.create("title", "Tytuł", TextInputStyle.SHORT)
                .setPlaceholder("np. Nowa aktualizacja!").setRequired(false).setMaxLength(200)
                .setValue(value == null || value.isEmpty() ? null : value).build();
    }

    private static TextInput bodyInput(String value) {
        return TextInput.create("body", "Treść", TextInputStyle.PARAGRAPH)
                .setPlaceholder("Możesz pisać w kilku linijkach i używać **pogrubienia**, - list, [linków](https://...)")
                .setRequiredRange(1, 3800)
                .setValue(value == null || value.isEmpty() ? null : value).build();
    }

    private static final java.util.Map<String, String> IMAGES = new java.util.concurrent.ConcurrentHashMap<>();

    /** Right-click -> Apps -> "Edytuj ogłoszenie": only the staff, only the bot's own announcements. */
    @Override
    public void onMessageContextInteraction(MessageContextInteractionEvent e) {
        if (!e.getName().equals(EDIT_COMMAND) || e.getGuild() == null) return;
        if (!LicenseCommands.isStaff(e.getMember(), config)) {
            e.replyEmbeds(LicenseCommands.embed(LicenseCommands.BAD, "Brak uprawnień", "Edytować ogłoszenia może tylko administracja."))
                    .setEphemeral(true).queue();
            return;
        }
        Message msg = e.getTarget();
        if (msg.getAuthor().getIdLong() != e.getJDA().getSelfUser().getIdLong() || msg.getEmbeds().isEmpty()) {
            e.replyEmbeds(LicenseCommands.embed(LicenseCommands.WARN, "To nie ogłoszenie",
                    "Edytować można tylko ogłoszenia wysłane przez bota komendą **/write**.")).setEphemeral(true).queue();
            return;
        }
        MessageEmbed old = msg.getEmbeds().getFirst();
        String title = stripIcon(old.getTitle());
        String body = stripSeparator(old.getDescription());
        e.replyModal(Modal.create("writeedit:" + msg.getChannel().getId() + ":" + msg.getId(), "Edytuj ogłoszenie")
                .addActionRow(titleInput(title)).addActionRow(bodyInput(body)).build()).queue();
    }

    @Override
    public void onModalInteraction(ModalInteractionEvent e) {
        if (e.getGuild() == null) return;
        if (e.getModalId().startsWith("writeedit:")) {
            saveEdit(e);
            return;
        }
        if (!e.getModalId().startsWith("write:")) return;
        String[] p = e.getModalId().split(":");
        Tone tone;
        try {
            tone = Tone.valueOf(p[1]);
        } catch (Exception ex) {
            tone = Tone.ZOLTY;
        }
        Kind kind;
        try {
            kind = Kind.valueOf(p[5]);
        } catch (Exception ex) {
            kind = Kind.OGLOSZENIE;
        }
        TextChannel ch = e.getGuild().getTextChannelById(p[2]);
        boolean ping = p.length > 3 && p[3].equals("1");
        String image = p.length > 4 ? IMAGES.remove(p[4]) : null;
        if (ch == null) {
            e.reply("Nie mogę pisać na tym kanale - wybierz kanał tekstowy.").setEphemeral(true).queue();
            return;
        }
        String title = value(e, "title");
        String body = value(e, "body");
        var self = e.getJDA().getSelfUser();
        EmbedBuilder b = new EmbedBuilder()
                .setColor(tone.rgb)
                .setAuthor(kind == Kind.BRAK ? "GlobalDLC" : "GlobalDLC • " + kind.label, null, self.getEffectiveAvatarUrl())
                .setThumbnail(self.getEffectiveAvatarUrl())
                .setDescription(decorate(body))
                .setFooter("Napisał(a) " + e.getUser().getEffectiveName(), e.getUser().getEffectiveAvatarUrl())
                .setTimestamp(Instant.now());
        if (!title.isEmpty()) b.setTitle(kind == Kind.BRAK ? title : kind.icon + "  " + title);
        if (image != null) b.setImage(image);
        // acknowledge at once: Discord drops an interaction not answered within 3 s ("Unknown interaction"),
        // and sending the announcement (with @everyone / an image) can take longer than that
        e.deferReply(true).queue();
        var msg = ch.sendMessageEmbeds(b.build());
        if (ping) msg = msg.setContent("@everyone");
        msg.queue(ok -> e.getHook().sendMessage("✅ Wysłano na " + ch.getAsMention() + " - poprawisz je: prawy klik → Aplikacje → **" + EDIT_COMMAND + "**")
                        .setEphemeral(true).queue(),
                err -> e.getHook().sendMessage("Nie mogę wysłać na " + ch.getAsMention() + " - bot nie ma tam uprawnień.").setEphemeral(true).queue());
    }

    /** The edit form came back: same embed, new title and text, "edytowano" in the footer. */
    private void saveEdit(ModalInteractionEvent e) {
        String[] p = e.getModalId().split(":");
        TextChannel ch = p.length > 2 ? e.getGuild().getTextChannelById(p[1]) : null;
        if (ch == null) {
            e.reply("Nie znalazłem kanału tego ogłoszenia.").setEphemeral(true).queue();
            return;
        }
        String title = value(e, "title");
        String body = value(e, "body");
        e.deferReply(true).queue();
        ch.retrieveMessageById(p[2]).queue(msg -> {
            if (msg.getEmbeds().isEmpty()) {
                e.getHook().sendMessage("To ogłoszenie nie ma już treści do edycji.").queue();
                return;
            }
            MessageEmbed old = msg.getEmbeds().getFirst();
            String icon = iconOf(old.getTitle());
            EmbedBuilder b = new EmbedBuilder(old)
                    .setTitle(title.isEmpty() ? null : (icon.isEmpty() ? title : icon + "  " + title))
                    .setDescription(decorate(body))
                    .setFooter((old.getFooter() == null ? "GlobalDLC" : old.getFooter().getText().replace(" • edytowano", ""))
                                    + " • edytowano",
                            old.getFooter() == null ? null : old.getFooter().getIconUrl());
            msg.editMessageEmbeds(b.build()).queue(
                    ok -> e.getHook().sendMessage("✅ Ogłoszenie poprawione.").queue(),
                    err -> e.getHook().sendMessage("Nie udało się edytować: " + err.getMessage()).queue());
        }, err -> e.getHook().sendMessage("Nie znalazłem tej wiadomości (może została usunięta).").queue());
    }

    private static String value(ModalInteractionEvent e, String id) {
        return e.getValue(id) == null ? "" : e.getValue(id).getAsString().trim();
    }

    /** The text with a thin separator under it. */
    private static String decorate(String body) {
        return body + "\n\n" + SEPARATOR;
    }

    private static String stripSeparator(String desc) {
        if (desc == null) return "";
        int i = desc.lastIndexOf(SEPARATOR);
        return (i >= 0 ? desc.substring(0, i) : desc).trim();
    }

    /** The type icon in front of a title ("📢  Tytuł" -> "📢"), or "" when there is none. */
    private static String iconOf(String title) {
        if (title == null) return "";
        for (Kind k : Kind.values())
            if (!k.icon.isEmpty() && title.startsWith(k.icon + "  ")) return k.icon;
        return "";
    }

    private static String stripIcon(String title) {
        if (title == null) return "";
        String icon = iconOf(title);
        return icon.isEmpty() ? title : title.substring(icon.length() + 2);
    }
}
