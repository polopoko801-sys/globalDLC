package pl.globaldlc.bot;

import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.channel.concrete.Category;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.entities.emoji.Emoji;
import net.dv8tion.jda.api.events.interaction.ModalInteractionEvent;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent;
import net.dv8tion.jda.api.events.interaction.component.StringSelectInteractionEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;
import net.dv8tion.jda.api.interactions.components.ActionRow;
import net.dv8tion.jda.api.interactions.components.buttons.Button;
import net.dv8tion.jda.api.interactions.components.selections.StringSelectMenu;
import net.dv8tion.jda.api.interactions.components.text.TextInput;
import net.dv8tion.jda.api.interactions.components.text.TextInputStyle;
import net.dv8tion.jda.api.interactions.modals.Modal;
import net.dv8tion.jda.api.utils.FileUpload;

import java.nio.charset.StandardCharsets;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.EnumSet;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Tickets:
 * <ol>
 *     <li>/panel-ticketow posts a panel with a "Stwórz ticket" button;</li>
 *     <li>the button opens a menu - what the ticket is about (Zakup, Pomoc, Licencja, Bug, Współpraca, Inne);</li>
 *     <li>a short form asks for the details;</li>
 *     <li>a private channel is made in the ticket category - only the author and the staff role see it - with
 *     "Przejmij" (staff takes it) and "Zamknij" buttons;</li>
 *     <li>closing asks to confirm, saves the whole conversation as a .txt to the log channel and deletes the channel.</li>
 * </ol>
 * The ticket's owner and reason live in the channel topic ({@code ticket:<userId>:<reason>}), so tickets survive a
 * restart of the bot. One open ticket per person.
 */
public final class Tickets extends ListenerAdapter {
    private final Config config;

    Tickets(Config config) {
        this.config = config;
    }

    /** What a ticket can be about: id, label, emoji, description in the menu. */
    private enum Reason {
        ZAKUP("Zakup", "🛒", "Chcę kupić licencję / rangę"),
        POMOC("Pomoc techniczna", "🛠️", "Coś nie działa, potrzebuję pomocy"),
        LICENCJA("Licencja", "🔑", "Przedłużenie albo zmiana rangi"),
        HWID("Reset HWID", "💻", "Zmiana komputera - licencja przypisana do innego PC"),
        BUG("Zgłoszenie błędu", "🐞", "Znalazłem błąd w kliencie"),
        WSPOLPRACA("Współpraca", "🤝", "Partnerstwo, reklama, sprzedaż"),
        INNE("Inne", "❓", "Coś innego");

        final String label, emoji, description;

        Reason(String label, String emoji, String description) {
            this.label = label;
            this.emoji = emoji;
            this.description = description;
        }

        static Reason of(String id) {
            for (Reason r : values()) if (r.name().equalsIgnoreCase(id)) return r;
            return INNE;
        }
    }

    /* ------------------------------------------------------------------ panel */

    static void postPanel(SlashCommandInteractionEvent e) {
        e.getChannel().sendMessageEmbeds(new EmbedBuilder()
                        .setColor(LicenseCommands.INFO)
                        .setTitle("🎫 Tickety - GlobalDLC")
                        .setDescription("Potrzebujesz pomocy, chcesz kupić licencję albo coś zgłosić?\n"
                                + "Kliknij **Stwórz ticket**, wybierz, w jakiej sprawie, i krótko ją opisz.\n\n"
                                + "Powstanie prywatny kanał tylko dla Ciebie i administracji.")
                        .setFooter("Jeden otwarty ticket na osobę")
                        .build())
                .setActionRow(Button.primary("ticket:create", "Stwórz ticket").withEmoji(Emoji.fromUnicode("🎫")))
                .queue();
        e.reply("Panel ticketów wysłany.").setEphemeral(true).queue();
    }

    /* ------------------------------------------------------------------ buttons */

    @Override
    public void onButtonInteraction(ButtonInteractionEvent e) {
        String id = e.getComponentId();
        if (!id.startsWith("ticket:") || e.getGuild() == null) return;
        switch (id) {
            case "ticket:create" -> {
                TextChannel open = openTicketOf(e.getGuild(), e.getUser().getIdLong());
                if (open != null) {
                    e.reply("Masz już otwarty ticket: " + open.getAsMention()).setEphemeral(true).queue();
                    return;
                }
                StringSelectMenu.Builder menu = StringSelectMenu.create("ticket:reason").setPlaceholder("W jakiej sprawie?");
                for (Reason r : Reason.values())
                    menu.addOption(r.label, r.name(), r.description, Emoji.fromUnicode(r.emoji));
                e.reply("**Po co otwierasz ticket?**").setEphemeral(true).setActionRow(menu.build()).queue();
            }
            case "ticket:claim" -> {
                if (!LicenseCommands.isStaff(e.getMember(), config)) {
                    e.reply("Ticket może przejąć tylko administracja.").setEphemeral(true).queue();
                    return;
                }
                e.reply("👋 " + e.getUser().getAsMention() + " przejął ten ticket i zaraz pomoże.").queue();
                e.editButton(e.getButton().asDisabled().withLabel("Przejął: " + e.getUser().getName())).queue(null, err -> { });
            }
            case "ticket:close" -> e.reply("Na pewno zamknąć ticket? Rozmowa zostanie zapisana.")
                    .setEphemeral(true)
                    .setActionRow(Button.danger("ticket:close:confirm", "Tak, zamknij").withEmoji(Emoji.fromUnicode("🔒")))
                    .queue();
            case "ticket:close:confirm" -> close(e);
            default -> { }
        }
    }

    @Override
    public void onStringSelectInteraction(StringSelectInteractionEvent e) {
        if (!e.getComponentId().equals("ticket:reason")) return;
        Reason r = Reason.of(e.getValues().getFirst());
        TextInput details = TextInput.create("details", "Opisz krótko swoją sprawę", TextInputStyle.PARAGRAPH)
                .setPlaceholder(r.description)
                .setRequiredRange(5, 1000)
                .build();
        e.replyModal(Modal.create("ticket:form:" + r.name(), r.emoji + " " + r.label).addActionRow(details).build()).queue();
    }

    @Override
    public void onModalInteraction(ModalInteractionEvent e) {
        if (!e.getModalId().startsWith("ticket:form:") || e.getGuild() == null) return;
        Reason r = Reason.of(e.getModalId().substring("ticket:form:".length()));
        String details = e.getValue("details") == null ? "" : e.getValue("details").getAsString();
        Guild g = e.getGuild();
        long userId = e.getUser().getIdLong();
        if (openTicketOf(g, userId) != null) {
            e.reply("Masz już otwarty ticket.").setEphemeral(true).queue();
            return;
        }
        Category category = g.getCategoryById(config.ticketCategoryId());
        if (category == null) {
            e.reply("Kategoria ticketów nie jest ustawiona - napisz do administracji.").setEphemeral(true).queue();
            return;
        }
        e.deferReply(true).queue();
        String name = ("ticket-" + e.getUser().getName()).toLowerCase().replaceAll("[^a-z0-9-]", "");
        EnumSet<Permission> member = EnumSet.of(Permission.VIEW_CHANNEL, Permission.MESSAGE_SEND, Permission.MESSAGE_HISTORY,
                Permission.MESSAGE_ATTACH_FILES, Permission.MESSAGE_EMBED_LINKS);
        category.createTextChannel(name)
                .setTopic("ticket:" + userId + ":" + r.name())
                .addPermissionOverride(g.getPublicRole(), null, EnumSet.of(Permission.VIEW_CHANNEL))
                .addMemberPermissionOverride(userId, member, null)
                .addRolePermissionOverride(config.staffRoleId(), member, null)
                .addMemberPermissionOverride(g.getSelfMember().getIdLong(),
                        EnumSet.of(Permission.VIEW_CHANNEL, Permission.MESSAGE_SEND, Permission.MANAGE_CHANNEL, Permission.MESSAGE_HISTORY), null)
                .queue(ch -> {
                    ch.sendMessage(e.getUser().getAsMention() + " <@&" + config.staffRoleId() + ">")
                            .addEmbeds(new EmbedBuilder()
                                    .setColor(LicenseCommands.INFO)
                                    .setTitle(r.emoji + " " + r.label)
                                    .setDescription(details)
                                    .addField("Autor", e.getUser().getAsMention(), true)
                                    .setFooter("Administracja zaraz odpowie. Kiedy sprawa jest załatwiona, kliknij Zamknij.")
                                    .build())
                            .setActionRow(
                                    Button.success("ticket:claim", "Przejmij").withEmoji(Emoji.fromUnicode("✋")),
                                    Button.danger("ticket:close", "Zamknij").withEmoji(Emoji.fromUnicode("🔒")))
                            .queue();
                    e.getHook().sendMessage("Ticket utworzony: " + ch.getAsMention()).queue();
                }, err -> e.getHook().sendMessage("Nie udało się utworzyć kanału (bot potrzebuje uprawnienia Zarządzanie kanałami).").queue());
    }

    /* ------------------------------------------------------------------ closing */

    private void close(ButtonInteractionEvent e) {
        if (!(e.getChannel() instanceof TextChannel ch) || ch.getTopic() == null || !ch.getTopic().startsWith("ticket:")) {
            e.reply("To nie jest kanał ticketu.").setEphemeral(true).queue();
            return;
        }
        long owner = ownerOf(ch);
        if (owner != e.getUser().getIdLong() && !LicenseCommands.isStaff(e.getMember(), config)) {
            e.reply("Ticket może zamknąć jego autor albo administracja.").setEphemeral(true).queue();
            return;
        }
        e.reply("🔒 Zamykam ticket - zapisuję rozmowę…").queue();
        ch.getIterableHistory().takeAsync(2000).thenAccept(history -> {
            String transcript = transcript(ch, history);
            TextChannel log = ch.getGuild().getTextChannelById(config.logChannelId());
            String reason = ch.getTopic().split(":").length > 2 ? Reason.of(ch.getTopic().split(":")[2]).label : "?";
            if (log != null) {
                log.sendMessageEmbeds(new EmbedBuilder()
                                .setColor(LicenseCommands.WARN)
                                .setTitle("Ticket zamknięty: #" + ch.getName())
                                .addField("Autor", "<@" + owner + ">", true)
                                .addField("Sprawa", reason, true)
                                .addField("Zamknął", e.getUser().getAsMention(), true)
                                .build())
                        .addFiles(FileUpload.fromData(transcript.getBytes(StandardCharsets.UTF_8), ch.getName() + ".txt"))
                        .queue(null, err -> { });
            }
            ch.delete().queueAfter(3, TimeUnit.SECONDS, null, err -> { });
        });
    }

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(ZoneId.of("Europe/Warsaw"));

    private static String transcript(TextChannel ch, List<Message> history) {
        StringBuilder sb = new StringBuilder("Zapis ticketu #" + ch.getName() + "\n\n");
        for (int i = history.size() - 1; i >= 0; i--) {
            Message m = history.get(i);
            sb.append('[').append(TIME.format(m.getTimeCreated())).append("] ").append(m.getAuthor().getName()).append(": ");
            sb.append(m.getContentDisplay());
            for (var embed : m.getEmbeds()) {
                if (embed.getTitle() != null) sb.append(" [").append(embed.getTitle()).append(']');
                if (embed.getDescription() != null) sb.append(' ').append(embed.getDescription());
            }
            for (Message.Attachment a : m.getAttachments()) sb.append(" (załącznik: ").append(a.getUrl()).append(')');
            sb.append('\n');
        }
        return sb.toString();
    }

    /* ------------------------------------------------------------------ helpers */

    private TextChannel openTicketOf(Guild g, long userId) {
        Category c = g.getCategoryById(config.ticketCategoryId());
        if (c == null) return null;
        for (TextChannel ch : c.getTextChannels())
            if (ch.getTopic() != null && ch.getTopic().startsWith("ticket:" + userId + ":")) return ch;
        return null;
    }

    private static long ownerOf(TextChannel ch) {
        try {
            return Long.parseLong(ch.getTopic().split(":")[1]);
        } catch (Exception e) {
            return 0L;
        }
    }
}
