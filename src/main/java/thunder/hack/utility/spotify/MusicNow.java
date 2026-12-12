package thunder.hack.utility.spotify;

import thunder.hack.utility.NowPlaying;
import thunder.hack.utility.Smtc;
import thunder.hack.utility.Timer;

/**
 * What is playing right now, and where in the track - the one reader both the world lyrics and the island use.
 *
 * <p>The sources, in order of how much they know: Spotify's API (a real position), the system media session
 * (also a real position, and no login needed), then a window title (a name and nothing else, so the position
 * has to be measured from the moment the title changed).
 *
 * <p>The state is static because there is one song playing: two readers would double the polling of every
 * window on the desktop and could disagree about the position by a frame.
 */
public final class MusicNow {
    private MusicNow() {
    }

    public record Track(String key, String title, String artist, long position, long duration) {
    }

    /** The last track a source actually reported, when that was, and where the song was at that moment. */
    private static Track held;
    private static long heldAt;
    private static long heldPosition;

    /* Window-title source: the OS reports no position, so the elapsed time is measured from the moment the
     * title changed. Polled once a second - NowPlaying.current() scans every window on the desktop. */
    private static final Timer windowPoll = new Timer();
    private static String windowKey = "";
    private static long windowStart;

    /**
     * The track for this frame, with a short hold on the last one that was seen.
     *
     * <p>Every source here is a window or a media session, and both blink out for reasons that have nothing to
     * do with the song: Spotify hides its window when it is minimised to the tray, a browser tab drops its
     * media session while it is in the background, the session cache is rebuilt. Without the hold the lyrics
     * vanish for those frames, which is what "it only works while Spotify is the window behind the game" was.
     * A track seen in the last two minutes is kept and its position advanced locally.
     */
    public static Track read() {
        Track live = source();
        if (live != null) {
            held = live;
            heldAt = System.currentTimeMillis();
            heldPosition = live.position();
            return live;
        }

        if (held == null) return null;
        long elapsed = System.currentTimeMillis() - heldAt;
        // A track with a known length can be held for two minutes and still be checked against its own end;
        // one without (a window title) has no end to check, so it gets a much shorter leash instead.
        long limit = held.duration() > 0 ? 120_000L : 30_000L;
        if (elapsed > limit) {
            held = null;
            return null;
        }
        long position = heldPosition + elapsed;
        // Past the end of a track that has a length the song is over - holding it would freeze the last line.
        if (held.duration() > 0 && position > held.duration()) {
            held = null;
            return null;
        }
        return new Track(held.key(), held.title(), held.artist(), position, held.duration());
    }

    /** Forgets the track - used when nothing should be shown for a moment (a stop, a module disabled). */
    public static void reset() {
        held = null;
        windowKey = "";
    }

    /** What the sources report right now: Spotify's API, the system media session, then a window title. */
    private static Track source() {
        if (SpotifyAuth.authorised()) {
            // Tells the poller the client is on screen; without this it goes quiet after a few seconds.
            SpotifyPlayer.touch(900L);
            SpotifyPlayer.Snapshot snapshot = SpotifyPlayer.state();
            // A login is not a promise that Spotify is the thing playing: fall through to the system session.
            if (snapshot.present() && !snapshot.title().isBlank()) {
                return new Track(snapshot.trackId(), snapshot.title(), snapshot.artist(),
                        snapshot.progressMs(), snapshot.durationMs());
            }
        }

        // Windows' media session: a real position without any Spotify login, so the highlight follows what is
        // actually heard instead of a stopwatch that started when the title changed.
        Smtc.Snapshot system = Smtc.current();
        if (system != null && !system.title().isBlank()) {
            return new Track(system.title() + " - " + system.artist(), system.title(), system.artist(),
                    system.positionMs(), system.duration());
        }

        if (windowPoll.passedMs(1000L)) {
            windowPoll.reset();
            NowPlaying.Track found = NowPlaying.current();
            String key = found == null ? "" : found.artist() + " - " + found.title();
            if (!key.equals(windowKey)) {
                windowKey = key;
                windowStart = System.currentTimeMillis();
            }
        }
        if (windowKey.isEmpty()) return null;

        int split = windowKey.indexOf(" - ");
        String artist = split < 0 ? "" : windowKey.substring(0, split);
        String title = split < 0 ? windowKey : windowKey.substring(split + 3);
        return new Track(windowKey, title, artist, System.currentTimeMillis() - windowStart, 0L);
    }
}
