package thunder.hack.gui.mainmenu;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.Identifier;
import thunder.hack.features.modules.client.ClientSettings;
import thunder.hack.utility.CoverArt;
import thunder.hack.utility.NowPlaying;
import thunder.hack.utility.render.Render2DEngine;

import java.awt.Color;
import java.util.Locale;
import java.util.Objects;

/**
 * The menu's Spotify wallpaper: while something is playing, the menu wears the track instead of the chosen
 * image - its video if the folder holds one for this song, otherwise its album cover.
 *
 * <p><b>The cover is the wallpaper.</b> Picking a random clip from the folder was wrong: a black hole is not
 * what is playing. An album cover is, and it is the one image the player already associates with the song.
 * It is fetched through {@link CoverArt}, the same cache the music widget uses, and drawn as two layers: the
 * cover blurred to nothing fills the frame, and the cover itself sits sharp in the middle at no more than
 * one screen pixel per texel. Stretching a 512 px thumbnail over a 2560 px screen is what used to make this
 * look cheap; the layout removes the enlargement instead of trying to hide it.
 *
 * <p><b>A clip still wins when it is really this song's.</b> Drop {@code Artist - Title.mp4} into the
 * wallpapers folder and that file plays instead of the cover. Name matching, not hashing: a hash gave every
 * track a video, which meant it also gave every track the wrong one.
 *
 * <p>Nothing here is a player of its own. The clips are the folder's ordinary video wallpapers, so they
 * already loop, are already cached and already crossfade; this class only decides what the menu shows and
 * fades it in and out with the music. When the music stops the wallpaper returns to what was chosen in the
 * gallery.
 *
 * <p>The track is polled once a second rather than per frame: reading it means walking the desktop's windows
 * through JNA, which is not something to do sixty times a second.
 */
final class MusicVideo {
    private MusicVideo() {
    }

    private static final long POLL_MS = 1000L;

    private static long lastPoll;
    private static long lastFrame;
    private static NowPlaying.Track track;

    /** The song's own clip, if the folder has one, and the cover otherwise. Only one of them is set. */
    private static String clip;
    private static Identifier cover;
    /** The cover reduced to 32 px, stretched behind the sharp one - null if it could not be built. */
    private static Identifier soft;
    /** What is currently on screen - kept after the song changes so it can fade out instead of vanishing. */
    private static String shownClip;
    private static Identifier shownCover;
    private static Identifier shownSoft;
    private static float clipFade;
    private static float coverFade;

    /**
     * Draws the track over the wallpaper, or nothing when no music is playing.
     *
     * @param zoom the backdrop's breathing zoom, so the clip moves with the scene rather than on top of it
     */
    static void render(DrawContext context, float width, float height, float zoom) {
        if (!ClientSettings.musicVideo.getValue()) {
            reset();
            return;
        }

        long now = System.currentTimeMillis();
        float dt = lastFrame == 0L ? 16f : Math.min(120f, now - lastFrame);
        lastFrame = now;

        if (now - lastPoll >= POLL_MS) {
            lastPoll = now;
            poll();
        }

        boolean wantClip = track != null && clip != null;
        boolean wantCover = track != null && clip == null && cover != null;

        float ease = Math.min(1f, dt / 420f);
        clipFade += ((wantClip ? 1f : 0f) - clipFade) * ease;
        coverFade += ((wantCover ? 1f : 0f) - coverFade) * ease;

        if (wantClip) shownClip = clip;
        if (wantCover) {
            shownCover = cover;
            shownSoft = soft;
        }

        // Full opacity: this is the wallpaper for as long as it is up, not a sheet of glass over the chosen
        // image. MenuBackdrop stops drawing that image once this covers the screen.
        if (shownClip != null && clipFade > 0.01f)
            MenuBackground.drawCover(context, shownClip, 0, 0, width, height, false, zoom, 0f, 0f, clipFade);

        if (shownCover != null && coverFade > 0.01f)
            drawCover(context, shownCover, shownSoft, width, height, coverFade);

        if (clipFade <= 0.01f) shownClip = null;
        if (coverFade <= 0.01f) {
            shownCover = null;
            shownSoft = null;
        }
    }

    /**
     * Reads the track and what should represent it. A cover that has not arrived yet is simply null for a
     * moment - {@link CoverArt} starts the lookup on the first call and answers on a later poll.
     */
    private static void poll() {
        NowPlaying.Track next = NowPlaying.current();
        if (!sameTrack(next, track)) {
            track = next;
            clip = null;
            cover = null;
            soft = null;
        }
        if (track == null) return;

        if (clip == null && cover == null) {
            clip = clipFor(track);
            if (clip == null) {
                cover = CoverArt.of(track.artist(), track.title());
                // Registered in the same step as the cover, so it is there whenever the cover is.
                if (cover != null) soft = CoverArt.softOf(track.artist(), track.title());
            }
        }
    }

    private static boolean sameTrack(NowPlaying.Track a, NowPlaying.Track b) {
        if (a == null || b == null) return a == b;
        return Objects.equals(a.artist(), b.artist()) && Objects.equals(a.title(), b.title());
    }

    /** The folder's clip for this song, recognised by its file name - never by a hash. */
    private static String clipFor(NowPlaying.Track t) {
        String artist = normalize(t.artist());
        String title = normalize(t.title());
        if (title.isEmpty()) return null;

        for (String file : MenuBackground.getFiles(null)) {
            if (!VideoFrames.isVideo(file)) continue;
            String name = normalize(file);
            if (!name.contains(title)) continue;
            if (!artist.isEmpty() && !name.contains(artist)) continue;
            return file;
        }
        return null;
    }

    /** Lower case and letters/digits only, so "Rogal DDL - NIELEGAL 2.15" matches "rogal ddl nielegal 215". */
    private static String normalize(String text) {
        if (text == null) return "";
        return text.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    /**
     * The album cover as a wallpaper, in two layers.
     *
     * <p><b>The backdrop is the blurred one.</b> The cover reduced to 32 px is stretched over the same
     * square crop the sharp layer used to fill, then dimmed. Enlarged this far it holds no edges at all -
     * only the colours and the composition of the album - so there is nothing left that could read as
     * pixelated, and the screen is still full of the record rather than of black bars.
     *
     * <p><b>The sharp layer is never enlarged.</b> It is drawn at one texel per screen pixel, capped at the
     * size of the frame, and centred. That is the rule this whole path exists for: a 512 px cover is drawn
     * 512 px wide, not stretched five times; a 1500 px cover fills a 1440 px-tall screen; and only a cover
     * at least as large as the screen reaches the edges. Whatever the size, no detail on screen is scaled
     * above 1:1, so no amount of softness can come from the drawing.
     */
    private static void drawCover(DrawContext context, Identifier texture, Identifier softTexture,
                                  float width, float height, float alpha) {
        float a = Math.clamp(alpha, 0f, 1f);
        int argb = Math.round(a * 255f);
        float side = Math.max(width, height);
        float x = (width - side) / 2f;
        float y = (height - side) / 2f;

        if (softTexture != null) {
            Render2DEngine.renderTexture(context, softTexture, x, y, side, side,
                    0, 0, side, side, side, side, new Color(255, 255, 255, argb));
            // A quiet wash between the two layers: the blurred image is the wallpaper, the sharp square is
            // the record, and without this the edges of the square disappear into a backdrop of the same
            // brightness.
            Render2DEngine.drawRound(context, 0, 0, width, height, 0f,
                    new Color(6, 6, 10, Math.round(a * 96f)));
        }

        int texels = texels(texture);
        if (texels <= 0) return;   // not registered (yet): the blurred backdrop is already on screen
        float sharp = Math.min(side, texels);
        Render2DEngine.renderTexture(context, texture,
                (width - sharp) / 2f, (height - sharp) / 2f, sharp, sharp,
                0, 0, sharp, sharp, sharp, sharp, new Color(255, 255, 255, argb));
    }

    /** The real width of a registered texture in pixels, or 0 if it is not there (yet/destroyed). */
    private static int texels(Identifier texture) {
        try {
            return net.minecraft.client.MinecraftClient.getInstance().getTextureManager()
                    .getTexture(texture).getGlTexture().getWidth(0);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    /** True while a clip or cover fills the screen - the wallpaper behind it is then not drawn at all. */
    static boolean covering() {
        return (shownClip != null && clipFade >= 0.995f) || (shownCover != null && coverFade >= 0.995f);
    }

    /** Forgets everything, so turning the mode off returns to the chosen wallpaper immediately. */
    static void reset() {
        clipFade = 0f;
        coverFade = 0f;
        shownClip = null;
        shownCover = null;
        shownSoft = null;
        clip = null;
        cover = null;
        soft = null;
        track = null;
        lastPoll = 0L;
        lastFrame = 0L;
    }

    /** Makes the next frame re-read the track - used when the mode is switched on. */
    static void refresh() {
        lastPoll = 0L;
    }
}
