package thunder.hack.agent;

import net.minecraft.client.MinecraftClient;
import thunder.hack.ThunderHack;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Wejście dla agenta wstrzykiwanego do działającej gry (patrz {@code injector/src-agent}).
 *
 * <p>Klient idzie dwiema warstwami. Warstwa 1 to mod w {@code mods/}: przy starcie gry aplikuje mixiny (inaczej się
 * nie da - mixin nie dołoży się do klasy, którą gra już wczytała) i nic więcej, wszystkie hooki stoją uśpione.
 * Warstwa 2 to sam klient (config, moduły, HUD, bindy, komendy) - budzi ją dopiero agent przez {@link #inject},
 * w działającej grze, bez restartu.
 *
 * <p>Agent woła tę klasę przez loader gry (Knot), czyli dokładnie tę samą kopię, której używają mixiny.
 */
public final class AgentBootstrap {
    private AgentBootstrap() {
    }

    /**
     * @return {@code active} - klient już działał, {@code activated} - warstwa 2 właśnie wstała,
     * {@code error:<opis>} - nie udało się (gra działa dalej, klient zostaje uśpiony)
     */
    public static String inject() {
        if (ThunderHack.active) return "active";
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc == null) return "error:gra jeszcze się nie uruchomiła";
        CompletableFuture<String> done = new CompletableFuture<>();
        // everything of layer 2 touches the game (config, screens, GL) - only on the game thread
        mc.execute(() -> {
            try {
                ThunderHack.activate();
                done.complete("activated");
            } catch (Throwable t) {
                ThunderHack.LOGGER.error("[GlobalDLC] Layer 2 failed to start", t);
                done.complete("error:" + t.getClass().getSimpleName() + ": " + t.getMessage());
            }
        });
        try {
            return done.get(20, TimeUnit.SECONDS);
        } catch (Exception e) {
            return "error:gra nie odpowiedziała w 20 s (zawieszona albo w trakcie ładowania)";
        }
    }
}
