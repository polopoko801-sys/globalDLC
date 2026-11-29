package thunder.hack.utility;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.util.Identifier;
import thunder.hack.core.manager.client.ConfigManager;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static thunder.hack.features.modules.Module.mc;

/**
 * The artwork for whatever is playing, found from the track name alone.
 *
 * <p>A window title is all {@link NowPlaying} can see - there is no cover in it, and no player exposes
 * one to us. So the title is used as a search: the public iTunes catalogue first, Deezer second, both of
 * which answer an unauthenticated GET and hand back an album image. That is the whole trick, and it is
 * why the island can show real artwork without anybody logging into anything.
 *
 * <p>Every lookup happens once. The answer, hit or miss, is remembered for the session, and the image is
 * written to {@code <gameDir>/GlobalDLC/misc/covers} so the next launch draws it without asking anybody.
 * A track nothing knows about is remembered as a miss, so a local recording is not searched for on every
 * single poll for as long as it plays.
 *
 * <p><b>Sized for the screen, not for a widget.</b> The catalogue is asked for the artwork at several
 * sizes and the widest picture that actually arrives is the one kept - the size in the URL is a request,
 * not a promise. Each cover is registered together with a 32 px reduction of itself, which the menu
 * stretches behind the sharp artwork; that pairing is what lets the wallpaper be shown at one screen pixel
 * per texel instead of being enlarged five times.
 *
 * <p>Off the render thread, silent on every failure. No network, no match, an unreadable image: each one
 * simply means the island keeps the note glyph it had before.
 */
public final class CoverArt {
    private CoverArt() {
    }

    /** Track key to texture. A key present with a null value is a search that came back empty. */
    private static final Map<String, Identifier> CACHE = new HashMap<>();
    /** Keys currently being looked up, so a poll every second does not start the same search again. */
    private static final Map<String, Boolean> PENDING = new HashMap<>();
    /** Track key to the blurred companion texture: the same cover reduced to {@link #SOFT_SIZE} pixels. */
    private static final Map<String, Identifier> SOFT = new HashMap<>();

    /**
     * The sizes the artwork is asked for, largest first.
     *
     * <p>The catalogue's {@code artworkUrl100} field is a 100 px thumbnail, and the URL path is a size the
     * server renders on demand - the same square comes back at 3000. Asking for 512 turned the menu into a
     * five-times enlargement of a thumbnail on any ordinary monitor, which is the pixelation that was
     * reported. 3000 is the largest Apple will render; what actually arrives is the source's own maximum,
     * 1200-3000 for most modern artwork. The smaller entries are only for art that exists at no other size.
     */
    private static final int[] ART_SIZES = {3000, 1200, 600};

    /**
     * The width below which a cached cover is worth re-checking once.
     *
     * <p>Every cover this class wrote before the high-resolution lookup existed is 500-512 px, and the
     * cache is permanent, so without this the wallpapers of already-played tracks would stay soft forever.
     * 2000 is the point where a square starts being cropped by a 1440p screen instead of being enlarged by
     * it - anything below that was fetched from a size the catalogue no longer has to be asked for.
     */
    private static final int MIN_CACHED_WIDTH = 2000;

    /** The side of the blurred companion texture, in pixels - see {@link #soft} in the GPU section. */
    private static final int SOFT_SIZE = 32;

    /**
     * The cover for this track, or null when there is not one yet.
     *
     * <p>Null is the answer for "still looking" and for "nothing found" alike, because the caller draws
     * the same placeholder either way.
     */
    public static synchronized Identifier of(String artist, String title) {
        if (title == null || title.isBlank()) return null;

        String key = key(artist, title);
        if (CACHE.containsKey(key)) return CACHE.get(key);
        if (PENDING.containsKey(key)) return null;

        PENDING.put(key, true);
        Thread thread = new Thread(() -> find(key, artist, title), "Cloudan-CoverArt");
        thread.setDaemon(true);
        thread.start();
        return null;
    }

    /**
     * The blurred companion of the cover, or null while there is none (or no cover at all).
     *
     * <p>It is registered together with the cover, so whenever {@link #of} has answered for a track this
     * has too. The menu stretches it over the whole screen behind the sharp artwork.
     */
    public static synchronized Identifier softOf(String artist, String title) {
        if (title == null || title.isBlank()) return null;
        return SOFT.get(key(artist, title));
    }

    private static String key(String artist, String title) {
        return ((artist == null ? "" : artist) + " " + title).trim().toLowerCase();
    }

    /* ------------------------------------------------------------------ */
    /* Lookup                                                              */
    /* ------------------------------------------------------------------ */

    private static void find(String key, String artist, String title) {
        try {
            byte[] png = fromDisk(key);
            int width = widthOf(png);

            // A cached cover below the threshold - everything the old build ever wrote - is re-checked
            // exactly once: the catalogues are asked for the best they have, the width they really return
            // is written next to the cover, and from then on the file is trusted as it stands. Nothing is
            // deleted first: if the network answers nothing, the old file stays and is what gets drawn.
            if (needsLookup(png, checkedWidth(key))) {
                byte[] fetched = fetchBest(artist, title);
                if (fetched != null) {
                    markChecked(key, widthOf(fetched));
                    if (png == null || widthOf(fetched) > width) {
                        toDisk(key, fetched);
                        png = fetched;
                    }
                }
            }

            if (png == null) {
                remember(key, null, null);
                return;
            }
            register(key, png, soft(png));
        } catch (Throwable ignored) {
            remember(key, null, null);
        }
    }

    /**
     * Whether this track has to be looked up again: no cover yet, or a small one nobody has re-checked.
     *
     * <p>The second half is what makes the refresh one-time. {@code checked} is the width the catalogue
     * answered with last time, recorded in a marker file beside the cover; once it exists the file is used
     * as it is, even when that answer was itself below the threshold, because asking again cannot change it.
     */
    private static boolean needsLookup(byte[] cached, int checked) {
        return cached == null || (widthOf(cached) < MIN_CACHED_WIDTH && checked < 0);
    }

    /**
     * Downloads every candidate and keeps the widest picture that actually arrived.
     *
     * <p>The catalogue's URL carries a requested size, but that is a request, not a promise: Apple renders
     * the nearest it has and routinely answers a 3000 request with 1425. So the choice is made on the
     * decoded width of the file, never on the number in the URL. The walk stops early only when a download
     * is already as wide as the largest size that can be asked for, because nothing wider can be obtained.
     */
    private static byte[] fetchBest(String artist, String title) {
        byte[] best = null;
        int bestWidth = 0;

        for (String url : search(artist, title)) {
            byte[] png = toPng(download(url));
            if (png == null) continue;

            int width = widthOf(png);
            if (width > bestWidth) {
                best = png;
                bestWidth = width;
            }
            if (bestWidth >= ART_SIZES[0]) break;
        }
        return best;
    }

    /**
     * The artwork URL from whichever catalogue knows the track, or null.
     *
     * <p><b>Why this is fussier than it looks.</b> A music-video title is not a track name: it arrives as
     * {@code "KIZO - PARIS [Official Video] prod. XYZ 4K"} and a catalogue search for that whole string
     * matches almost anything. The old version asked iTunes for one result and used it unconditionally, which
     * is precisely why a cover for a completely different song would appear. So now the query is cleaned of
     * video furniture first, several candidates are asked for, and each one has to actually RESEMBLE what is
     * playing before it is accepted.
     *
     * <p>What comes back is a list of candidate image URLs for the first hit that is really the track,
     * largest first - the caller downloads the first one that answers. An empty list means no cover, and
     * the placeholder is a better answer than a confident wrong one.
     */
    private static List<String> search(String artist, String title) {
        String cleanTitle = clean(title);
        String cleanArtist = clean(artist);
        String query = (cleanArtist.isEmpty() ? "" : cleanArtist + " ") + cleanTitle;

        List<String> found = fromItunes(query.trim(), cleanArtist, cleanTitle);
        if (!found.isEmpty()) return found;

        // There used to be a second try with the title alone, for the browser tabs whose "artist" is a
        // channel name. It was taken out after it produced a wrong cover on a real track: asking for
        // "Kizo Paris", getting nothing, then asking for "Paris" matched The Chainsmokers' "Paris" on the
        // title alone and put their album on a Kizo song. A missing cover is the honest answer there.
        return fromDeezer(query.trim(), cleanArtist, cleanTitle);
    }

    /**
     * Strips the things a video title carries and a track name does not.
     *
     * <p>Brackets first - that is where "[Official Music Video]", "(Lyrics)" and "(prod. Somebody)" live - then
     * the loose tags that are not bracketed. What is left is usually the actual name of the song, which is the
     * only part worth searching for.
     */
    static String clean(String raw) {
        if (raw == null) return "";

        String text = raw;

        // Bracketed asides. Applied repeatedly because titles routinely carry two or three of them.
        text = text.replaceAll("(?i)[\\[(][^\\[\\]()]*\\b(official|video|audio|lyrics?|visualizer|prod|remaster(ed)?|hd|4k|8k|mv|teledysk|clip|m/?v)\\b[^\\[\\]()]*[\\])]", " ");

        // The same words when nobody bothered with brackets.
        text = text.replaceAll("(?i)\\b(official\\s+(music\\s+)?video|official\\s+audio|music\\s+video|lyric\\s+video|lyrics?|visualizer|audio\\s+only|teledysk)\\b", " ");
        text = text.replaceAll("(?i)\\bprod\\.?\\s*(by)?\\s*[^-\\[(]*$", " ");
        text = text.replaceAll("(?i)\\b(hd|full\\s*hd|4k|8k|60fps|remaster(ed)?)\\b", " ");

        // Leftover punctuation from whatever was removed, and the separators that are now dangling.
        text = text.replaceAll("[\\[\\]()|]", " ");
        text = text.replaceAll("\\s{2,}", " ").trim();
        text = text.replaceAll("^[-–—•\\s]+", "").replaceAll("[-–—•\\s]+$", "");

        // If the cleaning ate everything - a title that was nothing but tags - fall back to the original
        // rather than searching for an empty string.
        return text.isBlank() ? raw.trim() : text;
    }

    /* ------------------------------------------------------------------ */
    /* Matching                                                            */
    /* ------------------------------------------------------------------ */

    /** Letters and digits only, lowercased - so punctuation and spacing cannot decide a match. */
    private static String normalise(String text) {
        return text == null ? "" : text.toLowerCase().replaceAll("[^a-z0-9]+", "");
    }

    /**
     * Whether a catalogue hit is plausibly the thing that is playing.
     *
     * <p>Two ways to pass, because the two sources disagree about what a "title" is. Either the hit's track
     * name appears inside what we searched for (or the other way round) once both are reduced to letters and
     * digits - which catches "PARIS" against "KIZO PARIS" - or enough of the words overlap. A hit that does
     * neither is a different song, and a different song's cover is worse than no cover.
     */
    static boolean matches(String hitTitle, String hitArtist, String wantArtist, String wantTitle) {
        String hitT = normalise(hitTitle);
        String wantT = normalise(wantTitle);
        if (hitT.isEmpty() || wantT.isEmpty()) return false;

        // THE TITLE has to match. The artist can only corroborate, never substitute - that was the hole:
        // merging artist and title into one token set meant a hit by the same artist passed on the artist
        // alone, so "KIZO - Bueno" was accepted as the cover for "KIZO - PARIS". Same artist, wrong song, which
        // is the complaint this whole gate exists to answer.
        boolean artistOk = artistMatches(hitArtist, wantArtist);

        // Containment handles the normal cases: a catalogue suffix ("Jungle (Radio Edit)" for "Jungle"), or a
        // searched string that still carries the artist ("KIZO PARIS" for "PARIS"). It needs a minimum length,
        // because a three-letter title is a substring of half the catalogue - "Hot" inside "Hot Girl Summer"
        // is a coincidence, not a match.
        // A title match alone is not enough when both sides name an artist: "Paris" is a Kizo track and a
        // Chainsmokers track, and the catalogue will happily hand over whichever it likes. A hit whose
        // artist disagrees is a different song, however well the titles line up. An unknown artist on
        // either side is not a disagreement - that is the ordinary browser-tab case.
        boolean artistsKnown = !normalise(hitArtist).isEmpty() && !normalise(wantArtist).isEmpty();
        boolean artistsAgree = !artistsKnown || artistOk;

        int shorter = Math.min(hitT.length(), wantT.length());
        if (shorter >= 5 && (hitT.contains(wantT) || wantT.contains(hitT)) && artistsAgree) return true;

        // Otherwise, overlapping words of the TITLES only.
        Set<String> hitWords = words(hitTitle);
        Set<String> wantWords = words(wantTitle);
        if (hitWords.isEmpty() || wantWords.isEmpty()) return false;

        int shared = 0;
        String only = null;
        for (String word : wantWords)
            if (hitWords.contains(word)) {
                shared++;
                only = word;
            }

        // Two words in common is evidence on its own. One word is only evidence when it is a substantial word
        // AND the artist agrees - which is what stops a single common word from carrying a wrong cover.
        if (shared >= 2) return true;
        return shared == 1 && only != null && only.length() >= 5 && artistOk;
    }

    /** Whether two artist strings plausibly name the same act. Empty on either side means "unknown". */
    private static boolean artistMatches(String hitArtist, String wantArtist) {
        String a = normalise(hitArtist);
        String b = normalise(wantArtist);
        if (a.isEmpty() || b.isEmpty()) return false;

        if (a.contains(b) || b.contains(a)) return true;

        Set<String> left = words(hitArtist);
        for (String word : words(wantArtist)) if (left.contains(word)) return true;
        return false;
    }

    private static Set<String> words(String text) {
        Set<String> out = new java.util.HashSet<>();
        for (String word : text.toLowerCase().split("[^a-z0-9]+"))
            // One and two letter fragments match everything, so they are not evidence of anything.
            if (word.length() > 2) out.add(word);
        return out;
    }

    /**
     * Asks iTunes for several candidates and returns the first that actually resembles the track.
     *
     * <p>Six, not one. With {@code limit=1} the catalogue's single best guess was accepted no matter how
     * unrelated it was, which is the bug: a video title it did not recognise still produced a confident cover
     * for some other song. Asking for a handful and checking each one means a near-miss further down the list
     * can win, and a page of nothing relevant correctly produces no cover at all.
     */
    private static List<String> fromItunes(String query, String wantArtist, String wantTitle) {
        if (query.isBlank()) return List.of();

        String body = get("https://itunes.apple.com/search?media=music&limit=6&term="
                + URLEncoder.encode(query, StandardCharsets.UTF_8));
        if (body == null) return List.of();

        try {
            JsonObject json = JsonParser.parseString(body).getAsJsonObject();
            JsonArray results = json.getAsJsonArray("results");
            if (results == null || results.isEmpty()) return List.of();

            for (var element : results) {
                if (!element.isJsonObject()) continue;
                JsonObject hit = element.getAsJsonObject();
                if (!hit.has("artworkUrl100")) continue;

                String hitTitle = hit.has("trackName") ? hit.get("trackName").getAsString() : "";
                String hitArtist = hit.has("artistName") ? hit.get("artistName").getAsString() : "";
                if (!matches(hitTitle, hitArtist, wantArtist, wantTitle)) continue;

                // The catalogue hands out a 100px thumbnail; the same path serves the same square at any
                // size. This is where the menu's quality is decided, so every size it is worth asking for
                // is returned and the downloader takes the biggest one that exists.
                return artworkSizes(hit.get("artworkUrl100").getAsString());
            }
            return List.of();
        } catch (Exception e) {
            return List.of();
        }
    }

    /** The same artwork at {@link #ART_SIZES}, largest first, or the untouched URL if it names no size. */
    private static List<String> artworkSizes(String url100) {
        if (url100 == null || url100.isBlank()) return List.of();

        if (!url100.contains("100x100")) return List.of(url100);

        List<String> urls = new ArrayList<>(ART_SIZES.length);
        for (int size : ART_SIZES) urls.add(url100.replace("100x100", size + "x" + size));
        return urls;
    }

    /** The same candidate-and-check approach against Deezer, which indexes a lot that iTunes does not. */
    private static List<String> fromDeezer(String query, String wantArtist, String wantTitle) {
        if (query.isBlank()) return List.of();

        String body = get("https://api.deezer.com/search?limit=6&q="
                + URLEncoder.encode(query, StandardCharsets.UTF_8));
        if (body == null) return List.of();

        try {
            JsonObject json = JsonParser.parseString(body).getAsJsonObject();
            JsonArray data = json.getAsJsonArray("data");
            if (data == null || data.isEmpty()) return List.of();

            for (var element : data) {
                if (!element.isJsonObject()) continue;
                JsonObject hit = element.getAsJsonObject();

                String hitTitle = hit.has("title") ? hit.get("title").getAsString() : "";
                String hitArtist = hit.has("artist") && hit.get("artist").isJsonObject()
                        && hit.getAsJsonObject("artist").has("name")
                        ? hit.getAsJsonObject("artist").get("name").getAsString() : "";
                if (!matches(hitTitle, hitArtist, wantArtist, wantTitle)) continue;

                JsonObject album = hit.has("album") && hit.get("album").isJsonObject()
                        ? hit.getAsJsonObject("album") : null;
                if (album == null) continue;

                // cover_xl is the 1000px version of the same picture; cover_big is 500, which is what this
                // used to take and what made the wallpaper look like a stretched thumbnail.
                List<String> urls = new ArrayList<>(2);
                if (album.has("cover_xl")) urls.add(album.get("cover_xl").getAsString());
                if (album.has("cover_big")) urls.add(album.get("cover_big").getAsString());
                if (urls.isEmpty() && album.has("cover_medium")) urls.add(album.get("cover_medium").getAsString());
                return urls;
            }
            return List.of();
        } catch (Exception e) {
            return List.of();
        }
    }

    private static String get(String url) {
        try (HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()) {
            HttpResponse<String> response = http.send(
                    HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(8)).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            return response.statusCode() == 200 ? response.body() : null;
        } catch (Exception e) {
            return null;
        }
    }

    private static byte[] download(String url) {
        try (HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()) {
            HttpResponse<byte[]> response = http.send(
                    HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(10)).GET().build(),
                    HttpResponse.BodyHandlers.ofByteArray());
            return response.statusCode() == 200 ? response.body() : null;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Re-encodes the artwork as PNG.
     *
     * <p>Both catalogues serve JPEG and the game's image reader only speaks PNG, so this is not optional
     * - without it every cover fails to decode and the island silently keeps its placeholder.
     */
    private static byte[] toPng(byte[] bytes) {
        if (bytes == null) return null;

        try {
            var image = javax.imageio.ImageIO.read(new ByteArrayInputStream(bytes));
            if (image == null) return null;

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            javax.imageio.ImageIO.write(image, "png", out);
            return out.toByteArray();
        } catch (Exception e) {
            return null;
        }
    }

    /* ------------------------------------------------------------------ */
    /* Cache                                                               */
    /* ------------------------------------------------------------------ */

    private static Path fileFor(String key) {
        return ConfigManager.MISC_FOLDER.toPath().resolve("covers")
                .resolve(Integer.toHexString(key.hashCode()) + ".png");
    }

    private static byte[] fromDisk(String key) {
        try {
            Path file = fileFor(key);
            return Files.exists(file) ? Files.readAllBytes(file) : null;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Where the note "this track has already been looked up" lives, next to the picture itself.
     *
     * <p>It exists so the high-resolution refresh happens once. Without it a track whose best artwork is
     * genuinely 1200 px - below {@link #MIN_CACHED_WIDTH} - would be searched and downloaded again on every
     * launch, forever, for no possible gain. A missing file (old install, deleted folder) simply means
     * nothing has been looked up yet.
     */
    private static Path markerFor(String key) {
        return ConfigManager.MISC_FOLDER.toPath().resolve("covers")
                .resolve(Integer.toHexString(key.hashCode()) + ".best");
    }

    /** The width the catalogue said it had for this track, or -1 when it has never been asked. */
    private static int checkedWidth(String key) {
        try {
            Path marker = markerFor(key);
            if (!Files.exists(marker)) return -1;
            return Integer.parseInt(Files.readString(marker).trim());
        } catch (Exception e) {
            return -1;
        }
    }

    private static void markChecked(String key, int width) {
        try {
            Path marker = markerFor(key);
            Files.createDirectories(marker.getParent());
            Files.writeString(marker, Integer.toString(width));
        } catch (Exception ignored) {
            // No marker only costs one more lookup next launch.
        }
    }

    /**
     * The pixel width written in a PNG's header, or 0 when the bytes are not a readable PNG.
     *
     * <p>Read from IHDR instead of decoding the image: it is the first block of the file, so the answer is
     * available from a few bytes without turning a 10 MB cover into an ARGB array just to look at it.
     */
    private static int widthOf(byte[] png) {
        if (png == null || png.length < 24) return 0;
        if ((png[0] & 0xFF) != 0x89 || png[1] != 'P' || png[2] != 'N' || png[3] != 'G') return 0;
        return ((png[16] & 0xFF) << 24) | ((png[17] & 0xFF) << 16) | ((png[18] & 0xFF) << 8) | (png[19] & 0xFF);
    }

    private static void toDisk(String key, byte[] png) {
        try {
            Path file = fileFor(key);
            Files.createDirectories(file.getParent());
            Files.write(file, png);
        } catch (Exception ignored) {
            // Not being able to cache only costs one lookup on the next launch.
        }
    }

    /**
     * Reduces the cover to {@link #SOFT_SIZE} pixels: the same picture with no detail left in it.
     *
     * <p>This is what fills the screen behind the sharp artwork. Stretched over the whole frame a 32 px
     * square has nothing that could look pixelated - every edge is a gradient several tens of pixels wide -
     * yet it keeps the colours and the composition of the album, which is what makes the sharp square in
     * the middle look placed rather than pasted. Halved repeatedly instead of scaled in one step: a single
     * bilinear jump from 1500 to 32 samples one pixel out of two thousand and keeps the noise.
     */
    private static byte[] soft(byte[] png) {
        try {
            var image = javax.imageio.ImageIO.read(new ByteArrayInputStream(png));
            if (image == null) return null;

            var small = image;
            while (small.getWidth() > SOFT_SIZE) {
                int w = Math.max(SOFT_SIZE, small.getWidth() / 2);
                int h = Math.max(SOFT_SIZE, small.getHeight() / 2);
                var next = new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_RGB);
                var g = next.createGraphics();
                g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION,
                        java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g.setRenderingHint(java.awt.RenderingHints.KEY_RENDERING,
                        java.awt.RenderingHints.VALUE_RENDER_QUALITY);
                g.drawImage(small, 0, 0, w, h, null);
                g.dispose();
                small = next;
            }

            var out = new ByteArrayOutputStream();
            javax.imageio.ImageIO.write(small, "png", out);
            return out.toByteArray();
        } catch (Exception e) {
            return null;
        }
    }

    private static void register(String key, byte[] png, byte[] softPng) {
        mc.execute(() -> {
            try (var in = new ByteArrayInputStream(png)) {
                var image = net.minecraft.client.texture.NativeImage.read(in);
                var id = Identifier.of("gombal", "cover_" + Integer.toHexString(key.hashCode()));
                var softId = registerSoft(key, softPng);
                mc.getTextureManager().registerTexture(id,
                        new net.minecraft.client.texture.NativeImageBackedTexture(id::toString, image));
                // One line per cover, and the only way to see afterwards which artwork a track got: the
                // texture has to be at least as tall as the framebuffer for the sharp layer to fill the
                // screen without being enlarged.
                com.mojang.logging.LogUtils.getLogger().info("[GlobalDLC] cover {}x{} (screen {}px wide)",
                        image.getWidth(), image.getHeight(), mc.getWindow().getFramebufferWidth());
                remember(key, id, softId);
            } catch (Throwable ignored) {
                remember(key, null, null);
            }
        });
    }

    /** Registers the blurred companion; a cover without one still draws, just on a plain dark backdrop. */
    private static Identifier registerSoft(String key, byte[] softPng) {
        if (softPng == null) return null;
        try (var in = new ByteArrayInputStream(softPng)) {
            var image = net.minecraft.client.texture.NativeImage.read(in);
            var id = Identifier.of("gombal", "cover_" + Integer.toHexString(key.hashCode()) + "_soft");
            mc.getTextureManager().registerTexture(id,
                    new net.minecraft.client.texture.NativeImageBackedTexture(id::toString, image));
            return id;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static synchronized void remember(String key, Identifier id, Identifier softId) {
        CACHE.put(key, id);
        if (softId == null) SOFT.remove(key);
        else SOFT.put(key, softId);
        PENDING.remove(key);
    }

    /** Drops everything, so a cover replaced on disk is picked up again. */
    public static synchronized void forget() {
        CACHE.clear();
        SOFT.clear();
        PENDING.clear();
    }
}
