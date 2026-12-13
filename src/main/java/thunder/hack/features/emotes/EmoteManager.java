package thunder.hack.features.emotes;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.GameOptions;
import net.minecraft.client.option.Perspective;
import net.minecraft.entity.Entity;
import thunder.hack.core.manager.client.ConfigManager;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static thunder.hack.features.emotes.Emote.pose;

/**
 * Emotki gracza: lista (zapisywana w emotes.json obok configów), odtwarzanie jednej naraz z płynnym wejściem
 * i wyjściem z pozy oraz podgląd dla ekranów GUI (koło emotek, edytor).
 *
 * <p>Emotka jest tylko po stronie klienta: widzisz ją u siebie (kamera z trzeciej osoby), serwer i inni gracze nie.
 */
public final class EmoteManager {
    private EmoteManager() {
    }

    public static final int WHEEL_SLOTS = 8;
    /** Podbijane przy zmianie wbudowanych emotek - wtedy ich zapisane kopie są odświeżane. */
    private static final int FILE_VERSION = 3;
    private static final float FADE_IN = 0.18f, FADE_OUT = 0.22f;
    private static final MinecraftClient mc = MinecraftClient.getInstance();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private static final List<Emote> emotes = new ArrayList<>();
    private static boolean loaded;

    private static Emote playing;
    private static long playStart, stopStart = -1;
    private static Perspective restorePerspective;

    /** Ustawiane przez GUI tuż przed InventoryScreen.drawEntity: ta emotka w tej chwili zamiast żywej. */
    private static Emote guiEmote;
    private static float guiTime;

    /** Czy przy emotce przełączać kamerę na widok z przodu (ustawiane przez moduł Emotes). */
    public static boolean camera = true;
    public static boolean stopOnMove = true;

    // ---------------------------------------------------------------- lista

    public static List<Emote> all() {
        ensureLoaded();
        return emotes;
    }

    public static List<Emote> wheel() {
        List<Emote> out = new ArrayList<>();
        for (Emote e : all()) {
            if (e.inWheel) out.add(e);
            if (out.size() == WHEEL_SLOTS) break;
        }
        return out;
    }

    private static File file() {
        return new File(ConfigManager.MAIN_FOLDER, "emotes.json");
    }

    private static void ensureLoaded() {
        if (loaded) return;
        loaded = true;
        emotes.clear();
        File f = file();
        if (f.isFile()) {
            try {
                JsonElement root = JsonParser.parseString(Files.readString(f.toPath(), StandardCharsets.UTF_8));
                if (root.isJsonArray()) {
                    // stary format (pierwsze emotki): nowe domyślne + tylko własne emotki gracza
                    emotes.addAll(defaults());
                    for (JsonElement el : root.getAsJsonArray()) {
                        Emote e = fromJson(el.getAsJsonObject());
                        if (!OLD_DEFAULTS.contains(e.name) && emotes.stream().noneMatch(x -> x.name.equals(e.name))) {
                            e.inWheel = false;
                            emotes.add(e);
                        }
                    }
                    save();
                } else {
                    JsonObject obj = root.getAsJsonObject();
                    for (JsonElement el : obj.getAsJsonArray("emotes")) emotes.add(fromJson(el.getAsJsonObject()));
                    int version = obj.has("version") ? obj.get("version").getAsInt() : 2;
                    if (version < FILE_VERSION) {
                        // nowsze wbudowane emotki zastępują swoje stare kopie z pliku (miejsce na kole zostaje)
                        for (Emote fresh : defaults()) {
                            for (int i = 0; i < emotes.size(); i++) {
                                if (!emotes.get(i).name.equals(fresh.name)) continue;
                                fresh.inWheel = emotes.get(i).inWheel;
                                emotes.set(i, fresh);
                                break;
                            }
                        }
                        save();
                    }
                }
            } catch (Exception e) {
                emotes.clear();
            }
        }
        if (emotes.isEmpty()) emotes.addAll(defaults());
    }

    public static void save() {
        JsonArray list = new JsonArray();
        for (Emote e : all()) list.add(toJson(e));
        JsonObject arr = new JsonObject();
        arr.addProperty("version", FILE_VERSION);
        arr.add("emotes", list);
        try {
            File f = file();
            f.getParentFile().mkdirs();
            Files.writeString(f.toPath(), GSON.toJson(arr), StandardCharsets.UTF_8);
        } catch (Exception ignored) {
            // brak zapisu nie może wywrócić gry - emotki zostają w pamięci
        }
    }

    public static void resetDefaults() {
        stop(true);
        emotes.clear();
        emotes.addAll(defaults());
        loaded = true;
        save();
    }

    private static JsonObject toJson(Emote e) {
        JsonObject o = new JsonObject();
        o.addProperty("name", e.name);
        o.addProperty("length", e.length);
        o.addProperty("loop", e.loop);
        o.addProperty("inWheel", e.inWheel);
        o.addProperty("finger", e.finger);
        JsonArray frames = new JsonArray();
        for (Emote.Keyframe k : e.frames) {
            JsonObject fo = new JsonObject();
            fo.addProperty("t", k.t);
            JsonArray v = new JsonArray();
            for (float x : k.v) v.add(Math.round(x * 100f) / 100f);
            fo.add("v", v);
            frames.add(fo);
        }
        o.add("frames", frames);
        return o;
    }

    private static Emote fromJson(JsonObject o) {
        Emote e = new Emote(o.get("name").getAsString(), o.get("length").getAsFloat(), o.get("loop").getAsBoolean());
        if (o.has("inWheel")) e.inWheel = o.get("inWheel").getAsBoolean();
        if (o.has("finger")) e.finger = o.get("finger").getAsBoolean();
        for (JsonElement fe : o.getAsJsonArray("frames")) {
            JsonObject fo = fe.getAsJsonObject();
            JsonArray va = fo.getAsJsonArray("v");
            float[] v = new float[Emote.VALUES];
            for (int i = 0; i < Math.min(v.length, va.size()); i++) v[i] = va.get(i).getAsFloat();
            e.frames.add(new Emote.Keyframe(fo.get("t").getAsFloat(), v));
        }
        e.sort();
        return e;
    }

    // ---------------------------------------------------------------- odtwarzanie

    public static Emote playing() {
        return stopStart < 0 ? playing : null;
    }

    public static void play(Emote e) {
        if (mc.player == null || e == null) return;
        boolean wasPlaying = playing != null;
        playing = e;
        playStart = System.nanoTime();
        stopStart = -1;
        if (camera && !wasPlaying) {
            GameOptions o = mc.options;
            restorePerspective = o.getPerspective();
            if (restorePerspective == Perspective.FIRST_PERSON) o.setPerspective(Perspective.THIRD_PERSON_FRONT);
            else restorePerspective = null;
        }
    }

    /** Kończy emotkę: płynnie (now=false) albo od razu. */
    public static void stop(boolean now) {
        if (playing == null) return;
        if (now) {
            finish();
        } else if (stopStart < 0) {
            stopStart = System.nanoTime();
        }
    }

    private static void finish() {
        playing = null;
        stopStart = -1;
        if (restorePerspective != null && mc.options != null) mc.options.setPerspective(restorePerspective);
        restorePerspective = null;
    }

    private static float since(long nanos) {
        return (System.nanoTime() - nanos) / 1_000_000_000f;
    }

    /** Co tick: koniec jednorazowej emotki, przerwanie ruchem, sprzątanie po wyjściu ze świata. */
    public static void tick() {
        if (playing == null) return;
        if (mc.player == null) {
            finish();
            return;
        }
        if (stopStart >= 0) {
            if (since(stopStart) >= FADE_OUT) finish();
            return;
        }
        if (!playing.loop && since(playStart) >= playing.length) stop(false);
        else if (stopOnMove && mc.currentScreen == null && moving()) stop(false);
    }

    private static boolean moving() {
        GameOptions o = mc.options;
        return o.forwardKey.isPressed() || o.backKey.isPressed() || o.leftKey.isPressed() || o.rightKey.isPressed()
                || o.jumpKey.isPressed() || o.sneakKey.isPressed() || o.attackKey.isPressed();
    }

    // ---------------------------------------------------------------- poza dla renderera

    /** Rysuje podgląd w GUI: na czas {@code draw} gracz przyjmuje pozę emotki {@code e} z chwili {@code time}. */
    public static void withGuiPose(Emote e, float time, Runnable draw) {
        Emote pe = guiEmote;
        float pt = guiTime;
        guiEmote = e;
        guiTime = time;
        try {
            draw.run();
        } finally {
            guiEmote = pe;
            guiTime = pt;
        }
    }

    /**
     * Poza dla właśnie aktualizowanego stanu renderu: {@code float[VALUES + 1]}, gdzie ostatnia liczba to waga
     * (0..1, płynne wejście/wyjście), albo null - wtedy model zostaje taki, jaki ustawi gra.
     */
    public static float[] poseFor(Entity entity) {
        if (entity == null || mc.player == null || entity != mc.player) return null;
        if (guiEmote != null) return withWeight(guiEmote.sample(guiTime), 1f, guiEmote.finger);
        if (playing == null) return null;
        float t = since(playStart);
        float w = Math.min(1f, t / FADE_IN);
        if (stopStart >= 0) w = Math.min(w, Math.max(0f, 1f - since(stopStart) / FADE_OUT));
        if (w <= 0f) return null;
        w = w * w * (3f - 2f * w);
        return withWeight(playing.sample(t), w, playing.finger && w > 0.5f);
    }

    private static float[] withWeight(float[] pose, float w, boolean finger) {
        float[] out = java.util.Arrays.copyOf(pose, Emote.VALUES + 2);
        out[Emote.VALUES] = w;
        out[Emote.VALUES + 1] = finger ? 1f : 0f;
        return out;
    }

    // ---------------------------------------------------------------- wbudowane emotki

/** Nazwy wbudowanych emotek z pierwszej wersji - przy przejściu na nowy plik zastępują je nowe. */
    private static final java.util.Set<String> OLD_DEFAULTS = java.util.Set.of(
            "Machanie", "Klaskanie", "Floss", "Taniec", "Dab", "Salut", "T-Pose", "Facepalm");

    public static List<Emote> defaults() {
        List<Emote> l = new ArrayList<>();

        l.add(new Emote("Dab", 2.2f, false)
                .at(0f, pose())
                .at(0.22f, pose().head(38, 28, 0).rArm(-100, -58, 0).lArm(-40, 0, -125).body(0, -12, 0))
                .at(1.85f, pose().head(40, 30, 0).rArm(-100, -58, 0).lArm(-40, 0, -125).body(0, -12, 0))
                .at(2.2f, pose()));

        // Take the L: dłoń w „L” na czole i podskoki z kopaniem nogami na zmianę
        l.add(new Emote("L", 0.5f, true)
                .at(0f, pose().rArm(-150, -46, 14).lArm(-18, 0, -22).rLeg(-38, 0, 0).lLeg(8, 0, 0).body(4, 0, 0).head(-8, 10, 0).down(1.2f))
                .at(0.125f, pose().rArm(-150, -46, 14).lArm(-10, 0, -30).rLeg(0, 0, 0).lLeg(0, 0, 0).head(-8, 10, 0).down(0f))
                .at(0.25f, pose().rArm(-150, -46, 14).lArm(-18, 0, -22).rLeg(8, 0, 0).lLeg(-38, 0, 0).body(4, 0, 0).head(-8, 10, 0).down(1.2f))
                .at(0.375f, pose().rArm(-150, -46, 14).lArm(-10, 0, -30).head(-8, 10, 0).down(0f)));

        // środkowy palec: ręka prosto do kamery, palec w górę (dorysowany do pięści), druga ręka na biodrze,
        // głowa zadziornie przechylona; krótkie „dźgnięcie” ręką na wejściu
        Emote fu = new Emote("Środkowy palec", 2.8f, false)
                .at(0f, pose())
                .at(0.2f, pose().rArm(-84, -8, 0).lArm(-12, 0, -34).head(-4, 6, 10).body(0, 8, 0).rLeg(0, 0, 4).lLeg(0, 0, -4))
                .at(0.32f, pose().rArm(-90, -8, 0).lArm(-12, 0, -34).head(-8, 6, 12).body(0, 10, 0).rLeg(0, 0, 4).lLeg(0, 0, -4))
                .at(2.5f, pose().rArm(-90, -8, 0).lArm(-12, 0, -34).head(-8, 6, 12).body(0, 10, 0).rLeg(0, 0, 4).lLeg(0, 0, -4))
                .at(2.8f, pose());
        fu.finger = true;
        l.add(fu);

        l.add(new Emote("Floss", 0.56f, true)
                .at(0f, pose().rArm(-28, 0, -26).lArm(26, 0, -30).body(0, 0, -5).rLeg(0, 0, 9).lLeg(0, 0, 9).head(0, 0, -3))
                .at(0.14f, pose().rArm(0, 0, 0).lArm(0, 0, 0).down(0.6f))
                .at(0.28f, pose().rArm(26, 0, 30).lArm(-28, 0, 26).body(0, 0, 5).rLeg(0, 0, -9).lLeg(0, 0, -9).head(0, 0, 3))
                .at(0.42f, pose().rArm(0, 0, 0).lArm(0, 0, 0).down(0.6f)));

        // klasyczny taniec: ręce na zmianę w górę, krok w bok
        l.add(new Emote("Default", 0.64f, true)
                .at(0f, pose().rArm(-155, 0, 18).lArm(-30, 0, -12).rLeg(-24, 0, 6).lLeg(6, 0, 0).body(0, 8, 0).head(0, 8, 4).down(1.0f))
                .at(0.16f, pose().rArm(-80, 0, 30).lArm(-80, 0, -30).down(0f))
                .at(0.32f, pose().rArm(-30, 0, 12).lArm(-155, 0, -18).rLeg(6, 0, 0).lLeg(-24, 0, -6).body(0, -8, 0).head(0, -8, -4).down(1.0f))
                .at(0.48f, pose().rArm(-80, 0, 30).lArm(-80, 0, -30).down(0f)));

        // Orange Justice: ręce zamiatają nisko przed sobą, biodra na boki
        l.add(new Emote("Orange Justice", 0.72f, true)
                .at(0f, pose().rArm(-46, 0, -38).lArm(22, 0, -48).body(0, 0, 7).rLeg(0, 0, -12).lLeg(-28, 0, -4).head(6, 0, -5).down(1.4f))
                .at(0.36f, pose().rArm(22, 0, 48).lArm(-46, 0, 38).body(0, 0, -7).rLeg(-28, 0, 4).lLeg(0, 0, 12).head(6, 0, 5).down(1.4f)));

        // headbang z „rogami” nad głową
        l.add(new Emote("Headbang", 0.42f, true)
                .at(0f, pose().head(-28, 0, 0).rArm(-165, 0, 22).lArm(-165, 0, -22).body(-4, 0, 0))
                .at(0.21f, pose().head(40, 0, 0).rArm(-150, 0, 16).lArm(-150, 0, -16).body(10, 0, 0).down(1.2f)));

        // robot: ostre, „szarpane” ruchy (pary klatek tuż obok siebie zamiast płynnego przejścia)
        l.add(new Emote("Robot", 1.6f, true)
                .at(0f, pose().rArm(-90, 0, 0).lArm(0, 0, 0).head(0, 0, 0))
                .at(0.36f, pose().rArm(-90, 0, 0).lArm(0, 0, 0).head(0, 0, 0))
                .at(0.4f, pose().rArm(-90, 0, 0).lArm(-90, 0, 0).head(0, 30, 0))
                .at(0.76f, pose().rArm(-90, 0, 0).lArm(-90, 0, 0).head(0, 30, 0))
                .at(0.8f, pose().rArm(0, 0, 90).lArm(-90, 0, 0).head(0, -30, 0).body(0, -15, 0))
                .at(1.16f, pose().rArm(0, 0, 90).lArm(-90, 0, 0).head(0, -30, 0).body(0, -15, 0))
                .at(1.2f, pose().rArm(0, 0, 90).lArm(0, 0, -90).head(0, 0, 0).body(0, 0, 0).down(0.8f))
                .at(1.56f, pose().rArm(0, 0, 90).lArm(0, 0, -90).head(0, 0, 0).down(0.8f)));

        // poza kołem - do wybrania w edytorze
        Emote wave = new Emote("Machanie", 0.9f, true)
                .at(0f, pose().rArm(0, 0, 150).lArm(0, 0, -6).head(0, -8, 4))
                .at(0.45f, pose().rArm(0, -10, 118).lArm(0, 0, -6).head(0, -8, -2));
        wave.inWheel = false;
        l.add(wave);
        Emote tpose = new Emote("T-Pose", 3.0f, false)
                .at(0f, pose())
                .at(0.35f, pose().rArm(0, 0, 90).lArm(0, 0, -90))
                .at(2.65f, pose().rArm(0, 0, 90).lArm(0, 0, -90))
                .at(3.0f, pose());
        tpose.inWheel = false;
        l.add(tpose);
        return l;
    }
}
