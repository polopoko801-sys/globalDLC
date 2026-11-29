package thunder.hack.gui.mainmenu;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import thunder.hack.core.manager.client.ConfigManager;

/**
 * Movie wallpapers: a clip dropped into the backgrounds folder is turned into the very same
 * {@code (frames, delays)} pair an animated GIF produces, so the whole menu pipeline - thumbnail, crossfade,
 * looping playback in {@link MenuBackground} - keeps working untouched.
 *
 * <h2>Why ffmpeg</h2>
 * Minecraft ships no video decoder, and every pure-Java one is either far too slow for a 60 FPS background or
 * hundreds of megabytes of bundled natives. {@code ffmpeg} already reads every format anyone would drop in
 * (mp4, webm, mkv, mov, avi). When the machine has none, the client fetches a single-file build into
 * {@code GlobalDLC/misc/bin} the first time a clip is actually opened - nobody has to install anything, see
 * {@link #ensureBinary()}. Only a download that failed leaves a card saying so instead of decoding forever.
 *
 * <h2>Extraction happens once per clip</h2>
 * The first seconds of the clip are dumped as PNGs into {@code GlobalDLC/misc/backgrounds_cache/<clip>/} and
 * reused afterwards; a {@code done.txt} carrying the movie's timestamp is what makes an edited file re-extract.
 * Extraction runs on the wallpaper pool thread (it can take a second per clip), never on the render thread.
 *
 * <h2>Memory is the real limit</h2>
 * Every frame becomes a GPU texture and lives there while the wallpaper is up, so the clip is scaled inside
 * a {@link #MAX_WIDTH}x{@link #MAX_HEIGHT} box and cut to as many seconds at {@link #FPS} as its own
 * {@link #VIDEO_BUDGET_BYTES} holds - not a fixed length, because at a smaller size more of the clip fits and
 * the menu should show it. A long clip therefore plays its opening looped, which is what a menu background
 * wants anyway.
 */
final class VideoFrames {
    private VideoFrames() {
    }

    /** Extensions the wallpaper scan treats as clips. */
    static final String[] VIDEO_EXTENSIONS = {".mp4", ".webm", ".mkv", ".mov", ".avi", ".m4v"};

    static boolean isVideo(String fileName) {
        if (fileName == null) return false;
        String lower = fileName.toLowerCase(Locale.ROOT);
        return Arrays.stream(VIDEO_EXTENSIONS).anyMatch(lower::endsWith);
    }

    /**
     * Frames per second of the extracted clip; also the playback rate in the menu.
     *
     * <p>Every frame is a GPU texture held for as long as the clip is the wallpaper, so resolution, frame rate
     * and length compete for the same memory. At 1280x720 one frame is 3.7 MB and {@link #VIDEO_BUDGET_BYTES}
     * leaves room for about 88 of them - twenty-four frames a second for three and a half seconds. The clip is
     * cut to whatever fits and no more (see {@link #secondsThatFit()}), which is why the length is derived
     * rather than written down: at a lower resolution more seconds would fit, and the menu should use them.
     *
     * <p>The earlier 800x450 was what made the menu's video look soft - it is upscaled two and a half times to
     * fill a 1080p window - and 15 fps over 14 seconds overflowed the budget so the stride halved it again
     * into a slideshow. Sharpness is what the eye notices here, so it wins over length.
     */
    private static final int FPS = 24;
    /** Upper bound on the part of a clip that is kept, whatever the budget would allow. */
    private static final int MAX_SECONDS = 12;
    /** Every frame is scaled inside this box, aspect kept - 1600x900 stays sharp when stretched to 1080p. */
    private static final int MAX_WIDTH = 1600;
    private static final int MAX_HEIGHT = 900;
    /**
     * How much video memory one clip may take.
     *
     * <p>Deliberately larger than the GIF budget: a still-ish GIF is a few dozen frames, while a clip needs
     * enough frames to play at thirty a second. Four hundred megabytes holds three seconds of 720p, which is
     * the most that is worth spending on a menu that also has the world or another screen behind it.
     */
    private static final long VIDEO_BUDGET_BYTES = 512L * 1024 * 1024;
    /** ffmpeg must answer within this long, or the clip is treated as unreadable. */
    private static final long EXTRACT_TIMEOUT_S = 180L;

    private static final File CACHE = new File(ConfigManager.MISC_FOLDER, "backgrounds_cache");

    /**
     * A copy of ffmpeg that lives in the player's own folder.
     *
     * <p>Most Windows machines have no ffmpeg and no idea they are missing one - and adding it to PATH is not
     * something a game can do to a session it did not start. {@code GlobalDLC/misc/bin/ffmpeg.exe} is the one
     * place the client can look that needs no installation and no administrator, so when nothing on PATH
     * answers the client fetches that one file itself (see {@link #ensureBinary()}). A system-wide ffmpeg on
     * PATH is still used when it exists, and the fetched copy is only ever consulted after the probe fails.
     */
    private static final boolean WINDOWS = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    private static final File LOCAL_BINARY = new File(ConfigManager.MISC_FOLDER, WINDOWS ? "bin/ffmpeg.exe" : "bin/ffmpeg");

    private static String binary() {
        return LOCAL_BINARY.isFile() ? LOCAL_BINARY.getAbsolutePath() : "ffmpeg";
    }

    /**
     * Where the one-file ffmpeg build comes from - the same small static binaries the ffbinaries tool hands
     * out, so no zip of documentation and source follows the executable through the download.
     */
    private static String downloadUrl() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        String platform = os.contains("win") ? "win-64" : os.contains("mac") ? "osx-64" : "linux-64";
        return "https://github.com/ffbinaries/ffbinaries-prebuilt/releases/download/v6.1/ffmpeg-6.1-"
                + platform + ".zip";
    }

    record Result(List<BufferedImage> frames, int[] delaysMs) {
    }

    /* ------------------------------------------------------------------ */
    /* ffmpeg presence                                                     */
    /* ------------------------------------------------------------------ */

    private static volatile Boolean ffmpeg;
    private static boolean probing;

    /**
     * Whether {@code ffmpeg} runs here, or could be fetched on demand. Asked from the render thread, so the
     * probe itself goes to a daemon thread: until it answers, the answer is an optimistic "yes", which shows
     * "loading..." for a moment instead of freezing a frame or flashing a wrong "needs ffmpeg" at startup.
     */
    static boolean available() {
        if (LOCAL_BINARY.isFile()) return true;              // fetched on an earlier run: no probe needed
        Boolean known = ffmpeg;
        if (known != null) return known;

        synchronized (VideoFrames.class) {
            if (ffmpeg != null) return ffmpeg;
            if (probing) return true;
            probing = true;
        }

        Thread probe = new Thread(() -> {
            // Nothing to answer for yet: the binary is missing and {@link #ensureBinary()} has not fetched it.
            // Claiming "no" here would be honest but needlessly pessimistic - the clip that caused this probe
            // starts the download itself, and only a failed download makes the cards say "needs ffmpeg".
            ffmpeg = probeBinary();
        }, "Gombal-Ffmpeg-Probe");
        probe.setDaemon(true);
        probe.start();
        return true;
    }

    /** Runs {@code ffmpeg -version} against one candidate and reports whether it is a working binary. */
    private static boolean probeCandidate(String command) {
        try {
            Process process = new ProcessBuilder(command, "-version").redirectErrorStream(true).start();
            byte[] out = process.getInputStream().readAllBytes();  // drain, or a verbose build can block
            boolean ok = process.waitFor(10L, TimeUnit.SECONDS) && process.exitValue() == 0 && out.length > 0;
            if (!ok) process.destroyForcibly();
            return ok;
        } catch (Throwable ignored) {
            // Not installed, not on PATH, or blocked by policy - all the same to us: no movies.
            return false;
        }
    }

    /** Blocks until the question has a real answer: the fetched copy first, then whatever PATH offers. */
    private static boolean probeBinary() {
        if (LOCAL_BINARY.isFile() && probeCandidate(LOCAL_BINARY.getAbsolutePath())) return true;
        return probeCandidate("ffmpeg");
    }

    /* ------------------------------------------------------------------ */
    /* Fetching a copy of ffmpeg                                           */
    /* ------------------------------------------------------------------ */

    /** "ffmpeg 42%" while the binary downloads, null when nothing is being fetched. */
    private static volatile String installNote;
    private static boolean installTried;

    static String installNote() {
        return installNote;
    }

    /**
     * Makes sure some ffmpeg can run, fetching the client's own copy if the machine has none.
     *
     * <p>Called from the wallpaper pool thread (never the render thread), so a sixty megabyte download is
     * allowed to take its time while the menu keeps drawing the panorama. Only one attempt per session: a
     * machine that is offline, or behind something that blocks the download, must not retry on every clip -
     * the cards say "needs ffmpeg" and that is the end of it until the game restarts.
     */
    private static boolean ensureBinary() {
        if (probeBinary()) {
            ffmpeg = true;
            return true;
        }
        if (!install()) return false;
        boolean ok = probeCandidate(binary());
        ffmpeg = ok;
        return ok;
    }

    /**
     * Downloads the one-file build into {@code misc/bin}. False when it could not be fetched or unpacked.
     *
     * <p>Synchronised on purpose: two clips opened at once must not fetch the same sixty megabytes twice, so
     * the second caller waits out the first download and then finds the binary it left behind.
     */
    private static synchronized boolean install() {
        if (installTried) return LOCAL_BINARY.isFile();
        installTried = true;

        File zip = new File(ConfigManager.TEMP_FOLDER, "ffmpeg-download.zip");
        installNote = "ffmpeg 0%";
        try {
            if (!fetch(downloadUrl(), zip)) return false;
            return unpack(zip, LOCAL_BINARY);
        } catch (Throwable t) {
            return false;
        } finally {
            zip.delete();
            installNote = null;
        }
    }

    /** Streams the archive to disk, publishing its progress so the gallery card can show something moving. */
    private static boolean fetch(String url, File out) throws Exception {
        if (!out.getParentFile().isDirectory() && !out.getParentFile().mkdirs()) return false;

        HttpClient http = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NORMAL)          // GitHub answers 302 to the asset host
                .connectTimeout(Duration.ofSeconds(10))
                .build();
        HttpResponse<InputStream> response = http.send(
                HttpRequest.newBuilder(URI.create(url))
                        .header("User-Agent", "GlobalDLC")
                        .timeout(Duration.ofMinutes(5))
                        .build(),
                HttpResponse.BodyHandlers.ofInputStream());
        if (response.statusCode() != 200) return false;

        long total = response.headers().firstValueAsLong("content-length").orElse(-1L);
        try (InputStream in = response.body();
             OutputStream os = new BufferedOutputStream(Files.newOutputStream(out.toPath()))) {
            byte[] buffer = new byte[64 * 1024];
            long done = 0;
            int read;
            while ((read = in.read(buffer)) > 0) {
                os.write(buffer, 0, read);
                done += read;
                installNote = total > 0
                        ? "ffmpeg " + Math.min(100, done * 100 / total) + "%"
                        : "ffmpeg " + (done >> 20) + " MB";
            }
        }
        return out.length() > 1_000_000;
    }

    /** Pulls just the executable out of the archive - the bundled documentation is not worth the disk. */
    private static boolean unpack(File zip, File target) throws Exception {
        File dir = target.getParentFile();
        if (dir != null && !dir.isDirectory() && !dir.mkdirs()) return false;
        String wanted = target.getName().toLowerCase(Locale.ROOT);

        try (ZipInputStream entries = new ZipInputStream(Files.newInputStream(zip.toPath()))) {
            ZipEntry entry;
            while ((entry = entries.getNextEntry()) != null) {
                if (entry.isDirectory()) continue;
                if (!entry.getName().toLowerCase(Locale.ROOT).endsWith(wanted)) continue;

                File part = new File(dir, target.getName() + ".part");
                Files.copy(entries, part.toPath(), StandardCopyOption.REPLACE_EXISTING);
                part.setExecutable(true);
                Files.move(part.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
                return target.isFile() && target.length() > 1_000_000;
            }
        }
        return false;
    }

    /** Clips whose extraction failed this session, so their cards say so instead of spinning on "loading". */
    private static final Set<String> FAILED = ConcurrentHashMap.newKeySet();

    static boolean failed(String fileName) {
        return FAILED.contains(fileName);
    }

    /* ------------------------------------------------------------------ */
    /* Decoding                                                            */
    /* ------------------------------------------------------------------ */

    /**
     * How many seconds of a clip are kept: as many as {@link #VIDEO_BUDGET_BYTES} holds at this resolution and
     * frame rate, never more than {@link #MAX_SECONDS}. One second is the floor, so a very large budget-to-
     * frame ratio can never produce an empty clip.
     */
    private static int secondsThatFit() {
        long perFrame = (long) MAX_WIDTH * MAX_HEIGHT * 4L;
        int frames = (int) (VIDEO_BUDGET_BYTES / Math.max(1L, perFrame));
        return Math.clamp(frames / FPS, 1, MAX_SECONDS);
    }

    /** Every frame of the clip's opening, fitted to the same memory budget the GIFs use. */
    static Result decode(File video) throws Exception {
        File[] pngs = ensure(video);
        if (pngs == null) throw new IllegalStateException("ffmpeg could not read " + video.getName());

        // The frames are already capped at 1280x720 and at the number that fits; the stride is the safety net
        // for a cache extracted by an older build with a bigger budget. Frame dropping is decided here rather
        // than in GifFrames: a clip is allowed twice the memory a GIF gets, so the shared budget would have
        // cut every clip in half for no reason.
        long perFrame = (long) MAX_WIDTH * MAX_HEIGHT * 4L;
        int stride = 1;
        while (perFrame * (pngs.length / (long) stride) > VIDEO_BUDGET_BYTES) stride++;
        int delay = Math.max(20, Math.round(1000f / FPS) * stride);

        List<BufferedImage> frames = new ArrayList<>(pngs.length / stride + 1);
        for (int i = 0; i < pngs.length; i += stride) {
            BufferedImage frame = ImageIO.read(pngs[i]);
            if (frame != null) frames.add(frame);
        }
        if (frames.isEmpty()) throw new IllegalStateException("no frames of " + video.getName());

        int[] delays = new int[frames.size()];
        Arrays.fill(delays, delay);
        return new Result(frames, delays);
    }

    /** One frame from the middle of the clip - the gallery card's poster. */
    static BufferedImage posterFrame(File video) {
        try {
            File[] pngs = ensure(video);
            if (pngs == null || pngs.length == 0) return null;
            return ImageIO.read(pngs[pngs.length / 2]);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * The clip's frames on disk, extracted (or refreshed) if needed. Synchronised per clip: a card thumbnail
     * and the applied wallpaper can ask for the same brand-new file at the same time, and neither should run
     * ffmpeg twice while the other waits.
     */
    private static File[] ensure(File video) throws Exception {
        File dir = new File(CACHE, cacheKey(video));
        File marker = new File(dir, "done.txt");
        if (marker.isFile() && marker.lastModified() >= video.lastModified()) {
            File[] pngs = framesOf(dir);
            if (pngs.length > 0) return pngs;
        }

        synchronized (("video:" + dir.getAbsolutePath()).intern()) {
            if (marker.isFile() && marker.lastModified() >= video.lastModified()) {
                File[] pngs = framesOf(dir);
                if (pngs.length > 0) return pngs;
            }

            FAILED.remove(video.getName());
            dropStaleDirs(video, dir);
            // No ffmpeg on this machine? Fetch the client's own copy first - this is the first moment the
            // clip is actually wanted, so the download is never paid for by someone who only browses GIFs.
            if (!ensureBinary() || !extract(video, dir)) {
                FAILED.add(video.getName());
                return null;
            }

            File[] pngs = framesOf(dir);
            if (pngs.length == 0) {
                FAILED.add(video.getName());
                return null;
            }
            Files.writeString(marker.toPath(), String.valueOf(video.lastModified()), StandardCharsets.UTF_8);
            return pngs;
        }
    }

    /** Runs ffmpeg on the clip, into {@code dir}. Off the render thread; this is the slow part. */
    private static boolean extract(File video, File dir) {
        if (!dir.exists() && !dir.mkdirs()) return false;
        // Frames from an older version of the same clip are misleading - drop them before re-extracting.
        File[] stale = framesOf(dir);
        for (File old : stale) old.delete();

        try {
            Process process = new ProcessBuilder(
                    binary(), "-y", "-v", "error",
                    "-i", video.getAbsolutePath(),
                    "-t", String.valueOf(secondsThatFit()),
                    "-an", "-sn",                                  // a background shows no sound or subtitles
                    "-vf", "fps=" + FPS + ",scale=" + MAX_WIDTH + ":" + MAX_HEIGHT
                            + ":force_original_aspect_ratio=decrease",
                    "-frames:v", String.valueOf(FPS * secondsThatFit()),
                    new File(dir, "f%04d.png").getAbsolutePath())
                    .redirectErrorStream(true)
                    .start();

            process.getInputStream().readAllBytes();               // drain: a full pipe would deadlock ffmpeg
            if (!process.waitFor(EXTRACT_TIMEOUT_S, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return false;
            }
            return process.exitValue() == 0;
        } catch (Throwable t) {
            // No ffmpeg, a broken clip, an unreadable codec - all of them just mean "this card cannot play".
            return false;
        }
    }

    private static File[] framesOf(File dir) {
        File[] pngs = dir.listFiles((d, n) -> n.toLowerCase(Locale.ROOT).endsWith(".png"));
        if (pngs == null) return new File[0];
        Arrays.sort(pngs, Comparator.comparing(File::getName));   // f0001.png ... f0199.png sorts by name
        return pngs;
    }

    /**
     * The folder name carries the movie's timestamp, so editing a clip leaves its old frames behind under an
     * older folder. Those are cleared here - the cache must not grow every time a file is re-saved.
     */
    private static void dropStaleDirs(File video, File keep) {
        String prefix = video.getName().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9._-]", "_") + "_";
        File[] siblings = CACHE.listFiles((d, n) -> n.startsWith(prefix) && !n.equals(keep.getName()));
        if (siblings == null) return;
        for (File dir : siblings) {
            for (File frame : framesOf(dir)) frame.delete();
            new File(dir, "done.txt").delete();
            dir.delete();
        }
    }

    /** A cache folder per clip, so two clips named alike in different states never share frames. */
    private static String cacheKey(File video) {
        return video.getName().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9._-]", "_")
                + "_" + video.lastModified();
    }
}
