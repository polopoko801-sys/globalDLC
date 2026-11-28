package pl.globaldlc.bot;

import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.events.interaction.ModalInteractionEvent;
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
 * /opinie - only for the ⭐ Klient rank (and the staff), only on the {@code opinie・⭐} channel (in INFORMACJE, where
 * verified members just read): you pick 1-5 stars, a form asks for the text, and the bot posts it there as an embed
 * with your name, the stars and a colour by the rating.
 */
final class Opinions extends ListenerAdapter {
    private Opinions() {
    }

    static final Opinions INSTANCE = new Opinions();

    static CommandData definition() {
        OptionData stars = new OptionData(OptionType.INTEGER, "gwiazdki", "Ile gwiazdek dajesz GlobalDLC", true);
        for (int i = 5; i >= 1; i--) stars.addChoice(starsText(i) + " (" + i + ")", i);
        return Commands.slash("opinie", "Wystaw opinię o GlobalDLC (tylko na kanale opinii)").addOptions(stars);
    }

    static boolean isOpinionChannel(net.dv8tion.jda.api.entities.channel.Channel ch) {
        return ch != null && ch.getName().toLowerCase().startsWith("opini");
    }

    /** The slash command: only on the opinions channel - then the form for the text. */
    static void open(SlashCommandInteractionEvent e, boolean staff) {
        var member = e.getMember();
        boolean customer = member != null && e.getGuild() != null
                && member.getRoles().stream().anyMatch(r -> r.getName().equals(Roles.CUSTOMER));
        if (!customer && !staff) {
            e.replyEmbeds(LicenseCommands.embed(LicenseCommands.BAD, "Tylko dla klientów",
                    "Opinię może wystawić tylko osoba z rangą **" + Roles.CUSTOMER + "**.")).setEphemeral(true).queue();
            return;
        }
        if (!isOpinionChannel(e.getChannel())) {
            String where = e.getGuild() == null ? "" : e.getGuild().getTextChannels().stream()
                    .filter(Opinions::isOpinionChannel).findFirst().map(TextChannel::getAsMention).orElse("");
            e.replyEmbeds(LicenseCommands.embed(LicenseCommands.WARN, "Zły kanał",
                    "Opinię możesz wystawić tylko na kanale opinii" + (where.isEmpty() ? "." : ": " + where))).setEphemeral(true).queue();
            return;
        }
        int stars = Math.max(1, Math.min(5, e.getOption("gwiazdki", 5, OptionMapping::getAsInt)));
        TextInput text = TextInput.create("text", "Twoja opinia", TextInputStyle.PARAGRAPH)
                .setPlaceholder("Co Ci się podoba, a co można poprawić?")
                .setRequiredRange(5, 1000).build();
        e.replyModal(Modal.create("opinia:" + stars, "Opinia - " + starsText(stars))
                .addActionRow(text).build()).queue();
    }

    @Override
    public void onModalInteraction(ModalInteractionEvent e) {
        if (!e.getModalId().startsWith("opinia:") || e.getGuild() == null) return;
        int stars;
        try {
            stars = Math.max(1, Math.min(5, Integer.parseInt(e.getModalId().substring(7))));
        } catch (NumberFormatException ex) {
            stars = 5;
        }
        String text = e.getValue("text") == null ? "" : e.getValue("text").getAsString().trim();
        if (!(e.getChannel() instanceof TextChannel ch) || !isOpinionChannel(ch)) {
            e.reply("Opinię można wystawić tylko na kanale opinii.").setEphemeral(true).queue();
            return;
        }
        var user = e.getUser();
        String quoted = java.util.Arrays.stream(text.split("\\R")).map(l -> "> " + l)
                .collect(java.util.stream.Collectors.joining("\n"));
        var embed = new EmbedBuilder()
                .setColor(color(stars))
                .setAuthor("Opinia od " + user.getEffectiveName(), null, user.getEffectiveAvatarUrl())
                .setThumbnail(user.getEffectiveAvatarUrl())
                .setTitle(starsText(stars))
                .setDescription(quoted)
                .addField("Ocena", "**" + stars + "/5**  ·  " + verdict(stars), true)
                .addField("Klient", user.getAsMention(), true)
                .setFooter("Dziękujemy za opinię  •  GlobalDLC", e.getJDA().getSelfUser().getEffectiveAvatarUrl())
                .setTimestamp(Instant.now())
                .build();
        ch.sendMessageEmbeds(embed).queue(
                ok -> e.reply("✅ Dzięki za opinię!").setEphemeral(true).queue(),
                err -> e.reply("Nie mogę pisać na tym kanale - bot nie ma tam uprawnień.").setEphemeral(true).queue());
    }

    static String starsText(int n) {
        return "⭐".repeat(n) + "☆".repeat(5 - n);
    }

    private static String verdict(int stars) {
        return switch (stars) {
            case 5 -> "Rewelacja 🔥";
            case 4 -> "Bardzo dobry 👍";
            case 3 -> "W porządku 🙂";
            case 2 -> "Słabo 😕";
            default -> "Źle 👎";
        };
    }

    private static int color(int stars) {
        return switch (stars) {
            case 5 -> 0xF1C40F;
            case 4 -> 0x57F287;
            case 3 -> 0xFEE75C;
            case 2 -> 0xE67E22;
            default -> 0xED4245;
        };
    }
}
