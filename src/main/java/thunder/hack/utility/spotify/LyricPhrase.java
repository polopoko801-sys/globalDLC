package thunder.hack.utility.spotify;

import java.util.ArrayList;
import java.util.List;

/**
 * The words the client shows at one time: a phrase of one to three words, each with the moment it is sung.
 *
 * <p>A whole lyric line is too much to put in front of a player: it is a sentence, it is wide, and by the time
 * the eye has found the word being sung the line is already over. Cutting the line into short phrases means
 * what is on screen is always the words being said right now, and a phrase of one word is a perfectly good
 * phrase - it is what a slow song produces.
 *
 * <p>lrclib has no per-word timing, so each word is given the line's span divided by how many words the line
 * has. That is an approximation, and it is the same one the highlight has always used; what matters is that
 * the words stay in order and the phrase always changes on time.
 */
public final class LyricPhrase {
    private LyricPhrase() {
    }

    public record Word(String text, long at, long until) {
    }

    /** A short run of words - what actually goes on screen. */
    public record Phrase(List<Word> words) {
        public String text() {
            StringBuilder sb = new StringBuilder();
            for (Word word : words) {
                if (sb.length() > 0) sb.append(' ');
                sb.append(word.text());
            }
            return sb.toString();
        }

        public long start() {
            return words.isEmpty() ? 0L : words.get(0).at();
        }

        public long end() {
            return words.isEmpty() ? 0L : words.get(words.size() - 1).until();
        }
    }

    /**
     * Splits the lyrics into phrases of at most {@code maxWords} words.
     *
     * <p>Phrases never cross a lyric line, so a phrase is always timed by the line it came from - a chunk made
     * of the end of one line and the start of the next would have to be given a made-up span. For unsynced
     * lyrics every line is at 0 ms and the lines are walked at {@code plainLineMs} instead.
     */
    public static List<Phrase> split(Lyrics.Track lyrics, int maxWords, long plainLineMs) {
        List<Phrase> out = new ArrayList<>();
        if (lyrics == null) return out;

        int size = Math.max(1, maxWords);
        var lines = lyrics.lines();
        for (int i = 0; i < lines.size(); i++) {
            String text = lines.get(i).text();
            if (text == null || text.isBlank()) continue;

            String[] words = text.trim().split("\\s+");
            long start, end;
            if (lyrics.synced()) {
                start = lines.get(i).atMs();
                long next = i + 1 < lines.size() ? lines.get(i + 1).atMs() : start + 5000L;
                // A line is sung for about a beat per syllable, not all the way to the next stamp. An intro or
                // an instrumental break can put the next stamp fifteen seconds away, and spreading three words
                // over those fifteen seconds put words on screen that were not being sung yet - the words were
                // in the right order, just at the wrong moments. The line is capped at a singing length instead,
                // and whatever is left before the next line stays empty.
                end = Math.min(next, start + 500L + 380L * words.length);
            } else {
                start = i * plainLineMs;
                end = start + plainLineMs;
            }
            if (end <= start) end = start + 1000L;

            long slot = Math.max(1L, (end - start) / words.length);
            List<Word> run = new ArrayList<>(size);
            for (int w = 0; w < words.length; w++) {
                long at = start + slot * w;
                run.add(new Word(words[w], at, at + slot));
                if (run.size() >= size || w == words.length - 1) {
                    out.add(new Phrase(List.copyOf(run)));
                    run.clear();
                }
            }
        }
        return out;
    }

    /** Index of the phrase playing at {@code ms}, or -1 before the first one. */
    public static int indexAt(List<Phrase> phrases, long ms) {
        int index = -1;
        for (int i = 0; i < phrases.size(); i++) {
            if (phrases.get(i).start() <= ms) index = i;
            else break;
        }
        return index;
    }

    /** Which of the phrase's words is being sung at {@code ms}; -1 before its first word. */
    public static int wordAt(Phrase phrase, long ms) {
        int index = -1;
        var words = phrase.words();
        for (int i = 0; i < words.size(); i++) {
            if (words.get(i).at() <= ms) index = i;
            else break;
        }
        return index;
    }
}
