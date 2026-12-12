package thunder.hack.utility;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.MinecraftClient;
import net.minecraft.util.Identifier;
import thunder.hack.core.manager.client.ConfigManager;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

/**
 * What Windows itself thinks is playing, read from the system media session (SMTC).
 *
 * <p><b>Why this exists.</b> The music widget could only read a <i>window title</i> without a Spotify login,
 * and a title carries no position, no length and no artwork - which is exactly why the progress bar stayed
 * empty, the elapsed time drifted from what Spotify showed, and some tracks had no cover at all. Windows,
 * however, already knows all of it: every player (the Spotify desktop app included) publishes title, artist,
 * album, position, duration, play state and the album thumbnail to its media session.
 *
 * <p><b>How.</b> Java cannot call WinRT directly, so one helper PowerShell process is started in the
 * background the first time the widget needs it. It loops every half second and writes a tiny JSON file plus
 * the artwork PNG; this class only reads those files, which keeps the render thread free and means a broken
 * helper costs a widget with no data, never a crash. Reads are throttled and the last good snapshot is kept,
 * so a half-written file is simply skipped. Position is carried forward from the snapshot's timestamp while
 * the track plays, so the bar moves smoothly between polls.
 */
public final class Smtc {
    private Smtc() {
    }

    public record Snapshot(String title, String artist, String album, long basePosition,
                           long duration, boolean playing, long stamp) {
        /** Where the track is right now, not where it was when the helper last looked. */
        public long positionMs() {
            long elapsed = playing ? System.currentTimeMillis() - stamp : 0L;
            long position = basePosition + elapsed;
            return duration > 0 ? Math.min(position, duration) : position;
        }
    }

    private static final long READ_INTERVAL_MS = 250L;
    private static final long STALE_MS = 6000L;

    private static volatile Snapshot state;
    private static boolean started;
    private static long lastRead;
    private static Identifier cover;
    private static long coverStamp;

    /** The current session, or null when nothing is playing or the helper is not available. */
    public static synchronized Snapshot current() {
        start();

        long now = System.currentTimeMillis();
        if (now - lastRead >= READ_INTERVAL_MS) {
            lastRead = now;
            read();
        }

        Snapshot snapshot = state;
        if (snapshot == null || now - snapshot.stamp() > STALE_MS) return null;
        return snapshot;
    }

    /**
     * Asks the system player to jump to {@code positionMs}.
     *
     * <p>Windows exposes the same seek the player's own bar uses, through
     * {@code TryChangePlaybackPositionAsync}; Java cannot call WinRT, so the request is dropped in a file the
     * helper polls and deletes. That makes the widget's bar seek in a browser tab exactly like it seeks Spotify.
     */
    public static void seek(long positionMs) {
        try {
            // WinRT speaks 100-nanosecond ticks; the helper reads the number straight into the call.
            Files.writeString(directory().resolve("smtc.seek"), Long.toString(Math.max(0L, positionMs) * 10_000L),
                    StandardCharsets.UTF_8);
        } catch (Throwable ignored) {
        }
    }

    /** The album art of the current session, or null when Windows has not published one. */
    public static synchronized Identifier cover() {
        Path file = directory().resolve("smtc.png");
        try {
            if (!Files.exists(file)) return null;
            long modified = Files.getLastModifiedTime(file).toMillis();
            if (cover != null && coverStamp == modified) return cover;

            var image = net.minecraft.client.texture.NativeImage.read(Files.newInputStream(file));
            Identifier id = Identifier.of("gombal", "smtc_cover");
            MinecraftClient.getInstance().getTextureManager().registerTexture(id,
                    new net.minecraft.client.texture.NativeImageBackedTexture(id::toString, image));
            cover = id;
            coverStamp = modified;
            return cover;
        } catch (Throwable ignored) {
            return cover;
        }
    }

    /* ------------------------------------------------------------------ */
    /* The helper process                                                  */
    /* ------------------------------------------------------------------ */

    private static Path directory() {
        Path dir = ConfigManager.MISC_FOLDER.toPath();
        try {
            Files.createDirectories(dir);
        } catch (Exception ignored) {
        }
        return dir;
    }

    private static void start() {
        if (started) return;
        started = true;
        try {
            Path dir = directory();
            Path script = dir.resolve("smtc.ps1");
            Files.writeString(script, SCRIPT, StandardCharsets.UTF_8);

            ProcessBuilder builder = new ProcessBuilder("powershell", "-NoProfile", "-ExecutionPolicy", "Bypass",
                    "-File", script.toString(), dir.toString());
            builder.redirectErrorStream(true);
            builder.redirectOutput(ProcessBuilder.Redirect.DISCARD);
            builder.start();
        } catch (Throwable ignored) {
            // No PowerShell (or not Windows): the widget falls back to the window title, as it always did.
        }
    }

    private static void read() {
        try {
            Path file = directory().resolve("smtc.json");
            if (!Files.exists(file)) return;

            String json = Files.readString(file, StandardCharsets.UTF_8).replace("\uFEFF", "").trim();
            if (json.isEmpty()) return;

            JsonObject o = JsonParser.parseString(json).getAsJsonObject();
            if (o.has("none") && o.get("none").getAsBoolean()) {
                state = null;
                return;
            }

            String title = string(o, "title");
            String artist = string(o, "artist");
            long reported = Math.round(number(o, "pos") * 1000.0);
            long duration = Math.round(number(o, "dur") * 1000.0);
            boolean playing = "Playing".equalsIgnoreCase(string(o, "play"));

            // Windows publishes the position only every few seconds, so accepting every report verbatim made
            // the bar jump back to whatever the player last reported - "it always says 0 seconds". When the
            // report agrees with where our carried-forward estimate already is, keep the estimate running;
            // a real jump (seek, new track) still lands because it differs by much more than this window.
            Snapshot previous = state;
            long now = System.currentTimeMillis();
            boolean sameTrack = previous != null && previous.title().equals(title)
                    && previous.artist().equals(artist);

            // A player can publish a zero length while the next track loads. Keeping the last known one
            // stops the total stamp (and the whole bar) from blinking out mid-song.
            if (sameTrack && duration <= 0) duration = previous.duration();

            if (sameTrack && playing && previous.playing()
                    && Math.abs(reported - previous.positionMs()) < 2500L) {
                // The report agrees with the estimate we have been carrying forward, so keep that estimate -
                // but restamp it. Leaving the old stamp on the old snapshot made it look six seconds stale
                // after a while, current() returned null, and the widget silently fell back to the window
                // title: the clock jumped between two sources and the total vanished. The estimate is
                // identical before and after (base + elapsed == now), so the time does not move at all.
                state = new Snapshot(title, artist, string(o, "album"), Math.max(0L, previous.positionMs()),
                        duration, true, now);
                return;
            }

            state = new Snapshot(title, artist, string(o, "album"), Math.max(0L, reported), duration, playing, now);
        } catch (Throwable ignored) {
            // a half-written file while the helper writes the next one - keep the last good snapshot
        }
    }

    private static String string(JsonObject o, String key) {
        return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsString() : "";
    }

    private static double number(JsonObject o, String key) {
        try {
            return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsDouble() : 0.0;
        } catch (Exception ignored) {
            return 0.0;
        }
    }

    /** The helper. Writes smtc.json and smtc.png into the directory given as its first argument, forever. */
    private static final String SCRIPT = """
            $ErrorActionPreference = 'SilentlyContinue'
            Add-Type -AssemblyName System.Runtime.WindowsRuntime
            $asTask = ([System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object {
                $_.Name -eq 'AsTask' -and $_.GetParameters().Count -eq 1 -and
                $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1' })[0]
            function Await($op, $type) {
                $t = $asTask.MakeGenericMethod($type).Invoke($null, @($op))
                $t.Wait(-1) | Out-Null
                $t.Result
            }
            [void][Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager, Windows.Media.Control, ContentType = WindowsRuntime]
            $dir = $args[0]
            $json = Join-Path $dir 'smtc.json'
            $png = Join-Path $dir 'smtc.png'
            $seek = Join-Path $dir 'smtc.seek'
            $manager = Await ([Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager]::RequestAsync()) ([Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager])
            $lastArt = ''
            while ($true) {
                $session = $manager.GetCurrentSession()
                $out = [ordered]@{ none = $true }
                if ($null -ne $session -and (Test-Path $seek)) {
                    # a drag on the widget's bar: seek the real player, then forget the request
                    try {
                        $ticks = [long](Get-Content $seek -Raw)
                        Remove-Item -Force $seek
                        Await ($session.TryChangePlaybackPositionAsync($ticks)) ([bool]) | Out-Null
                    } catch { }
                }
                if ($null -ne $session) {
                    $props = Await ($session.TryGetMediaPropertiesAsync()) ([Windows.Media.Control.GlobalSystemMediaTransportControlsSessionMediaProperties])
                    $timeline = $session.GetTimelineProperties()
                    $info = $session.GetPlaybackInfo()

                    $name = $props.Title + '|' + $props.Artist
                    if ($null -ne $props.Thumbnail -and $name -ne $lastArt) {
                        try {
                            $stream = Await ($props.Thumbnail.OpenReadAsync()) ([Windows.Storage.Streams.IRandomAccessStreamWithContentType])
                            $asRead = [System.IO.WindowsRuntimeStreamExtensions].GetMethod('AsStreamForRead', [type[]]@([Windows.Storage.Streams.IInputStream]))
                            $net = $asRead.Invoke($null, @($stream))
                            $file = [System.IO.File]::Create($png + '.tmp')
                            $net.CopyTo($file)
                            $file.Close()
                            Move-Item -Force ($png + '.tmp') $png
                            $lastArt = $name
                        } catch { }
                    }

                    # Position is published only now and then; carry it forward from the last update, otherwise
                    # the widget sat at 0:00 for the whole song.
                    $position = $timeline.Position.TotalSeconds
                    if ($info.PlaybackStatus.ToString() -eq 'Playing') {
                        $position += ([DateTimeOffset]::Now - $timeline.LastUpdatedTime).TotalSeconds
                    }
                    if ($timeline.EndTime.TotalSeconds -gt 0) {
                        $position = [math]::Min($position, $timeline.EndTime.TotalSeconds)
                    }

                    $out = [ordered]@{
                        none   = $false
                        title  = $props.Title
                        artist = $props.Artist
                        album  = $props.AlbumTitle
                        pos    = [math]::Round($position, 2)
                        dur    = [math]::Round($timeline.EndTime.TotalSeconds, 2)
                        play   = $info.PlaybackStatus.ToString()
                    }
                }
                ($out | ConvertTo-Json -Compress) | Out-File -FilePath $json -Encoding utf8
                Start-Sleep -Milliseconds 500
            }
            """;
}
