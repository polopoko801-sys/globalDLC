# Bot GlobalDLC (Discord)

Tickety z panelem i licencje (UID / ranga / czas) na tych samych plikach co panel GlobalDLC (`injector/data`).

## Komendy

| Komenda | Kto | Co robi |
|---|---|---|
| `/stworz ranga czas [uid] [uzytkownik]` | administracja | Tworzy licencję. Bez UID bierze następny wolny (`CLOUDAN-0000-0002`…). Czas: 1 dzień, 7 dni, 30 dni, 90 dni, rok, lifetime. Użytkownik dostaje UID w DM. |
| `/przedluz uid czas` | administracja | Dodaje czas od końca licencji (albo od teraz, jeśli wygasła - i ją odblokowuje). |
| `/licencja uid` | administracja | Ranga, status, do kiedy, właściciel. |
| `/lista [ranga]` | administracja | Wszystkie licencje: ✅ aktywna, ⌛ wygasła, ⛔ zablokowana. |
| `/ban uid [powod]` / `/unban uid` | administracja | Blokuje / odblokowuje (gracz widzi powód w kliencie). |
| `/usun uid` | administracja | Usuwa licencję. |
| `/panel-ticketow` | administracja | Wysyła na kanał panel z przyciskiem **Stwórz ticket**. |
| `/pomoc` | wszyscy | Lista komend. |

Wygasłe licencje bot blokuje sam co minutę (powód „Licencja wygasla”), pisze o tym na kanale logów i w DM do właściciela.
Panel GlobalDLC przeładowuje pliki co 2 s, więc jego serwer od razu mówi klientowi, że licencja jest zablokowana.

**Tickety:** przycisk → menu „W jakiej sprawie?” (Zakup, Pomoc techniczna, Licencja, Zgłoszenie błędu, Współpraca, Inne)
→ krótki formularz → prywatny kanał w kategorii ticketów (widzi go autor i rola administracji) z przyciskami
**Przejmij** i **Zamknij**. Zamknięcie zapisuje całą rozmowę jako `.txt` na kanale logów i usuwa kanał.

## Pierwsze uruchomienie

1. https://discord.com/developers/applications → **New Application** → zakładka **Bot**:
   - **Reset Token** → skopiuj token,
   - włącz **Message Content Intent** (potrzebny do zapisu rozmów z ticketów).
2. Zakładka **OAuth2 → URL Generator**: zaznacz `bot` i `applications.commands`, uprawnienia:
   *Manage Channels, Manage Roles, View Channels, Send Messages, Embed Links, Attach Files, Read Message History, Manage Messages*.
   Otwórz wygenerowany link i dodaj bota na serwer.
3. W Discordzie: Ustawienia → Zaawansowane → **Tryb dewelopera**. Prawy klik → *Kopiuj ID* na: serwerze,
   roli administracji, kategorii na tickety, kanale na logi.
4. Skopiuj `bot.properties.example` jako `bot.properties` i wpisz token oraz te ID.
5. Uruchom `Start-Bot.bat`. Komendy pojawią się na serwerze od razu.

## 24/7

Bot działa, dopóki działa jego proces - `Start-Bot.bat` sam go podnosi, jeśli się wyłączy, a po zerwaniu internetu
łączy się ponownie. Żeby był online cały czas, musi stać na komputerze, który jest zawsze włączony:

- **Ten komputer** - pliki licencji są tu (`../injector/data`). Uruchom raz
  `powershell -NoProfile -ExecutionPolicy Bypass -File install-autostart.ps1`: zakłada zadanie **GlobalDLC Bot**
  (start przy logowaniu + kontrola co 5 minut przez `watch-bot.ps1`), więc bot wraca sam po crashu i po restarcie
  komputera, bez żadnego otwartego okna. `Start-Bot.bat` dalej podnosi javę, jeśli ta się zamknie.
- **VPS / serwer** (np. tani VPS z Javą 21) - skopiuj folder `discord-bot` i dane panelu, w `bot.properties` ustaw
  `dataDir` na folder z plikami `uid-*.txt`. Uwaga: wtedy panel na Twoim komputerze musi korzystać z tych samych
  plików, inaczej licencje z bota go nie dotkną.

Token trzymaj tylko w `bot.properties` (jest w `.gitignore`). Jeśli wycieknie - **Reset Token** na stronie Discorda.

## Budowanie

`gradlew -p discord-bot botJar` (z głównego folderu projektu) → `discord-bot/GlobalDLC-Bot.jar`.
