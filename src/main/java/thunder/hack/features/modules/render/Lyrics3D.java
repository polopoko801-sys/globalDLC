package thunder.hack.features.modules.render;

import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;
import thunder.hack.features.modules.Module;
import thunder.hack.setting.Setting;
import thunder.hack.utility.Smtc;
import thunder.hack.utility.render.Render3DEngine;
import thunder.hack.utility.spotify.Lyrics;
import thunder.hack.utility.spotify.MusicNow;
import thunder.hack.lyrics3d.Lyrics3DClient;
import thunder.hack.lyrics3d.systems.event.impl.render.Render3DEvent;
import thunder.hack.lyrics3d.systems.modules.impl.BaseModule;
import thunder.hack.lyrics3d.utility.render.lyrics.*;
import thunder.hack.lyrics3d.utility.sounds.LyricsTimeline;
import thunder.hack.lyrics3d.utility.sounds.LyricsWordReveal;
import thunder.hack.lyrics3d.utility.sounds.SyncedLyrics;

import java.util.*;

/**
 * The song's words drawn in the world with Lyrics3D's own MSDF renderer - the port that replaces
 * TextInMinecraft.
 *
 * <p>Everything below the module is BK's engine: the MSDF atlas and shader, the layout, the entrance/exit/word
 * animation stacks, the history of past verses, the Scattered display where every short piece of a line is
 * placed at its own spot around the view, and the comets. This class is only the part that feeds it: it reads
 * the track from {@link MusicNow} and the timing from {@link Lyrics}, builds the same {@link SyncedLyrics} the
 * original gets from its music tracker, and walks the verse timeline frame by frame.
 *
 * <p><b>Settings.</b> The original exposes about eighty options through its own click GUI, which we do not
 * port. The engine keeps all of them with its own defaults, and the handful that matter in game are mirrored
 * from this module's settings every frame: display mode, distance, height, size, follow, face, through-walls,
 * offset and comets. The rest (colours, gradients, outline, glow, presets, history depth) stay at BK's values
 * and can be changed in code on {@link #options}.
 */
public class Lyrics3D extends Module {
    public Lyrics3D() {
        super("Lyrics3D", Category.RENDER);
    }

    public enum Mode {FullVerse, WordByWord, Scattered}

    private final Setting<Mode> mode = new Setting<>("Mode", Mode.FullVerse);
    private final Setting<Float> distance = new Setting<>("Distance", 6f, 2f, 14f);
    private final Setting<Float> height = new Setting<>("Height", 0.6f, -2f, 4f);
    private final Setting<Float> size = new Setting<>("Size", 100f, 50f, 200f);
    private final Setting<Boolean> follow = new Setting<>("Follow", true);
    private final Setting<Boolean> face = new Setting<>("Face", true);
    private final Setting<Boolean> throughWalls = new Setting<>("ThroughWalls", false);
    private final Setting<Integer> offset = new Setting<>("Offset", 0, -30000, 30000);
    private final Setting<Boolean> comets = new Setting<>("Comets", false);

    /** Owner of the ported options; the engine only asks it for settings we do not use. */
    private static final class Owner extends BaseModule {
    }

    private final Owner owner = new Owner();
    private final LyricsOptions options = new LyricsOptions(owner, this::replay);
    private final LyricsRenderer renderer = new LyricsRenderer();
    private final Deque<LyricsVerse> history = new ArrayDeque<>();

    private ClientWorld world;
    private String track = "";
    private LyricsTimeline.Cue cue;
    private LyricsVerse current, previous;
    private long lastNanos, lastPosition, pauseStart;
    private float entryDelay;

    private SyncedLyrics synced = SyncedLyrics.EMPTY;
    private String syncedKey = "";

    /* Scattered display state. */
    private static final float[][] SLOTS = {{.28f, .36f}, {.72f, .32f}, {.38f, .64f}, {.64f, .58f}, {.24f, .52f}, {.56f, .42f}};
    private static final int MAX_PIECES = 10;
    private static final long PIECE_HOLD_MS = 350, WORD_LEAD_MS = 250;
    private static final float WORD_REVEAL_MS = 360, BOB = .06f, BOB_PERIOD = .9f;
    private final List<LyricsVerse> pieces = new ArrayList<>();
    private final ArrayDeque<LyricsPieces.Piece> pending = new ArrayDeque<>();
    private final Random random = new Random();
    private final LyricsComets skyComets = new LyricsComets();
    private LyricsTimeline.Cue pieceLine;
    private int lastSlot = -1;

    /** What the engine needs from a frame of playback, whatever source it came from. */
    private record Playback(String track, long positionMs, long durationMs, boolean playing, SyncedLyrics lyrics) {
    }

    @Override
    public void onEnable() {
        clear();
    }

    @Override
    public void onDisable() {
        onWorldChanged();
    }

    public thunder.hack.lyrics3d.utility.render.lyrics.LyricsOptions getLyricsOptions() { return options; }

    private void replay() {
        clear();
    }

    private void clear() {
        current = previous = null;
        history.clear();
        pieces.clear();
        pending.clear();
        pieceLine = null;
        skyComets.reset();
        cue = null;
        track = "";
        lastNanos = lastPosition = pauseStart = 0;
        entryDelay = 0;
    }

    private void onWorldChanged() {
        clear();
        world = null;
        renderer.close();
    }

    /* ------------------------------------------------------------------ */
    /* Frame                                                               */
    /* ------------------------------------------------------------------ */

    @Override
    public void onRender3D(MatrixStack matrices) {
        if (fullNullCheck() || mc.world == null) return;

        Render3DEvent event = new Render3DEvent(matrices, new Matrix4f(Render3DEngine.lastProjMat),
                mc.gameRenderer.getCamera().getCameraPos(), new Quaternionf(mc.gameRenderer.getCamera().getRotation()));
        try {
            renderFrame(event);
        } catch (RuntimeException error) {
            Lyrics3DClient.LOGGER.error("Lyrics 3D renderer disabled; toggle the module to retry", error);
            onWorldChanged();
        }
    }

    private void renderFrame(Render3DEvent event) {
        if (world != mc.world) {
            onWorldChanged();
            world = mc.world;
        }
        syncOptions();

        long now = System.nanoTime();
        double dt = lastNanos == 0 ? 0 : (now - lastNanos) / 1e9;

        Playback playback = playback();
        if (playback == null) {
            clear();
            return;
        }

        boolean seek = lastNanos != 0 && (playback.positionMs() < lastPosition - 500
                || playback.positionMs() - lastPosition > (now - lastNanos) / 1_000_000 + 1500);
        boolean reset = !track.equals(playback.track()) || seek;
        if (reset) {
            current = previous = null;
            history.clear();
            cue = null;
            pauseStart = 0;
            track = playback.track();
        }
        lastPosition = playback.positionMs();
        lastNanos = now;

        if (comets.getValue()) {
            skyComets.render(event, 8, options.cometColor.getColor(), options.cometSize.getCurrentValue() / 100,
                    options.opacity.getCurrentValue() / 100);
        } else {
            skyComets.reset();
        }

        if (options.scattered()) {
            current = previous = null;
            history.clear();
            cue = null;
            renderPieces(event, playback, now, reset);
            return;
        }
        if (!pieces.isEmpty() || !pending.isEmpty()) {
            pieces.clear();
            pending.clear();
            pieceLine = null;
        }

        LyricsTimeline.Cue next = playback.playing()
                ? LyricsTimeline.at(playback.lyrics(), playback.positionMs(), offset.getValue(), playback.durationMs())
                : null;
        if (next == null) {
            if (pauseStart == 0) pauseStart = now;
            if (now - pauseStart >= 300_000_000L) {
                current = previous = null;
                history.clear();
                cue = null;
            }
        } else {
            pauseStart = 0;
            if (!Objects.equals(cue, next)) {
                previous = null;
                entryDelay = 0;
                if (current != null) {
                    current.retired = now;
                    current.retiredAlpha = options.entryAt((now - current.born) / 1e6f - entryDelay, current.entranceMs).alpha();
                    current.settledEnd = current.visibleEnd;
                    current.wordProgress = 1;
                    if (options.historyCount.getCurrentValue() > 0) history.addFirst(current);
                    else {
                        previous = current;
                        entryDelay = Math.min(options.exitDurationMs(),
                                Math.min(options.entryDurationMs() * .32f, (next.endMs() - next.startMs()) * .15f));
                    }
                }
                cue = next;
                current = place(event, next, now);
            }
        }

        while (history.size() > (int) options.historyCount.getCurrentValue()) history.removeLast();
        history.removeIf(v -> (now - v.retired) / 1e9 >= options.historyTime.getCurrentValue());

        var camera = event.getCameraPos();
        Vector3d eye = new Vector3d(camera.x, camera.y, camera.z);
        if (current != null) {
            layout(current);
            current.scale = current.baseScale * options.size.getCurrentValue() / 100;
            if (pauseStart == 0) {
                if (options.follow.isEnabled()) current.pose.follow(target(event, current.layout), true, dt, options.smoothing.getCurrentValue());
                current.pose.face(eye, options.face.isEnabled());
                var f = LyricsWordReveal.frame(current.wordEnds, current.cue.wordMs(), current.cue.startMs(), current.cue.endMs(),
                        playback.positionMs() + (long) offset.getValue(), options.revealPercent.getCurrentValue() / 100.,
                        options.wordGap.getCurrentValue(), options.wordDurationMs());
                boolean reveal = !LyricsOptions.is(options.display, "full_verse");
                current.visibleEnd = reveal ? f.visibleEnd() : Integer.MAX_VALUE;
                current.settledEnd = reveal ? f.settledEnd() : Integer.MAX_VALUE;
                current.wordProgress = reveal ? 1 - (float) Math.cbrt(1 - f.progress()) : 1;
            }
        }

        List<LyricsRenderer.Draw> draws = new ArrayList<>(4);
        float pause = pauseStart == 0 ? 1 : 1 - LyricsAnimation.ease((now - pauseStart) / 300_000_000f);
        int rank = history.size();
        for (var it = history.descendingIterator(); it.hasNext(); ) {
            var v = it.next();
            layout(v);
            v.scale = v.baseScale * options.size.getCurrentValue() / 100;
            v.pose.face(eye, options.face.isEnabled());
            float age = (now - v.retired) / 1e6f, life = options.historyTime.getCurrentValue() * 1000;
            float exitMs = Math.min(options.exitDurationMs(), life);
            var effect = options.exitAt(Math.max(0, age - (life - exitMs)), exitMs);
            draws.add(new LyricsRenderer.Draw(v, effect,
                    pause * v.retiredAlpha * options.historyAlpha.getCurrentValue() / 100,
                    rank-- * options.historyOffset.getCurrentValue() * LyricsAnimation.ease(age / 400)));
        }
        if (previous != null) {
            layout(previous);
            previous.pose.face(eye, options.face.isEnabled());
            float elapsed = (now - previous.retired) / 1e6f;
            if (elapsed >= entryDelay) previous = null;
            else draws.add(new LyricsRenderer.Draw(previous, options.exitAt(elapsed, entryDelay), pause * previous.retiredAlpha, 0));
        }
        if (current != null && previous == null) {
            draws.add(new LyricsRenderer.Draw(current,
                    options.entryAt((now - current.born) / 1e6f - entryDelay, current.entranceMs), pause, 0));
        }

        renderer.render(event, draws, options, now / 1e9);
    }

    /** Mirrors this module's settings into the engine's options. */
    private void syncOptions() {
        options.throughWalls.enabled(throughWalls.getValue());
        options.distance.setCurrentValue(distance.getValue());
        options.height.setCurrentValue(height.getValue());
        options.size.setCurrentValue(size.getValue());
        options.follow.enabled(follow.getValue());
        options.face.enabled(face.getValue());
        options.comets.enabled(comets.getValue());
        switch (mode.getValue()) {
            case FullVerse -> LyricsOptions.select(options.display, "full_verse");
            case WordByWord -> LyricsOptions.select(options.display, "word_by_word");
            case Scattered -> LyricsOptions.select(options.display, "scattered");
        }
    }

    /* ------------------------------------------------------------------ */
    /* Playback                                                            */
    /* ------------------------------------------------------------------ */

    private Playback playback() {
        MusicNow.Track now = MusicNow.read();
        if (now == null) return null;

        SyncedLyrics lyrics = syncedFor(now);
        long duration = now.duration();
        if (duration <= 0L && lyrics.isSynced() && !lyrics.isEmpty())
            duration = lyrics.getLines().get(lyrics.getLines().size() - 1).timeMs() + 8000L;

        Smtc.Snapshot session = Smtc.current();
        boolean playing = session != null ? session.playing() : true;
        return new Playback(now.key(), now.position(), duration, playing, lyrics);
    }

    /**
     * The ported {@link SyncedLyrics} built from this client's lyric cache.
     *
     * <p>Converted once per track: the engine asks for the active line every frame, and rebuilding the list
     * from scratch each time would allocate the whole song sixty times a second.
     */
    private SyncedLyrics syncedFor(MusicNow.Track now) {
        String key = now.key();
        if (key.equals(syncedKey)) return synced;

        Lyrics.Track source = Lyrics.get(now.title(), now.artist(), now.duration());
        List<SyncedLyrics.LyricLine> lines = new ArrayList<>();
        boolean timed = false;
        if (source != null && source.found()) {
            for (Lyrics.Line line : source.lines()) {
                if (line.text() == null || line.text().isBlank()) continue;
                lines.add(new SyncedLyrics.LyricLine(line.atMs(), line.text()));
                if (line.atMs() > 0) timed = true;
            }
        }
        syncedKey = key;
        synced = new SyncedLyrics(lines, timed);
        return synced;
    }

    /* ------------------------------------------------------------------ */
    /* Scattered display                                                   */
    /* ------------------------------------------------------------------ */

    private void renderPieces(Render3DEvent event, Playback playback, long now, boolean reset) {
        long position = playback.positionMs() + offset.getValue();
        float exitMs = Math.max(100, options.exitDurationMs());
        if (reset) {
            pending.clear();
            pieceLine = null;
            leaveAll(now);
        }

        LyricsTimeline.Cue line = playback.playing()
                ? LyricsTimeline.at(playback.lyrics(), playback.positionMs(), offset.getValue(), playback.durationMs()) : null;
        if (line == null) {
            if (pauseStart == 0) pauseStart = now;
            if (now - pauseStart >= 300_000_000L) {
                pending.clear();
                pieceLine = null;
                leaveAll(now);
            }
        } else {
            pauseStart = 0;
            if (!Objects.equals(line, pieceLine)) {
                pieceLine = line;
                pending.clear();
                pending.addAll(LyricsPieces.plan(line.text(), line.startMs(), line.endMs(),
                        Math.round(options.scatterWords.getCurrentValue()), line.wordMs()));
            }
            while (!pending.isEmpty() && pending.peekFirst().spawnMs() <= position) spawn(event, pending.pollFirst(), line, now);
        }

        for (var v : pieces) {
            if (v.retired == 0 && line != null && position > v.lineEndMs + PIECE_HOLD_MS) v.retired = now;
            if (pauseStart == 0) reveal(v, position);
        }
        pieces.removeIf(v -> v.retired != 0 && (now - v.retired) / 1e6f >= exitMs);

        float pause = pauseStart == 0 ? 1 : 1 - LyricsAnimation.ease((now - pauseStart) / 300_000_000f);
        double seconds = now / 1e9;
        List<LyricsRenderer.Draw> draws = new ArrayList<>(pieces.size());
        for (var v : pieces) {
            if (v.anchorEye != null && v.anchorDistance > 0) {
                float k = distance.getValue() / v.anchorDistance;
                v.pose.position.set(v.anchorOffset).mul(k).add(v.anchorEye);
                v.baseScale = v.anchorScale;
            }
            layout(v);
            v.scale = v.baseScale * options.size.getCurrentValue() / 100;
            var effect = v.retired == 0 ? new LyricsAnimation.Transform(1, 1, 0, 0, 0) : options.exitAt((now - v.retired) / 1e6f, exitMs);
            draws.add(new LyricsRenderer.Draw(v, effect, pause, (float) Math.sin(seconds / BOB_PERIOD + v.bobPhase) * BOB));
        }
        renderer.render(event, draws, options, seconds);
    }

    private void leaveAll(long now) {
        for (var v : pieces) if (v.retired == 0) v.retired = now;
    }

    /** Words of a piece appear one by one at their song times. */
    private static void reveal(LyricsVerse v, long position) {
        int shown = -1;
        for (int i = 0; i < v.wordRevealMs.length; i++) if (position + WORD_LEAD_MS >= v.wordRevealMs[i]) shown = i;
        int words = Math.min(v.wordRevealMs.length, v.wordEnds.length);
        if (shown < 0 || words == 0) {
            v.visibleEnd = v.settledEnd = -1;
            v.wordProgress = 0;
            return;
        }
        shown = Math.min(shown, words - 1);
        float progress = Math.clamp((position + WORD_LEAD_MS - v.wordRevealMs[shown]) / WORD_REVEAL_MS, 0, 1);
        v.visibleEnd = v.wordEnds[shown];
        v.settledEnd = progress >= 1 ? v.visibleEnd : shown > 0 ? v.wordEnds[shown - 1] : 0;
        v.wordProgress = progress;
    }

    private void spawn(Render3DEvent event, LyricsPieces.Piece piece, LyricsTimeline.Cue line, long now) {
        var v = new LyricsVerse(new LyricsTimeline.Cue(line.index(), piece.text(), piece.reveal()[0], line.endMs()),
                new LyricsPose(new Vector3d(), new Quaternionf()), now);
        v.piece = true;
        v.emphasisWord = piece.emphasisWord();
        v.wordRevealMs = piece.reveal();
        v.lineEndMs = line.endMs();
        v.bobPhase = random.nextFloat() * (float) (Math.PI * 2);
        v.visibleEnd = v.settledEnd = -1;
        layout(v);

        float spread = Math.clamp(options.scatterSpread.getCurrentValue() / 100 * .7f, 0, 1.75f);
        int slot = random.nextInt(SLOTS.length);
        if (slot == lastSlot) slot = (slot + 1 + random.nextInt(SLOTS.length - 1)) % SLOTS.length;
        lastSlot = slot;
        float sx = .5f + (SLOTS[slot][0] - .5f) * spread + (random.nextFloat() * 2 - 1) * .04f;
        float sy = .5f + (SLOTS[slot][1] - .5f) * spread + (random.nextFloat() * 2 - 1) * .04f;

        var projection = event.getProjectionMatrix();
        Quaternionf camera = event.getCameraRotation();
        Vector3f direction = new Vector3f((sx * 2 - 1) / projection.m00(), (1 - sy * 2) / projection.m11(), -1)
                .rotate(camera).normalize();
        Vec3d eye = event.getCameraPos();
        float d = Math.max(1.8f, distance.getValue() + (random.nextFloat() * 2 - 1) * options.scatterDepth.getCurrentValue());
        if (!throughWalls.getValue()) {
            Vec3d end = eye.add(direction.x * (d + .6), direction.y * (d + .6), direction.z * (d + .6));
            var hit = mc.world.raycast(new RaycastContext(eye, end, RaycastContext.ShapeType.VISUAL,
                    RaycastContext.FluidHandling.NONE, mc.player));
            if (hit.getType() != HitResult.Type.MISS) d = (float) Math.max(1.8, eye.distanceTo(hit.getPos()) - .6);
        }

        Vector3d origin = new Vector3d(eye.x, eye.y, eye.z);
        v.pose.position.set(eye.x + direction.x * d, eye.y + direction.y * d, eye.z + direction.z * d);
        v.pose.face(origin, true);
        float tilt = (float) Math.toRadians(options.scatterTilt.getCurrentValue());
        v.pose.rotation.rotateY((random.nextFloat() * 2 - 1) * tilt)
                .rotateX((random.nextFloat() * 2 - 1) * tilt * .43f)
                .rotateZ((random.nextFloat() * 2 - 1) * tilt * .25f);
        v.baseScale = .06f;

        Vector3f forward = new Vector3f(0, 0, -1).rotate(camera);
        Vector3d center = new Vector3d(eye.x + forward.x * d, eye.y + forward.y * d, eye.z + forward.z * d);
        for (int i = 0; i < 8 && !fits(v, origin, camera, projection); i++) {
            if (i < 5) v.pose.position.lerp(center, .3);
            else v.baseScale *= .82f;
        }

        v.anchorEye = origin;
        v.anchorOffset = new Vector3d(v.pose.position).sub(origin);
        v.anchorDistance = distance.getValue();
        v.anchorScale = v.baseScale;

        // The newest older piece stays, everything before it starts to leave: two pieces on screen.
        int live = 0;
        for (int i = pieces.size() - 1; i >= 0; i--) {
            var p = pieces.get(i);
            if (p.retired == 0 && ++live >= 2) p.retired = now;
        }
        pieces.add(v);
        while (pieces.size() > MAX_PIECES) pieces.removeFirst();
    }

    /** All four corners of the piece inside the safe screen area. */
    private boolean fits(LyricsVerse v, Vector3d eye, Quaternionf camera, Matrix4f projection) {
        float half = v.scatter != null && v.scatter.chunks.length > 0 ? v.scatter.chunks[0].halfWidth() : v.layout.width() / 2;
        float bottom = 10 * (v.emphasisWord >= 0 && options.emphasis.isEnabled() ? options.emphasisSize.getCurrentValue() / 100 : 1);
        float s = v.baseScale * options.size.getCurrentValue() / 100;
        Quaternionf inverse = new Quaternionf(camera).conjugate();
        for (int i = 0; i < 4; i++) {
            Vector3f corner = new Vector3f((i % 2 == 0 ? -half : half) * s, -(i < 2 ? 0 : bottom) * s, 0).rotate(v.pose.rotation);
            Vector3f view = new Vector3f((float) (v.pose.position.x - eye.x) + corner.x,
                    (float) (v.pose.position.y - eye.y) + corner.y,
                    (float) (v.pose.position.z - eye.z) + corner.z).rotate(inverse);
            if (view.z > -.05f) return false;
            float x = view.x * projection.m00() / -view.z, y = view.y * projection.m11() / -view.z;
            if (Math.abs(x) > .84f || Math.abs(y) > .8f) return false;
        }
        return true;
    }

    /* ------------------------------------------------------------------ */
    /* Placement                                                           */
    /* ------------------------------------------------------------------ */

    private void layout(LyricsVerse v) {
        v.ensureLayout(options, renderer.fonts.metrics(LyricsOptions.id(options.font)));
    }

    private LyricsVerse place(Render3DEvent event, LyricsTimeline.Cue cue, long now) {
        var v = new LyricsVerse(cue, new LyricsPose(new Vector3d(), new Quaternionf()), now);
        layout(v);
        var p = target(event, v.layout);
        v.pose.position.set(p);
        var camera = event.getCameraPos();
        v.pose.face(new Vector3d(camera.x, camera.y, camera.z), true);

        float d = distance.getValue();
        float clearance = (float) (p.distance(camera.x, camera.y, camera.z) / Math.max(.001, d));
        float fitWidth = options.scattered() ? 260 * options.scatterSpread.getCurrentValue() / 100 + 60 : v.layout.width();
        v.baseScale = Math.min(.025f, Math.min(1.2f * d / (Math.abs(event.getProjectionMatrix().m00()) * fitWidth),
                .42f * d / (Math.abs(event.getProjectionMatrix().m11()) * v.layout.height()))) * Math.min(1, clearance);
        v.scale = v.baseScale * options.size.getCurrentValue() / 100;
        v.entranceMs = Math.max(40, (cue.endMs() - cue.startMs()) * .45f);
        return v;
    }

    private Vector3d target(Render3DEvent event, LyricsLayout layout) {
        float d = distance.getValue();
        float h = Math.clamp(height.getValue(), -d / Math.abs(event.getProjectionMatrix().m11()) * .55f,
                d / Math.abs(event.getProjectionMatrix().m11()) * .55f);
        Vector3f anchor = new Vector3f(0, h, -d).rotate(event.getCameraRotation());
        Vec3d eye = event.getCameraPos();
        float clearance = 1;
        if (!throughWalls.getValue()) {
            float width = options.scattered() ? 260 * options.scatterSpread.getCurrentValue() / 100 + 60 : layout.width();
            float halfW = (width * .5f + 2) * .025f * options.size.getCurrentValue() / 100;
            float halfH = (layout.height() * .5f + 2) * .025f * options.size.getCurrentValue() / 100;
            for (int i = 0; i < 5; i++) {
                Vector3f ray = i == 4 ? new Vector3f(anchor)
                        : new Vector3f((i % 2 == 0 ? -1 : 1) * halfW, (i < 2 ? -1 : 1) * halfH, 0)
                        .rotate(event.getCameraRotation()).add(anchor);
                Vec3d end = eye.add(ray.x, ray.y, ray.z);
                var hit = mc.world.raycast(new RaycastContext(eye, end, RaycastContext.ShapeType.COLLIDER,
                        RaycastContext.FluidHandling.NONE, mc.player));
                if (hit.getType() != HitResult.Type.MISS)
                    clearance = Math.min(clearance, (float) (eye.distanceTo(hit.getPos()) / eye.distanceTo(end)) * .8f);
            }
        }
        anchor.mul(Math.max(.02f, clearance));
        return new Vector3d(eye.x + anchor.x, eye.y + anchor.y, eye.z + anchor.z);
    }
}
