package pl.globaldlc.bot;

import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.entities.emoji.Emoji;
import net.dv8tion.jda.api.events.interaction.ModalInteractionEvent;
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;
import net.dv8tion.jda.api.interactions.components.buttons.Button;
import net.dv8tion.jda.api.interactions.components.text.TextInput;
import net.dv8tion.jda.api.interactions.components.text.TextInputStyle;
import net.dv8tion.jda.api.interactions.modals.Modal;

import java.util.concurrent.ThreadLocalRandom;

/**
 * Verification: the panel in #weryfikacja・✅ has a "Zweryfikuj się" button; it asks a small sum (enough to stop
 * join bots) and the right answer gives "✅ Zweryfikowany" - the role that sees the rest of the server.
 */
public final class Verification extends ListenerAdapter {

    static void postPanel(TextChannel ch) {
        ch.sendMessageEmbeds(Brand.embed()
                        .setColor(LicenseCommands.OK)
                        .setTitle("✅ Weryfikacja - GlobalDLC")
                        .setDescription("Witaj na serwerze **GlobalDLC**!\n\n"
                                + "Kliknij **Zweryfikuj się** i odpowiedz na proste pytanie - zobaczysz wtedy wszystkie kanały: "
                                + "informacje, pobieranie, tickety i czat.\n\n"
                                + "Weryfikując się, akceptujesz regulamin serwera.")
                        .setFooter("Ochrona przed botami", Brand.logo)
                        .build())
                .setActionRow(Button.success("verify:start", "Zweryfikuj się").withEmoji(Emoji.fromUnicode("✅")))
                .queue();
    }

    @Override
    public void onButtonInteraction(ButtonInteractionEvent e) {
        if (!e.getComponentId().equals("verify:start") || e.getGuild() == null) return;
        Role verified = Roles.find(e.getGuild(), Roles.VERIFIED);
        if (verified != null && e.getMember() != null && e.getMember().getRoles().contains(verified)) {
            e.reply("Jesteś już zweryfikowany ✅").setEphemeral(true).queue();
            return;
        }
        int a = ThreadLocalRandom.current().nextInt(2, 10), b = ThreadLocalRandom.current().nextInt(2, 10);
        TextInput answer = TextInput.create("answer", "Ile to " + a + " + " + b + "?", TextInputStyle.SHORT)
                .setPlaceholder("Wpisz wynik")
                .setRequiredRange(1, 3)
                .build();
        e.replyModal(Modal.create("verify:ans:" + (a + b), "Weryfikacja").addActionRow(answer).build()).queue();
    }

    @Override
    public void onModalInteraction(ModalInteractionEvent e) {
        if (!e.getModalId().startsWith("verify:ans:") || e.getGuild() == null) return;
        String expected = e.getModalId().substring("verify:ans:".length());
        String given = e.getValue("answer") == null ? "" : e.getValue("answer").getAsString().trim();
        if (!given.equals(expected)) {
            e.reply("❌ Zła odpowiedź - kliknij **Zweryfikuj się** i spróbuj jeszcze raz.").setEphemeral(true).queue();
            return;
        }
        // correct answer: finish the job on a worker thread (role creation blocks, and JDA's event thread
        // must not wait on a REST call). The role is created on demand - a fresh server that never ran
        // /stworz-rangi used to dead-end here with "napisz do administracji" right after the right answer.
        Guild guild = e.getGuild();
        var user = e.getUser();
        e.deferReply(true).queue(done -> {
            var hook = e.getHook();
            LicenseCommands.offThread(() -> {
                Role verified;
                try {
                    verified = Roles.find(guild, Roles.VERIFIED);
                    if (verified == null) verified = Roles.ensure(guild, Roles.VERIFIED);
                    guild.addRoleToMember(user, verified).complete();
                } catch (Exception ex) {
                    hook.sendMessage("Nie mogę nadać rangi - bot potrzebuje uprawnienia **Zarządzanie rolami** "
                            + "i własnej roli nad **✅ Zweryfikowany**.").setEphemeral(true).queue();
                    return;
                }
                hook.sendMessage("✅ Zweryfikowano! Masz teraz dostęp do całego serwera.").setEphemeral(true).queue();
                // no join events (members intent off): greet them now instead
                if (!Welcome.onJoin) Welcome.greet(guild, user);
            });
        });
    }
}
