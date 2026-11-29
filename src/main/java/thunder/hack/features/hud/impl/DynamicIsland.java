package thunder.hack.features.hud.impl;

import meteordevelopment.orbit.EventHandler;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import thunder.hack.events.impl.EventAttack;
import thunder.hack.events.impl.EventDeath;
import thunder.hack.events.impl.TotemPopEvent;
import thunder.hack.features.hud.HudElement;
import thunder.hack.features.modules.Module;
import thunder.hack.features.modules.client.HudEditor;
import thunder.hack.gui.font.FontRenderer;
import thunder.hack.gui.font.FontRenderers;
import thunder.hack.setting.Setting;
import thunder.hack.utility.CoverArt;
import thunder.hack.utility.Smtc;
import thunder.hack.utility.UiSounds;
import thunder.hack.utility.render.Render2DEngine;
import thunder.hack.utility.render.TextureStorage;
import thunder.hack.utility.spotify.LyricPhrase;
import thunder.hack.utility.spotify.Lyrics;
import thunder.hack.utility.spotify.MusicNow;

import java.awt.Color;
import java.util.ArrayDeque;
import java.util.List;

/**
 * A black pill at the top of the screen that grows to tell you what is happening - a kill, a totem pop, a
 * module switched on or off - and, while you are in a fight, stays open as a live "Walczysz z X" card with the
 * opponent's health. Between events it shrinks back to a small idle pill.
 *
 * <p>Whether a kill or a pop was YOURS is decided by who you hit last: the attack event remembers the target and
 * when, and a death or pop of that same player within {@link #CREDIT_MS} counts as yours. The same window is
 * what "in a fight" means.
 *
 * <p>Size is eased, never snapped: the pill reshapes first and the text fades in once the shape has nearly
 * arrived, so it reads as one surface morphing rather than a box appearing.
 */
public class DynamicIsland extends HudElement {
    public DynamicIsland() {
        super("DynamicIsland", (int) IDLE_W, (int) IDLE_H, 0.46f, 0.008f);
    }

    private final Setting<Boolean> kills = new Setting<>("Kills", true);
    private final Setting<Boolean> pops = new Setting<>("TotemPops", true);
    /** Off: also show pops of players you were not fighting. */
    private final Setting<Boolean> onlyMine = new Setting<>("OnlyMine", true);
    private final Setting<Boolean> modules = new Setting<>("Modules", true);
    /** The live card while you are fighting someone: their name and health. */
    private final Setting<Boolean> fight = new Setting<>("Fight", true);
    /** The small pill while nothing is happening. Off: the island only appears when it has something to say. */
    private final Setting<Boolean> idle = new Setting<>("IdlePill", true);
    private final Setting<Float> duration = new Setting<>("Duration", 2.8f, 1f, 8f);
    private final Setting<Boolean> sound = new Setting<>("Sound", true);
    /** The words of whatever is playing, while there is no news to show: one line, sung word highlighted. */
    private final Setting<Boolean> music = new Setting<>("Music", true);
    /** The album art of the song, when one is available - the media session's own cover first. */
    private final Setting<Boolean> artwork = new Setting<>("Artwork", true);
    /** BK's dock clock, beside the pill. */
    private final Setting<Boolean> clock = new Setting<>("Clock", true);
    // BK's liquidBubble: the bump on the right edge with the client's logo in it, sliding out with the news.
    private final Setting<Boolean> bubble = new Setting<>("Bubble", true);
    /** BK's connection chip: latency bars, hidden in singleplayer like theirs. */
    private final Setting<Boolean> connection = new Setting<>("Connection", true);
    /** BK's NotificationStatus: the newest live notification, with its ring running out. */
    private final Setting<Boolean> alerts = new Setting<>("Alerts", true);
    /** BK's ConfigStatus: "Config &lt;name&gt; Loaded" for three seconds after a config is loaded. */
    private final Setting<Boolean> config = new Setting<>("Config", true);
    /**
     * BK's dock order: the statuses top to bottom, comma separated - the first one with something to say is the
     * one the island shows. Drag a row in the open panel to change it.
     */
    private final Setting<String> order = new Setting<>("Order", "config,alerts,pvp,fight,music,kills,pops,modules");
    /** BK's PVPStatus: the combat tag running down, with its ring. */
    private final Setting<Boolean> pvp = new Setting<>("PVP", true);
    /** How long our own combat tag lasts after the last hit dealt or taken - BK takes this from the server. */
    private final Setting<Float> combatTag = new Setting<>("CombatTag", 15f, 5f, 30f);

    // BK's dock measures 48 x 15 design units (DynamicDock.IslandSize); the island idles at exactly that size.
    private static final float IDLE_W = 48f, IDLE_H = 15f;
    private static final float OPEN_H = 32f;
    private static final long CREDIT_MS = 5000L;
    /** Module toggles are quick glances, shorter than the fight news. */
    private static final float TOGGLE_SECONDS = 1.4f;
    /** BK's compact music card is 15 tall, the same as the idle dock. */
    private static final float MUSIC_H = 15f;
    /** How many of a song's words fit in the pill - the same short phrases the world lyrics use. */
    private static final int MUSIC_WORDS = 3;
    /** Shown a second early, so the word is already readable when it is actually sung. */
    private static final long MUSIC_LEAD_MS = 1000L;

    private enum Kind {KILL, POP, ON, OFF, FIGHT, PVP, MUSIC, NOTIFICATION, CONFIG}

    /** @param who the player whose head is shown, or null for module notes */
    /** @param active index of the word being sung, for {@link Kind#MUSIC}; -1 for the news cards */
    private record Message(Kind kind, String title, String subtitle, Color accent, java.util.UUID who, int active) {
        Message(Kind kind, String title, String subtitle, Color accent, java.util.UUID who) {
            this(kind, title, subtitle, accent, who, -1);
        }
    }

    /**
     * BK's ConfigStatus: three seconds of "Config <name> Loaded" with the ring running out, raised by the config
     * manager itself when a local config is loaded.
     */
    private static final long CONFIG_MS = 3000L;
    private static String configName = "";
    private static long configAt;

    public static void showConfig(String name) {
        configName = name == null || name.isBlank() ? "Config" : name;
        configAt = System.currentTimeMillis();
    }

    /** The config manager's entry point: the island announces a freshly loaded config for its three seconds. */
    public static void configLoaded(String name) {
        showConfig(name);
    }

    private final ArrayDeque<Message> queue = new ArrayDeque<>();
    private Message showing;
    private long shownAt;

    /** Eased size of the pill and opacity of its content. */
    private float w = IDLE_W, h = IDLE_H, content;
    /** When the message now in the pill took it over. */
    private long drawnAt;
    /** Whether the content is fading in (scrolls up from below) or out (scrolls away upward). */
    private boolean contentRising = true;
    private final thunder.hack.utility.render.core.Spring wSpring = new thunder.hack.utility.render.core.Spring(230f, 24f, IDLE_W);
    private final thunder.hack.utility.render.core.Spring hSpring = new thunder.hack.utility.render.core.Spring(260f, 26f, IDLE_H);
    private long lastFrame;
    /** BK's bubble: 0 is tucked into the capsule, 1 is fully out - its own spring, so it trails the pill. */
    private final thunder.hack.utility.render.core.Spring bubbleSpring = new thunder.hack.utility.render.core.Spring(210f, 20f, 0f);
    /** How far the ping bars have slid right to make room for the latency label on hover. */
    private final thunder.hack.utility.render.core.Spring pingSpring = new thunder.hack.utility.render.core.Spring(260f, 22f, 0f);
    private float bubbleT, pingT;
    /** BK's expandable dock: clicking the bump opens a panel listing every status, and what it has to say. */
    private boolean expanded;
    private float expandT;
    private final thunder.hack.utility.render.core.Spring expandSpring = new thunder.hack.utility.render.core.Spring(220f, 22f, 0f);
    /** Where the pill and its bump were last drawn, in GUI pixels - the click targets. */
    private float lastX, lastY, lastW, lastH, bumpX, bumpW;
    /** The open panel's row geometry, and which row is currently being dragged to a new place. */
    private float rowsTop;
    private final float rowsRowH = 14f;
    private int rowsCount, draggingRow = -1;
    /** Our own combat tag: when it runs out, and the span it started with (the ring's denominator). */
    private static long combatUntil, combatSpanMs = 15_000L;
    /** BK's PVPStatus danger red. */
    private static final Color PVP_DANGER = new Color(248, 91, 103);

    /**
     * Starts (or refreshes) the combat tag. BK reads the server's combat timer through ServerUtility; we have no
     * such packet, so the tag is ours: 15 s by default, restarted by every hit dealt or taken against a player.
     */
    private void markCombat() {
        long span = Math.round(combatTag.getValue() * 1000f);
        combatSpanMs = span;
        combatUntil = Math.max(combatUntil, System.currentTimeMillis() + span);
    }
    /** What the content is currently showing, kept while it fades out so the text does not vanish mid-fade. */
    private Message drawn;
    /** The song's words, cut into short phrases, and where the highlight cloud is on its way to. */
    private List<LyricPhrase.Phrase> phrases = List.of();
    private String phraseKey = "";
    private float cloudX = -1f;
    private float dtMs = 16f;
    /** Album art of the song in the pill, looked up once per track (null while nothing has answered yet). */
    private net.minecraft.util.Identifier cover;
    /** The line the music card is showing, and when it changed - BK rises each word in from below. */
    private String musicText = "";
    private long musicTextAt;
    private String coverKey = "";

    /** Who you hit last, and when - the basis for "yours" and for "in a fight". */
    private PlayerEntity lastHit;
    private long lastHitAt;

    /* ------------------------------------------------------------------ */
    /* Events                                                              */
    /* ------------------------------------------------------------------ */

    @EventHandler
    public void onAttack(EventAttack e) {
        Entity target = e.getEntity();
        // only a living, real player starts a fight - lobby NPCs and holograms are PlayerEntities too
        if (target instanceof PlayerEntity p && p != mc.player && p.getHealth() > 0 && realPlayer(p)) {
            lastHit = p;
            lastHitAt = System.currentTimeMillis();
            markCombat();
        }
    }

    private boolean mine(PlayerEntity p) {
        return lastHit != null && p.getId() == lastHit.getId() && System.currentTimeMillis() - lastHitAt <= CREDIT_MS;
    }

    /**
     * A real player, not a server NPC: a valid Minecraft name and an entry in the tab list. NPCs (lobby
     * characters, shop keepers, hologram rigs) are PlayerEntities with odd generated names, usually not in
     * the tab list, and often sitting at 0 health - which is what produced "Zabiłeś <garbage>".
     */
    private static boolean realPlayer(PlayerEntity p) {
        String name = p.getName().getString();
        if (!name.matches("[A-Za-z0-9_]{3,16}")) return false;
        var handler = mc.getNetworkHandler();
        return handler == null || handler.getPlayerListEntry(p.getUuid()) != null;
    }

    /** Deaths already reported - EventDeath fires every tick for as long as the body is on the ground. */
    private final java.util.Set<Integer> reportedDeaths = new java.util.HashSet<>();

    @EventHandler
    public void onDeath(EventDeath e) {
        PlayerEntity p = e.getPlayer();
        if (p == null || p == mc.player || !reportedDeaths.add(p.getId())) return;
        boolean yours = mine(p) && realPlayer(p);
        if (yours) lastHit = null; // the fight is over
        if (!kills.getValue() || !yours) return;
        push(new Message(Kind.KILL, "Zabiłeś " + p.getName().getString(), "Eliminacja", new Color(255, 92, 92), p.getUuid()));
    }

    @EventHandler
    public void onPop(TotemPopEvent e) {
        PlayerEntity p = e.getEntity();
        if (!pops.getValue() || p == null || p == mc.player || !realPlayer(p)) return;
        boolean yours = mine(p);
        if (onlyMine.getValue() && !yours) return;
        String name = p.getName().getString();
        String count = e.getPops() > 1 ? "  #" + e.getPops() : "";
        push(new Message(Kind.POP, yours ? "Popnąłeś totem " + name : name + " popnął totem",
                "Totem of Undying" + count, new Color(255, 205, 80), p.getUuid()));
    }

    /** Called by {@link Module} when a module is switched on or off by hand. */
    /** True when a module toggle would show a card and play the chime, so nothing else needs to sound for it.
     * Module checks this before playing SoundFX's enable/disable sound: with ClientSound's "DynamicIsland"
     * switch on, a toggle is announced by the island alone - not by the island and the client sound at once.
     */
    public boolean willChimeOnToggle() {
        var cs = thunder.hack.core.manager.client.ModuleManager.clientSound;
        return isEnabled() && modules.getValue() && sound.getValue()
                && cs != null && cs.isEnabled() && cs.island.getValue();
    }

    public void onToggle(Module module, boolean on) {
        if (!isEnabled() || !modules.getValue() || module == this) return;
        // a quick flick off-and-on replaces the pending note for that module instead of queueing both
        queue.removeIf(m -> (m.kind() == Kind.ON || m.kind() == Kind.OFF) && m.title().equals(module.getName()));
        push(new Message(on ? Kind.ON : Kind.OFF, module.getName(), on ? "Włączono" : "Wyłączono",
                on ? new Color(90, 220, 120) : new Color(255, 95, 95), null));
    }

    private void push(Message m) {
        // No queue: the newest news replaces whatever is showing, at once. Queued messages each waited their
        // full time, so a few quick toggles made the island lag seconds behind what was actually happening.
        queue.clear();
        queue.addLast(m);
    }

    /** BK's ConfigStatus card, alive for three seconds after a config is loaded. */
    private Message configCard() {
        if (!config.getValue() || configAt == 0L || System.currentTimeMillis() - configAt > CONFIG_MS) return null;
        return new Message(Kind.CONFIG, configName, "Loaded", HudEditor.getColor(0), null);
    }

    /** The newest notification that still has life left, or null - BK's NotificationStatus. */
    private static thunder.hack.gui.notification.Notification latestNotification() {
        var list = thunder.hack.core.Managers.NOTIFICATION.list();
        if (list.isEmpty()) return null;
        var last = list.getLast();
        return last.getRemaining() <= 0.001f ? null : last;
    }

    private Message notificationCard() {
        if (!alerts.getValue()) return null;
        var note = latestNotification();
        if (note == null) return null;
        return new Message(Kind.NOTIFICATION, note.getText(), "", note.getType().getAccent(), null);
    }

    /** How much of the status's life is left, for the ring - 1 is fresh, 0 is gone. */
    private float statusProgress() {
        if (drawn == null) return 0f;
        if (drawn.kind() == Kind.CONFIG)
            return Math.clamp(1f - (System.currentTimeMillis() - configAt) / (float) CONFIG_MS, 0f, 1f);
        if (drawn.kind() == Kind.PVP)
            return Math.clamp((combatUntil - System.currentTimeMillis()) / (float) Math.max(1L, combatSpanMs), 0f, 1f);
        var note = latestNotification();
        return note == null ? 0f : note.getRemaining();
    }

    /** BK's PVPStatus card, while our own combat tag is running. */
    private Message pvpCard() {
        if (!pvp.getValue() || mc.player == null || !mc.player.isAlive()) return null;
        long left = combatUntil - System.currentTimeMillis();
        if (left <= 0) return null;
        int seconds = Math.max(1, (int) Math.ceil(left / 1000.0));
        return new Message(Kind.PVP, "PVP Mode", seconds + "s", PVP_DANGER, null);
    }

    /** The live fight card, or null when you are not fighting anyone. */
    private Message fightCard() {
        if (!fight.getValue() || lastHit == null) return null;
        if (System.currentTimeMillis() - lastHitAt > CREDIT_MS || !lastHit.isAlive() || lastHit.isRemoved()) return null;
        float hp = lastHit.getHealth() + lastHit.getAbsorptionAmount();
        float frac = Math.clamp(hp / Math.max(1f, lastHit.getMaxHealth()), 0f, 1f);
        Color c = frac > 0.5f
                ? Render2DEngine.interpolateColorC(new Color(255, 205, 80), new Color(90, 220, 120), (frac - 0.5f) * 2f)
                : Render2DEngine.interpolateColorC(new Color(255, 92, 92), new Color(255, 205, 80), frac * 2f);
        return new Message(Kind.FIGHT, "Walczysz z " + lastHit.getName().getString(),
                String.format("%.1f HP", hp), c, lastHit.getUuid());
    }

    /**
     * The words of the song, as the island's idle content.
     *
     * <p>Short phrases, not lines, and a second early: what is on screen is always the words about to be sung.
     * The phrase split is the one {@link LyricPhrase} does for the world lyrics, so the two agree word for word.
     */
    private Message musicCard() {
        if (!music.getValue()) return null;

        MusicNow.Track track = MusicNow.read();
        if (track == null) return null;

        // The cover is looked up once per track, and retried while the lookup is still in flight: the media
        // session's own thumbnail is exact, the catalogue's search is only the fallback.
        if (artwork.getValue() && (!track.key().equals(coverKey) || cover == null)) {
            if (!track.key().equals(coverKey)) {
                coverKey = track.key();
                cover = Smtc.cover();
            }
            if (cover == null) cover = CoverArt.of(track.artist(), track.title());
        }
        if (!artwork.getValue()) cover = null;

        Lyrics.Track lyrics = Lyrics.get(track.title(), track.artist(), track.duration());
        // BK's MusicStatus always names what is playing; only the words are ours, so an instrumental or a
        // track the lyrics service has never seen still gets its card instead of vanishing from the island.
        if (lyrics == null || lyrics.lines().isEmpty())
            return new Message(Kind.MUSIC, track.title(), track.artist(), HudEditor.getColor(0), null);

        String key = track.key() + "#" + MUSIC_WORDS;
        if (!key.equals(phraseKey)) {
            phraseKey = key;
            phrases = LyricPhrase.split(lyrics, MUSIC_WORDS, 3000L);
            cloudX = -1f;
        }
        if (phrases.isEmpty()) return null;

        long at = track.position() + MUSIC_LEAD_MS;
        int index = LyricPhrase.indexAt(phrases, at);
        if (index < 0) return null;

        LyricPhrase.Phrase phrase = phrases.get(index);
        if (phrase.words().isEmpty()) return null;
        // between two lines the island shows the news (or nothing) instead of the words of a line already sung
        if (at > phrase.end() + 120L) return null;

        int active = Math.max(0, LyricPhrase.wordAt(phrase, at));
        return new Message(Kind.MUSIC, phrase.text(), track.artist(), HudEditor.getColor(0), null, active);
    }

    /**
     * The song as the island shows it: the artwork on the left, the words in the middle with a soft cloud that
     * slides onto the word being sung, the three-dot handle and the round chip on the right.
     *
     * <p>The cloud is the whole point: a highlight that jumps word by word reads as a strikethrough, so it is
     * eased towards the sung word over a few frames - it is the pill that moves, the text stays put.
     */
    /**
     * BK's compact MusicStatus, measure for measure: a 7 px artwork 4 px from the edge, the line at 15 px in the
     * card's own font, and the words rising in one after another - 25 ms apart, 300 ms each, from 6 px below.
     */
    private void drawMusic(DrawContext context, float x, float y, float pw, float ph) {
        float fade = smooth(content);
        int a = Math.round(255 * fade);
        if (a <= 4) return;

        // the line changes with the song, so its words start from the bottom again on every new one
        if (!drawn.title().equals(musicText)) {
            musicText = drawn.title();
            musicTextAt = System.currentTimeMillis();
        }

        float art = 7f;
        float ax = Render2DEngine.snap(x + 4f);
        float ay = Render2DEngine.snap(y + (ph - art) / 2f);
        if (cover != null) {
            Render2DEngine.renderTexture(context, cover, ax, ay, art, art, 0, 0, art, art, art, art,
                    new Color(255, 255, 255, a));
        } else {
            Render2DEngine.drawRoundSmooth(context, ax, ay, art, art, 1f, placeholder());
        }

        float textLeft = Render2DEngine.snap(x + 15f);
        float textWidth = Math.max(0f, pw - 34f);
        String line = trim(FontRenderers.sf_medium_mini, musicText, textWidth);
        String[] words = line.split("\\s+");
        float elapsed = (System.currentTimeMillis() - musicTextAt) / 1000f;

        float wx = textLeft;
        for (int i = 0; i < words.length; i++) {
            if (words[i].isEmpty()) continue;
            // each word starts 25 ms after the one before (capped at ten), rising 6 px and fading in over 300 ms
            float progress = Math.clamp((elapsed - Math.min(i, 10) * 0.025f) / 0.30f, 0f, 1f);
            float eased = 1f - (float) Math.pow(1f - progress, 3);
            FontRenderers.sf_medium_mini.drawString(context, words[i], Render2DEngine.snap(wx),
                    Render2DEngine.snap(y + 4.5f + (1f - eased) * 6f),
                    new Color(255, 255, 255, Math.round(a * eased)).getRGB());
            wx += FontRenderers.sf_medium_mini.getStringWidth(words[i] + " ");
            if (wx > textLeft + textWidth) break;
        }
    }


    /**
     * BK's NotificationStatus and ConfigStatus on one line: the progress ring, a 1 px divider, then the text - the
     * config one in three parts with the config's name in the accent colour, the notification one plain.
     */
    private void drawStatusLine(DrawContext context, float x, float y, float ph) {
        float fade = smooth(content);
        int a = Math.round(255 * fade);
        if (a <= 4) return;

        Color accent = drawn.accent();
        float cy = Render2DEngine.snap(y + ph / 2f);
        float r = 2.6f;
        float ringX = x + 8f + r + 1.2f;
        drawRing(context, ringX, cy, r, statusProgress(), accent, fade);

        float cursor = x + 8f + (r + 1.2f) * 2f + 5f;
        Render2DEngine.drawRoundSmooth(context, cursor, cy - 2.5f, 1f, 5f, 0.5f,
                new Color(255, 255, 255, Math.round(64 * fade)));
        cursor += 1f + 5f;

        var font = FontRenderers.sf_medium_mini;
        float ty = cy - font.getFontHeight("A") / 2f;
        if (drawn.kind() == Kind.CONFIG) {
            String head = "Config ";
            font.drawString(context, head, cursor, ty, new Color(255, 255, 255, a).getRGB());
            float w1 = font.getStringWidth(head);
            font.drawString(context, drawn.title(), cursor + w1, ty, Render2DEngine.injectAlpha(accent, a).getRGB());
            font.drawString(context, " Loaded", cursor + w1 + font.getStringWidth(drawn.title()), ty,
                    new Color(255, 255, 255, a).getRGB());
        } else {
            font.drawString(context, drawn.title(), cursor, ty, new Color(255, 255, 255, a).getRGB());
        }
    }


    private record Row(String label, String value, boolean lit) {
    }

    /** BK's dock order as keys, in the order the user dragged them into. */
    private java.util.List<String> orderKeys() {
        java.util.List<String> keys = new java.util.ArrayList<>();
        for (String key : order.getValue().split(",")) {
            String trimmed = key.trim().toLowerCase(java.util.Locale.ROOT);
            if (!trimmed.isEmpty()) keys.add(trimmed);
        }
        return keys;
    }

    /** The card a status key stands for, or null when that status has nothing to say right now. */
    private Message cardFor(String key) {
        return switch (key) {
            case "config" -> configCard();
            case "alerts" -> notificationCard();
            case "pvp" -> pvpCard();
            case "fight" -> fightCard();
            case "music" -> musicCard();
            default -> null; // kills, pops and modules are event cards: they arrive through `showing`
        };
    }

    /** Every status the island can show, in the order it picks them, with what each one has right now. */
    private java.util.List<Row> statusRows() {
        java.util.List<Row> rows = new java.util.ArrayList<>();
        for (String key : orderKeys()) {
            Row row = rowFor(key);
            if (row != null) rows.add(row);
        }
        return rows;
    }

    private Row rowFor(String key) {
        long now = System.currentTimeMillis();
        return switch (key) {
            case "config" -> {
                long left = configAt == 0L ? 0 : CONFIG_MS - (now - configAt);
                yield new Row("Config", left > 0 ? configName : "-", left > 0);
            }
            case "alerts" -> {
                int notes = thunder.hack.core.Managers.NOTIFICATION.list().size();
                yield new Row("Alerts", notes == 0 ? "-" : String.valueOf(notes), notes > 0);
            }
            case "pvp" -> {
                long left = combatUntil - now;
                yield new Row("PVP", left > 0 ? Math.max(1, (int) Math.ceil(left / 1000.0)) + "s" : "-", left > 0);
            }
            case "fight" -> {
                boolean fighting = fight.getValue() && lastHit != null && lastHit.isAlive();
                yield new Row("Fight", fighting ? lastHit.getName().getString() : "-", fighting);
            }
            case "music" -> {
                MusicNow.Track track = music.getValue() ? MusicNow.read() : null;
                yield new Row("Music", track == null ? "-" : track.title(), track != null);
            }
            case "kills" -> new Row("Kills", kills.getValue() ? "On" : "Off", kills.getValue());
            case "pops" -> new Row("Pops", pops.getValue() ? "On" : "Off", pops.getValue());
            case "modules" -> new Row("Modules", modules.getValue() ? "On" : "Off", modules.getValue());
            default -> null;
        };
    }

    /** Moves a status in the dock order, which is what the island reads as its priority. */
    private void moveRow(int from, int to) {
        if (from == to) return;
        java.util.List<String> keys = orderKeys();
        if (from < 0 || from >= keys.size() || to < 0 || to >= keys.size()) return;
        keys.add(to, keys.remove(from));
        order.setValue(String.join(",", keys));
    }

    /** BK's extended dock: the statuses listed out, each with a dot that lights while it has something to say. */
    private void drawExpanded(DrawContext context, float x, float y, float pw, float ph) {
        float fade = expandT * expandT * (3f - 2f * expandT);
        int a = Math.round(255 * fade);
        if (a <= 4) return;

        var rows = statusRows();
        var font = FontRenderers.sf_medium_mini;
        float pad = 8f, rowH = rowsRowH, top = y + 7f;
        rowsTop = top;
        rowsCount = rows.size();
        String onShow = drawn == null ? "" : switch (drawn.kind()) {
            case CONFIG -> "Config";
            case NOTIFICATION -> "Alerts";
            case PVP -> "PVP";
            case FIGHT, KILL -> "Fight";
            case MUSIC -> "Music";
            case POP -> "Pops";
            case ON, OFF -> "Modules";
        };

        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            float ry = Render2DEngine.snap(top + i * rowH);
            if (ry + rowH > y + ph - 4f) break;
            boolean live = row.lit();
            Render2DEngine.drawRoundSmooth(context, x + pad, ry + 4.5f, 4f, 4f, 2f,
                    Render2DEngine.injectAlpha(HudEditor.getColor(0), live ? a : Math.round(a * 0.22f)));
            font.drawString(context, row.label(), Render2DEngine.snap(x + pad + 9f), ry + 3f,
                    new Color(255, 255, 255, Math.round(a * (row.label().equals(onShow) ? 1f : 0.82f))).getRGB());
            String value = trim(font, row.value(), pw - 92f);
            font.drawString(context, value, Render2DEngine.snap(x + pw - pad - font.getStringWidth(value)), ry + 3f,
                    new Color(255, 255, 255, Math.round(a * (live ? 0.72f : 0.4f))).getRGB());
        }
    }

    /**
     * BK's dock opens when its bump is clicked and closes when the open panel is clicked again. In the HUD editor
     * the click belongs to the drag, so it is left alone there - except on a row of the open panel, which is how
     * the statuses are put in a new order.
     */
    @Override
    public void onMouse(@org.jetbrains.annotations.NotNull thunder.hack.events.impl.EventMouse event) {
        boolean press = event.getAction() == org.lwjgl.glfw.GLFW.GLFW_PRESS
                && event.getButton() == org.lwjgl.glfw.GLFW.GLFW_MOUSE_BUTTON_LEFT;

        if (!press) {
            if (event.getAction() == org.lwjgl.glfw.GLFW.GLFW_RELEASE) draggingRow = -1;
            super.onMouse(event);
            return;
        }

        int row = rowAt(mouseX(), mouseY());
        if (row >= 0) {
            // the press belongs to the list, not to the HUD drag underneath it
            draggingRow = row;
            return;
        }

        super.onMouse(event);
        if (mc.currentScreen instanceof thunder.hack.gui.hud.HudEditorGui) return;

        double mx = mouseX(), my = mouseY();
        boolean onPill = mx >= lastX && mx <= lastX + lastW && my >= lastY && my <= lastY + lastH;
        boolean onBump = bumpW > 0f && mx >= bumpX && mx <= bumpX + bumpW && my >= lastY && my <= lastY + lastH;
        if (!expanded && !onBump) return;
        if (expanded && !onPill && !onBump) return;
        // the panel is the island's own surface: opening it must not be blocked by the click-to-switch of a card
        expanded = !expanded;
    }

    /** The row of the open panel under the cursor, or -1. */
    private int rowAt(double mx, double my) {
        if (!expanded || rowsCount <= 0) return -1;
        if (mx < lastX + 6f || mx > lastX + lastW - 6f) return -1;
        int index = (int) Math.floor((my - rowsTop) / rowsRowH);
        return index >= 0 && index < rowsCount ? index : -1;
    }

    /** The width a card has when it is the one on show - the same numbers the render loop uses. */
    private static float stillWidth(Message m) {
        return switch (m.kind()) {
            case PVP -> {
                float badge = Math.max(20f, FontRenderers.sf_medium_mini.getStringWidth(m.subtitle()) + 9f);
                yield 39f + FontRenderers.sf_medium_mini.getStringWidth(m.title()) + badge;
            }
            case NOTIFICATION, CONFIG -> 35f + FontRenderers.sf_medium_mini.getStringWidth(
                    m.kind() == Kind.CONFIG ? "Config " + m.title() + " Loaded" : m.title());
            case MUSIC -> Math.min(170f, Math.max(100f, 36f + FontRenderers.sf_medium_mini.getStringWidth(m.title())));
            default -> 10f + 16f + 10f + Math.max(FontRenderers.sf_bold.getStringWidth(m.title()),
                    FontRenderers.sf_medium_mini.getStringWidth(m.subtitle())) + 16f;
        };
    }

    private static float stillHeight(Message m) {
        return switch (m.kind()) {
            case PVP -> 18f;
            case NOTIFICATION, CONFIG, MUSIC -> 15f;
            default -> OPEN_H;
        };
    }

    /**
     * A still of the island for the preview screen: every card on show at once, drawn with fixed sizes and fixed
     * samples, without a world, without springs and without touching what the game is currently displaying.
     *
     * @return the height the whole stack took
     */
    public float renderPreview(DrawContext context, float centreX, float top) {
        Message savedDrawn = drawn;
        float savedContent = content, savedBubble = bubbleT;
        boolean savedRising = contentRising;
        long savedConfigAt = configAt, savedCombat = combatUntil;
        String savedConfigName = configName;
        long savedMusicTextAt = musicTextAt;
        String savedMusicText = musicText;

        Message[] stills = {
                new Message(Kind.KILL, "Zabiłeś Steve", "Eliminacja", new Color(255, 92, 92), null),
                new Message(Kind.PVP, "PVP Mode", "12s", PVP_DANGER, null),
                new Message(Kind.NOTIFICATION, "Client loaded", "", new Color(90, 220, 120), null),
                new Message(Kind.CONFIG, "pvp", "Loaded", HudEditor.getColor(0), null),
                new Message(Kind.MUSIC, "Każdego dnia", "Quebonafide", HudEditor.getColor(0), null),
        };

        content = 1f;
        contentRising = true;
        float y = top;
        try {
            for (Message m : stills) {
                drawn = m;
                configAt = m.kind() == Kind.CONFIG ? System.currentTimeMillis() : 0L;
                configName = m.title();
                combatUntil = m.kind() == Kind.PVP ? System.currentTimeMillis() + 12_000L : 0L;
                combatSpanMs = 15_000L;
                // a still shows the finished state, so the words of the music card have already risen in
                musicText = "";
                musicTextAt = System.currentTimeMillis() - 5_000L;
                bubbleT = m.kind() == Kind.KILL ? 1f : 0f;

                float w = Render2DEngine.snap(stillWidth(m)), h = Render2DEngine.snap(stillHeight(m));
                drawPill(context, Render2DEngine.snap(centreX - w / 2f), Render2DEngine.snap(y), w, h);
                FontRenderers.sf_medium_mini.drawString(context, m.kind().name().toLowerCase(java.util.Locale.ROOT),
                        Render2DEngine.snap(centreX - w / 2f), Render2DEngine.snap(y + h + 3f),
                        new Color(255, 255, 255, 120).getRGB());
                y += h + 16f;
            }

            // and the open panel, which is the other half of the island
            Message savedInner = drawn;
            drawn = new Message(Kind.PVP, "PVP Mode", "12s", PVP_DANGER, null);
            expandT = 1f;
            float panelW = 160f, panelH = 14f + statusRows().size() * rowsRowH;
            Render2DEngine.drawHudGlass(context, Render2DEngine.snap(centreX - panelW / 2f), Render2DEngine.snap(y),
                    panelW, panelH, 3f, 1f);
            Render2DEngine.drawRoundSmooth(context, Render2DEngine.snap(centreX - panelW / 2f), Render2DEngine.snap(y),
                    panelW, panelH, 3f, new Color(8, 8, 10, 60));
            drawExpanded(context, Render2DEngine.snap(centreX - panelW / 2f), Render2DEngine.snap(y), panelW, panelH);
            FontRenderers.sf_medium_mini.drawString(context, "panel", Render2DEngine.snap(centreX - panelW / 2f),
                    Render2DEngine.snap(y + panelH + 3f), new Color(255, 255, 255, 120).getRGB());
            expandT = 0f;
            drawn = savedInner;
            y += panelH + 16f;
        } finally {
            drawn = savedDrawn;
            content = savedContent;
            bubbleT = savedBubble;
            contentRising = savedRising;
            configAt = savedConfigAt;
            combatUntil = savedCombat;
            configName = savedConfigName;
            musicText = savedMusicText;
            musicTextAt = savedMusicTextAt;
        }
        return y - top;
    }

    /** A colour for the placeholder chip: derived from the track, so a new song changes it. */
    private Color placeholder() {
        int hash = (drawn == null ? "" : drawn.title()).hashCode();
        return new Color(Color.HSBtoRGB(((hash >>> 8) & 0xFFFF) / 65535f, 0.5f, 0.42f));
    }

    /** Cuts the words to the pill at their own size, so a long title never runs under the chip. */
    private static String trim(FontRenderer font, String text, float maxWidth) {
        if (font.getStringWidth(text) <= maxWidth) return text;
        String ellipsis = "...";
        StringBuilder sb = new StringBuilder();
        for (char c : text.toCharArray()) {
            if (font.getStringWidth(sb + String.valueOf(c) + ellipsis) > maxWidth) break;
            sb.append(c);
        }
        return sb + ellipsis;
    }

    /* ------------------------------------------------------------------ */
    /* Render                                                              */
    /* ------------------------------------------------------------------ */

    @Override
    public void onRender2D(DrawContext context) {
        super.onRender2D(context);

        long now = System.currentTimeMillis();
        float dt = lastFrame == 0L ? 16f : Math.min(100f, now - lastFrame);
        lastFrame = now;
        dtMs = dt;

        // Dragging a row in the open panel: the row under the cursor takes the dragged one's place as it passes.
        if (expanded && draggingRow >= 0) {
            int target = (int) Math.floor((mc.mouse.getScaledY(mc.getWindow()) - rowsTop) / rowsRowH);
            target = Math.clamp(target, 0, Math.max(0, rowsCount - 1));
            moveRow(draggingRow, target);
            draggingRow = target;
            if (org.lwjgl.glfw.GLFW.glfwGetMouseButton(mc.getWindow().getHandle(),
                    org.lwjgl.glfw.GLFW.GLFW_MOUSE_BUTTON_LEFT) != org.lwjgl.glfw.GLFW.GLFW_PRESS)
                draggingRow = -1;
        }

        // a player back on their feet can die again; forget them once they are alive (or gone)
        if (mc.world != null && !reportedDeaths.isEmpty())
            reportedDeaths.removeIf(id -> {
                Entity ent = mc.world.getEntityById(id);
                return ent == null || (ent instanceof PlayerEntity pl && pl.getHealth() > 0);
            });

        // the combat tag restarts on a hit dealt (onAttack) and on a hit taken: a player still swinging at us
        if (mc.player != null && mc.player.getAttacker() instanceof PlayerEntity) markCombat();

        if (showing != null) {
            float seconds = showing.kind() == Kind.ON || showing.kind() == Kind.OFF ? TOGGLE_SECONDS : duration.getValue();
            if (now - shownAt > seconds * 1000f) showing = null;
        }
        // a new message takes over immediately, even mid-display - the pill just morphs to the new size
        if (!queue.isEmpty()) {
            showing = queue.pollFirst();
            shownAt = now;
            if (sound.getValue()) UiSounds.play(UiSounds.Sound.ISLAND);
        }

        // BK's dock shows the first status in its list that has something to say, so the list order is the priority.
        Message current = showing;
        if (current == null) {
            for (String key : orderKeys()) {
                current = cardFor(key);
                if (current != null) break;
            }
        }
        // The same message updating (the fight card's HP) swaps in place. A different one waits until the old
        // text has faded out, so two messages never flash across each other mid-morph.
        // A lyric phrase changes every second or two, and fading each one out would blink the pill; the music
        // card updates in place, only the news cards get the ticker hand-over.
        boolean sameMessage = current != null && drawn != null && current.kind() == drawn.kind()
                && (current.kind() == Kind.MUSIC || current.title().equals(drawn.title()));
        if (current != null && (drawn == null || sameMessage || content < 0.05f)) {
            if (!sameMessage) drawnAt = now;
            drawn = current;
        }
        boolean switching = current != null && drawn != current;

        float targetW = IDLE_W, targetH = IDLE_H;
        if (current != null) {
            if (current.kind() == Kind.PVP) {
                // BK's PVP card is 18 tall: 39 px of icon and gap, the label, then the badge and its ring.
                float badge = Math.max(20f, FontRenderers.sf_medium_mini.getStringWidth(current.subtitle()) + 9f);
                targetW = 39f + FontRenderers.sf_medium_mini.getStringWidth(current.title()) + badge;
                targetH = 18f;
            } else if (current.kind() == Kind.NOTIFICATION || current.kind() == Kind.CONFIG) {
                // BK's status pills are 15 tall: padding 8, the ring, gap 5, a 1 px divider, gap 5, then the text.
                // BK's padding 8 + ring 6 + gap 5 + divider 1 + gap 5 + padding 8; ours draws the ring at radius
                // 2.6 with 1.2 of track, so the same slots come to 35.
                String line = current.kind() == Kind.CONFIG ? "Config " + current.title() + " Loaded" : current.title();
                targetW = 35f + FontRenderers.sf_medium_mini.getStringWidth(line);
                targetH = 15f;
            } else if (current.kind() == Kind.MUSIC) {
                // BK's compact width: max(100, 36 + the line), never wider than 170 or the screen allows
                float text = FontRenderers.sf_medium_mini.getStringWidth(current.title());
                targetW = Math.min(Math.min(mc.getWindow().getScaledWidth() - 24f, 170f), Math.max(100f, 36f + text));
                targetH = MUSIC_H;
            } else {
                float textW = Math.max(FontRenderers.sf_bold.getStringWidth(current.title()),
                        FontRenderers.sf_medium_mini.getStringWidth(current.subtitle()));
                targetW = 10f + 16f + 10f + textW + 16f;
                targetH = OPEN_H;
            }
        }

        // Springs, not eases: the pill stretches to its new size with a little overshoot and settles back - the
        // liquid feel of the real Dynamic Island - and the content follows once the shape has nearly arrived.
        w = wSpring.update(targetW, dt);
        h = hSpring.update(targetH, dt);
        float arrived = current == null ? 0f : Math.clamp(1f - Math.abs(targetW - w) / Math.max(8f, Math.abs(targetW - IDLE_W)), 0f, 1f);
        // BK's extended dock replaces the card with the list of statuses, so the card fades out as it opens
        if (expanded) {
            targetW = Math.max(IDLE_W, 160f);
            targetH = Math.max(IDLE_H, 14f + statusRows().size() * 14f);
        }

        float contentTarget = current != null && !expanded && !switching && arrived > 0.75f && Math.abs(targetH - h) < 5f ? 1f : 0f;
        // out quicker than in, so a new message is not kept waiting behind the old one
        contentRising = contentTarget > content;
        content += (contentTarget - content) * Math.min(1f, dt / (contentRising ? 110f : 55f));

        // BK slides the bubble out with any status that has something to say, but never for the idle dock - and
        // not over the music chip or the status text, which already run to the pill's right edge.
        // BK shows the bump for every status but the idle dock; the music and status cards keep their right
        // padding clear of it, so it can stay exactly as theirs is.
        bubbleT = bubbleSpring.update(bubble.getValue() && !expanded && drawn != null && content > 0.6f ? 1f : 0f, dt);
        // the panel opens on its own spring, so the pill grows into it instead of snapping open
        expandT = expandSpring.update(expanded ? 1f : 0f, dt);

        boolean visible = current != null || content > 0.02f || idle.getValue() || Math.abs(w - IDLE_W) > 1f;
        // Everything lands on the physical pixel grid: the pill eases through fractional widths, and text or a
        // skin drawn half a pixel off is resampled into a blur that shimmers while the pill moves.
        float cx = getPosX() + IDLE_W / 2f;
        float pw = Render2DEngine.snap(w), ph = Render2DEngine.snap(h);
        float x = Render2DEngine.snap(cx - pw / 2f), y = Render2DEngine.snap(getPosY());
        setBounds(getPosX(), getPosY(), IDLE_W, IDLE_H);
        lastX = x;
        lastY = y;
        lastW = pw;
        lastH = ph;
        if (!visible) return;

        // A new message lands with a little springy pop: the pill swells and settles in a few quick, damped
        // wobbles instead of just changing size.
        var matrices = context.getMatrices();
        matrices.pushMatrix();
        float since = showing != null ? now - shownAt : Float.MAX_VALUE;
        if (since < 900f) {
            float pop = 1f + 0.07f * (float) (Math.exp(-since / 170.0) * Math.sin(since / 42.0));
            matrices.translate(x + pw / 2f, y + ph / 2f);
            matrices.scale(pop, pop);
            matrices.translate(-(x + pw / 2f), -(y + ph / 2f));
        }
        try {
            drawPill(context, x, y, pw, ph);
        } finally {
            matrices.popMatrix();
        }
    }

    private void drawPill(DrawContext context, float x, float y, float pw, float ph) {
        // BK's dock is a rounded rect at radius 3, not a full capsule - until the bump comes out, when the
        // capsule grows by the bump's travel and its right end rounds over into the bump itself.
        float bump = Math.clamp(bubbleT, 0f, 1f);
        float grow = 19f * bump;
        float r = 3f + 4.5f * bump;
        // One pane, not a pane plus a circle: drawn as two shapes the circle slid 4 px clear of the capsule and
        // read as a second rectangle hanging beside the island.
        drawShadow(context, x, y, pw + grow, ph, r);
        // no bump on screen means no bump to click: a stale rect would open the panel from an empty patch
        bumpW = 0f;
        // The island is the client's liquid glass, not a flat black plate: the backdrop blurs through it and
        // the GUI colour tints it, exactly like every other pane of HUD glass.
        Render2DEngine.drawHudGlass(context, x, y, pw + grow, ph, r, 1f);
        Render2DEngine.drawRoundSmooth(context, x, y, pw + grow, ph, r, new Color(8, 8, 10, 60));
        if (bump > 0.001f) {
            float d = Math.min(15f, ph);
            float cx = x + pw + grow - d / 2f;
            bumpX = cx - d / 2f;
            bumpW = d;
            // the logo goes over the pill's surface, never under it
            drawBumpLogo(context, cx, y, ph, bump);
        }
        drawDockSides(context, x, y, pw, ph);

        if (expandT > 0.01f) {
            drawExpanded(context, x, y, pw, ph);
            return;
        }
        if (drawn == null || content <= 0.02f) return;
        if (drawn.kind() == Kind.PVP) {
            drawPvpCard(context, x, y, pw, ph);
            return;
        }
        if (drawn.kind() == Kind.NOTIFICATION || drawn.kind() == Kind.CONFIG) {
            drawStatusLine(context, x, y, ph);
            return;
        }
        if (drawn.kind() == Kind.MUSIC) {
            drawMusic(context, x, y, pw, ph);
            return;
        }
        // The text scrolls like a ticker: a new message rises in from below, an old one rises out the top. The
        // subtitle trails the title by a beat, so the two lines arrive one after the other, not as one block.
        float title = smooth(content);
        float sub = smooth(Math.clamp((content - 0.3f) / 0.7f, 0f, 1f));
        float dir = contentRising ? 1f : -1f;
        int a = Math.round(255 * title);

        // the icon pops: grows in past full size and settles
        float iconPop = 0.6f + 0.4f * easeOutBack(Math.clamp(content * 1.15f, 0f, 1f));
        var m = context.getMatrices();
        float icx = Render2DEngine.snap(x + 10f + 8f), icy = Render2DEngine.snap(y + ph / 2f);
        m.pushMatrix();
        m.translate(icx, icy);
        m.scale(iconPop, iconPop);
        m.translate(-icx, -icy);
        drawIcon(context, drawn, icx, icy, a);
        m.popMatrix();

        float tx = Render2DEngine.snap(x + 10f + 16f + 8f);
        FontRenderers.sf_bold.drawString(context, drawn.title(), tx, Render2DEngine.snap(y + 8f + (1f - title) * 6f * dir),
                new Color(255, 255, 255, a).getRGB());
        int sa = Math.round(255 * sub * 0.9f);
        if (sa > 4)
            FontRenderers.sf_medium_mini.drawString(context, drawn.subtitle(), tx, Render2DEngine.snap(y + 20f + (1f - sub) * 6f * dir),
                    Render2DEngine.injectAlpha(drawn.accent(), sa).getRGB());
    }

    private static float smooth(float t) {
        return t * t * (3f - 2f * t);
    }

    /** BK's ping thresholds: a bar lights up while the latency is under it. */
    private static final int[] PING_BARS = {450, 300, 150, 75};

    /**
     * BK's dock, around the capsule: the clock on the left and the connection bars on the right. Their dock keeps
     * these outside the pill so the pill itself stays about the event; ours does the same now.
     */
    private void drawDockSides(DrawContext context, float x, float y, float pw, float ph) {
        if (mc.player == null) return;
        float cy = Render2DEngine.snap(y + ph / 2f);

        if (clock.getValue()) {
            String time = java.time.LocalTime.now()
                    .format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"));
            float tw = FontRenderers.sf_medium_mini.getStringWidth(time);
            FontRenderers.sf_medium_mini.drawString(context, time, Render2DEngine.snap(x - tw - 4f),
                    Render2DEngine.snap(y + 5f), new Color(255, 255, 255, 190).getRGB());
        }

        if (!connection.getValue() || mc.isInSingleplayer()) return;
        var handler = mc.getNetworkHandler();
        if (handler == null) return;
        var entry = handler.getPlayerListEntry(mc.player.getUuid());
        if (entry == null) return;
        int ping = entry.getLatency();

        // The bars ride on the bubble: as it slides out they go with it, exactly like BK's bubbleOffset.
        float connectionX = x + pw + 19f * Math.clamp(bubbleT, 0f, 1f);
        float baseX = connectionX + 4f;
        // BK's showPing: hovering the latency reveals "NN ms", and the bars step right to make room for it.
        pingT = pingSpring.update(Render2DEngine.isHovered(mouseX(), mouseY(), baseX, y + 5f, 12.8f, 7f) ? 1f : 0f, dtMs);
        float reveal = Math.clamp(pingT, 0f, 1f);
        if (reveal > 0.01f) {
            FontRenderers.sf_medium_mini.drawString(context, ping + " ms",
                    Render2DEngine.snap(baseX + 4f * reveal), Render2DEngine.snap(y + 5f),
                    new Color(255, 255, 255, Math.round(200 * reveal)).getRGB());
        }
        // BK's bars: 2 px wide, stepping up to the right every 2.7 px, sitting on the dock's baseline.
        for (int i = 0; i < PING_BARS.length; i++) {
            float barH = 3f + i;
            boolean lit = ping < PING_BARS[i];
            int alpha = Math.round((lit ? 200 : 48) * (1f - reveal));
            if (alpha <= 0) continue;
            Render2DEngine.drawRound(context, Render2DEngine.snap(baseX + 5f + i * 2.7f + 4f * reveal),
                    Render2DEngine.snap(y + 8f - i), 2f, barH, 0.1f, new Color(255, 255, 255, alpha));
        }
    }

    /**
     * BK's liquid bubble: a 15 px rounded bump on the capsule's right edge, pushed 19 px out as it opens, with the
     * client's logo fading in over the last 30% of the travel. Drawn before the pill so the capsule covers where
     * the two meet - one surface, not two touching discs.
     */
    /**
     * The client's logo in the bump, drawn over the finished cylinder - the bump is the capsule's rounded end, so
     * the logo sits centred in that end and fades in over the last 30% of the travel.
     */
    private void drawBumpLogo(DrawContext context, float cx, float y, float ph, float bump) {
        float logo = Math.clamp((bump - 0.7f) / 0.3f, 0f, 1f);
        if (logo <= 0.01f) return;

        float size = 11f;
        Render2DEngine.renderTexture(context, thunder.hack.utility.render.TextureStorage.miniLogo,
                Render2DEngine.snap(cx - size / 2f), Render2DEngine.snap(y + ph / 2f - size / 2f), size, size,
                0, 0, 128, 128, 128, 128, new Color(255, 255, 255, Math.round(255 * logo)));
    }

    /**
     * BK's PVPStatus: the crossing swords, "PVP Mode", the seconds in a rounded badge and the ring running down at
     * the card's right edge.
     */
    private void drawPvpCard(DrawContext context, float x, float y, float pw, float ph) {
        float fade = smooth(content);
        int a = Math.round(255 * fade);
        if (a <= 4) return;

        Color danger = drawn.accent();
        float cy = Render2DEngine.snap(y + ph / 2f);

        // the category icon: BK's 8 px combat sprite, drawn here as two crossing blades
        float cx = Render2DEngine.snap(x + 10f), s = 3.2f;
        int ink = Render2DEngine.injectAlpha(danger, a).getRGB();
        Render2DEngine.drawThickLine(context, cx - s, cy + s, cx + s, cy - s, ink, 1.5f);
        Render2DEngine.drawThickLine(context, cx + s, cy + s, cx - s, cy - s, ink, 1.5f);

        var font = FontRenderers.sf_medium_mini;
        float fontH = font.getFontHeight("A");
        font.drawString(context, drawn.title(), Render2DEngine.snap(x + 19f), Render2DEngine.snap(cy - fontH / 2f),
                new Color(255, 255, 255, a).getRGB());

        String timer = drawn.subtitle();
        float badgeW = Math.max(20f, font.getStringWidth(timer) + 9f);
        float badgeX = Render2DEngine.snap(x + pw - badgeW - 16f);
        float badgeY = Render2DEngine.snap(y + 3f);
        Render2DEngine.drawRoundSmooth(context, badgeX, badgeY, badgeW, 12f, 4f,
                Render2DEngine.injectAlpha(danger, Math.round(30 * fade)));
        font.drawString(context, timer, Render2DEngine.snap(badgeX + (badgeW - font.getStringWidth(timer)) / 2f),
                Render2DEngine.snap(badgeY + (12f - fontH) / 2f), Render2DEngine.injectAlpha(danger, a).getRGB());

        drawRing(context, Render2DEngine.snap(x + pw - 7f), cy, 2.6f, statusProgress(), danger, fade);
    }

    /** BK's RingRenderer.progress: a dim track with the arc drawn over it, dot by dot. */
    private static void drawRing(DrawContext context, float cx, float cy, float r, float progress, Color colour,
                                 float fade) {
        Render2DEngine.drawRoundSmooth(context, cx - r - 1.2f, cy - r - 1.2f, (r + 1.2f) * 2f, (r + 1.2f) * 2f,
                r + 1.2f, Render2DEngine.injectAlpha(colour, Math.round(38 * fade)));
        int segments = 20;
        int lit = Math.round(Math.clamp(progress, 0f, 1f) * segments);
        for (int i = 0; i < lit; i++) {
            double angle = -Math.PI / 2 + (Math.PI * 2) * (i / (double) segments);
            float px = cx + (float) Math.cos(angle) * r;
            float py = cy + (float) Math.sin(angle) * r;
            Render2DEngine.drawRoundSmooth(context, px - 0.65f, py - 0.65f, 1.3f, 1.3f, 0.65f,
                    Render2DEngine.injectAlpha(colour, Math.round(255 * fade)));
        }
    }

    /** The cursor in GUI pixels - what the ping label's hover test and the panel's rows are measured against. */
    private static float mouseX() {
        return (float) mc.mouse.getScaledX(mc.getWindow());
    }

    private static float mouseY() {
        return (float) mc.mouse.getScaledY(mc.getWindow());
    }

    /** A soft drop shadow: many thin feathered rings, so it fades out evenly instead of in visible steps. */
    private static void drawShadow(DrawContext context, float x, float y, float w, float h, float r) {
        int rings = 10;
        float spread = 7f;
        for (int i = rings; i >= 1; i--) {
            float g = spread * i / rings;
            float t = 1f - i / (float) (rings + 1);
            int alpha = Math.round(26f * t * t);
            if (alpha <= 0) continue;
            Render2DEngine.drawRoundSmooth(context, x - g, y - g + 1.5f, w + g * 2f, h + g * 2f, r + g, new Color(0, 0, 0, alpha));
        }
    }

    /* ------------------------------------------------------------------ */
    /* Icons                                                               */
    /* ------------------------------------------------------------------ */

    /** The player's skin from the tab list, or null once they have left (the drawn icon is used instead). */
    private static net.minecraft.util.Identifier skinOf(java.util.UUID uuid) {
        var handler = mc.getNetworkHandler();
        if (handler == null) return null;
        var entry = handler.getPlayerListEntry(uuid);
        return entry == null ? null : entry.getSkinTextures().body().texturePath();
    }

    /**
     * The event's icon, centred on (cx, cy): a round chip in the event's colour with a white glyph drawn from
     * shapes - crossed swords for a fight or a kill, a totem figure for a pop, a switch for a module. Drawn,
     * not item sprites, so it stays sharp at any GUI scale and matches the rest of the pill.
     */
    /** Overshoots a little past 1 before settling - the snap of a switch. */
    private static float easeOutBack(float t) {
        float c1 = 1.70158f, c3 = c1 + 1f, u = t - 1f;
        return 1f + c3 * u * u * u + c1 * u * u;
    }

    private void drawIcon(DrawContext context, Message m, float cx, float cy, int a) {
        float r = 8f;
        Color accent = m.accent();

        // a fight, a kill or a pop shows the other player's face: a thin ring in the event's colour, then the
        // skin's face with its hat layer on top - the same two regions PlayerHead draws
        net.minecraft.util.Identifier skin = m.who() != null ? skinOf(m.who()) : null;
        if (skin != null && a > 150) {
            Render2DEngine.drawRoundSmooth(context, cx - r - 1f, cy - r - 1f, r * 2f + 2f, r * 2f + 2f, 4f,
                    Render2DEngine.injectAlpha(accent, a));
            // an 8x8 face blown up to 16: linear filtering smears it, nearest keeps the pixels crisp
            thunder.hack.utility.render.GuiRender.preferNearest(skin);
            float s = r * 2f;
            Render2DEngine.renderTexture(context, skin, cx - r, cy - r, s, s, 8, 8, 8, 8, 64, 64);
            Render2DEngine.renderTexture(context, skin, cx - r, cy - r, s, s, 40, 8, 8, 8, 64, 64);
            return;
        }


        Render2DEngine.drawRoundSmooth(context, cx - r, cy - r, r * 2f, r * 2f, r, Render2DEngine.injectAlpha(accent, Math.round(a * 0.28f)));
        Color ink = new Color(255, 255, 255, a);
        int inkRgb = ink.getRGB();

        switch (m.kind()) {
            case NOTIFICATION, CONFIG, PVP -> {
                // these cards draw their own indicator, no chip
            }
            case KILL, FIGHT -> {
                // two blades crossing, each with a short guard near its hilt
                float s = 4.6f;
                Render2DEngine.drawThickLine(context, cx - s, cy + s, cx + s, cy - s, inkRgb, 1.6f);
                Render2DEngine.drawThickLine(context, cx + s, cy + s, cx - s, cy - s, inkRgb, 1.6f);
                float g = 1.8f, hx = cx - s * 0.55f, hy = cy + s * 0.55f;
                Render2DEngine.drawThickLine(context, hx - g, hy - g, hx + g, hy + g, inkRgb, 1.4f);
                hx = cx + s * 0.55f;
                Render2DEngine.drawThickLine(context, hx - g, hy + g, hx + g, hy - g, inkRgb, 1.4f);
                if (m.kind() == Kind.KILL) {
                    // a small spark at the crossing marks the finished fight
                    Render2DEngine.drawRoundSmooth(context, cx - 1.6f, cy - 1.6f, 3.2f, 3.2f, 1.6f, accent);
                }
            }
            case POP -> {
                // totem figure: head, body, outstretched wings
                Render2DEngine.drawRoundSmooth(context, cx - 2.2f, cy - 5.6f, 4.4f, 4.4f, 2.2f, ink);
                Render2DEngine.drawRoundSmooth(context, cx - 2.4f, cy - 1.2f, 4.8f, 6.6f, 1.6f, ink);
                Render2DEngine.drawThickLine(context, cx - 2.4f, cy + 0.2f, cx - 5.6f, cy - 2.4f, inkRgb, 1.5f);
                Render2DEngine.drawThickLine(context, cx + 2.4f, cy + 0.2f, cx + 5.6f, cy - 2.4f, inkRgb, 1.5f);
            }
            case ON, OFF -> {
                // A little switch that actually flips: it shows up in its old position, then the knob springs
                // across (overshooting a touch) while the track fades to its new colour and a ring ripples out.
                boolean on = m.kind() == Kind.ON;
                // timed from when this message took the pill, so the flip plays while it is on show
                long t = System.currentTimeMillis() - drawnAt - 120L;
                float flip = easeOutBack(Math.clamp((t - 140f) / 340f, 0f, 1f));
                float state = on ? flip : 1f - flip;          // 0 = off, 1 = on, may overshoot slightly

                if (t > 140 && t < 700) {
                    float u = (t - 140f) / 560f;
                    float rr = r * (0.7f + 1.1f * u);
                    Render2DEngine.drawRoundSmooth(context, cx - rr, cy - rr, rr * 2f, rr * 2f, rr,
                            Render2DEngine.injectAlpha(accent, Math.round(a * 0.35f * (1f - u) * (1f - u))));
                }

                float tw = 10f, th = 5.6f;
                Color offTrack = new Color(255, 255, 255, Math.round(a * 0.35f));
                Color onTrack = Render2DEngine.injectAlpha(accent, a);
                Render2DEngine.drawRoundSmooth(context, cx - tw / 2f, cy - th / 2f, tw, th, th / 2f,
                        Render2DEngine.interpolateColorC(offTrack, onTrack, Math.clamp(state, 0f, 1f)));
                float knob = th - 1.6f;
                float kOff = cx - tw / 2f + 0.8f, kOn = cx + tw / 2f - knob - 0.8f;
                float kx = kOff + (kOn - kOff) * state;
                // the knob stretches a little while it travels, like a drop of liquid
                float stretch = 1f + 0.45f * (float) Math.sin(Math.PI * Math.clamp(flip, 0f, 1f));
                float kw = knob * stretch;
                Render2DEngine.drawRoundSmooth(context, kx - (kw - knob) / 2f, cy - knob / 2f, kw, knob, knob / 2f, ink);
            }
        }
    }
}
