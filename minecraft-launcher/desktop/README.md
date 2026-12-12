# Launcher Minecraft — Electron + React + TypeScript

Desktopowy launcher Minecraft Java Edition w stylu referencji (ciemny, granatowo-grafitowy motyw, karty z zaokrągleniami, ikony 3D z poświatą).

## Funkcje

- **Logowanie kontem Microsoft** przez oficjalny OAuth 2.0 *Device Code* → Xbox Live → XSTS → Minecraft Services. Hasło nigdy nie przechodzi przez launcher. Tokeny są szyfrowane DPAPI (`safeStorage`) i zapisywane w `userData`.
- **Instalacja i start Minecrafta**: manifest Mojanga, JSON wersji, klient, biblioteki (z weryfikacją SHA-1), natywy (Windows), zasoby (indeks + obiekty), równoległe pobieranie z paskiem postępu.
- **Fabric**: profil loadera pobierany z `meta.fabricmc.net` i łączony z wersją bazową (`inheritsFrom`).
- **Profile gry**: wersja MC, loader, pamięć RAM, ścieżka Javy, dodatkowe argumenty JVM, notatka. Każdy profil ma własną instancję (`<katalog gry>/instances/<id>`).
- **Java**: odczyt wymaganej wersji z JSON wersji (`javaVersion.majorVersion`), autodetekcja (`JAVA_HOME`, `PATH`, Adoptium/Oracle/Zulu/Corretto/…), blokada startu przy zbyt starej Javie z czytelnym komunikatem.
- **Mody (Fabric)**: lista z odczytem `fabric.mod.json`, wyszukiwarka, włącz/wyłącz (`.jar` ⇄ `.jar.disabled`), dodawanie plików `.jar`, usuwanie, panel szczegółów.
- **Ustawienia**: RAM, katalog gry, Java, rozdzielczość, pełny ekran, minimalizacja przy grze, wygląd tła, adres aktualizacji, linki, podgląd logów.
- **Zapis ustawień** w `launcher-config.json` w katalogu danych aplikacji (przeżywa restart).
- **Logi**: bufor w pamięci + plik `logs/launcher.log`; wyjście procesu gry trafia do panelu logów.

## Wymagania

1. **Node.js 20+** (testowane na 22) — do budowy.
2. **Java** zgodna z profilem: Minecraft 1.21 wymaga **Javy 21** (Eclipse Temurin: https://adoptium.net). Starsze wersje MC wymagają 8/16/17 — launcher pokaże, która jest potrzebna.
3. **Azure Client ID** do logowania Microsoft (patrz niżej).

## Konfiguracja logowania Microsoft (jednorazowo)

1. Wejdź na https://portal.azure.com → **Microsoft Entra ID** → **Rejestracje aplikacji** → **Nowa rejestracja**.
2. Nazwa dowolna. Typ kont: **Konta osobiste Microsoft** (lub „dowolne konta + osobiste”).
3. Redirect URI: typ **Public client/native (mobile & desktop)**, wartość `https://login.microsoftonline.com/common/oauth2/nativeclient` (wymagane tylko przy innym przepływie — device code działa bez przekierowania).
4. W sekcji **Uwierzytelnianie** włącz **Zezwalaj na przepływy publiczne klienta** (*Allow public client flows* = Tak).
5. Skopiuj **Identyfikator aplikacji (klienta)** i wklej w launcherze: **Ustawienia → Konto → Azure Client ID**.

> Uwaga: Mojang/Microsoft mogą wymagać dodatkowej rejestracji aplikacji w programie Minecraft Services przed użyciem w produkcji. Dla użytku prywatnego powyższa rejestracja działa.

## Uruchomienie

```bash
cd minecraft-launcher/desktop
npm install
npm start          # buduje renderer + proces główny i uruchamia Electron
```

Plik `Uruchom.bat` w tym katalogu robi to samo na Windowsie (jeśli istnieje).

Paczka przenośna `.exe`:

```bash
npm run dist       # wynik w release/
```

## Struktura

```
desktop/
├─ src/
│  ├─ shared/types.ts        # typy profili, ustawień, kontrakt IPC (LauncherApi)
│  ├─ main/                  # proces główny (Node)
│  │  ├─ main.ts            # okno (frameless), handlery IPC
│  │  ├─ preload.ts         # contextBridge → window.launcher
│  │  ├─ store.ts           # konfiguracja, profile, sekrety (DPAPI)
│  │  ├─ auth.ts            # Device Code, Xbox, XSTS, Minecraft Services, odświeżanie
│  │  ├─ minecraft.ts       # manifest, wersje, Fabric, biblioteki, natywy, zasoby
│  │  ├─ java.ts            # wykrywanie i weryfikacja Javy
│  │  ├─ launch.ts          # budowa argumentów i uruchomienie procesu gry
│  │  ├─ game.ts            # status profilu, pełny przepływ „Graj”
│  │  ├─ mods.ts            # mody Fabric: lista, włącz/wyłącz, dodaj, usuń
│  │  ├─ net.ts / logger.ts # HTTP z ponowieniami, pool, logi
│  └─ renderer/              # React + TypeScript (Vite)
│     ├─ App.tsx, components/ (TopBar, Footer), pages/ (Home, Mods, Settings)
│     └─ styles.css, icons.tsx
├─ index.html, vite.config.ts, tsconfig*.json, package.json
```

## Znane ograniczenia

- Tło „Zdjęcie” z referencji nie jest jeszcze zaimplementowane (dostępne są motywy Noc / Natural / Zachód).
- Mody obsługiwane są dla profili **Fabric** (Forge/NeoForge nie są w zakresie).
- Automatyczne pobieranie Javy (runtime Mojanga) nie jest zaimplementowane — launcher wskazuje, którą wersję zainstalować.
- Aktualizacje: launcher porównuje wersję z JSON-em pod adresem ustawionym w **Ustawienia → Aktualizacje** (format: `{ "version": "1.0.1", "url": "https://…" }`).
- Linki „Wesprzyj” i „Dokumentacja” w `src/shared/types.ts` (`AUTHOR`) wskazują na `https://bkubiak.dev` — zmień na własne.
