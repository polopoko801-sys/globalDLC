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
        categoryId = config.ticketCategoryId();
    }

    /** What a ticket can be about: id, label, emoji, description in the menu. */
    private enum Reason {
        ZAKUP("Zakup", "🛒", "Chcę kupić licencję / rangę"),
        POMOC("Pomoc techniczna", "🛠️", "Coś nie działa, potrzebuję pomocy"),
        LICENCJA("Licencja", "🔑", "Przedłużenie albo zmiana rangi"),
        HWID("Reset HWID", "💻", "Zmiana komputera - licencja przypisana do innego PC"),
        BUG("Zgłoszenie błędu", "🐞", "Znalazłem błąd w kliencie"),
        WSPOLPRACA("Współpraca", "🤝", "Partnerstwo, reklama, sprzedaż"),
        SELLER("Rekrutacja na Sellera", "💼", "Chcę zostać sellerem GlobalDLC"),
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
        e.getChannel().sendMessageEmbeds(Brand.embed()
                        .setColor(LicenseCommands.INFO)
                        .setTitle("🎫 Tickety - GlobalDLC")
                        .setDescription("Potrzebujesz pomocy, chcesz kupić licencję albo coś zgłosić?\n"
                                + "Kliknij **Stwórz ticket**, wybierz, w jakiej sprawie, i krótko ją opisz.\n\n"
                                + "Powstanie prywatny kanał tylko dla Ciebie i administracji.")
                        .setFooter("Jeden otwarty ticket na osobę", Brand.logo)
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
        if (r == Reason.SELLER) {
            // the seller application: a short form instead of one free text box
            Modal.Builder m = Modal.create("ticket:form:" + r.name(), r.emoji + " " + r.label);
            m.addActionRow(TextInput.create("age", "Ile masz lat?", TextInputStyle.SHORT).setRequiredRange(1, 3).build());
            m.addActionRow(TextInput.create("nick", "Twój nick w Minecraft", TextInputStyle.SHORT).setRequiredRange(2, 32).build());
            m.addActionRow(TextInput.create("experience", "Doświadczenie w sprzedaży / handlu", TextInputStyle.PARAGRAPH)
                    .setPlaceholder("Gdzie i co już sprzedawałeś, jakie masz kontakty...").setRequiredRange(10, 800).build());
            m.addActionRow(TextInput.create("time", "Ile czasu dziennie możesz poświęcić?", TextInputStyle.SHORT)
                    .setPlaceholder("np. 2-3 godziny, wieczorami").setRequiredRange(1, 60).build());
            m.addActionRow(TextInput.create("why", "Dlaczego chcesz zostać sellerem?", TextInputStyle.PARAGRAPH)
                    .setRequiredRange(10, 800).build());
            e.replyModal(m.build()).queue();
            return;
        }
        TextInput details = TextInput.create("details", "Opisz krótko swoją sprawę", TextInputStyle.PARAGRAPH)
                .setPlaceholder(r.description)
                .setRequiredRange(5, 1000)
                .build();
        e.replyModal(Modal.create("ticket:form:" + r.name(), r.emoji + " " + r.label).addActionRow(details).build()).queue();
    }

    private static String value(ModalInteractionEvent e, String id) {
        return e.getValue(id) == null ? "" : e.getValue(id).getAsString().trim();
    }

    @Override
    public void onModalInteraction(ModalInteractionEvent e) {
        if (!e.getModalId().startsWith("ticket:form:") || e.getGuild() == null) return;
        Reason r = Reason.of(e.getModalId().substring("ticket:form:".length()));
        String details = r == Reason.SELLER
                ? "**Wiek:** " + value(e, "age") + "\n**Nick:** " + value(e, "nick")
                + "\n**Czas dziennie:** " + value(e, "time")
                + "\n\n**Doświadczenie:**\n" + value(e, "experience")
                + "\n\n**Dlaczego:**\n" + value(e, "why")
                : value(e, "details");
        Guild g = e.getGuild();
        long userId = e.getUser().getIdLong();
        if (openTicketOf(g, userId) != null) {
            e.reply("Masz już otwarty ticket.").setEphemeral(true).queue();
            return;
        }
        Category category = category(g);
        if (category == null) {
            e.reply("Nie mogę utworzyć kategorii ticketów - bot potrzebuje uprawnienia Zarządzanie kanałami.").setEphemeral(true).queue();
            return;
        }
        e.deferReply(true).queue();
        String name = ("ticket-" + e.getUser().getName()).toLowerCase().replaceAll("[^a-z0-9-]", "");
        EnumSet<Permission> member = EnumSet.of(Permission.VIEW_CHANNEL, Permission.MESSAGE_SEND, Permission.MESSAGE_HISTORY,
                Permission.MESSAGE_ATTACH_FILES, Permission.MESSAGE_EMBED_LINKS);
        var create = category.createTextChannel(name)
                .setTopic("ticket:" + userId + ":" + r.name())
                .addPermissionOverride(g.getPublicRole(), null, EnumSet.of(Permission.VIEW_CHANNEL))
                .addMemberPermissionOverride(userId, member, null);
        // the staff role from bot.properties - skipped if it was deleted, so a ticket still opens
        if (g.getRoleById(config.staffRoleId()) != null) create = create.addRolePermissionOverride(config.staffRoleId(), member, null);
        create
                .addMemberPermissionOverride(g.getSelfMember().getIdLong(),
                        EnumSet.of(Permission.VIEW_CHANNEL, Permission.MESSAGE_SEND, Permission.MANAGE_CHANNEL, Permission.MESSAGE_HISTORY), null)
                .queue(ch -> {
                    ch.sendMessage(e.getUser().getAsMention() + " <@&" + config.staffRoleId() + ">")
                            .addEmbeds(Brand.embed()
                                    .setColor(LicenseCommands.INFO)
                                    .setTitle(r.emoji + " " + r.label)
                                    .setDescription(details)
                                    .addField("Autor", e.getUser().getAsMention(), true)
                                    .setFooter("Administracja zaraz odpowie. Kiedy sprawa jest załatwiona, kliknij Zamknij.", Brand.logo)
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
                log.sendMessageEmbeds(Brand.embed()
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

    /** The ticket category in use (bot.properties, or the one the bot made when that one was gone). */
    static volatile long categoryId;

    /**
     * The category new tickets go to. When the configured one was deleted (/clean-kanaly, by hand...) it is found by
     * name or made again - "🎫 TICKETY", hidden from everyone but the staff - and its ID written to bot.properties.
     */
    private Category category(Guild g) {
        Category c = g.getCategoryById(categoryId);
        if (c != null) return c;
        try {
            List<Category> byName = g.getCategoriesByName("🎫 TICKETY", true);
            if (!byName.isEmpty()) c = byName.getFirst();
            else {
                var action = g.createCategory("🎫 TICKETY")
                        .addPermissionOverride(g.getPublicRole(), null, EnumSet.of(Permission.VIEW_CHANNEL))
                        .addMemberPermissionOverride(g.getSelfMember().getIdLong(),
                                EnumSet.of(Permission.VIEW_CHANNEL, Permission.MANAGE_CHANNEL), null);
                if (g.getRoleById(config.staffRoleId()) != null)
                    action = action.addRolePermissionOverride(config.staffRoleId(), EnumSet.of(Permission.VIEW_CHANNEL), null);
                c = action.complete();
            }
            categoryId = c.getIdLong();
            saveCategoryId(categoryId);
            return c;
        } catch (Exception ex) {
            System.out.println("[Bot] Nie moge utworzyc kategorii ticketow: " + ex);
            return null;
        }
    }

    /** Rewrites only the ticketCategoryId line of bot.properties (nothing else in it is touched or printed). */
    private static void saveCategoryId(long id) {
        try {
            java.nio.file.Path f = java.nio.file.Paths.get("bot.properties");
            if (!java.nio.file.Files.isRegularFile(f)) return;
            List<String> lines = new java.util.ArrayList<>(java.nio.file.Files.readAllLines(f, java.nio.charset.StandardCharsets.UTF_8));
            boolean found = false;
            for (int i = 0; i < lines.size(); i++)
                if (lines.get(i).trim().startsWith("ticketCategoryId=")) {
                    lines.set(i, "ticketCategoryId=" + id);
                    found = true;
                }
            if (!found) lines.add("ticketCategoryId=" + id);
            java.nio.file.Files.write(f, lines, java.nio.charset.StandardCharsets.UTF_8);
        } catch (Exception ignored) {
        }
    }

    private TextChannel openTicketOf(Guild g, long userId) {
        Category c = g.getCategoryById(categoryId);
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
