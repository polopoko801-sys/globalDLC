package thunder.hack.features.modules.client;

import meteordevelopment.orbit.EventHandler;
import net.minecraft.network.packet.s2c.common.CommonPingS2CPacket;
import net.minecraft.network.packet.s2c.play.GameJoinS2CPacket;
import net.minecraft.network.packet.s2c.play.GameMessageS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerListHeaderS2CPacket;
import net.minecraft.network.packet.s2c.play.ProfilelessChatMessageS2CPacket;
import net.minecraft.text.Text;
import thunder.hack.core.Managers;
import thunder.hack.events.impl.EventTick;
import thunder.hack.events.impl.PacketEvent;
import thunder.hack.features.modules.Module;
import thunder.hack.gui.notification.Notification;
import thunder.hack.setting.Setting;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * BK Client's <b>Anticheat Detect</b>, ported whole: every probe, every constant and the same wording.
 *
 * <p>It guesses which anticheat the server runs, purely passively - nothing is ever sent. The trick is that
 * ping (transaction) ids are numbered differently by each anticheat, so the ids right after joining act as a
 * fingerprint; the server brand and the text of chat and tab add hints. A ping window that matches no known
 * pattern, after a session's worth of pings, is reported as {@code Custom} - which is itself useful, because a
 * private anticheat is worth knowing about.
 *
 * <p>Two settings guard the fuzzy parts ({@code Brand}, {@code TextHints}) and one the reporting ({@code
 * Notify}); {@code Samples} is the length of the ping window the classifier looks at.
 */
public class AnticheatDetect extends Module {
    private static final int MAX_SAMPLES = 16;
    private static final int BRAND_CONFIDENCE = 90;
    private static final int TEXT_CONFIDENCE = 60;
    private static final int CUSTOM_CONFIDENCE = 50;
    private static final int CUSTOM_AFTER_PINGS = 40;

    /** Keyword -> the name it is reported as. Whole words only, so "aac" cannot match inside another word. */
    private static final String[][] KEYWORDS = {
            {"grim", "Grim"}, {"vulcan", "Vulcan"}, {"matrix", "Matrix"}, {"intave", "Intave"},
            {"polar", "Polar"}, {"verus", "Verus"}, {"karhu", "Karhu"}, {"spartan", "Spartan"},
            {"themis", "Themis"}, {"grizzly", "Grizzly"}, {"negativity", "Negativity"},
            {"nocheatplus", "NoCheatPlus"}, {"ncp", "NoCheatPlus"}, {"aac", "AAC"}
    };

    private static final Pattern[] KEYWORD_PATTERNS = new Pattern[KEYWORDS.length];

    static {
        for (int i = 0; i < KEYWORDS.length; i++) KEYWORD_PATTERNS[i] = Pattern.compile("\\b" + KEYWORDS[i][0] + "\\b");
    }

    private final Setting<Integer> samples = new Setting<>("Samples", 8, 5, MAX_SAMPLES);
    private final Setting<Boolean> brand = new Setting<>("Brand", true);
    private final Setting<Boolean> textHints = new Setting<>("TextHints", true);
    private final Setting<Boolean> notify = new Setting<>("Notify", true);

    /** Packets arrive on the network thread, so the ping state is guarded by this; results are reported on tick. */
    private final Object pingLock = new Object();
    /** First ids after joining: the known start ranges only apply to these. */
    private final List<Integer> startIds = new ArrayList<>();
    /** Latest ids: a single irregular id (e.g. a jump) must not block detection for the whole session. */
    private final List<Integer> recentIds = new ArrayList<>();
    private int pingCount;
    private boolean newPings;
    private volatile String pendingHint;
    private boolean brandChecked;
    private int confidence;

    public AnticheatDetect() {
        super("AnticheatDetect", Module.Category.CLIENT);
    }

    @Override
    public void onEnable() {
        reset();
        super.onEnable();
    }

    @EventHandler
    public void onPacket(PacketEvent.Receive event) {
        if (event.getPacket() instanceof GameJoinS2CPacket) {
            reset();
            return;
        }
        if (event.getPacket() instanceof CommonPingS2CPacket ping) {
            int size = windowSize();
            synchronized (pingLock) {
                if (startIds.size() < size) startIds.add(ping.getParameter());
                recentIds.add(ping.getParameter());
                while (recentIds.size() > size) recentIds.remove(0);
                pingCount++;
                newPings = true;
            }
            return;
        }
        if (!textHints.getValue()) return;

        if (event.getPacket() instanceof GameMessageS2CPacket packet) scanText(packet.content());
        else if (event.getPacket() instanceof ProfilelessChatMessageS2CPacket packet) scanText(packet.message());
        else if (event.getPacket() instanceof PlayerListHeaderS2CPacket packet) {
            scanText(packet.header());
            scanText(packet.footer());
        }
    }

    @EventHandler
    public void onTick(EventTick event) {
        if (mc.player == null || mc.getNetworkHandler() == null) return;

        if (brand.getValue() && !brandChecked && mc.getNetworkHandler().getBrand() != null) {
            brandChecked = true;
            String name = findKeyword(mc.getNetworkHandler().getBrand());
            if (name != null) report(name, BRAND_CONFIDENCE);
        }

        String hint = pendingHint;
        if (hint != null) {
            pendingHint = null;
            report(hint, TEXT_CONFIDENCE);
        }

        int[] start;
        int[] recent;
        int count;
        synchronized (pingLock) {
            if (!newPings) return;
            newPings = false;
            start = toArray(startIds);
            recent = toArray(recentIds);
            count = pingCount;
        }
        report(AnticheatPingClassifier.classify(start));
        report(AnticheatPingClassifier.classify(recent));
        // The server keeps pinging, yet no known pattern showed up: a private (custom) anticheat.
        if (count >= CUSTOM_AFTER_PINGS && confidence == 0) report(AnticheatPingClassifier.CUSTOM, CUSTOM_CONFIDENCE);
    }

    private int windowSize() {
        return Math.max(5, samples.getValue());
    }

    private void reset() {
        synchronized (pingLock) {
            startIds.clear();
            recentIds.clear();
            pingCount = 0;
            newPings = false;
        }
        pendingHint = null;
        brandChecked = false;
        confidence = 0;
    }

    private static int[] toArray(List<Integer> ids) {
        return ids.stream().mapToInt(Integer::intValue).toArray();
    }

    private void scanText(Text text) {
        if (text == null) return;
        String name = findKeyword(text.getString());
        if (name != null) pendingHint = name;
    }

    private static String findKeyword(String text) {
        if (text == null) return null;
        String lower = text.toLowerCase(Locale.ROOT);
        for (int i = 0; i < KEYWORD_PATTERNS.length; i++)
            if (KEYWORD_PATTERNS[i].matcher(lower).find()) return KEYWORDS[i][1];
        return null;
    }

    private void report(AnticheatPingClassifier.Detection detection) {
        if (detection != null) report(detection.name(), detection.confidence());
    }

    private void report(String name, int confidence) {
        // The windows are re-checked on every ping, so only a more confident result replaces the shown one.
        if (confidence <= this.confidence) return;
        this.confidence = confidence;

        String result = name + " (" + confidence + "%)";
        sendMessage("Anticheat: " + result);
        if (notify.getValue())
            Managers.NOTIFICATION.publicity("Anticheat Detect", result, 4, Notification.Type.INFO);
    }

    /** The last guess, for the panel: e.g. "Grim (88%)", or null when nothing has been detected yet. */
    public String detected() {
        return confidence == 0 ? null : confidence + "%";
    }
}
