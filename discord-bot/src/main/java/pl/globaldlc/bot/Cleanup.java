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
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * /clean-kanaly - deletes every channel and category on the server, after a confirmation button (it cannot be
 * undone). Kept: the bot's log channel and its ticket category (their IDs are in bot.properties - without them the
 * tickets and logs stop), and anything Discord refuses to delete (e.g. a Community server's rules channel).
 */
final class Cleanup extends ListenerAdapter {
    private final Config config;
    /** One cleanup at a time: a second click while the first is still deleting would only fight it. */
    private final AtomicBoolean running = new AtomicBoolean();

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
        // acknowledge the click before anything else: deleting a server's channels is hundreds of requests and
        // used to run with .complete() on JDA's gateway thread, which froze every other command for its whole
        // duration (that is exactly how an interaction ends up as "Aplikacja nie reaguje")
        e.deferEdit().queue();
        if (!running.compareAndSet(false, true)) {
            e.getHook().sendMessage("Czyszczenie już trwa - podsumowanie dostaniesz w wiadomości prywatnej.").queue(null, err -> { });
            return;
        }

        List<GuildChannel> targets = new ArrayList<>();
        for (GuildChannel ch : g.getChannels()) {
            long id = ch.getIdLong();
            if (id == config.logChannelId() || id == Tickets.categoryId) continue;
            // channels inside the ticket category are live tickets - they stay with it
            if (ch instanceof net.dv8tion.jda.api.entities.channel.attribute.ICategorizableChannel cc
                    && cc.getParentCategoryIdLong() == Tickets.categoryId) continue;
            targets.add(ch);
        }
        if (targets.isEmpty()) {
            report(e, 0, 0);
            return;
        }

        // every deletion is its own queued request: JDA's rate limiter paces them, the gateway thread stays free
        AtomicInteger deleted = new AtomicInteger();
        AtomicInteger failed = new AtomicInteger();
        AtomicInteger left = new AtomicInteger(targets.size());
        for (GuildChannel ch : targets) {
            ch.delete().queue(ok -> {
                deleted.incrementAndGet();
                if (left.decrementAndGet() == 0) report(e, deleted.get(), failed.get());
            }, err -> {
                failed.incrementAndGet();
                if (left.decrementAndGet() == 0) report(e, deleted.get(), failed.get());
            });
        }
    }

    /** The summary goes by DM: the channel the confirmation was clicked in may be one of the deleted ones. */
    private void report(ButtonInteractionEvent e, int deleted, int failed) {
        running.set(false);
        String msg = "🗑️ Usunięto kanałów: " + deleted
                + (failed > 0 ? " (nie udało się: " + failed + " - Discord nie pozwala usunąć np. kanału zasad serwera społeczności)" : "")
                + ".\nZostały #logi-bota i kategoria Tickety. Nowe kanały: **/stworz-kanaly**.";
        e.getUser().openPrivateChannel().flatMap(pc -> pc.sendMessage(msg)).queue(null, err -> { });
    }
}
