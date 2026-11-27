package thunder.hack.features.modules.render;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.math.Vec3d;
import thunder.hack.features.modules.Module;
import thunder.hack.setting.Setting;
import thunder.hack.utility.spotify.SpotifyCard;
import thunder.hack.utility.render.Render3DEngine;

import java.awt.Color;
import java.awt.Font;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * Live karaoke in the world: the line Spotify is singing right now is pinned to a spot in front of you, and its
 * words light up one by one as they are sung.
 *
 * <p><b>Where everything comes from.</b> Nothing is downloaded. {@link SpotifyCard} keeps a small, invisible
 * Spotify window open on its lyrics view and reports the line Spotify highlights, the moment the highlight
 * moves, and whether it is playing - so every line starts exactly when Spotify says it does. Spotify does not
 * time single words, so inside a line each word gets a start from its syllables, at a pace learned from how long
 * this song's lines really last.
 */
public class LyricsText extends Module {
    public LyricsText() {
        super("TextInMinecraft", Category.RENDER);
    }

    /**
     * Outline: black ring. Shadow: vanilla drop shadow. Plain: just the letters. Neon: a constant glow in the word's
     * colour. Extrude: a 3D block of darker copies under it. ColorOutline: a ring in the darker shade of the word's
     * colour. Bubble: a dark rounded pill behind the word. Glass: a pane of liquid glass behind the word.
     */
    public enum Style {Outline, Shadow, Plain, Neon, Extrude, ColorOutline, Bubble, Glass}

    /** Line: the whole line in one spot. Split: the line cut into pieces of a few words, each somewhere else. Scatter: every word on its own spot. */
    public enum Layout {Line, Split, Scatter}

    /** How a word arrives: Pop (rises, grows past size and settles), Fade, Slide (in from the left), Typewriter (letter by letter). */
    public enum Anim {Pop, Fade, Slide, Typewriter}

    public enum ColorMode {White, Custom, Theme, Rainbow, Gradient}

    public final Setting<Layout> layout = new Setting<>("Layout", Layout.Line);
    public final Setting<Anim> anim = new Setting<>("Animation", Anim.Pop);
    public final Setting<ColorMode> colorMode = new Setting<>("ColorMode", ColorMode.White);
    public final Setting<thunder.hack.setting.impl.ColorSetting> textColor =
            new Setting<>("TextColor", new thunder.hack.setting.impl.ColorSetting(0xFFFFFFFF));
    /** One random word of every line drawn in the highlight colour, a little bigger. */
    public final Setting<Boolean> highlight = new Setting<>("Highlight", false);
    public final Setting<thunder.hack.setting.impl.ColorSetting> highlightColor =
            new Setting<>("HighlightColor", new thunder.hack.setting.impl.ColorSetting(0xFFA070FF));
    /** The short halo a word gets as it lands. */
    public final Setting<Boolean> glow = new Setting<>("Glow", true);

    /** Size on screen - fixed, it does not change with distance. */
    public final Setting<Float> scale = new Setting<>("Scale", 2.6f, 1f, 6f);
    /** How far in front of you a new line is placed, in blocks. */
    /** Screen: words land anywhere on the whole screen. World: pinned to points in front of you, around the crosshair. */
    public enum Placement {Screen, World}
    public final Setting<Placement> placement = new Setting<>("Anchor", Placement.World);
    public final Setting<Float> distance = new Setting<>("Distance", 8f, 3f, 30f, v -> placement.getValue() == Placement.World);
    /** How far from the centre of the view a line may land: 0 = dead centre, 1 = the edges of the view. */
    public final Setting<Float> spread = new Setting<>("Spread", 0.9f, 0f, 1f, v -> placement.getValue() == Placement.World);
    /** How long before its moment a word shows up. */
    public final Setting<Integer> lead = new Setting<>("Lead", 350, 0, 1500);
    /** Shifts everything against Spotify's clock, for a recording that runs early or late. */
    public final Setting<Integer> offset = new Setting<>("Offset", 0, -1000, 1000);
    /** Reveal the words one by one, or the whole line at once. */
    public final Setting<Boolean> wordByWord = new Setting<>("Words", true);
    public final Setting<Style> style = new Setting<>("Style", Style.Outline);
    /** A small dim line at the top saying why nothing is shown. */
    public final Setting<Boolean> showStatus = new Setting<>("Status", false, v -> false);

    /** Fade-in of a new word, and the gentle grow that comes with it. */
    private static final float IN_MS = 180f;
    /** Fade-out of a finished line. */
    private static final float OUT_MS = 300f;
    /** How long a line stays after the last one, when the lyrics end before the track does. */
    private static final long TAIL_MS = 4000L;
    /** The shortest gap between two words of one line. */
    private static final long MIN_WORD_MS = 70L;

    /** One word of a line: its text, when it is sung (ms in the song) and when it actually appeared (wall clock). */
    public static final class Word {
        public final String text;
        public final long atMs;
        public long appearedAt;

        public Word(String text, long atMs) {
            this.text = text;
            this.atMs = atMs;
        }
    }

    /**
     * A line on screen: its words, how they are grouped (one group for Line, a few words each for Split, one word
     * each for Scatter), the spot in the world each group is pinned to, when it is sung, and the highlighted word.
     */
    private record Line(List<Word> words, List<int[]> groups, List<Vec3d> anchors, long startMs, long endMs, int highlight,
                        List<float[]> boxes) {
    }

    /** The groups of a line for a layout: [first, last) word indices. Split cuts into pieces of two or three words. */
    public static List<int[]> groupsFor(Layout layout, int words, Random random) {
        List<int[]> groups = new ArrayList<>();
        if (layout == Layout.Line || words <= 1) {
            groups.add(new int[]{0, words});
        } else if (layout == Layout.Scatter) {
            for (int i = 0; i < words; i++) groups.add(new int[]{i, i + 1});
        } else {
            int i = 0;
            while (i < words) {
                int n = Math.min(words - i, 2 + random.nextInt(2));
                if (words - i - n == 1) n++; // never leave one word dangling on its own at the end
                groups.add(new int[]{i, Math.min(words, i + n)});
                i += n;
            }
        }
        return groups;
    }

    /** The line Spotify highlights: its index in the song (-1 before the first one) and its text. */
    private int shownIndex = -1;
    private String shownText = "";
    /** When Spotify confirmed the current line, and how many syllables it has - for learning the pace. */
    private long confirmedSince;
    private int confirmedSyllables;
    /** The line on screen - one ahead of {@link #shownIndex} while the next line is put up early. */
    private int displayIndex = -1;
    /** Playing time since the line started, in ms - stands still while Spotify is paused. */
    private float lineClock;
    private long lastFrame;
    /** Measured length of one syllable, learned from how long the lines that went by really lasted. */
    private float syllableMs = DEFAULT_SYLLABLE_MS;
    private static final float DEFAULT_SYLLABLE_MS = 150f, MIN_SYLLABLE_MS = 70f, MAX_SYLLABLE_MS = 380f;
    /** The line was sung out and has gone - it must not come back until the next one starts. */
    private boolean finished;
    private Line line;
    private Line leaving;
    private long leavingAt;

    private final Random random = new Random();

    @Override
    public void onEnable() {
        shownIndex = -1;
        shownText = "";
        finished = false;
        line = null;
        leaving = null;
        lastFrame = 0L;
        syllableMs = DEFAULT_SYLLABLE_MS;
        // start the reader (and its small hidden Spotify window) right away, not only once a world is drawn
        SpotifyCard.state();
    }

    @Override
    public void onRender2D(DrawContext context) {
        if (fullNullCheck()) return;

        long now = System.currentTimeMillis();
        float dt = lastFrame == 0L ? 0f : Math.min(250f, now - lastFrame);
        lastFrame = now;

        // The text comes live from the small Spotify window the reader keeps open (SpotifyCard): nothing is
        // downloaded, the line is the one Spotify highlights at this moment.
        SpotifyCard.State state = source();
        String message = switch (state.status()) {
            case Unknown -> "Uruchamiam odczyt Spotify...";
            case NoWindow, NoLyrics -> "Ładuję tekst ze Spotify...";
            case NoText -> "Spotify nie ma tekstu do tej piosenki";
            case Intro, Line -> null;
        };
        if (message != null) status(context, message);

        String text = state.status() == SpotifyCard.Status.Line ? clean(state.line()) : "";
        if (!text.isEmpty()) {
            if (state.index() != shownIndex || !state.line().equals(shownText)) {
                // Spotify moved its highlight: this line is confirmed, and the gap since the last confirmation is
                // how long that line really lasted - the pace is learned from that.
                learn(state.index(), state.since());
                shownIndex = state.index();
                shownText = state.line();
                confirmedSince = state.since();
                confirmedSyllables = syllablesOf(text);
                float clock = Math.max(0f, now - state.since()) + offset.getValue();
                if (displayIndex == state.index() && line != null) {
                    // shown ahead of time already: keep it as it is, only line the clock up with Spotify
                    lineClock = Math.max(lineClock, clock);
                } else {
                    displayIndex = state.index();
                    finished = false;
                    lineClock = clock;
                    // exact source: the words are spread over the line's real length instead of a guessed pace
                    startLine(text, now, exactLen > 0
                            ? Math.clamp(exactLen * 0.88f / (syllablesOf(text) + 1f), MIN_SYLLABLE_MS, MAX_SYLLABLE_MS)
                            : syllableMs);
                }
            } else if (exactLen > 0) {
                // Exact source (lrclib + the real position): the clock IS the position in the line, every frame -
                // it cannot drift, pauses and seeks are followed, and the next line is never guessed early; it
                // comes when the song really gets there.
                lineClock = exactPos + offset.getValue();
            } else if (state.playing()) {
                lineClock += dt;
                // The next line is known before Spotify highlights it. Once this one is about to run out (at the
                // learned pace), put the next one up a lead early instead of waiting - otherwise every line would
                // start late by however long the highlight takes to be seen.
                String next = clean(state.next());
                if (displayIndex == shownIndex && line != null && !next.isEmpty()
                        && lineClock >= line.endMs() - lead.getValue()) {
                    float into = lineClock - line.endMs();
                    displayIndex = shownIndex + 1;
                    finished = false;
                    startLine(next, now);
                    lineClock = into;
                }
            }
            long position = Math.round(lineClock);
            if (line != null && !finished && position > line.endMs() + TAIL_MS) {
                // sung out and the next line is still far off: let it go, and keep it gone
                retire(now);
                finished = true;
            }
            if (line != null && !finished) reveal(position, now);
        } else {
            // intro, a gap between lines, no lyrics: the line on screen goes
            if (state.status() == SpotifyCard.Status.Line) learn(state.index(), state.since());
            shownIndex = state.status() == SpotifyCard.Status.Line ? state.index() : -1;
            shownText = "";
            confirmedSince = state.since();
            confirmedSyllables = 0;
            // a line put up early for a pause that came instead goes too
            displayIndex = shownIndex;
            retire(now);
        }

        drawLeaving(context, now);
        if (line != null) drawLine(context, line, now, 1f, 0f);
    }

    /* ------------------------------------------------------------------ */
    /* Source                                                              */
    /* ------------------------------------------------------------------ */

    /**
     * Where the current line comes from. First the same source the menu's music card uses - the track and the
     * exact position from Spotify (logged in) or the Windows media session / window title, and the synced lines
     * from lrclib - which is the one that works reliably. The hidden Spotify lyrics window ({@link SpotifyCard})
     * is only the fallback for songs lrclib does not have.
     */
    private SpotifyCard.State source() {
        exactLen = 0L;
        exactPos = 0L;
        SpotifyCard.State synced = fromLrclib();
        return synced != null ? synced : SpotifyCard.state();
    }

    /** From the exact source: how long the current line really lasts (0 = unknown) and how far into it we are. */
    private long exactLen, exactPos;

    /** The menu card's source, shaped like {@link SpotifyCard.State}; null when it has nothing for this song. */
    private SpotifyCard.State fromLrclib() {
        String title, artist;
        long position, length;
        boolean playing;
        try {
            if (thunder.hack.utility.spotify.SpotifyAuth.authorised()) {
                thunder.hack.utility.spotify.SpotifyPlayer.touch(1000L);
                var snap = thunder.hack.utility.spotify.SpotifyPlayer.state();
                if (!snap.present()) return null;
                title = snap.title();
                artist = snap.artist();
                position = snap.progressMs();
                length = snap.durationMs();
                playing = snap.playing();
            } else {
                var track = thunder.hack.utility.spotify.TitleClock.current();
                if (track == null) return null;
                title = track.title();
                artist = track.artist();
                position = thunder.hack.utility.spotify.TitleClock.position();
                length = thunder.hack.utility.spotify.TitleClock.duration();
                playing = thunder.hack.utility.spotify.TitleClock.playing();
            }
        } catch (Throwable t) {
            return null;
        }
        var lyrics = thunder.hack.utility.spotify.Lyrics.get(title, artist, length);
        if (lyrics == null || !lyrics.synced() || lyrics.lines().isEmpty()) return null;

        long now = System.currentTimeMillis();
        var lines = lyrics.lines();
        int idx = lyrics.indexAt(position);
        if (idx < 0) // before the first line: intro, the first line is next
            return new SpotifyCard.State(SpotifyCard.Status.Intro, -1, "", lines.get(0).text(), now - position, playing);
        var cur = lines.get(idx);
        String next = idx + 1 < lines.size() ? lines.get(idx + 1).text() : "";
        exactLen = idx + 1 < lines.size() ? Math.max(300L, lines.get(idx + 1).atMs() - cur.atMs()) : 5000L;
        exactPos = Math.max(0L, position - cur.atMs());
        // since = the wall-clock moment this line started, worked back from the exact position in the song
        return new SpotifyCard.State(SpotifyCard.Status.Line, idx, cur.text(), next, now - (position - cur.atMs()), playing);
    }

    /* ------------------------------------------------------------------ */
    /* Timing                                                              */
    /* ------------------------------------------------------------------ */

    /**
     * Learns how long a syllable lasts from the line that just ended: the real time between Spotify highlighting
     * it and highlighting the next, over its syllables. A line followed by an instrumental break lasts far longer
     * than its words and would teach a crawl, so anything well past the current estimate is left out.
     */
    private void learn(int nextIndex, long nextSince) {
        if (shownIndex < 0 || nextIndex != shownIndex + 1 || confirmedSyllables == 0 || confirmedSince == 0L) return;
        float perSyllable = (nextSince - confirmedSince) / (confirmedSyllables + 1f);
        if (perSyllable <= 0f || perSyllable > syllableMs * 2.2f) return;
        syllableMs += (Math.clamp(perSyllable, MIN_SYLLABLE_MS, MAX_SYLLABLE_MS) - syllableMs) * 0.5f;
    }

    private static String clean(String text) {
        return text == null ? "" : text.replaceAll("[♪♫]", "").strip();
    }

    private static int syllablesOf(String text) {
        int n = 0;
        for (String t : text.split("\\s+")) if (!t.isEmpty()) n += syllables(t);
        return n;
    }

    /**
     * Lays the line out: where it hangs in the world and when each word is sung, in ms from the line's start -
     * spread by syllables at the pace learned from this song.
     */
    private void startLine(String text, long now) {
        startLine(text, now, syllableMs);
    }

    /** @param pace length of one syllable for this line, in ms */
    private void startLine(String text, long now, float pace) {
        float syllableMs = pace;
        retire(now);
        String[] tokens = text.split("\s+");
        List<Word> words = new ArrayList<>(tokens.length);
        long at = 0;
        for (String token : tokens) {
            if (token.isEmpty()) continue;
            long wordAt = words.isEmpty() ? 0L : Math.max(Math.round(at * syllableMs), words.get(words.size() - 1).atMs + MIN_WORD_MS);
            words.add(new Word(token, wordAt));
            at += syllables(token);
        }
        if (words.isEmpty()) {
            line = null;
            return;
        }
        long end = Math.round(at * syllableMs);
        boolean onScreen = placement.getValue() == Placement.Screen;
        // word by word: every word gets its own spot, spread over the whole view
        List<int[]> groups = groupsFor(wordByWord.getValue() ? Layout.Scatter : layout.getValue(), words.size(), random);
        List<Vec3d> anchors = new ArrayList<>(groups.size());
        List<float[]> boxes = new ArrayList<>(groups.size());
        for (int[] range : groups) {
            float[] box = onScreen ? placeOnScreen(words, range, boxes) : placeInWorld(words, range, boxes);
            boxes.add(box);
            anchors.add(onScreen ? new Vec3d(box[0], box[1], -1) : worldPoint(box[1], box[0]));
        }
        int hl = highlight.getValue() ? random.nextInt(words.size()) : -1;
        line = new Line(words, groups, anchors, 0L, end, hl, boxes);
    }

    /** Shows the words whose moment has come. */
    private void reveal(long position, long now) {
        List<Word> words = line.words();
        boolean wholeLine = !wordByWord.getValue();
        for (Word w : words) {
            if (w.appearedAt != 0L) continue;
            long showAt = wholeLine ? line.startMs() : w.atMs - lead.getValue();
            // the first word is there the moment the line is known, however late that moment is
            if (!wholeLine && position < showAt && w != words.get(0)) continue;
            // a frame can arrive after the word was due; age it by that much so the fade-in is not rushed
            w.appearedAt = now - Math.min((long) IN_MS, Math.max(0L, position - showAt));
        }
    }

    /** Sends the line on screen into its fade-out. */
    private void retire(long now) {
        if (line == null) return;
        leaving = line;
        leavingAt = now;
        line = null;
    }

    /* ------------------------------------------------------------------ */
    /* Syllables                                                           */
    /* ------------------------------------------------------------------ */

    private static final String VOWELS = "aeiouyąęóáéíúàèìòùâêîôûäëïöüåæøœ";

    /**
     * Groups of vowels in the word, at least one. Counting groups rather than vowels is what keeps a softening
     * Polish "i" ("się", "nie") from making a second syllable. Close enough for English too.
     */
    public static int syllables(String word) {
        String w = word.toLowerCase(Locale.ROOT);
        int count = 0;
        boolean inVowel = false;
        for (int i = 0; i < w.length(); i++) {
            boolean vowel = VOWELS.indexOf(w.charAt(i)) >= 0;
            if (vowel && !inVowel) count++;
            inVowel = vowel;
        }
        // a trailing "e" in English is usually silent, but erring on the long side keeps words from stacking
        return Math.max(1, count);
    }

    /* ------------------------------------------------------------------ */
    /* World placement                                                     */
    /* ------------------------------------------------------------------ */

    /**
     * A random point in the world inside the current field of view, {@link #distance} blocks out - turned off
     * the look direction by up to half the FOV (scaled by {@link #spread}), less vertically since the view is
     * wider than it is tall.
     */
    /**
     * A random point anywhere on the screen, as fractions of its width and height (z = -1 marks it as a screen
     * spot), kept clear of the edges and, where it can be, of the spots the line already uses.
     */
    /** The on-screen size a group is drawn at (the same rule drawGroups uses), in scaled pixels: {width, height}. */
    private float[] groupPixels(List<Word> words, int[] range) {
        float sw = mc.getWindow().getScaledWidth();
        float total = groupWidth(words, range);
        float s = Math.min(scale.getValue(), sw * 0.92f / total);
        return new float[]{total * s, LINE_H * s * groupHeight(range)};
    }

    /** True when two boxes {cx, cy, halfW, halfH} overlap; {@code wrapX} wraps the x difference round 360 (yaw). */
    private static boolean overlaps(float[] a, float[] b, boolean wrapX) {
        float dx = Math.abs(a[0] - b[0]);
        if (wrapX) dx = Math.min(dx, 360f - dx);
        return dx < a[2] + b[2] && Math.abs(a[1] - b[1]) < a[3] + b[3];
    }

    /** How far a box is from overlapping any of the others (negative while it overlaps): used to keep the best try. */
    private static float clearance(float[] box, List<float[]> others, boolean wrapX) {
        float best = Float.MAX_VALUE;
        for (float[] o : others) {
            float dx = Math.abs(box[0] - o[0]);
            if (wrapX) dx = Math.min(dx, 360f - dx);
            float gx = dx - box[2] - o[2], gy = Math.abs(box[1] - o[1]) - box[3] - o[3];
            best = Math.min(best, Math.max(gx, gy));
        }
        return best;
    }

    private List<float[]> occupied(List<float[]> taken) {
        List<float[]> all = new ArrayList<>(taken);
        if (leaving != null && leaving.boxes() != null) all.addAll(leaving.boxes());
        return all;
    }

    /**
     * World anchor: a spot in a {@link #fieldOfView}-wide field round where you look (yaw / pitch, degrees) whose
     * box - the group's real width and height turned into degrees - overlaps no other word of this line or of the
     * line still leaving. Returns {yaw, pitch, halfW, halfH}.
     */
    private float[] placeInWorld(List<Word> words, int[] range, List<float[]> taken) {
        float[] px = groupPixels(words, range);
        float vfov = mc.options.getFov().getValue();
        float sw = mc.getWindow().getScaledWidth(), sh = mc.getWindow().getScaledHeight();
        double hfov = Math.toDegrees(2 * Math.atan(Math.tan(Math.toRadians(vfov) / 2) * sw / Math.max(1f, sh)));
        float pxPerDeg = (float) (sw / hfov);
        float hw = px[0] / 2f / pxPerDeg + 1.5f, hh = px[1] / 2f / pxPerDeg + 1.2f;
        float field = fieldOfView.getValue() * spread.getValue();
        float vField = Math.min(vfov * 0.85f, Math.max(20f, field * 0.4f));
        float yaw0 = mc.player.getYaw(), pitch0 = mc.player.getPitch();
        List<float[]> others = occupied(taken);
        float[] best = null;
        float bestClear = -Float.MAX_VALUE;
        for (int tries = 0; tries < 80; tries++) {
            float yaw = yaw0 + (random.nextFloat() * 2f - 1f) * Math.max(0f, field / 2f - hw);
            float pitch = Math.clamp(pitch0 + (random.nextFloat() * 2f - 1f) * Math.max(0f, vField / 2f - hh), -80f, 80f);
            float[] box = {yaw, pitch, hw, hh};
            float clear = clearance(box, others, true);
            if (clear >= 0f) return box;
            if (clear > bestClear) {
                bestClear = clear;
                best = box;
            }
        }
        return best;
    }

    /** A point {@link #distance} blocks out along yaw / pitch from the camera. */
    private Vec3d worldPoint(float pitch, float yaw) {
        Vec3d eye = mc.getEntityRenderDispatcher().camera.getCameraPos();
        return eye.add(Vec3d.fromPolar(pitch, yaw).multiply(distance.getValue()));
    }

    /** Screen anchor: a spot (fractions of the screen) whose box overlaps no other word. Returns {x, y, halfW, halfH}. */
    private float[] placeOnScreen(List<Word> words, int[] range, List<float[]> taken) {
        float[] px = groupPixels(words, range);
        float sw = mc.getWindow().getScaledWidth(), sh = mc.getWindow().getScaledHeight();
        float hw = px[0] / 2f / sw + 0.012f, hh = px[1] / 2f / sh + 0.012f;
        List<float[]> others = occupied(taken);
        float[] best = null;
        float bestClear = -Float.MAX_VALUE;
        for (int tries = 0; tries < 80; tries++) {
            float x = hw + 0.02f + random.nextFloat() * Math.max(0f, 1f - 2f * hw - 0.04f);
            float y = hh + 0.04f + random.nextFloat() * Math.max(0f, 0.9f - 2f * hh);
            float[] box = {x, y, hw, hh};
            float clear = clearance(box, others, false);
            if (clear >= 0f) return box;
            if (clear > bestClear) {
                bestClear = clear;
                best = box;
            }
        }
        return best;
    }

    private Vec3d pickScreenSpot(List<Vec3d> taken) {
        Vec3d best = null;
        double bestGap = -1;
        for (int tries = 0; tries < 16; tries++) {
            Vec3d p = new Vec3d(0.1 + random.nextDouble() * 0.8, 0.1 + random.nextDouble() * 0.75, -1);
            double gap = Double.MAX_VALUE;
            for (Vec3d t : taken) gap = Math.min(gap, Math.hypot((p.x - t.x) * 1.6, p.y - t.y));
            if (leaving != null) for (Vec3d t : leaving.anchors()) gap = Math.min(gap, Math.hypot((p.x - t.x) * 1.6, p.y - t.y));
            if (gap > 0.22) return p;
            if (gap > bestGap) { bestGap = gap; best = p; }
        }
        return best;
    }

    /**
     * A point in the world, {@link #distance} blocks out, anywhere in the current view (scaled by
     * {@link #spread}): a random spot on the screen is turned into a direction through the camera's field of
     * view. The word stays at that spot in the world - turn away and it stays behind.
     */
    private Vec3d pickWorldSpot(List<Vec3d> taken) {
        Vec3d eye = mc.getEntityRenderDispatcher().camera.getCameraPos();
        float vfov = mc.options.getFov().getValue();
        float aspect = mc.getWindow().getFramebufferWidth() / (float) Math.max(1, mc.getWindow().getFramebufferHeight());
        double halfV = Math.toRadians(vfov) / 2.0;
        double halfH = Math.atan(Math.tan(halfV) * aspect);
        float sp = spread.getValue();
        Vec3d best = null;
        double bestGap = -1;
        for (int tries = 0; tries < 16; tries++) {
            double fx = (random.nextDouble() * 2 - 1) * 0.85 * sp, fy = (random.nextDouble() * 2 - 1) * 0.75 * sp;
            float yaw = mc.player.getYaw() + (float) Math.toDegrees(Math.atan(Math.tan(halfH) * fx));
            float pitch = Math.clamp(mc.player.getPitch() + (float) Math.toDegrees(Math.atan(Math.tan(halfV) * fy)), -89f, 89f);
            Vec3d p = eye.add(Vec3d.fromPolar(pitch, yaw).multiply(distance.getValue()));
            double gap = Double.MAX_VALUE;
            for (Vec3d t : taken) gap = Math.min(gap, t.distanceTo(p));
            if (leaving != null) for (Vec3d t : leaving.anchors()) gap = Math.min(gap, t.distanceTo(p));
            if (gap > distance.getValue() * 0.28) return p;
            if (gap > bestGap) { bestGap = gap; best = p; }
        }
        return best;
    }

    private Vec3d pickSpot() {
        Vec3d eye = mc.getEntityRenderDispatcher().camera.getCameraPos();
        float fov = mc.options.getFov().getValue();
        float yaw = mc.player.getYaw() + (random.nextFloat() * 2f - 1f) * fov * 0.5f * spread.getValue();
        float pitch = mc.player.getPitch() + (random.nextFloat() * 2f - 1f) * fov * 0.28f * spread.getValue();
        pitch = Math.clamp(pitch, -89f, 89f);
        return eye.add(Vec3d.fromPolar(pitch, yaw).multiply(distance.getValue()));
    }

    /* ------------------------------------------------------------------ */
    /* Drawing                                                             */
    /* ------------------------------------------------------------------ */

    private void drawLeaving(DrawContext context, long now) {
        if (leaving == null) return;
        // the line leaves word by word, left to right, each one a beat after the one before
        long total = (long) OUT_MS + EXIT_STAGGER_MS * Math.max(0, leaving.words().size() - 1);
        if (now - leavingAt >= total) {
            leaving = null;
            return;
        }
        if (!drawLine(context, leaving, now, 1f, 0f, leavingAt)) leaving = null;
    }

    /** How far apart the words of a finished line start to leave. */
    public static final long EXIT_STAGGER_MS = 40L;

    private boolean drawLine(DrawContext context, Line l, long now, float fade, float rise) {
        return drawLine(context, l, now, fade, rise, 0L);
    }

    /** Each group of the line centred on where its world spot lands on screen. */
    private boolean drawLine(DrawContext context, Line l, long now, float fade, float rise, long exitAt) {
        if (fade <= 0.01f) return false;
        float[][] centres = new float[l.groups().size()][];
        for (int g = 0; g < centres.length; g++) {
            Vec3d a = l.anchors().get(g);
            if (a.z < 0) {
                centres[g] = new float[]{(float) a.x * mc.getWindow().getScaledWidth(), (float) a.y * mc.getWindow().getScaledHeight() - rise};
                continue;
            }
            Vec3d screen = Render3DEngine.worldSpaceToScreenSpace(l.anchors().get(g));
            if (screen.z > 0 && screen.z < 1) centres[g] = new float[]{(float) screen.x, (float) screen.y - rise};
        }
        drawGroups(context, l.words(), l.groups(), centres, now, exitAt, scale.getValue(), l.highlight(), fade);
        return true;
    }

    /**
     * The words, group by group, each group centred on its point. The whole group's width is reserved from the
     * start, so the words that have arrived never shift as the rest come in. Shared with the editor's preview.
     *
     * @param centres screen centre per group, null to skip that group (behind you)
     * @param exitAt  when the line started leaving, 0 while it is on
     */
    public void drawGroups(DrawContext context, List<Word> words, List<int[]> groups, float[][] centres, long now,
                           long exitAt, float baseScale, int highlightIndex, float fade) {
        float sw = mc.getWindow().getScaledWidth();
        float space = textWidth(font.getValue(), " ");
        for (int g = 0; g < groups.size(); g++) {
            float[] c = centres[g];
            if (c == null) continue;
            int[] range = groups.get(g);
            float total = groupWidth(words, range);
            // never wider than the screen: a long line shrinks instead of running off the sides
            float s = Math.min(baseScale, sw * 0.92f / Math.max(1f, total));
            float x = c[0] - total * s / 2f;
            float y = c[1] - LINE_H * s / 2f;
            float cursor = 0f;
            for (int i = range[0]; i < range[1]; i++) {
                Word w = words.get(i);
                boolean big = isBig(i);
                float width = wordWidth(w.text, big);
                // leaving: each word exits a beat after the previous one - it fades, shrinks a little and drops
                float gone = exitAt == 0L ? 0f
                        : easeOutCubic(Math.clamp((now - exitAt - i * EXIT_STAGGER_MS) / OUT_MS, 0f, 1f));
                if (gone < 0.99f && w.appearedAt != 0L)
                    drawArriving(context, w, i, i == highlightIndex, big, x + (cursor + width / 2f) * s, y + LINE_H * s / 2f,
                            s, now, gone, fade);
                cursor += width + space;
            }
        }
    }

    /** Every {@link #bigEvery}-th word of a line is the big one (in its own colour, font and size). */
    private boolean isBig(int index) {
        int n = bigEvery.getValue();
        return bigWords.getValue() && n > 0 && index % n == n - 1;
    }

    /** A word's width in layout units, at its own size and in its own font. */
    private float wordWidth(String text, boolean big) {
        return big ? textWidth(bigFont.getValue(), text) * bigScale.getValue() : textWidth(font.getValue(), text);
    }

    /** The width a group of words takes, spaces included. */
    private float groupWidth(List<Word> words, int[] range) {
        float space = textWidth(font.getValue(), " ");
        float total = -space;
        for (int i = range[0]; i < range[1]; i++) total += wordWidth(words.get(i).text, isBig(i)) + space;
        return Math.max(1f, total);
    }

    /** The tallest word of a group, in line heights (a big word makes its group taller). */
    private float groupHeight(int[] range) {
        float h = 1f;
        for (int i = range[0]; i < range[1]; i++) if (isBig(i)) h = Math.max(h, bigScale.getValue());
        return h;
    }

    /** One word in its arrival animation, with its colour. */
    private void drawArriving(DrawContext context, Word w, int index, boolean highlighted, boolean big, float cx, float cy, float s,
                              long now, float gone, float fade) {
        float age = now - w.appearedAt;
        float t = easeOutCubic(Math.clamp(age / IN_MS, 0f, 1f));
        float alpha = t, scaleMul = 1f, dx = 0f, dy = 0f;
        int chars = w.text.length();
        switch (anim.getValue()) {
            case Pop -> {
                float raw = Math.clamp(age / (IN_MS * 1.6f), 0f, 1f);
                scaleMul = 0.82f + 0.18f * easeOutBack(raw);
                dy = (1f - t) * LINE_H * 0.45f * s;
            }
            case Fade -> alpha = easeOutCubic(Math.clamp(age / (IN_MS * 1.8f), 0f, 1f));
            case Slide -> dx = -(1f - t) * 14f * s;
            case Typewriter -> {
                chars = Math.clamp((int) (age / 45f) + 1, 1, w.text.length());
                alpha = 1f;
            }
        }
        if (highlighted) scaleMul *= 1.15f;
        if (big) scaleMul *= bigScale.getValue();
        float glowAmt = glow.getValue() ? 1f - Math.clamp(age / 520f, 0f, 1f) : 0f;
        float drop = gone * LINE_H * 0.7f * s;
        Color col = big ? bigColor.getValue().getColorObject() : colorFor(index, highlighted, now);
        drawWord(context, w.text, chars, cx + dx, cy + dy + drop, s * scaleMul * (1f - 0.15f * gone),
                alpha * fade * (1f - gone), glowAmt * glowAmt * fade * (1f - gone), col,
                highlighted ? highlightColor.getValue().getColorObject() : glowColor(col),
                big ? bigFont.getValue() : font.getValue());
    }

    private static Color glowColor(Color text) {
        // a white or grey word glows violet, as before; a coloured one glows in its own colour
        int max = Math.max(text.getRed(), Math.max(text.getGreen(), text.getBlue()));
        int min = Math.min(text.getRed(), Math.min(text.getGreen(), text.getBlue()));
        return max - min < 30 ? new Color(0xA070FF) : text;
    }

    /** The colour of a word: the mode's colour, or the highlight colour for the highlighted word. */
    public Color colorFor(int index, boolean highlighted, long now) {
        if (highlighted) return highlightColor.getValue().getColorObject();
        return switch (colorMode.getValue()) {
            case White -> Color.WHITE;
            case Custom -> textColor.getValue().getColorObject();
            case Theme -> thunder.hack.features.modules.client.HudEditor.getColor(index * 12);
            case Rainbow -> Color.getHSBColor(((now % 4000L) / 4000f + index * 0.08f) % 1f, 0.65f, 1f);
            case Gradient -> {
                Color a = textColor.getValue().getColorObject(), b = highlightColor.getValue().getColorObject();
                float k = (float) (0.5 + 0.5 * Math.sin(now / 600.0 + index * 0.7));
                yield new Color(Math.round(a.getRed() + (b.getRed() - a.getRed()) * k),
                        Math.round(a.getGreen() + (b.getGreen() - a.getGreen()) * k),
                        Math.round(a.getBlue() + (b.getBlue() - a.getBlue()) * k));
            }
        };
    }

    /* ------------------------------------------------------------------ */
    /* Fonts                                                               */
    /* ------------------------------------------------------------------ */

    /**
     * The typeface. Minecraft is the game's pixel font; the rest are smooth vector fonts - the client's own (SF Pro in
     * four weights, Montserrat, Comfortaa, ...) and the ones every Windows has (Impact, Arial Black, Segoe UI Black,
     * Bahnschrift, Georgia, Consolas, scripts). A system font that is missing falls back to a plain sans.
     */
    public enum TextFont {
        Minecraft("Minecraft", null, null, 0),
        SF("SF Pro", "assets/bkclient/fonts/regular.otf", null, 0),
        SFMedium("SF Medium", "assets/bkclient/fonts/medium.otf", null, 0),
        SFSemiBold("SF Semibold", "assets/bkclient/fonts/semi_bold.otf", null, 0),
        SFBold("SF Bold", "assets/bkclient/fonts/bold.otf", null, 0),
        Montserrat("Montserrat", "assets/gombal/fonts/monsterrat.ttf", null, 0),
        MontserratBold("Montserrat Bold", "assets/gombal/fonts/mntsb.ttf", null, 0),
        Comfortaa("Comfortaa", "assets/gombal/fonts/comfortaa.ttf", null, 0),
        Neverlose("Neverlose", "assets/gombal/fonts/neverlose500.ttf", null, 0),
        ProFont("ProFont", "assets/gombal/fonts/profont.ttf", null, 0),
        Glitched("Glitched", "assets/gombal/fonts/glitched.ttf", null, 0),
        Impact("Impact", null, "Impact", Font.PLAIN),
        ArialBlack("Arial Black", null, "Arial Black", Font.PLAIN),
        SegoeBlack("Segoe Black", null, "Segoe UI Black", Font.PLAIN),
        SegoeBold("Segoe Bold", null, "Segoe UI", Font.BOLD),
        Bahnschrift("Bahnschrift", null, "Bahnschrift", Font.BOLD),
        Trebuchet("Trebuchet", null, "Trebuchet MS", Font.BOLD),
        Verdana("Verdana", null, "Verdana", Font.BOLD),
        Georgia("Georgia", null, "Georgia", Font.BOLD),
        TimesBold("Times", null, "Times New Roman", Font.BOLD),
        Consolas("Consolas", null, "Consolas", Font.BOLD),
        Courier("Courier", null, "Courier New", Font.BOLD),
        ComicSans("Comic Sans", null, "Comic Sans MS", Font.BOLD),
        SegoeScript("Script", null, "Segoe Script", Font.BOLD),
        SegoePrint("Print", null, "Segoe Print", Font.BOLD),
        InkFree("Ink Free", null, "Ink Free", Font.BOLD),
        Gabriola("Gabriola", null, "Gabriola", Font.PLAIN);

        public final String label;
        final String resource, system;
        final int awtStyle;

        TextFont(String label, String resource, String system, int awtStyle) {
            this.label = label;
            this.resource = resource;
            this.system = system;
            this.awtStyle = awtStyle;
        }
    }

    public final Setting<TextFont> font = new Setting<>("Font", TextFont.SFBold);

    /** Every few words one is drawn bigger, in its own colour and font. */
    public final Setting<Boolean> bigWords = new Setting<>("BigWords", false);
    public final Setting<Integer> bigEvery = new Setting<>("BigEvery", 4, 2, 10, v -> bigWords.getValue());
    public final Setting<Float> bigScale = new Setting<>("BigScale", 1.6f, 1.1f, 3f, v -> bigWords.getValue());
    public final Setting<thunder.hack.setting.impl.ColorSetting> bigColor =
            new Setting<>("BigColor", new thunder.hack.setting.impl.ColorSetting(0xFFFF4FD8), v -> bigWords.getValue());
    public final Setting<TextFont> bigFont = new Setting<>("BigFont", TextFont.Impact, v -> bigWords.getValue());

    /** World anchor: how wide a field around where you look the words spread over, in degrees. */
    public final Setting<Float> fieldOfView = new Setting<>("FieldOfView", 150f, 40f, 180f);

    /** Line height the layout works in (the vanilla font's 9), so every typeface is placed and sized alike. */
    private static final float LINE_H = 9f;
    /** Smooth fonts are baked at this size; drawn scaled, FontRenderer re-bakes them at the size they appear. */
    private static final float FONT_PX = 10f;
    private static final java.util.Map<TextFont, thunder.hack.gui.font.FontRenderer> FONTS = new java.util.EnumMap<>(TextFont.class);

    /** The smooth renderer for the chosen font, or null for the Minecraft font (or one that cannot be loaded). */
    private static thunder.hack.gui.font.FontRenderer smooth(TextFont tf) {
        if (tf == TextFont.Minecraft) return null;
        return FONTS.computeIfAbsent(tf, LyricsText::loadFont);
    }

    private static thunder.hack.gui.font.FontRenderer loadFont(TextFont tf) {
        try {
            Font base;
            if (tf.resource != null) {
                try (java.io.InputStream in = LyricsText.class.getClassLoader().getResourceAsStream(tf.resource)) {
                    if (in == null) return thunder.hack.gui.font.FontRenderers.sf_bold;
                    base = Font.createFont(Font.TRUETYPE_FONT, in);
                }
            } else {
                base = new Font(tf.system, tf.awtStyle, 1);
            }
            return new thunder.hack.gui.font.FontRenderer(base.deriveFont(tf.awtStyle, FONT_PX), FONT_PX);
        } catch (Exception e) {
            return thunder.hack.gui.font.FontRenderers.sf_bold;
        }
    }

    private static float textWidth(TextFont tf, String s) {
        var fr = smooth(tf);
        return fr == null ? mc.textRenderer.getWidth(s) : fr.getStringWidth(s);
    }

    private void drawWord(DrawContext context, String word, int chars, float cx, float cy, float s, float alpha, float glowAmt,
                          Color color, Color glowCol, TextFont tf) {
        int a = Math.round(255 * Math.clamp(alpha, 0f, 1f));
        if (a <= 4) return;
        var fr = smooth(tf);
        if (fr != null) {
            drawSmoothWord(context, fr, word, chars, cx, cy, s, a, glowAmt, color, glowCol, alpha);
            return;
        }
        var font = mc.textRenderer;
        int w = font.getWidth(word);
        String shown = chars >= word.length() ? word : word.substring(0, chars);

        var m = context.getMatrices();
        m.pushMatrix();
        m.translate(cx, cy);
        m.scale(s, s);
        int x = -Math.round(w / 2f), y = -font.fontHeight / 2;
        if (glowAmt > 0.02f) {
            // a soft halo: the word repeated around itself in two rings, faint and fading
            int ga = Math.round(70 * glowAmt * Math.clamp(alpha, 0f, 1f));
            int halo = (ga << 24) | (glowCol.getRGB() & 0xFFFFFF);
            for (int r = 1; r <= 2; r++)
                for (int k = 0; k < 8; k++) {
                    double ang = Math.PI * k / 4.0;
                    context.drawText(font, shown, x + (int) Math.round(Math.cos(ang) * r), y + (int) Math.round(Math.sin(ang) * r), halo, false);
                }
        }
        int rgb = color.getRGB() & 0xFFFFFF;
        drawStyled(context, font, shown, font.getWidth(shown), x, y, a, rgb, color);
        m.popMatrix();
    }

    private void drawStyled(DrawContext context, net.minecraft.client.font.TextRenderer font, String shown, int sw, int x, int y,
                            int a, int rgb, Color color) {
        int main = (a << 24) | rgb;
        switch (style.getValue()) {
            case Outline -> {
                ring(context, font, shown, x, y, Math.round(a * 0.75f) << 24);
                context.drawText(font, shown, x, y, main, false);
            }
            case Shadow -> context.drawText(font, shown, x, y, main, true);
            case Plain -> context.drawText(font, shown, x, y, main, false);
            case Neon -> {
                // two soft rings in the word's own colour, always on, then a white-hot core
                for (int r = 2; r >= 1; r--) {
                    int ga = Math.round(a * (r == 2 ? 0.18f : 0.35f));
                    for (int k = 0; k < 8; k++) {
                        double ang = Math.PI * k / 4.0;
                        context.drawText(font, shown, x + (int) Math.round(Math.cos(ang) * r), y + (int) Math.round(Math.sin(ang) * r),
                                (ga << 24) | rgb, false);
                    }
                }
                Color core = mixColor(color, Color.WHITE, 0.55f);
                context.drawText(font, shown, x, y, (a << 24) | (core.getRGB() & 0xFFFFFF), false);
            }
            case Extrude -> {
                // a 3D block: darker copies stepping down-right, the deepest darkest
                int depth = 4;
                for (int d = depth; d >= 1; d--) {
                    Color sh = mixColor(color, Color.BLACK, 0.45f + 0.1f * d);
                    context.drawText(font, shown, x + d, y + d, (a << 24) | (sh.getRGB() & 0xFFFFFF), false);
                }
                context.drawText(font, shown, x, y, main, false);
            }
            case ColorOutline -> {
                Color edge = mixColor(color, Color.BLACK, 0.55f);
                ring(context, font, shown, x, y, (Math.round(a * 0.9f) << 24) | (edge.getRGB() & 0xFFFFFF));
                context.drawText(font, shown, x, y, main, false);
            }
            case Bubble -> {
                thunder.hack.utility.render.Render2DEngine.drawRoundSmooth(context, x - 4f, y - 3f, sw + 8f, font.fontHeight + 5f, 4f,
                        new Color(10, 10, 14, Math.round(a * 0.7f)));
                context.drawText(font, shown, x, y, main, false);
            }
            case Glass -> {
                float bx = x - 4f, by = y - 3f, bw = sw + 8f, bh = font.fontHeight + 5f, fa = a / 255f;
                if (!thunder.hack.utility.render.BkLiquidGlass.glass(context, bx, by, bw, bh, 4f,
                        thunder.hack.utility.render.BkLiquidGlass.DISTORTION, fa))
                    thunder.hack.utility.render.Render2DEngine.drawRoundSmooth(context, bx, by, bw, bh, 4f, new Color(20, 20, 26, Math.round(a * 0.6f)));
                thunder.hack.utility.render.Render2DEngine.drawRoundSmooth(context, bx, by, bw, bh, 4f, new Color(12, 12, 12, Math.round(a * 0.3f)));
                context.drawText(font, shown, x, y, main, true);
            }
        }
    }

    /**
     * A word in a smooth font. Every style is built from copies offset by fractions of a pixel, so outlines are
     * even all round and Neon is a soft, wide bloom fading out from the letters instead of a blocky pixel ring.
     */
    private void drawSmoothWord(DrawContext context, thunder.hack.gui.font.FontRenderer fr, String word, int chars,
                                float cx, float cy, float s, int a, float glowAmt, Color color, Color glowCol, float alpha) {
        String shown = chars >= word.length() ? word : word.substring(0, chars);
        float w = fr.getStringWidth(word), sw = fr.getStringWidth(shown);
        var m = context.getMatrices();
        m.pushMatrix();
        m.translate(cx, cy);
        m.scale(s, s);
        try {
            float x = -w / 2f, y = -fr.getCapCenter();
            int rgb = color.getRGB() & 0xFFFFFF;
            int main = (a << 24) | rgb;
            if (glowAmt > 0.02f) bloom(context, fr, shown, x, y, glowCol, Math.round(255 * glowAmt * Math.clamp(alpha, 0f, 1f)), 1f);
            switch (style.getValue()) {
                case Outline -> {
                    ringF(context, fr, shown, x, y, 0.55f, 12, Math.round(a * 0.85f) << 24);
                    fr.drawString(context, shown, x, y, main);
                }
                case Shadow -> {
                    fr.drawString(context, shown, x + 0.7f, y + 0.7f, Math.round(a * 0.6f) << 24);
                    fr.drawString(context, shown, x, y, main);
                }
                case Plain -> fr.drawString(context, shown, x, y, main);
                case Neon -> {
                    // a wide soft bloom in the word's colour, then a white-hot core with a thin coloured edge
                    bloom(context, fr, shown, x, y, color, a, 1.4f);
                    ringF(context, fr, shown, x, y, 0.35f, 12, (Math.round(a * 0.7f) << 24) | rgb);
                    Color core = mixColor(color, Color.WHITE, 0.7f);
                    fr.drawString(context, shown, x, y, (a << 24) | (core.getRGB() & 0xFFFFFF));
                }
                case Extrude -> {
                    for (int d = 8; d >= 1; d--) {
                        Color sh = mixColor(color, Color.BLACK, 0.45f + 0.05f * d);
                        fr.drawString(context, shown, x + d * 0.3f, y + d * 0.3f, (a << 24) | (sh.getRGB() & 0xFFFFFF));
                    }
                    fr.drawString(context, shown, x, y, main);
                }
                case ColorOutline -> {
                    Color edge = mixColor(color, Color.BLACK, 0.55f);
                    ringF(context, fr, shown, x, y, 0.6f, 12, (Math.round(a * 0.95f) << 24) | (edge.getRGB() & 0xFFFFFF));
                    fr.drawString(context, shown, x, y, main);
                }
                case Bubble -> {
                    thunder.hack.utility.render.Render2DEngine.drawRoundSmooth(context, x - 4f, y - 3.5f, sw + 8f, LINE_H + 5f, 4.5f,
                            new Color(10, 10, 14, Math.round(a * 0.7f)));
                    fr.drawString(context, shown, x, y, main);
                }
                case Glass -> {
                    float bx = x - 4f, by = y - 3.5f, bw = sw + 8f, bh = LINE_H + 5f, fa = a / 255f;
                    if (!thunder.hack.utility.render.BkLiquidGlass.glass(context, bx, by, bw, bh, 4.5f,
                            thunder.hack.utility.render.BkLiquidGlass.DISTORTION, fa))
                        thunder.hack.utility.render.Render2DEngine.drawRoundSmooth(context, bx, by, bw, bh, 4.5f, new Color(20, 20, 26, Math.round(a * 0.6f)));
                    thunder.hack.utility.render.Render2DEngine.drawRoundSmooth(context, bx, by, bw, bh, 4.5f, new Color(12, 12, 12, Math.round(a * 0.3f)));
                    fr.drawString(context, shown, x + 0.5f, y + 0.5f, Math.round(a * 0.5f) << 24);
                    fr.drawString(context, shown, x, y, main);
                }
            }
        } finally {
            m.popMatrix();
        }
    }

    /** Copies of the text round a circle of {@code r}: an even outline. */
    private static void ringF(DrawContext context, thunder.hack.gui.font.FontRenderer fr, String s, float x, float y, float r, int steps, int argb) {
        for (int k = 0; k < steps; k++) {
            double ang = Math.PI * 2 * k / steps;
            fr.drawString(context, s, x + (float) Math.cos(ang) * r, y + (float) Math.sin(ang) * r, argb);
        }
    }

    /** A soft glow: rings of faint copies growing outward, each fainter than the one inside it. */
    private static void bloom(DrawContext context, thunder.hack.gui.font.FontRenderer fr, String s, float x, float y, Color c, int a, float reach) {
        int rgb = c.getRGB() & 0xFFFFFF;
        float[] radii = {0.6f, 1.1f, 1.7f, 2.4f};
        float[] alphas = {0.22f, 0.13f, 0.08f, 0.045f};
        for (int i = 0; i < radii.length; i++) {
            int ga = Math.round(a * alphas[i]);
            if (ga <= 1) continue;
            ringF(context, fr, s, x, y, radii[i] * reach, 12, (ga << 24) | rgb);
        }
    }

    private static void ring(DrawContext context, net.minecraft.client.font.TextRenderer font, String s, int x, int y, int argb) {
        for (int ox = -1; ox <= 1; ox++)
            for (int oy = -1; oy <= 1; oy++)
                if (ox != 0 || oy != 0) context.drawText(font, s, x + ox, y + oy, argb, false);
    }

    private static Color mixColor(Color a, Color b, float t) {
        return new Color(Math.round(a.getRed() + (b.getRed() - a.getRed()) * t),
                Math.round(a.getGreen() + (b.getGreen() - a.getGreen()) * t),
                Math.round(a.getBlue() + (b.getBlue() - a.getBlue()) * t));
    }

    /** Overshoots a little past 1 before settling - the pop of a word landing. */
    private static float easeOutBack(float t) {
        float c1 = 1.70158f, c3 = c1 + 1f, u = t - 1f;
        return 1f + c3 * u * u * u + c1 * u * u;
    }

    private static float easeOutCubic(float t) {
        float u = 1f - t;
        return 1f - u * u * u;
    }

    private void status(DrawContext context, String text) {
        // removed on request: no "TextInMinecraft: ..." line at the top of the screen
    }
}
