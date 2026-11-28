package pl.globaldlc.bot;

import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.channel.middleman.GuildChannel;
import net.dv8tion.jda.api.entities.emoji.Emoji;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;
import net.dv8tion.jda.api.interactions.components.buttons.Button;

import java.util.ArrayList;
import java.util.List;

/**
 * /clean-kanaly - deletes every channel and category on the server, after a confirmation button (it cannot be
 * undone). Kept: the bot's log channel and its ticket category (their IDs are in bot.properties - without them the
 * tickets and logs stop), and anything Discord refuses to delete (e.g. a Community server's rules channel).
 */
final class Cleanup extends ListenerAdapter {
    private final Config config;

    Cleanup(Config config) {
        this.config = config;
    }

    static void ask(SlashCommandInteractionEvent e) {
        e.replyEmbeds(LicenseCommands.embed(LicenseCommands.BAD, "⚠️ Usunąć WSZYSTKIE kanały?",
                        "To usunie **wszystkie kanały i kategorie** na serwerze, razem z ich wiadomościami. **Tego nie da się cofnąć.**\n\n"
                                + "Zostaną tylko **#logi-bota** i kategoria **Tickety** (bot ich potrzebuje).\n"
                                + "Potem możesz założyć nowe przez **/stworz-kanaly**."))
                .setEphemeral(true)
                .setActionRow(Button.danger("clean:confirm", "Tak, usuń wszystko").withEmoji(Emoji.fromUnicode("🗑️")))
                .queue();
    }

    @Override
    public void onButtonInteraction(ButtonInteractionEvent e) {
        if (!e.getComponentId().equals("clean:confirm") || e.getGuild() == null) return;
        if (!LicenseCommands.isStaff(e.getMember(), config)) {
            e.reply("Tylko administracja.").setEphemeral(true).queue();
            return;
        }
        Guild g = e.getGuild();
        e.deferEdit().queue();
        List<GuildChannel> targets = new ArrayList<>();
        for (GuildChannel ch : g.getChannels()) {
            long id = ch.getIdLong();
            if (id == config.logChannelId() || id == Tickets.categoryId) continue;
            // channels inside the ticket category are live tickets - they stay with it
            if (ch instanceof net.dv8tion.jda.api.entities.channel.attribute.ICategorizableChannel cc
                    && cc.getParentCategoryIdLong() == Tickets.categoryId) continue;
            targets.add(ch);
        }
        int[] done = {0, 0};
        for (GuildChannel ch : targets) {
            try {
                ch.delete().complete();
                done[0]++;
            } catch (Exception ex) {
                done[1]++;
            }
        }
        // the reply lived in a channel that may be gone - tell the admin in DM
        String msg = "🗑️ Usunięto kanałów: " + done[0] + (done[1] > 0 ? " (nie udało się: " + done[1] + " - Discord nie pozwala usunąć np. kanału zasad serwera społeczności)" : "")
                + ".\nZostały #logi-bota i kategoria Tickety. Nowe kanały: **/stworz-kanaly**.";
        e.getUser().openPrivateChannel().flatMap(pc -> pc.sendMessage(msg)).queue(null, err -> { });
    }
}
