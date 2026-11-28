package pl.globaldlc.bot;

import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.MessageEmbed;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.entities.emoji.Emoji;
import net.dv8tion.jda.api.events.interaction.ModalInteractionEvent;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;
import net.dv8tion.jda.api.interactions.commands.build.CommandData;
import net.dv8tion.jda.api.interactions.commands.build.Commands;
import net.dv8tion.jda.api.interactions.components.ActionRow;
import net.dv8tion.jda.api.interactions.components.buttons.Button;
import net.dv8tion.jda.api.interactions.components.text.TextInput;
import net.dv8tion.jda.api.interactions.components.text.TextInputStyle;
import net.dv8tion.jda.api.interactions.modals.Modal;

import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Properties;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * /propozycje - only for the ⭐ Klient rank (and the staff), only on the {@code propozycje・💡} channel. A form asks
 * what to add and a description; the bot posts a card: the author, the idea as a quote, a vote bar with 👍 / 👎
 * buttons that count (one vote per person, click again to take it back), the status, and a thread for talking
 * about it. The staff marks it ✅ Przyjęta / ❌ Odrzucona with the buttons under it (the card changes colour).
 *
 * <p>Votes are kept in {@code suggestions.properties} in the data folder, so they survive a restart.
 */
final class Suggestions extends ListenerAdapter {
    private static final int PENDING = 0x5865F2, ACCEPTED = 0x57F287, REJECTED = 0xED4245;
    private static final String FIELD_VOTES = "📊 Głosowanie", FIELD_STATUS = "📌 Status";

    private final Config config;
    private final Path file;
    private final Properties data = new Properties();

    Suggestions(Config config) {
        this.config = config;
        this.file = config.dataDir().resolve("suggestions.properties");
        try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            data.load(r);
        } catch (Exception ignored) {
            // first run - no votes yet
        }
    }

    static CommandData definition() {
        return Commands.slash("propozycje", "Zaproponuj, co dodać do GlobalDLC (tylko na kanale propozycji)");
    }

    static boolean isSuggestionChannel(net.dv8tion.jda.api.entities.channel.Channel ch) {
        return ch != null && ch.getName().toLowerCase().startsWith("propozycj");
    }

    static void open(SlashCommandInteractionEvent e, boolean staff) {
        var member = e.getMember();
        boolean customer = member != null && member.getRoles().stream().anyMatch(r -> r.getName().equals(Roles.CUSTOMER));
        if (!customer && !staff) {
            e.replyEmbeds(LicenseCommands.embed(LicenseCommands.BAD, "Tylko dla klientów",
                    "Propozycję może dodać tylko osoba z rangą **" + Roles.CUSTOMER + "**.")).setEphemeral(true).queue();
            return;
        }
        if (!isSuggestionChannel(e.getChannel())) {
            String where = e.getGuild() == null ? "" : e.getGuild().getTextChannels().stream()
                    .filter(Suggestions::isSuggestionChannel).findFirst().map(TextChannel::getAsMention).orElse("");
            e.replyEmbeds(LicenseCommands.embed(LicenseCommands.WARN, "Zły kanał",
                    "Propozycję możesz dodać tylko na kanale propozycji" + (where.isEmpty() ? "." : ": " + where))).setEphemeral(true).queue();
            return;
        }
        TextInput title = TextInput.create("title", "💡 Co dodać?", TextInputStyle.SHORT)
                .setPlaceholder("np. Moduł AutoTotem, nowy motyw GUI...").setRequiredRange(3, 80).build();
        TextInput body = TextInput.create("body", "📝 Opis - jak ma działać i po co?", TextInputStyle.PARAGRAPH)
                .setPlaceholder("Im dokładniej opiszesz, tym większa szansa, że to dodam :)")
                .setRequiredRange(10, 1500).build();
        e.replyModal(Modal.create("propozycja", "Nowa propozycja")
                .addActionRow(title).addActionRow(body).build()).queue();
    }

    @Override
    public void onModalInteraction(ModalInteractionEvent e) {
        if (!e.getModalId().equals("propozycja") || e.getGuild() == null) return;
        if (!(e.getChannel() instanceof TextChannel ch) || !isSuggestionChannel(ch)) {
            e.reply("Propozycję można dodać tylko na kanale propozycji.").setEphemeral(true).queue();
            return;
        }
        String title = value(e, "title");
        String body = value(e, "body");
        var user = e.getUser();
        int number;
        synchronized (data) {
            number = Integer.parseInt(data.getProperty("count", "0")) + 1;
            data.setProperty("count", String.valueOf(number));
            save();
        }
        String quoted = Arrays.stream(body.split("\\R")).map(l -> "> " + l).collect(Collectors.joining("\n"));
        MessageEmbed embed = new EmbedBuilder()
                .setColor(PENDING)
                .setAuthor("Propozycja od " + user.getEffectiveName(), null, user.getEffectiveAvatarUrl())
                .setThumbnail(user.getEffectiveAvatarUrl())
                .setTitle("💡  " + title)
                .setDescription(quoted)
                .addField(FIELD_VOTES, votes(0, 0), false)
                .addField(FIELD_STATUS, "🕓 Czeka na decyzję", false)
                .setFooter("Propozycja #" + number + "  •  zagłosuj przyciskami poniżej", e.getJDA().getSelfUser().getEffectiveAvatarUrl())
                .setTimestamp(Instant.now())
                .build();
        ch.sendMessageEmbeds(embed).setComponents(buttons(0, 0, false)).queue(msg -> {
                    synchronized (data) {
                        data.setProperty(msg.getId() + ".author", user.getId());
                        save();
                    }
                    // a thread under the card to talk it over
                    String name = "💬 #" + number + " " + title;
                    msg.createThreadChannel(name.length() > 90 ? name.substring(0, 90) : name).queue(t -> { }, err -> { });
                    e.reply("✅ Dodano propozycję **#" + number + "** - ludzie mogą już głosować!").setEphemeral(true).queue();
                },
                err -> e.reply("Nie mogę pisać na tym kanale - bot nie ma tam uprawnień.").setEphemeral(true).queue());
    }

    @Override
    public void onButtonInteraction(ButtonInteractionEvent e) {
        String id = e.getComponentId();
        if (!id.startsWith("sug:") || e.getGuild() == null) return;
        Message msg = e.getMessage();
        if (msg.getEmbeds().isEmpty()) return;
        String key = msg.getId();
        String action = id.substring(4);

        if (action.equals("accept") || action.equals("reject") || action.equals("reopen")) {
            if (!LicenseCommands.isStaff(e.getMember(), config)) {
                e.reply("O statusie propozycji decyduje administracja.").setEphemeral(true).queue();
                return;
            }
            String st = action.equals("accept") ? "A" : action.equals("reject") ? "R" : "P";
            synchronized (data) {
                data.setProperty(key + ".status", st);
                data.setProperty(key + ".by", e.getUser().getEffectiveName());
                save();
            }
            e.editMessageEmbeds(card(msg.getEmbeds().getFirst(), key)).setComponents(buttons(count(key, "yes"), count(key, "no"), !st.equals("P"))).queue();
            if (msg.getStartedThread() != null && !st.equals("P"))
                msg.getStartedThread().sendMessage(st.equals("A") ? "✅ Propozycja **przyjęta** przez " + e.getUser().getAsMention() + " - pojawi się w GlobalDLC!"
                        : "❌ Propozycja **odrzucona** przez " + e.getUser().getAsMention() + ".").queue(ok -> { }, err -> { });
            return;
        }
        if (!action.equals("yes") && !action.equals("no")) return;
        if (!"P".equals(data.getProperty(key + ".status", "P"))) {
            e.reply("Głosowanie na tę propozycję jest już zamknięte.").setEphemeral(true).queue();
            return;
        }
        String other = action.equals("yes") ? "no" : "yes";
        String uid = e.getUser().getId();
        String note;
        synchronized (data) {
            Set<String> mine = set(key, action), theirs = set(key, other);
            if (mine.remove(uid)) {
                note = "Cofnięto Twój głos.";
            } else {
                mine.add(uid);
                theirs.remove(uid);
                note = action.equals("yes") ? "👍 Zagłosowano **za**." : "👎 Zagłosowano **przeciw**.";
            }
            data.setProperty(key + "." + action, String.join(",", mine));
            data.setProperty(key + "." + other, String.join(",", theirs));
            save();
        }
        e.editMessageEmbeds(card(msg.getEmbeds().getFirst(), key)).setComponents(buttons(count(key, "yes"), count(key, "no"), false)).queue(
                ok -> e.getHook().sendMessage(note).setEphemeral(true).queue());
    }

    /** The card again with the current votes, status and colour. */
    private MessageEmbed card(MessageEmbed old, String key) {
        int yes = count(key, "yes"), no = count(key, "no");
        String st = data.getProperty(key + ".status", "P"), by = data.getProperty(key + ".by", "");
        EmbedBuilder b = new EmbedBuilder(old).clearFields()
                .addField(FIELD_VOTES, votes(yes, no), false)
                .addField(FIELD_STATUS, switch (st) {
                    case "A" -> "✅ **Przyjęta**" + (by.isEmpty() ? "" : " - " + by);
                    case "R" -> "❌ **Odrzucona**" + (by.isEmpty() ? "" : " - " + by);
                    default -> "🕓 Czeka na decyzję";
                }, false)
                .setColor(st.equals("A") ? ACCEPTED : st.equals("R") ? REJECTED : PENDING);
        return b.build();
    }

    /** "🟩🟩🟩🟩🟩🟩🟥🟥🟥🟥  60%" and the counts under it. */
    private static String votes(int yes, int no) {
        int total = yes + no;
        StringBuilder bar = new StringBuilder();
        if (total == 0) {
            bar.append("⬛".repeat(10)).append("\nNikt jeszcze nie głosował - bądź pierwszy!");
            return bar.toString();
        }
        int green = Math.round(yes * 10f / total);
        bar.append("🟩".repeat(green)).append("🟥".repeat(10 - green));
        int pct = Math.round(yes * 100f / total);
        bar.append("  **").append(pct).append("%** za\n")
                .append("👍 **").append(yes).append("**   ·   👎 **").append(no).append("**   ·   ")
                .append(total).append(total == 1 ? " głos" : total % 10 >= 2 && total % 10 <= 4 && (total % 100 < 12 || total % 100 > 14) ? " głosy" : " głosów");
        return bar.toString();
    }

    private static ActionRow buttons(int yes, int no, boolean closed) {
        return ActionRow.of(
                Button.success("sug:yes", "Tak  " + yes).withEmoji(Emoji.fromUnicode("👍")).withDisabled(closed),
                Button.danger("sug:no", "Nie  " + no).withEmoji(Emoji.fromUnicode("👎")).withDisabled(closed),
                closed ? Button.secondary("sug:reopen", "Otwórz ponownie").withEmoji(Emoji.fromUnicode("🔄"))
                        : Button.secondary("sug:accept", "Przyjmij").withEmoji(Emoji.fromUnicode("✅")),
                Button.secondary("sug:reject", "Odrzuć").withEmoji(Emoji.fromUnicode("✖️")).withDisabled(closed));
    }

    private Set<String> set(String key, String which) {
        String v = data.getProperty(key + "." + which, "");
        Set<String> s = new LinkedHashSet<>();
        for (String p : v.split(",")) if (!p.isBlank()) s.add(p.trim());
        return s;
    }

    private int count(String key, String which) {
        return set(key, which).size();
    }

    private void save() {
        try {
            Files.createDirectories(file.getParent());
            try (Writer w = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
                data.store(w, "GlobalDLC bot - suggestion votes");
            }
        } catch (Exception ex) {
            System.err.println("[Bot] Nie mogę zapisać głosów propozycji: " + ex);
        }
    }

    private static String value(ModalInteractionEvent e, String id) {
        return e.getValue(id) == null ? "" : e.getValue(id).getAsString().trim();
    }
}
