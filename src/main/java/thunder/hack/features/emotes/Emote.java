package thunder.hack.features.emotes;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Emotka: lista klatek kluczowych z pozą całego modelu gracza, odtwarzana w czasie (w sekundach).
 *
 * <p>Poza to {@link #VALUES} liczb: dla każdej z sześciu części (głowa, tułów, prawa ręka, lewa ręka, prawa noga,
 * lewa noga) obrót pitch / yaw / roll w stopniach, a na końcu przesunięcie całej postaci w pionie (w pikselach
 * modelu, dodatnie = w dół, np. przysiad). Między klatkami poza przechodzi płynnie (ease in-out).
 */
public class Emote {
    public static final int PARTS = 6;
    public static final int Y_OFFSET = PARTS * 3;
    public static final int VALUES = Y_OFFSET + 1;
    public static final String[] PART_NAMES = {"Głowa", "Tułów", "Prawa ręka", "Lewa ręka", "Prawa noga", "Lewa noga"};

    public static class Keyframe {
        public float t;
        public float[] v;

        public Keyframe(float t, float[] v) {
            this.t = t;
            this.v = v.length == VALUES ? v : java.util.Arrays.copyOf(v, VALUES);
        }

        public Keyframe copy() {
            return new Keyframe(t, v.clone());
        }
    }

    public String name;
    /** Długość jednego przebiegu w sekundach. */
    public float length;
    public boolean loop;
    /** Czy emotka jest na kole pod klawiszem (koło mieści 8). */
    public boolean inWheel = true;
    /** Na czas emotki prawa dłoń dostaje wystający palec (np. „Środkowy palec”). */
    public boolean finger;
    public final List<Keyframe> frames = new ArrayList<>();

    public Emote(String name, float length, boolean loop) {
        this.name = name;
        this.length = length;
        this.loop = loop;
    }

    public Emote copy(String newName) {
        Emote e = new Emote(newName, length, loop);
        e.inWheel = inWheel;
        e.finger = finger;
        for (Keyframe k : frames) e.frames.add(k.copy());
        return e;
    }

    public void sort() {
        frames.sort(Comparator.comparingDouble(k -> k.t));
    }

    /** Poza w chwili {@code time} (sekundy od startu). */
    public float[] sample(float time) {
        float[] out = new float[VALUES];
        if (frames.isEmpty()) return out;
        if (frames.size() == 1) return frames.get(0).v.clone();
        sort();
        float len = Math.max(0.05f, length);
        float t = loop ? ((time % len) + len) % len : Math.min(time, len);

        Keyframe first = frames.get(0), last = frames.get(frames.size() - 1);
        Keyframe a, b;
        float span, into;
        if (t < first.t) {
            // przed pierwszą klatką: w pętli wracamy od ostatniej, inaczej stoimy na pierwszej
            if (!loop) return first.v.clone();
            a = last;
            b = first;
            span = len - last.t + first.t;
            into = len - last.t + t;
        } else if (t >= last.t) {
            if (!loop) return last.v.clone();
            a = last;
            b = first;
            span = len - last.t + first.t;
            into = t - last.t;
        } else {
            int i = 0;
            while (i < frames.size() - 2 && frames.get(i + 1).t <= t) i++;
            a = frames.get(i);
            b = frames.get(i + 1);
            span = b.t - a.t;
            into = t - a.t;
        }
        float f = span <= 1e-4f ? 1f : Math.clamp(into / span, 0f, 1f);
        f = f * f * (3f - 2f * f); // ease in-out
        for (int i = 0; i < VALUES; i++) out[i] = a.v[i] + (b.v[i] - a.v[i]) * f;
        return out;
    }

    // ---------------------------------------------------------------- budowanie wbudowanych emotek

    /** Pomocnik do zapisu póz: kolejne wywołania ustawiają części, {@link #at} dodaje klatkę. */
    static final class Pose {
        final float[] v = new float[VALUES];

        Pose head(float p, float y, float r) { return set(0, p, y, r); }
        Pose body(float p, float y, float r) { return set(1, p, y, r); }
        Pose rArm(float p, float y, float r) { return set(2, p, y, r); }
        Pose lArm(float p, float y, float r) { return set(3, p, y, r); }
        Pose rLeg(float p, float y, float r) { return set(4, p, y, r); }
        Pose lLeg(float p, float y, float r) { return set(5, p, y, r); }

        Pose down(float px) {
            v[Y_OFFSET] = px;
            return this;
        }

        private Pose set(int part, float p, float y, float r) {
            v[part * 3] = p;
            v[part * 3 + 1] = y;
            v[part * 3 + 2] = r;
            return this;
        }
    }

    static Pose pose() {
        return new Pose();
    }

    Emote at(float t, Pose p) {
        frames.add(new Keyframe(t, p.v.clone()));
        return this;
    }
}
