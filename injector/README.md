# ThunderHack — Injector + Panel Admina

Dwie aplikacje desktopowe dla klienta **ThunderHack Recode** (Minecraft Fabric):

| Plik | Dla kogo | Co robi |
|------|----------|---------|
| **`Admin.bat`** → `ThunderAdmin.jar` | dla Ciebie (sprzedawca) | generowanie UID-ów, nadawanie rang, wypuszczanie aktualizacji. Hasło: **`2137`** |
| **`Watch.bat`** → `ThunderWatch.jar` | dla Ciebie (sprzedawca) | **kto teraz gra na twoim kliencie** — nicki na żywo, serwer, wersja, IP, czas sesji. Hasło: **`2137`** |
| **`Run.bat`** → `ThunderInjector.jar` | dla kupującego | logowanie UID-em, GUI z gwiazdą i paskiem, injekcja do `.minecraft/mods` |

## ThunderWatch — podgląd użytkowników

1. Odpal **`Watch.vbs`** (katalog główny) albo **`Watch.bat`**, hasło **`2137`**.
2. Zakładka **MOD / SERWER**: przeciągnij `build/libs/thunderhack-*.jar` na pole (albo **WYBIERZ PLIK**),
   ustaw port i kliknij **WŁĄCZ SERWER**.
3. Panel pokazuje link do pobrania moda oraz adres, który gracz wkleja do
   **`config/thunderhack/watch.txt`** (plik tworzy się sam przy pierwszym uruchomieniu klienta).
4. Zakładka **UŻYTKOWNICY**: każdy gracz z tym adresem melduje się co 20 s i widzisz go na żywo —
   nick, wersja, UID, serwer na którym gra, IP, długość sesji. Klik = kopiuj nick, prawy klik = menu.

> Gracze spoza twojej sieci LAN trafią do panelu tylko, jeśli przekierujesz port na routerze
> (albo odpalisz `ThunderWatch.jar` na VPS-ie — to zwykły `java -jar`).
> Pusty / zakomentowany `watch.txt` = klient nie wysyła nic.

## Build
Dwuklik na **`Build.bat`** (wymaga JDK z `javac` + `jar` w PATH — masz Javę 25).
Tworzy `ThunderInjector.jar` i `ThunderAdmin.jar`.

## Workflow sprzedaży
1. Odpalasz panel (`Panel-Admina.vbs` w katalogu głównym lub `Admin.bat`), hasło **`2137`**.
2. Zakładka **LICENCJE / UID**: wybierasz rangę (**CUSTOMER / DEV / TESTER**),
   wpisujesz etykietę (np. nick kupującego) → **GENERUJ UID**.
   - UID-y idą **po kolei**: 1, 2, 3, …
   - UID ląduje w schowku (Ctrl+V).
   - Na **pulpicie** powstaje plik **`ThunderHack-UID-<n>.vbs`** — to gotowy produkt
     dla kupującego: **klik 2x = injector od razu zalogowany tym UID, bez terminala**.
3. **Prawy klik na UID** na liście → menu:
   - **Zbanuj UID / Odbanuj UID** — zbanowany UID nie zaloguje się w injectorze.
   - **Pobierz UID** — ponownie zapisuje plik `.vbs` na pulpit.
4. Zakładka **AKTUALIZACJE**: wersja + kanał + notatki → **WYPUSC AKTUALIZACJE**.
5. Wysyłasz kupującemu plik **`ThunderHack-UID-<n>.vbs`** z pulpitu (+ folder `injector`).

## Co widzi kupujący
1. Odpala **`Run.bat`** / klika `ThunderInjector.jar`.
2. Wpisuje swój **UID** → **ZALOGUJ** (zły UID = pole się trzęsie).
3. Otwiera się GUI: **kręcąca się gwiazda**, na dole **pasek ładowania**,
   a w **lewym dolnym rogu** badge z **buildem (GUI)** i **rangą** (kolor zależny od rangi).
   Klawisz **P** rozwija profil (zamaskowany UID, kanał).
4. **INJECT** → kopiuje `build/libs/thunderhack-*.jar` do `%APPDATA%\.minecraft\mods`.

## Rangi
- **CUSTOMER** — teal (zwykły kupujący)
- **DEV** — fiolet
- **TESTER** — pomarańcz

## Pliki danych (`./data`)
- `licenses.txt` — `uid|rank|label|createdMillis`
- `release.txt` — `version / channel / notes / time`

Injector i Admin czytają ten sam folder `data` obok `.jar`.

## GlobalDLC App — liquid glass i relay

**`GlobalDLCApp.vbs`** (albo `Aplikacja.vbs`) otwiera główne okno: książka UID, status profilu Modrintha
i strona wydań. Okno jest w całości **liquid glass** — szyby naprawdę mrożą to, co jest za oknem:

- przy starcie aplikacja **fotografuje pulpit** (bez okna na wierzchu), rozmywa zdjęcie i każde
  szkło pokazuje swoją część tego zdjęcia — zmień tapetę, a panele zmienią kolor;
- przesuń okno, a szkło **próbkuje pulpit od nowa** (okno na moment staje się przezroczyste, ~90 ms);
- na wierzchu: film mleczny, **kaustyki** (powolne fale światła), refleks chodzący za kursorem,
  jasna krawędź i ziarno — dopiero te warstwy dają wrażenie szkła, nie sam blur;
- gdy nie da się sfotografować ekranu (zdalny pulpit, zablokowany Windows), używana jest
  wbudowana tapeta — nigdy nie zostaje płaski prostokąt.

### Avatar z Discorda w aplikacji
Karta **PROFIL** (prawy górny róg) pokazuje awatar, nick z Discorda, UID, rangę i stan łącza dla
**aktywnego** UID. Zdjęcie przysyła klient z gry (`/api/avatar`) i samo się odświeża, gdy gracz je zmieni.

### Relay — gdy aplikacja nie stoi na komputerze gracza
Bez relay gra łączy się z aplikacją tylko wtedy, gdy ją widzi (LAN albo publiczne IP + port przekierowany
na routerze). Z relay — z każdego miejsca, bez przekierowań:

1. Postaw relay na maszynie z publicznym adresem (VPS): **`Relay.bat`** → wypisze token i adres
   `http://TWOJ-ADRES:7333/t/TOKEN`.
2. W aplikacji: zakładka **AKTUALIZACJE** → **Ustaw adres relay** → wklej ten adres.
3. Kolejne wydania (i eksport karty) wbudowują ten adres w jar — gracze nic nie ustawiają.

Aplikacja łączy się z relayem **wychodząco** (długie zapytanie), więc działa za NAT-em i bez
przekierowań. Adresy, których gra próbuje po kolei: ostatni działający → `config/…/app.txt`
(ręczny override) → adres z jara → relay → `127.0.0.1`. Adres, który przestanie odpowiadać,
jest pomijany automatycznie przy następnym zapytaniu.

**Bezpieczeństwo:** przez relay działa tylko publiczne API (status, bany, awatar, jar).
Wydawanie aktualizacji i banowanie — trasy `/api/admin/*` — są **odrzucane (403)** poza tym komputerem,
także przez relay.

### Aktualizacje
Gra sprawdza wydanie **przy każdym odpytywaniu** (co 20 s), nie tylko przy starcie: nowy build
pobiera się w tle do `*.jar.pending` i podmienia jar przy zamykaniu gry. Jeśli gra została ubita
i podmiana się nie odbyła, plik `.pending` jest **wykorzystywany przy następnym starcie**.

## Uwagi
- **Magazyn jest LOKALNY (offline).** Każdy, kto ma `ThunderInjector.jar`, może
  podejrzeć/edytować `data/licenses.txt`. Prawdziwa ochrona licencji wymaga
  serwera z API weryfikującym UID online — tu masz działający szkielet logiki
  (rangi, UID, wydania), który łatwo przepiąć na backend.
- Etykieta **„Fabric 1.21.11"** to napis w GUI. Sam mod w repo jest pod
  Minecraft **1.21** (`gradle.properties`). Realny port na inną wersję MC
  (yarn mappings, fabric-api, mixiny) to osobne zadanie.
