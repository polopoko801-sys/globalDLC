"""
IOSMC - prosty launcher Minecraft Java (vanilla) z ciemnym interfejsem.
Tylko biblioteka standardowa Pythona (tkinter, urllib, zipfile, subprocess).

Logowanie: oficjalne konto Microsoft (device code). Wymaga Client ID z Azure
(portal.azure.com -> rejestracja aplikacji, konta osobiste, redirect http://localhost).
"""
import concurrent.futures
import glob
import json
import math
import os
import queue
import random
import shutil
import subprocess
import threading
import time
import tkinter as tk
import urllib.error
import urllib.parse
import urllib.request
import webbrowser
import zipfile
from pathlib import Path
from tkinter import messagebox

# ---------------------------------------------------------------- stałe
HOME = Path.home() / ".iosmc"
MC = HOME / "minecraft"
CONFIG = HOME / "config.json"
MANIFEST = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"
DEVICE_URL = "https://login.microsoftonline.com/consumers/oauth2/v2.0/devicecode"
TOKEN_URL = "https://login.microsoftonline.com/consumers/oauth2/v2.0/token"
SCOPE = "XboxLive.signin offline_access"
ASSET_URL = "https://resources.download.minecraft.net/"

# ---------------------------------------------------------------- wygląd (własna paleta)
BG_TOP = "#0A0D18"
BG_BOT = "#182140"
CARD = "#1B2136"
CARD_EDGE = "#2B3352"
CARD_HI = "#252E4A"
SHADOW = "#06080F"
HAIR = "#2A3350"
BAR = "#0F1423"
SEG_BG = "#131A2C"
SEG_ON = "#3B4466"
TEXT = "#F5F5F7"
MUTED = "#A0A7BD"
DIM = "#6E7692"
WHITE = "#FFFFFF"
DARK = "#0A0D18"
BLUE = "#0A84FF"
GREEN = "#30D158"
RED = "#FF453A"
GRAY_BTN = "#2C3453"
FONT = "Segoe UI Variable Text"
FONT_D = "Segoe UI Variable Display"
BAND_COLORS = {"natural": ["#0E3B36", "#12514A", "#17405E", "#1B2F63", "#2A2A66"], "sunset": ["#2B1840", "#4A1F4F", "#7A2B57", "#B1405E", "#E0706A"]}
BAND_AMP = {"natural": 0.10, "sunset": 0.12}
TABS = [("home", "Graj"), ("account", "Konto"), ("settings", "Ustawienia")]
BACKGROUNDS = [("natural", "Natural"), ("night", "Noc"), ("sunset", "Zachód"), ("photo", "Zdjęcie")]
PHOTO = HOME / "background.jpg"
PHOTO_PREPARED = HOME / "background_prepared.png"
VERSION_TYPES_PL = {"release": "stabilna", "snapshot": "migawka", "old_beta": "beta", "old_alpha": "alfa"}


def prepare_photo():
    """Przycina zdjęcie do 1280x800, przyciemnia i zapisuje jako PNG (Tk czyta PNG bez Pillow)."""
    if not PHOTO.exists():
        return None
    if PHOTO_PREPARED.exists() and PHOTO_PREPARED.stat().st_mtime >= PHOTO.stat().st_mtime:
        return PHOTO_PREPARED
    ps = f"""
Add-Type -AssemblyName System.Drawing
$src = [System.Drawing.Image]::FromFile('{PHOTO}')
$W = 1280; $H = 800
$bmp = New-Object System.Drawing.Bitmap $W, $H
$g = [System.Drawing.Graphics]::FromImage($bmp)
$g.InterpolationMode = 'HighQualityBicubic'
$s = [Math]::Max($W / $src.Width, $H / $src.Height)
$w = $src.Width * $s; $h = $src.Height * $s
$g.DrawImage($src, [single](($W - $w) / 2), [single](($H - $h) / 2), [single]$w, [single]$h)
$shade = New-Object System.Drawing.SolidBrush ([System.Drawing.Color]::FromArgb(140, 8, 11, 24))
$g.FillRectangle($shade, 0, 0, $W, $H)
$bmp.Save('{PHOTO_PREPARED}', [System.Drawing.Imaging.ImageFormat]::Png)
$g.Dispose(); $bmp.Dispose(); $src.Dispose()
"""
    subprocess.run(["powershell", "-NoProfile", "-Command", ps], check=True, capture_output=True)
    return PHOTO_PREPARED


def _rgb(h):
    return tuple(int(h[i:i + 2], 16) for i in (1, 3, 5))


def _hex(t):
    return "#%02X%02X%02X" % tuple(max(0, min(255, int(v))) for v in t)


def mix(a, b, t):
    ra, rb = _rgb(a), _rgb(b)
    return _hex(tuple(ra[k] + (rb[k] - ra[k]) * t for k in range(3)))


def font(size, bold=False, disp=False):
    return (FONT_D if disp else FONT, size, "bold" if bold else "normal")


# ---------------------------------------------------------------- konfiguracja
def load_cfg():
    cfg = {"clientId": "", "ram": 4096, "account": None}
    try:
        if CONFIG.exists():
            cfg.update(json.loads(CONFIG.read_text(encoding="utf-8")))
    except (OSError, ValueError):
        pass
    return cfg


def save_cfg(cfg):
    HOME.mkdir(parents=True, exist_ok=True)
    CONFIG.write_text(json.dumps(cfg, indent=2), encoding="utf-8")


# ---------------------------------------------------------------- HTTP
def http(method, url, body=None, headers=None):
    req = urllib.request.Request(url, data=body, method=method, headers=headers or {})
    try:
        with urllib.request.urlopen(req, timeout=30) as r:
            return r.status, r.read()
    except urllib.error.HTTPError as e:
        return e.code, e.read()


def http_json(method, url, obj=None, form=None, headers=None):
    hdrs = dict(headers or {})
    body = None
    if form is not None:
        body = urllib.parse.urlencode(form).encode()
        hdrs["Content-Type"] = "application/x-www-form-urlencoded"
    elif obj is not None:
        body = json.dumps(obj).encode()
        hdrs["Content-Type"] = "application/json"
    hdrs.setdefault("Accept", "application/json")
    status, raw = http(method, url, body, hdrs)
    try:
        return status, json.loads(raw.decode("utf-8") or "null")
    except ValueError:
        return status, {}


def download(url, dst: Path):
    if dst.exists() and dst.stat().st_size > 0:
        return
    dst.parent.mkdir(parents=True, exist_ok=True)
    tmp = dst.with_name(dst.name + ".part")
    with urllib.request.urlopen(url, timeout=60) as r, open(tmp, "wb") as f:
        shutil.copyfileobj(r, f)
    tmp.replace(dst)


# ---------------------------------------------------------------- logowanie
def start_device_login(cid):
    status, d = http_json("POST", DEVICE_URL, form={"client_id": cid, "scope": SCOPE})
    if status != 200:
        raise RuntimeError(f"Microsoft odrzucił żądanie kodu ({status}): {d}")
    return d


def poll_device_login(cid, d):
    interval = int(d.get("interval", 5))
    deadline = time.time() + int(d.get("expires_in", 900))
    while time.time() < deadline:
        time.sleep(interval)
        status, t = http_json("POST", TOKEN_URL, form={
            "grant_type": "urn:ietf:params:oauth:grant-type:device_code",
            "client_id": cid,
            "device_code": d["device_code"],
        })
        if "access_token" in t:
            return from_ms_token(t["access_token"], t.get("refresh_token", ""))
        err = t.get("error", "")
        if err == "authorization_pending":
            continue
        if err == "slow_down":
            interval += 5
            continue
        raise RuntimeError(f"logowanie przerwane: {err or status}")
    raise RuntimeError("minął czas na logowanie")


def refresh_login(cid, refresh):
    status, t = http_json("POST", TOKEN_URL, form={
        "client_id": cid,
        "grant_type": "refresh_token",
        "refresh_token": refresh,
        "scope": SCOPE,
    })
    if "access_token" not in t:
        raise RuntimeError("sesja wygasła - zaloguj się ponownie w zakładce Konto")
    return from_ms_token(t["access_token"], t.get("refresh_token", refresh))


def from_ms_token(ms, refresh):
    _, xbl = http_json("POST", "https://user.auth.xboxlive.com/user/authenticate", obj={
        "Properties": {"AuthMethod": "RPS", "SiteName": "user.auth.xboxlive.com", "RpsTicket": "d=" + ms},
        "RelyingParty": "http://auth.xboxlive.com",
        "TokenType": "JWT",
    })
    if "Token" not in xbl:
        raise RuntimeError("Xbox Live odrzucił logowanie")
    uhs = xbl["DisplayClaims"]["xui"][0]["uhs"]

    _, xsts = http_json("POST", "https://xsts.auth.xboxlive.com/xsts/authorize", obj={
        "Properties": {"SandboxId": "RETAIL", "UserTokens": [xbl["Token"]]},
        "RelyingParty": "rp://api.minecraftservices.com/",
        "TokenType": "JWT",
    })
    if "XErr" in xsts:
        raise RuntimeError(f"konto Microsoft nie ma połączonego Xbox (kod {xsts['XErr']})")

    _, mc = http_json("POST", "https://api.minecraftservices.com/authentication/login_with_xbox", obj={
        "identityToken": f"XBL3.0 x={uhs};{xsts['Token']}",
    })
    mc_tok = mc.get("access_token")
    if not mc_tok:
        raise RuntimeError("Minecraft odrzucił logowanie")

    status, prof = http_json("GET", "https://api.minecraftservices.com/minecraft/profile",
                             headers={"Authorization": "Bearer " + mc_tok})
    if status != 200 or "id" not in prof:
        raise RuntimeError("na tym koncie Microsoft nie ma kupionego Minecrafta")
    return {"name": prof["name"], "uuid": prof["id"], "token": mc_tok, "refresh": refresh}


# ---------------------------------------------------------------- instalacja
def allowed(rules):
    """Reguły Mojang: brak reguł = dozwolone; features są wyłączone; os=windows; x86 pomijamy."""
    if not rules:
        return True
    ok = False
    for r in rules:
        if "features" in r:
            continue
        os_info = r.get("os")
        if os_info:
            if os_info.get("name") != "windows":
                continue
            if os_info.get("arch") == "x86":
                continue
        ok = r.get("action") == "allow"
    return ok


def version_json(vid):
    f = MC / "versions" / vid / f"{vid}.json"
    if not f.exists():
        _, man = http_json("GET", MANIFEST)
        for v in man["versions"]:
            if v["id"] == vid:
                download(v["url"], f)
                break
        else:
            raise RuntimeError(f"nie znaleziono wersji {vid}")
    return json.loads(f.read_text(encoding="utf-8"))


def unzip_natives(jar: Path, dst: Path):
    dst.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(jar) as z:
        for name in z.namelist():
            if name.startswith("META-INF") or name.endswith("/"):
                continue
            if not name.endswith((".dll", ".so", ".dylib")):
                continue
            with z.open(name) as src, open(dst / Path(name).name, "wb") as out:
                shutil.copyfileobj(src, out)


def classpath_for(v):
    cp = []
    for lib in v["libraries"]:
        if not allowed(lib.get("rules")):
            continue
        art = lib.get("downloads", {}).get("artifact")
        if art:
            cp.append(str(MC / "libraries" / art["path"]))
    return cp


def install(vid, say):
    """say(tekst, ulamek_0_1_lub_None) - aktualizacja statusu w UI."""
    say("Pobieram dane wersji...")
    v = version_json(vid)
    vdir = MC / "versions" / vid
    download(v["downloads"]["client"]["url"], vdir / f"{vid}.jar")

    natives = vdir / "natives"
    say("Pobieram biblioteki...")
    for lib in v["libraries"]:
        if not allowed(lib.get("rules")):
            continue
        d = lib.get("downloads", {})
        art = d.get("artifact")
        if art:
            p = MC / "libraries" / art["path"]
            download(art["url"], p)
            if ":natives-windows" in lib.get("name", ""):
                unzip_natives(p, natives)
        nat = lib.get("natives", {})
        classifiers = d.get("classifiers", {})
        if nat.get("windows") and classifiers:
            key = nat["windows"].replace("${arch}", "64")
            ca = classifiers.get(key)
            if ca:
                p = MC / "libraries" / ca["path"]
                download(ca["url"], p)
                unzip_natives(p, natives)

    say("Pobieram indeks assetów...")
    ai = v["assetIndex"]
    idx = MC / "assets" / "indexes" / f"{ai['id']}.json"
    download(ai["url"], idx)
    objects = json.loads(idx.read_text(encoding="utf-8"))["objects"]
    total = len(objects)
    done = [0]
    lock = threading.Lock()

    def fetch(h):
        p = MC / "assets" / "objects" / h[:2] / h
        download(ASSET_URL + h[:2] + "/" + h, p)
        with lock:
            done[0] += 1
            n = done[0]
        if n % 50 == 0 or n == total:
            say(f"Pobieram assety: {n} / {total}", n / total)

    with concurrent.futures.ThreadPoolExecutor(max_workers=16) as ex:
        for fut in [ex.submit(fetch, o["hash"]) for o in objects.values()]:
            fut.result()
    say("Instalacja zakończona.")


# ---------------------------------------------------------------- uruchomienie
def find_java():
    cands = []
    jh = os.environ.get("JAVA_HOME")
    if jh:
        cands.append(Path(jh) / "bin" / "javaw.exe")
    for pat in ["C:/Program Files/Eclipse Adoptium/*/bin/javaw.exe",
                "C:/Program Files/Java/*/bin/javaw.exe",
                str(Path.home() / ".jdks" / "*" / "bin" / "javaw.exe")]:
        cands.extend(Path(p) for p in sorted(glob.glob(pat), reverse=True))
    for name in ("javaw", "java"):
        w = shutil.which(name)
        if w:
            cands.append(Path(w))
    for c in cands:
        if c.exists():
            return str(c)
    raise RuntimeError("nie znaleziono Javy - zainstaluj Java 21 lub nowszą")


def arg_list(items):
    out = []
    for a in items or []:
        if isinstance(a, str):
            out.append(a)
            continue
        if "rules" in a and not allowed(a["rules"]):
            continue
        val = a.get("value")
        if isinstance(val, str):
            out.append(val)
        elif isinstance(val, list):
            out.extend(val)
    return out


def launch(vid, acc, ram_mb):
    v = version_json(vid)
    vdir = MC / "versions" / vid
    cp = classpath_for(v) + [str(vdir / f"{vid}.jar")]
    vars_ = {
        "auth_player_name": acc["name"], "auth_uuid": acc["uuid"],
        "auth_access_token": acc["token"], "auth_session": acc["token"],
        "auth_xuid": "", "clientid": "", "user_type": "msa", "user_properties": "{}",
        "version_name": vid, "version_type": v.get("type", "release"),
        "game_directory": str(MC), "assets_root": str(MC / "assets"),
        "assets_index_name": v["assetIndex"]["id"],
        "natives_directory": str(vdir / "natives"),
        "launcher_name": "IOSMC", "launcher_version": "1.0",
        "classpath": os.pathsep.join(cp),
        "resolution_width": "854", "resolution_height": "480",
    }

    def sub(s):
        for k, val in vars_.items():
            s = s.replace("${" + k + "}", val)
        return s

    if "arguments" in v:
        jvm = arg_list(v["arguments"].get("jvm"))
        game = arg_list(v["arguments"].get("game"))
    else:
        jvm = ["-Djava.library.path=${natives_directory}", "-cp", "${classpath}"]
        game = v.get("minecraftArguments", "").split()

    cmd = [find_java(), f"-Xmx{ram_mb}M"] + [sub(x) for x in jvm] + [v["mainClass"]] + [sub(x) for x in game]
    MC.mkdir(parents=True, exist_ok=True)
    (MC / "logs").mkdir(exist_ok=True)
    log = open(MC / "logs" / "iosmc-latest.log", "w", encoding="utf-8", errors="replace")
    return subprocess.Popen(cmd, cwd=str(MC), stdout=log, stderr=subprocess.STDOUT)


# ---------------------------------------------------------------- rysowanie
def rrect_pts(x1, y1, x2, y2, r):
    r = max(0, min(r, (y2 - y1) / 2, (x2 - x1) / 2))
    return [x1 + r, y1, x2 - r, y1, x2, y1, x2, y1 + r, x2, y2 - r, x2, y2,
            x2 - r, y2, x1 + r, y2, x1, y2, x1, y2 - r, x1, y1 + r, x1, y1]


def rrect(c, x1, y1, x2, y2, r, **kw):
    return c.create_polygon(rrect_pts(x1, y1, x2, y2, r), smooth=True, **kw)


def cube_pts(cx, cy, s):
    """Punkty trzech ścian kostki: [lewa, prawa, góra]."""
    left = [cx - s * 0.9, cy - s * 0.5, cx, cy, cx, cy + s, cx - s * 0.9, cy + s * 0.5]
    right = [cx + s * 0.9, cy - s * 0.5, cx, cy, cx, cy + s, cx + s * 0.9, cy + s * 0.5]
    top = [cx, cy - s, cx + s * 0.9, cy - s * 0.5, cx, cy, cx - s * 0.9, cy - s * 0.5]
    return [left, right, top]


def cube(c, cx, cy, s, tags=()):
    """Mój własny znak: izometryczny blok trawy (rysowany wielokątami)."""
    for pts, col in zip(cube_pts(cx, cy, s), ("#2E9E5B", "#1C7444", "#8BE8A4")):
        c.create_polygon(pts, fill=col, outline="", tags=tags)


def initials(name):
    parts = [p for p in name.replace("_", " ").split() if p]
    if not parts:
        return "?"
    return (parts[0][0] + (parts[1][0] if len(parts) > 1 else "")).upper()


def avatar_color(name):
    palette = ["#0A84FF", "#30D158", "#FF9F0A", "#BF5AF2", "#FF375F", "#64D2FF"]
    return palette[sum(map(ord, name or "?")) % len(palette)]


# ---------------------------------------------------------------- aplikacja
class App(tk.Tk):
    def __init__(self):
        super().__init__()
        self.title("IOSMC")
        self.geometry("1120x740")
        self.minsize(960, 640)
        self.configure(bg=BG_TOP)

        self.cfg = load_cfg()
        self.cfg.setdefault("ram", 4096)
        self.q = queue.Queue()
        self.versions = {}          # id -> typ
        self.page = "home"
        self.selected = None
        self.snap = False
        self.scroll = 0
        self.busy = False
        self.progress = None        # 0..1 albo None (animacja)
        self.status = "Wczytywanie listy wersji..."
        self.acc_msg = ""
        self.code_win = None
        self.hover = None           # tag aktualnie najechanego elementu
        self.sel_cur = None         # animowana pozycja podświetlenia wersji
        self.sel_target = None
        self._row_geom = None
        self.pressed = None         # tag wciśniętego elementu
        self.off = 0.0              # przesunięcie strony podczas przejścia
        self.t0 = time.time()
        self.frame = 0
        self._bg_key = None
        self._bg_items = None
        self._photo_img = None

        self.c = tk.Canvas(self, bg=BG_TOP, highlightthickness=0, bd=0)
        self.c.pack(fill="both", expand=True)

        self.client_var = tk.StringVar(value=self.cfg.get("clientId", ""))
        self.client_entry = tk.Entry(self.c, textvariable=self.client_var, font=font(13), relief="flat",
                                     bg="#0E1322", fg=TEXT, insertbackground=TEXT,
                                     highlightthickness=1, highlightbackground=CARD_EDGE, highlightcolor=BLUE)

        self.c.bind("<Configure>", lambda e: self.on_resize())
        self.c.bind("<ButtonPress-1>", self.on_press)
        self.c.bind("<ButtonRelease-1>", self.on_release)
        self.c.bind("<Motion>", self.on_motion)
        self.c.bind("<Leave>", lambda e: self._set_hover(None))
        self.bind("<MouseWheel>", self.on_wheel)

        self.after(50, self._pump)
        self.after(50, self._anim)
        threading.Thread(target=self._load_versions, daemon=True).start()

    # --- kolejka do wątku UI
    def ui(self, fn, *a, **kw):
        self.q.put(lambda: fn(*a, **kw))

    def _pump(self):
        try:
            while True:
                self.q.get_nowait()()
        except queue.Empty:
            pass
        self.after(50, self._pump)

    def _anim(self):
        """~30 fps: tło, płynne przejście strony, pasek postępu."""
        self.frame += 1
        try:
            self.draw_dynamic_bg()
            if abs(self.off) > 0.5:
                new = self.off * 0.6
                self.c.move("ui", new - self.off, 0)
                self.off = new
            elif self.off != 0:
                self.c.move("ui", -self.off, 0)
                self.off = 0.0
            if self.page == "home" and self.sel_target is not None and self.sel_cur is not None \
                    and abs(self.sel_target - self.sel_cur) > 0.3:
                self.sel_cur += (self.sel_target - self.sel_cur) * 0.25
                self.draw_sel_indicator(self.off)
            if self.busy and self.page == "home" and self.frame % 5 == 0:
                self.render()
        except tk.TclError:
            pass
        self.after(50, self._anim)

    # --- zdarzenia myszy
    def _act_at(self, x, y):
        for it in reversed(self.c.find_overlapping(x, y, x, y)):
            for t in self.c.gettags(it):
                if t.startswith("act:"):
                    return t
        return None

    def _set_hover(self, tag):
        if tag != self.hover:
            self.hover = tag
            self.c.config(cursor="hand2" if tag else "")
            self.render()

    def on_motion(self, e):
        self._set_hover(self._act_at(e.x, e.y))

    def on_press(self, e):
        self.pressed = self._act_at(e.x, e.y)
        if self.pressed:
            self.render()

    def on_release(self, e):
        tag = self._act_at(e.x, e.y)
        pressed, self.pressed = self.pressed, None
        if tag and tag == pressed:
            name, _, arg = tag[4:].partition(":")
            self.dispatch(name, arg)
        else:
            self.render()

    def on_wheel(self, e):
        if self.page == "home":
            self.scroll = max(0, self.scroll + (-1 if e.delta > 0 else 1))
            self.render()

    def go(self, page):
        if page == self.page:
            return
        order = [k for k, _ in TABS]
        step = 1 if order.index(page) > order.index(self.page) else -1
        self.page = page
        self.off = 40.0 * step
        self.render()

    def dispatch(self, name, arg=""):
        if name == "tab":
            self.go(arg)
            return
        if name == "play":
            self.play()
        elif name == "login":
            self.start_login()
        elif name == "logout":
            self.cfg["account"] = None
            save_cfg(self.cfg)
            self.acc_msg = "Wylogowano."
        elif name == "save":
            self.save_settings()
        elif name == "folder":
            self.open_folder()
        elif name == "snap":
            self.snap = not self.snap
            self.scroll = 0
            self.ensure_selection()
        elif name == "ver":
            self.selected = arg
        elif name == "scroll":
            self.scroll = max(0, self.scroll + int(arg))
        elif name == "bg":
            self.cfg["background"] = arg
            save_cfg(self.cfg)
        elif name == "ram":
            self.cfg["ram"] = max(2048, min(16384, int(self.cfg.get("ram", 4096)) + 512 * int(arg)))
            save_cfg(self.cfg)
        self.render()

    # --- dane
    def visible_ids(self):
        return [v for v, t in self.versions.items() if t == "release" or (self.snap and t == "snapshot")]

    def ensure_selection(self):
        ids = self.visible_ids()
        if self.selected not in ids:
            self.selected = ids[0] if ids else None

    def _load_versions(self):
        try:
            _, man = http_json("GET", MANIFEST)
            self.versions = {v["id"]: v["type"] for v in man["versions"]}
            self.ui(self._versions_loaded)
        except Exception as e:
            self.ui(self.set_status, f"Nie udało się pobrać listy wersji: {e}")

    def _versions_loaded(self):
        self.ensure_selection()
        self.set_status("Wybierz wersję i kliknij Graj.")

    def set_status(self, text, frac=None):
        self.status = text
        self.progress = frac
        self.render()

    def ram_text(self):
        ram = int(self.cfg.get("ram", 4096))
        return f"{ram / 1024:g} GB pamięci"

    # --- gra
    def play(self):
        if self.busy:
            return
        if not self.selected:
            self.set_status("Najpierw wybierz wersję.")
            return
        if not self.cfg.get("account"):
            self.set_status("Najpierw zaloguj się w zakładce Konto.")
            self.go("account")
            return
        self.busy = True
        self.set_status("Start...")
        threading.Thread(target=self._play_worker, args=(self.selected,), daemon=True).start()

    def _play_worker(self, vid):
        try:
            cid = self.cfg.get("clientId", "").strip()
            if not cid:
                raise RuntimeError("wpisz Client ID w Ustawieniach")
            self.ui(self.set_status, "Odświeżam sesję...")
            acc = refresh_login(cid, self.cfg["account"]["refresh"])
            self.cfg["account"] = acc
            save_cfg(self.cfg)
            install(vid, lambda s, frac=None: self.ui(self.set_status, s, frac))
            self.ui(self.set_status, f"Uruchamiam Minecraft {vid}...")
            launch(vid, acc, int(self.cfg["ram"]))
            self.ui(self.set_status, "Gra uruchomiona.")
        except Exception as e:
            self.ui(self.set_status, f"Błąd: {e}")
        finally:
            self.ui(self._set_busy, False)

    def _set_busy(self, b):
        self.busy = b
        self.render()

    # --- logowanie
    def start_login(self):
        cid = self.cfg.get("clientId", "").strip()
        if not cid:
            messagebox.showinfo("IOSMC", "Najpierw wpisz Client ID w Ustawieniach.")
            self.go("settings")
            return
        self.acc_msg = "Pobieram kod..."
        self.render()
        threading.Thread(target=self._login_worker, args=(cid,), daemon=True).start()

    def _login_worker(self, cid):
        try:
            d = start_device_login(cid)
            self.ui(self._show_code, d["user_code"], d["verification_uri"])
            self.ui(self._set_acc_msg, "Wpisz kod w przeglądarce...")
            acc = poll_device_login(cid, d)
            self.cfg["account"] = acc
            save_cfg(self.cfg)
            self.ui(self._login_done, "Zalogowano.")
        except Exception as e:
            self.ui(self._login_done, f"Błąd: {e}")

    def _set_acc_msg(self, msg):
        self.acc_msg = msg
        self.render()

    def _show_code(self, code, uri):
        try:
            webbrowser.open(uri)
        except Exception:
            pass
        win = tk.Toplevel(self)
        win.title("Logowanie Microsoft")
        win.configure(bg=CARD)
        win.resizable(False, False)
        tk.Label(win, text="Wpisz ten kod na stronie Microsoft:", bg=CARD, fg=TEXT,
                 font=font(12)).pack(padx=24, pady=(20, 4))
        tk.Label(win, text=code, bg=CARD, fg=BLUE, font=font(28, True, True)).pack(padx=24, pady=(0, 20))
        self.code_win = win

    def _login_done(self, msg):
        if self.code_win is not None:
            self.code_win.destroy()
            self.code_win = None
        self.acc_msg = msg
        self.render()

    def save_settings(self):
        self.cfg["clientId"] = self.client_var.get().strip()
        save_cfg(self.cfg)
        self.acc_msg = "Zapisano ustawienia."
        self.render()

    def open_folder(self):
        MC.mkdir(parents=True, exist_ok=True)
        os.startfile(str(MC))

    # --- tło (statyczne i animowane)
    def on_resize(self):
        c = self.c
        w, h = c.winfo_width(), c.winfo_height()
        if w < 50 or h < 50:
            return
        c.delete("bgs")
        self._bg_key = None
        steps = 80
        for i in range(steps):
            col = mix(BG_TOP, BG_BOT, i / steps)
            c.create_rectangle(0, h * i / steps, w, h * (i + 1) / steps + 1, fill=col, outline="",
                               tags=("bgs",))
        self.render()

    def draw_dynamic_bg(self):
        """Animowane tło. Elementy tworzone raz, potem tylko aktualizowane (bez usuwania i tworzenia co klatkę)."""
        c = self.c
        w, h = c.winfo_width(), c.winfo_height()
        if w < 50 or h < 50:
            return
        theme = self.cfg.get("background", "natural")
        if theme == "photo" and not PHOTO.exists():
            theme = "natural"
        key = (theme, w, h)
        if self._bg_key != key:
            c.delete("bgd")
            self._bg_key = key
            self._bg_items = self._make_bg(theme, w, h)
            self._bg_items["floats"] = self._make_floats()
            self._bg_items["glow"] = self._make_glow()
            c.tag_lower("bgd")
            c.tag_lower("bgs")
        self._update_bg(theme, w, h, time.time() - self.t0)
        self._update_deco(w, h, time.time() - self.t0)

    def _make_floats(self):
        """Unoszące się kostki (dekoracja strony głównej)."""
        out = []
        for fx, fy, s, ph in [(0.10, 0.90, 14, 0.0), (0.24, 0.95, 9, 2.0), (0.38, 0.87, 11, 4.0)]:
            ids = [self.c.create_polygon(0, 0, 0, 0, 0, 0, fill=col, outline="", tags=("bgd", "bgfloat"))
                   for col in ("#2E9E5B", "#1C7444", "#8BE8A4")]
            out.append((ids, fx, fy, s, ph))
        return out

    def _make_glow(self):
        """Poświata wokół przycisku „Graj” - warstwy o rosnącym promieniu."""
        return [self.c.create_polygon(0, 0, 0, 0, 0, 0, fill=BG_TOP, outline="", smooth=True,
                                      tags=("bgd", "glow")) for _ in range(4)]

    def _update_deco(self, w, h, t):
        c = self.c
        items = self._bg_items
        for ids, fx, fy, s, ph in items.get("floats", []):
            cx = w * fx + math.sin(t * 0.6 + ph) * 10
            cy = h * fy + math.cos(t * 0.8 + ph) * 12
            for oid, pts in zip(ids, cube_pts(cx, cy, s)):
                c.coords(oid, *pts)
        f = 0.6 + 0.4 * math.sin(t * 1.6)
        for i, oid in enumerate(items.get("glow", [])):
            g = 8 + i * 7
            c.coords(oid, *rrect_pts(48 - g, 292 - g, 318 + g, 354 + g, 30 + g))
            c.itemconfig(oid, fill=mix(BG_TOP, BLUE, f * 0.22 * (1 - i / 4)))
        st = "normal" if self.page == "home" else "hidden"
        c.itemconfigure("bgfloat", state=st)
        c.itemconfigure("glow", state=st)

    def _make_bg(self, theme, w, h):
        c = self.c
        if theme == "night":
            rnd = random.Random(3)
            stars = []
            for _ in range(90):
                x, y = rnd.uniform(0, w), rnd.uniform(0, h * 0.8)
                r, freq, ph = rnd.uniform(0.6, 1.8), rnd.uniform(0.8, 3.0), rnd.uniform(0, 6.28)
                oid = c.create_oval(x - r, y - r, x + r, y + r, fill=BG_TOP, outline="", tags=("bgd",))
                stars.append((oid, freq, ph))
            mx, my, mr = w * 0.86, h * 0.14, min(w, h) * 0.05
            c.create_oval(mx - mr, my - mr, mx + mr, my + mr, fill="#E8E6D9", outline="", tags=("bgd",))
            c.create_oval(mx - mr * 0.55 + mr * 0.5, my - mr * 0.6, mx + mr * 1.05, my + mr * 0.55,
                          fill="#121A31", outline="", tags=("bgd",))
            return {"stars": stars}

        colors = BAND_COLORS.get(theme, [])
        steps = max(12, w // 50)
        if theme == "photo":
            if self._photo_img is None:
                path = prepare_photo()
                if path:
                    self._photo_img = tk.PhotoImage(file=str(path))
            if self._photo_img is not None:
                c.create_image(w / 2, h / 2, image=self._photo_img, tags=("bgd",))
            return {"bands": [], "steps": 1, "parts": []}
        bands = [c.create_polygon([0, 0, 0, 0, 0, 0], fill=col, outline="", smooth=True, tags=("bgd",))
                 for col in colors]
        parts = []
        if theme == "natural":
            rnd = random.Random(7)
            for _ in range(45):
                x, y = rnd.uniform(0, w), rnd.uniform(0, h)
                r = rnd.uniform(1.5, 3.5)
                oid = c.create_oval(x - r, y - r, x + r, y + r, fill="#9FE8C4", outline="", tags=("bgd",))
                parts.append([oid, x, y, rnd.uniform(8, 26), r, rnd.uniform(0, 6.28)])
        return {"bands": bands, "steps": steps, "parts": parts}

    def _update_bg(self, theme, w, h, t):
        c = self.c
        items = self._bg_items
        if theme == "night":
            for oid, freq, ph in items["stars"]:
                v = 0.45 + 0.55 * (0.5 + 0.5 * math.sin(t * freq + ph))
                c.itemconfig(oid, fill=mix(BG_TOP, "#ECEEFF", v))
            return
        steps = items["steps"]
        amp = h * BAND_AMP[theme]
        for i, oid in enumerate(items["bands"]):
            base = h * (0.42 + 0.09 * i)
            thick = h * (0.26 - 0.02 * i)
            spd = 0.22 + 0.06 * i
            pts = []
            for k in range(steps + 1):
                x = w * k / steps
                pts += [x, base + amp * math.sin(x / w * 2 * math.pi * (1.1 + 0.25 * i) + t * spd + i * 1.7)]
            for k in range(steps, -1, -1):
                x = w * k / steps
                pts += [x, base + thick + amp * 0.6 * math.sin(x / w * 2 * math.pi * (0.9 + 0.2 * i)
                                                             - t * spd * 0.7 + i)]
            c.coords(oid, *pts)
        dt = 1 / 30
        for p in items["parts"]:
            oid, x, y, vy, r, ph = p
            y -= vy * dt
            x += math.sin(t * 0.8 + ph) * 12 * dt
            if y < -10:
                y = h + 10
                x = random.uniform(0, w)
            p[1], p[2] = x, y
            c.coords(oid, x - r, y - r, x + r, y + r)

    # --- elementy interfejsu
    def render(self):
        c = self.c
        for it in c.find_all():
            if not ({"bgs", "bgd"} & set(c.gettags(it))):
                c.delete(it)
        w, h = c.winfo_width(), c.winfo_height()
        if w < 50 or h < 50:
            return
        self.draw_top(w)
        for it in c.find_all():  # pasek górny zostaje w miejscu podczas przejścia
            c.addtag_withtag("top", it)
        if self.page == "home":
            self.draw_home(w, h)
        elif self.page == "account":
            self.draw_account(w, h)
        else:
            self.draw_settings(w, h)
        for it in c.find_all():
            tags = set(c.gettags(it))
            if not ({"bgs", "bgd", "top"} & tags):
                c.addtag_withtag("ui", it)
        c.move("ui", self.off, 0)

    def text(self, x, y, s, size=13, bold=False, color=TEXT, anchor="w", width=None, disp=False, tags=()):
        kw = {"width": width} if width else {}
        return self.c.create_text(x, y, text=s, fill=color, anchor=anchor,
                                  font=font(size, bold, disp), tags=tags, **kw)

    def card(self, x1, y1, x2, y2, r=22, fill=CARD):
        rrect(self.c, x1, y1 + 8, x2, y2 + 8, r, fill=SHADOW, outline="")
        rrect(self.c, x1, y1, x2, y2, r, fill=fill, outline=CARD_EDGE)
        self.c.create_line(x1 + r, y1 + 1, x2 - r, y1 + 1, fill="#303A5E")

    def btn(self, x1, y1, x2, y2, label, act, color=BLUE, fg=WHITE, size=12, bold=True, r=None,
            shadow=False):
        tag = "act:" + act if act else None
        tags = (tag,) if tag else ()
        base = color
        if tag and self.pressed == tag:
            base = mix(color, "#000000", 0.25)
        elif tag and self.hover == tag:
            base = mix(color, "#FFFFFF", 0.12)
        rad = (y2 - y1) / 2 if r is None else r
        if shadow:
            rrect(self.c, x1, y1 + 6, x2, y2 + 6, rad, fill=mix(color, "#000000", 0.55), outline="", tags=tags)
        rrect(self.c, x1, y1, x2, y2, rad, fill=base, outline="", tags=tags)
        self.c.create_text((x1 + x2) / 2, (y1 + y2) / 2, text=label, fill=fg, font=font(size, bold), tags=tags)

    def draw_top(self, w):
        c = self.c
        c.create_rectangle(0, 0, w, 66, fill=BAR, outline="")
        c.create_line(0, 66, w, 66, fill=HAIR)
        rrect(c, 24, 16, 60, 52, 10, fill="#16203A", outline=CARD_EDGE)
        cube(c, 42, 34, 9)
        self.text(72, 34, "IOSMC", 15, True, disp=True)

        nw, nh = 380, 38
        nx, ny = (w - nw) // 2, 14
        rrect(c, nx, ny, nx + nw, ny + nh, nh / 2, fill=SEG_BG, outline=CARD_EDGE)
        seg = nw / len(TABS)
        for i, (key, label) in enumerate(TABS):
            x1 = nx + i * seg
            x2 = x1 + seg
            active = self.page == key
            tag = "act:tab:" + key
            if active:
                rrect(c, x1 + 4, ny + 4, x2 - 4, ny + nh - 4, (nh - 8) / 2, fill=SEG_ON, outline="",
                      tags=(tag,))
            elif self.hover == tag:
                rrect(c, x1 + 4, ny + 4, x2 - 4, ny + nh - 4, (nh - 8) / 2, fill="#1A2238", outline="",
                      tags=(tag,))
            c.create_text((x1 + x2) / 2, ny + nh / 2, text=label, fill=(WHITE if active else MUTED),
                          font=font(12, active), tags=(tag,))

        acc = self.cfg.get("account")
        if acc:
            ax = w - 44
            c.create_oval(ax - 17, 16, ax + 17, 50, fill=avatar_color(acc["name"]), outline="")
            c.create_text(ax, 33, text=initials(acc["name"]), fill=WHITE, font=font(11, True))
            self.text(ax - 30, 33, acc["name"], 12, True, anchor="e")
        else:
            self.btn(w - 150, 17, w - 28, 49, "Zaloguj się", "login", size=11, r=16)

    def draw_home(self, w, h):
        split = int(w * 0.56)
        lx = 48
        self.card(lx, 100, lx + 104, 204, r=30)
        cube(self.c, lx + 52, 152, 30)
        name = self.cfg["account"]["name"] if self.cfg.get("account") else "graczu"
        self.text(lx + 124, 130, f"Cześć, {name}", 14, color=MUTED)
        self.text(lx + 124, 182, "Gotowy na grę?", 36 if w < 1000 else 42, True, disp=True,
                  width=split - lx - 130)
        self.text(lx, 250, f"Minecraft {self.selected or '—'}  ·  czysta gra  ·  {self.ram_text()}", 13,
                  color=MUTED)
        self.btn(lx, 292, lx + 270, 354, "▶   Graj teraz", "play", color=BLUE, size=15, shadow=True)

        sy = 382
        self.text(lx, sy, self.status, 12, color=MUTED, anchor="nw", width=split - lx - 20)
        if self.busy:
            py, pw = sy + 40, 270
            rrect(self.c, lx, py, lx + pw, py + 6, 3, fill=CARD_EDGE, outline="")
            if self.progress is None:
                seg = pw * 0.3
                x1 = lx + (pw - seg) * ((time.time() * 0.8) % 1.0)
                rrect(self.c, x1, py, x1 + seg, py + 6, 3, fill=BLUE, outline="")
            elif self.progress > 0:
                rrect(self.c, lx, py, lx + max(6, pw * self.progress), py + 6, 3, fill=BLUE, outline="")

        rw = min(380, int(w * 0.34))
        rx = w - 40 - rw
        y0 = 104
        ids = self.visible_ids()
        rows = 4
        max_scroll = max(0, len(ids) - rows)
        self.scroll = min(self.scroll, max_scroll)
        ch = 56 + rows * 58 + 46
        self.card(rx, y0, rx + rw, y0 + ch)
        self.text(rx + 22, y0 + 28, "Wersja gry", 14, True)
        self.text(rx + rw - 22, y0 + 28, "Snapshoty: tak" if self.snap else "Snapshoty: nie", 11, True,
                  color=BLUE, anchor="e", tags=("act:snap",))
        self._row_geom = (rx, rw)
        visible = ids[self.scroll:self.scroll + rows]
        if self.selected in visible:
            self.sel_target = y0 + 54 + visible.index(self.selected) * 58
            if self.sel_cur is None:
                self.sel_cur = self.sel_target
        else:
            self.sel_target = None
            self.sel_cur = None  # wybrana wersja poza widokiem - ukryj podświetlenie
        self.draw_sel_indicator()
        for i, vid in enumerate(visible):
            ry = y0 + 54 + i * 58
            tag = "act:ver:" + vid
            fill = mix(CARD, "#FFFFFF", 0.04) if self.hover == tag and vid != self.selected else CARD
            if vid != self.selected:
                rrect(self.c, rx + 12, ry, rx + rw - 12, ry + 50, 14, fill=fill, outline="", tags=(tag,))
            self.c.create_text(rx + 30, ry + 17, text=vid, fill=TEXT, anchor="w",
                               font=font(13, True), tags=(tag, "rowtext"))
            self.c.create_text(rx + 30, ry + 37, text=VERSION_TYPES_PL.get(self.versions.get(vid, ""), ""),
                               fill=MUTED, anchor="w",
                               font=font(10), tags=(tag, "rowtext"))
        self.c.tag_raise("rowtext")
        nav_y = y0 + ch - 26
        self.text(rx + 22, nav_y, "▲ wyżej", 11, True, color=(DIM if self.scroll == 0 else BLUE),
                  tags=("act:scroll:-1",))
        self.text(rx + rw - 22, nav_y, "niżej ▼", 11, True,
                  color=(DIM if self.scroll >= max_scroll else BLUE), anchor="e", tags=("act:scroll:1",))

        yb = y0 + ch + 14
        half = (rw - 12) / 2
        self.card(rx, yb, rx + half, yb + 104)
        self.text(rx + 18, yb + 22, "Pamięć gry", 11, color=MUTED)
        ram = int(self.cfg.get("ram", 4096))
        self.text(rx + 18, yb + 60, f"{ram / 1024:g} GB", 22, True, disp=True)
        self.btn(rx + half - 84, yb + 66, rx + half - 48, yb + 96, "−", "ram:-1", color=GRAY_BTN,
                 size=13, r=10)
        self.btn(rx + half - 40, yb + 66, rx + half - 6, yb + 96, "+", "ram:1", color=GRAY_BTN,
                 size=13, r=10)

        x2 = rx + half + 12
        self.card(x2, yb, rx + rw, yb + 104)
        self.text(x2 + 18, yb + 22, "Profil", 11, color=MUTED)
        if self.cfg.get("account"):
            self.text(x2 + 18, yb + 60, "Gotowy", 22, True, color=GREEN, disp=True)
        else:
            self.text(x2 + 18, yb + 60, "Brak konta", 22, True, color=RED, disp=True)

        self.btn(rx, yb + 118, rx + rw, yb + 164, "Otwórz folder gry", "folder", color=GRAY_BTN, r=16)

    def draw_sel_indicator(self, ox=0.0):
        """Podświetlenie wybranej wersji - rysowane osobno, żeby mogło się płynnie przesuwać.
        ox: przesunięcie przejścia strony (render() sam przesuwa elementy 'ui', więc tam 0)."""
        c = self.c
        c.delete("selind")
        if self.sel_cur is None or not self._row_geom:
            return
        rx, rw = self._row_geom
        y = self.sel_cur
        rrect(c, rx + 12 + ox, y, rx + rw - 12 + ox, y + 50, 14, fill=CARD_HI, outline=BLUE,
              tags=("ui", "selind"))
        c.create_oval(rx + rw - 42 + ox, y + 14, rx + rw - 18 + ox, y + 38, fill=GREEN, outline="",
                      tags=("ui", "selind"))
        c.create_text(rx + rw - 30 + ox, y + 26, text="✓", fill=WHITE, font=font(10, True),
                      tags=("ui", "selind"))
        c.tag_raise("rowtext")

    def draw_account(self, w, h):
        cw = min(560, w - 80)
        x = (w - cw) // 2
        y = 120
        self.card(x, y, x + cw, y + 330)
        acc = self.cfg.get("account")
        cx = x + cw / 2
        name = acc["name"] if acc else "Nie zalogowano"
        self.c.create_oval(cx - 48, y + 34, cx + 48, y + 130, fill=avatar_color(name), outline="")
        self.c.create_text(cx, y + 82, text=initials(name) if acc else "?", fill=WHITE, font=font(26, True, True))
        self.text(cx, y + 160, name, 24, True, anchor="center", disp=True)
        sub = ("Zalogowany. Sesja odświeża się przy każdym uruchomieniu gry." if acc
               else "Zaloguj się kontem Microsoft z kupionym Minecraftem.")
        self.text(cx, y + 196, sub, 12, color=MUTED, anchor="center", width=cw - 80)
        if self.acc_msg:
            self.text(cx, y + 230, self.acc_msg, 12, color=TEXT, anchor="center", width=cw - 80)
        bw = min(320, cw - 80)
        if acc:
            self.btn(cx - bw / 2, y + 258, cx + bw / 2, y + 306, "Wyloguj", "logout", color=RED, r=24)
        else:
            self.btn(cx - bw / 2, y + 258, cx + bw / 2, y + 306, "Zaloguj kontem Microsoft", "login",
                     color=BLUE, r=24)

    def group_label(self, x, y, s):
        self.text(x + 20, y, s.upper(), 10, True, color=DIM)

    def draw_settings(self, w, h):
        cw = min(640, w - 80)
        x = (w - cw) // 2
        self.group_label(x, 100, "Identyfikator aplikacji Azure")
        self.card(x, 112, x + cw, 232, r=18)
        self.c.create_window(x + 20, 130, window=self.client_entry, width=cw - 40, height=34, anchor="nw")
        self.text(x + 20, 190, "Wpisz Client ID z portalu Azure (portal.azure.com, konta osobiste, "
                  "adres przekierowania http://localhost).", 11, color=MUTED, width=cw - 40)

        self.group_label(x, 252, "Tło")
        self.card(x, 264, x + cw, 340, r=18)
        cur = self.cfg.get("background", "natural")
        sw = cw - 40
        seg = sw / len(BACKGROUNDS)
        rrect(self.c, x + 20, 284, x + 20 + sw, 320, 18, fill=SEG_BG, outline=CARD_EDGE)
        for i, (key, label) in enumerate(BACKGROUNDS):
            x1 = x + 20 + i * seg
            on = key == cur
            tag = "act:bg:" + key
            if on:
                rrect(self.c, x1 + 3, 287, x1 + seg - 3, 317, 15, fill=SEG_ON, outline="", tags=(tag,))
            self.c.create_text(x1 + seg / 2, 302, text=label, fill=(WHITE if on else MUTED),
                               font=font(12, on), tags=(tag,))

        self.group_label(x, 362, "Pamięć gry")
        self.card(x, 374, x + cw, 430, r=18)
        self.text(x + 20, 402, "Pamięć przydzielona grze", 13)
        self.text(x + cw - 120, 402, self.ram_text(), 13, color=MUTED, anchor="e")
        self.btn(x + cw - 84, 384, x + cw - 50, 420, "−", "ram:-1", color=GRAY_BTN, size=13, r=10)
        self.btn(x + cw - 42, 384, x + cw - 8, 420, "+", "ram:1", color=GRAY_BTN, size=13, r=10)

        self.group_label(x, 452, "Gra")
        self.card(x, 464, x + cw, 520, r=18)
        self.text(x + 20, 492, "Otwórz folder z grą", 13, tags=("act:folder",))
        self.text(x + cw - 20, 492, "›", 18, color=DIM, anchor="e", tags=("act:folder",))

        self.btn(x, 548, x + cw, 596, "Zapisz ustawienia", "save", color=BLUE, r=24)
        self.text(x + cw / 2, 616, "Ustawienia zapisują się w ~/.iosmc/config.json", 10, color=DIM,
                  anchor="center")
        if self.acc_msg:
            self.text(x + cw / 2, 620, self.acc_msg, 12, color=MUTED, anchor="center")


if __name__ == "__main__":
    App().mainloop()
