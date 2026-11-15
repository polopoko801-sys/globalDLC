package thunder.hack.core;

import net.minecraft.client.MinecraftClient;
import thunder.hack.ThunderHack;

import java.util.Map;

/**
 * Logs where the game is stuck when it freezes: while in a world, the client tick stamps a heartbeat; a daemon
 * thread checks it every second and, once it is more than 6 s old, writes the Render thread's stack (and the
 * other busy client threads) to latest.log - once per freeze. Costs nothing while the game runs normally.
 */
public final class StallWatchdog {
    private StallWatchdog() {
    }

    private static volatile long heartbeat = System.currentTimeMillis();
    private static volatile boolean started, reported;

    /** Called every client tick while in a world. */
    public static void beat() {
        heartbeat = System.currentTimeMillis();
        reported = false;
        if (!started) start();
    }

    private static synchronized void start() {
        if (started) return;
        started = true;
        Thread t = new Thread(() -> {
            while (true) {
                try {
                    Thread.sleep(1000);
                } catch (InterruptedException e) {
                    return;
                }
                MinecraftClient mc = MinecraftClient.getInstance();
                long stalled = System.currentTimeMillis() - heartbeat;
                if (reported || mc.world == null || stalled < 6000) continue;
                reported = true;
                StringBuilder out = new StringBuilder("[Watchdog] client tick stalled for " + stalled + " ms - thread dump:\n");
                for (Map.Entry<Thread, StackTraceElement[]> e : Thread.getAllStackTraces().entrySet()) {
                    Thread th = e.getKey();
                    String name = th.getName();
                    boolean interesting = name.equals("Render thread") || name.startsWith("Gombal") || name.startsWith("Cloudan")
                            || name.contains("BK") || th.getState() == Thread.State.BLOCKED;
                    if (!interesting) continue;
                    out.append("\"").append(name).append("\" ").append(th.getState()).append('\n');
                    for (StackTraceElement el : e.getValue()) out.append("    at ").append(el).append('\n');
                }
                ThunderHack.LOGGER.warn(out.toString());
            }
        }, "Gombal-Watchdog");
        t.setDaemon(true);
        t.start();
    }
}
