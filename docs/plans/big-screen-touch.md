# Dotykowy panel FM‑1 i SMK‑37 na telefonie

Projekt integracji z FM‑1 Flasher dla Androida, 13 grudnia 2026 r. Zakres zgodności poniżej pochodzi z dokumentacji. Testy na fizycznych instrumentach są do wykonania.

## Jak grać i obsługiwać instrument

Telefon pracuje jako host USB. Instrument wykonuje swój firmware i generuje dźwięk. Na telefonie użytkownik widzi powiększony ekran instrumentu, a obok niego wybraną grupę przycisków. Gdy firmware obsługuje zdalne wejścia panelu, sam interpretuje gesty zgodnie z bieżącym menu. Dzięki temu ta sama kontrolka SELECT może przewijać listę, zmieniać wartość albo wykonywać inną funkcję przypisaną jej przez autora firmware’u.

1. Podłącz instrument przewodem do transmisji danych, w razie potrzeby przez OTG lub zasilany hub. Wybierz **Urządzenia → instrument → Panel dotykowy**.
2. Wybierz parę portów MIDI danego instrumentu i zezwól na dostęp USB. Pokaż nazwę urządzenia i kierunki „Do instrumentu” oraz „Z instrumentu” z nazwami i numerami portów. Przy jednej parze zaznacz ją wstępnie. Przy kilku pozwól wskazać oba kierunki osobno w obrębie tego samego urządzenia.
3. **Połącz** uruchamia wykrywanie na wybranej parze. Pokaż osobno stan obrazu, sterowania panelem, diod i MIDI. Brak odpowiedzi pozostawia możliwość wyboru innego portu, protokołu lub profilu MIDI.
4. Wybierz sekcję. Przykładowo przytrzymaj GLO jednym palcem, drugim obróć SELECT, odczytaj zmianę na ekranie i puść GLO. To przykład kombinacji gestów, której efekt zależy od programu.
5. **Powiększ** przełącza na sam obraz. **Zwolnij** kończy aktywne gesty i nuty wysłane z telefonu. **Rozłącz** zamyka porty.

Numer portu MIDI jest logiczny. Android nie zapewnia tu stałego numeru gniazda huba. Dla dwóch identycznych urządzeń pokaż dodatkowo bieżący identyfikator USB. Po odłączeniu wymagaj ponownego wyboru. Na SMK‑37 nie zakładaj, że port Private używany przez flasher przenosi obraz, nuty lub zdalne przyciski.

## Układ na telefonie

W pionie umieść obraz nad panelem, w poziomie po lewej. Obraz zachowuje proporcje. Dostępne są powiększenie, przesuwanie i powrót do całego kadru. Dotknięcie narysowanej pozycji menu wymaga obsługi współrzędnych przez firmware lub znanej mapy tego menu. Domyślnie sterują wydzielone przyciski i enkodery.

| Sekcja | FM‑1 | SMK‑37 Pro i Elite |
| --- | --- | --- |
| Nawigacja | HOME, GLO, EDIT, SAVE, SEL, SELECT, PRESETS | Przyciski nawigacji, w tym < i >, według profilu |
| Brzmienie | FX, ENV, LFO, ALGORITHM, KNOB 1–4 | K1–K8 w dwóch rzędach po cztery |
| Sekwencer | ARP, SEQ, PLAY, REC | SEQ PLAY, SEQ REC i pozostałe funkcje profilu |
| Gra | OCT−, OCT+, 27 klawiszy, MASTER | 37 klawiszy, 16 padów w siatce 4 × 4, cztery suwaki, pitch i modulacja |

Ekran pokazuje tylko obsługiwane sekcje. W obrębie sekcji nieaktywne elementy mają opis brakującej funkcji. Dla SMK‑37 tabela opisuje fizyczne elementy do odwzorowania. Każdy wymaga potwierdzonego odpowiednika w protokole. [Panel FM‑1](https://fm1-dev.github.io/wiki/Controls.html) · [Panel SMK‑37](https://fm1-dev.github.io/wiki/SMK-37.html)

- Zachowaj dostęp do przypiętych modyfikatorów podczas zmiany sekcji. Pozostałe znikające kontrolki zwolnij. Klawisze pokaż w regulowanym zakresie z przesuwaniem oktawy. Osobny tryb pełnoekranowy dla klawiatury i padów.
- Przyciski o polu dotyku co najmniej 48 dp wysyłają wciśnięcie przy kontakcie i zwolnienie po puszczeniu lub anulowaniu. Każdy palec ma własne przypisanie. Dwa palce na tej samej kontrolce oznaczają jedno wciśnięcie do puszczenia ostatniego palca.
- Enkoder reaguje na przesunięcie w górę lub w dół. Przyciski −/+ dają pojedynczy krok. Łącz sąsiednie kroki tego samego enkodera bez przekraczania zakresu protokołu i bez przestawiania ich względem przycisków.
- Podświetlenie dotyku, dioda zgłoszona przez instrument i ostatnia wysłana wartość mają odrębne oznaczenia. Enkoder względny pokazuje kroki. Liczbę bezwzględną wyświetlaj po odczycie z urządzenia. Po utracie obrazu oznacz ostatnią klatkę jako nieaktualną.

## Co da się obsłużyć

| Odpowiedź urządzenia lub profil | Funkcje telefonu |
| --- | --- |
| Big Screen z rozszerzeniem Remote Panel | Obraz i obsługiwane zdarzenia fizycznych kontrolek. Diody według odebranych danych. |
| Sam strumień Big Screen | Powiększenie obrazu. Opcjonalne sterowanie MIDI według osobnego profilu. |
| Własny protokół fm1-base z włączonym mirror | Osobny dekoder obrazu i adapter wejść zgodny z implementacją tej wersji. |
| Wyłącznie MIDI | Klawiatura, pady, CC, Program Change, pitch bend lub udokumentowane SysEx w zakresie przyjmowanym przez instrument. |
| Brak obsługiwanych wejść USB | Dostępny pozostaje lokalny układ demonstracyjny w emulatorze. Sterowanie egzemplarzem wymaga rozszerzenia firmware’u lub dodatkowego sprzętu. |

**FM‑1.** Pierwszym celem jest kompilacja Big Screen z udokumentowanym Remote Panel. Nie przypisuj tych możliwości fabrycznemu V016 na podstawie samej wersji lub obsługi banków DX7. [Specyfikacja Big Screen i Remote Panel](https://github.com/pfkellogg/fm1_open/blob/screen-out/BIG_SCREEN.md)

**SMK‑37.** FRASIL od 3.4.1 opisuje podgląd oraz sterowanie przyciskami i pokrętłami z przeglądarki na obu rodzinach instrumentów. To kandydat do pierwszej próby porównawczej. Ustal protokół i mapę przycisków dla konkretnego wydania Pro i Elite. Nie ma tu potwierdzenia pełnego zestawu padów, suwaków i kół ani identyczności protokołu z Big Screen FM‑1. Dla V016 i OPEN V01 sprawdź każdy port osobno. [Opis wydania FRASIL](https://thefirmwarehub.com/firmware/frasil/) · [FRASIL Viewer](https://viewer.frasilsynth.com/)

## Protokół i wykrywanie

Zapis szesnastkowy dla Big Screen v1. Identyfikatory kontrolek w tabeli są dziesiętne. Pierwsze zapytanie o pełny obraz to `F0 7D 46 53 01 F7`, kolejne podtrzymanie to `F0 7D 46 53 00 F7` co około sekundę. Nadajnik kończy transmisję po około trzech sekundach bez podtrzymania. Rozpoznawaj kierunek i długość, aby odróżnić echo zapytania od obrazu.

| Treść po nagłówku `F0 7D 46 53` i przed `F7` | Znaczenie |
| --- | --- |
| `01 row col runs` | Z instrumentu. Wiersz i kolumna po dwa bajty 7-bitowe, dalej serie długości 1–127 z kolorem RGB565 w trzech częściach 7/7/2. |
| `05 k0 k1 k2 k3 b0 b1` | Z instrumentu. Maska 27 klawiszy i 14 przycisków, opcjonalnie sześć dalszych bajtów przygaszonych diod. |
| `04 e n` | Do FM‑1. Enkoder 0 SELECT, 1 ALGORITHM, 2–5 KNOB 1–4, 6 PRESETS. Krok +1…+63 albo −1…−63 kodowany jako 128 + krok ujemny. |
| `06 lo hi` | Do FM‑1. MASTER od 0 do 1023, wartość = lo + 128 × hi. Ruch fizycznej gałki przejmuje sterowanie. |
| `07 id down` | Do FM‑1. 1 wciska, 0 zwalnia. ID 0–13 kolejno OCT−, OCT+, FX, SEL, ENV, LFO, EDIT, GLO, HOME, SAVE, ARP, SEQ, PLAY, REC. ID 14–40 to klawisze F3–G5. |

Przykład testowy HOME na FM‑1 obejmuje `F0 7D 46 53 07 08 01 F7` i po puszczeniu `F0 7D 46 53 07 08 00 F7`. Wykrywanie nie wysyła gestów próbnych. Prawidłowa klatka potwierdza obraz, a ramka LED potwierdza diody. Sterowanie włącz po deklaracji funkcji przez protokół albo po wybraniu zgodnego profilu. Zwykła cisza na statycznej stronie nie przesądza o rozłączeniu.

Dodaj osobne adaptery dla Big Screen v2 z kompresją zmian i końcem klatki oraz dla fm1-base. Weryfikuj zgodność na zapisach z implementacji referencyjnej. Każdy adapter deklaruje obsługiwane wejścia niezależnie od formatu obrazu. [Big Screen](https://github.com/pfkellogg/fm1-mirror) · [fm1-base](https://github.com/charlesvestal/fm1-base)

## Integracja z aplikacją

1. **Android** — w `FlasherService` utrzymuj jedną sesję panelu. Wykorzystaj identyfikację urządzeń z `AndroidMidi` i obsługę odłączeń z `MidiMonitor`. Dodaj jawny wybór pary portów dla panelu. Androidowe `openInputPort` służy do wysyłania do instrumentu, a `openOutputPort` do odbioru. Przy błędzie drugiego otwarcia zamknij pierwsze. [Android MIDI](https://developer.android.com/reference/android/media/midi/MidiDevice) · [USB Host](https://developer.android.com/guide/topics/connectivity/usb/host)
2. **Wyłączność** — obsłuż sesję na dedykowanym wątku. Obecny `MidiSessionGuard` używa `ReentrantLock`, więc przejęcie i zwolnienie muszą nastąpić na tym samym wątku. Zatrzymaj pasywny logger przed połączeniem. Przed OTA, ROM, diagnostyką i transferem banków zamknij panel i poczekaj na zwolnienie portów. Odłączonego urządzenia nie zastępuj sąsiednim.
3. **Moduł shared** — osobny parser sesji panelu składa podzielone SysEx, obsługuje przeplatane MIDI Real-Time i zwykłe MIDI. Sprawdzaj długości, współrzędne i zakresy serii przed zmianą bufora. Ogranicz pamięć kolejki. Po utracie danych przerwij niepełną ramkę i poproś o odświeżenie. Zachowaj limity parserów OTA i DX7.
4. **Compose** — wejście z `FleetScreen`, stan połączenia i zdarzenia przez `AppBackend`. Rysuj ostatni gotowy obraz na Canvas. Łącz aktualizacje wierszy w jedno odświeżenie widoku. Utrzymuj osobną kolejkę gestów, aby renderowanie nie opóźniało zwolnień. Dla platform bez adaptera ukryj wejście do panelu.
5. **Cykl życia** — przy przejściu w tło, anulowaniu dotyku, obrocie i zamknięciu zwolnij aktywne kontrolki i wyślij Note Off dla własnych nut, o ile połączenie działa. Przy zamknięciu zatrzymaj podtrzymanie. Po fizycznym wypięciu wyczyść stan lokalny i odrzuć spóźnione zdarzenia starej sesji. Sprawdź mechanizm zwalniania po czasie w każdym firmware.

## Jak rozszerzyć zgodność

- **Profile MIDI i MIDI Learn** — przytrzymanie kontrolki w trybie nauki przypisuje odebrany kanał i numer CC lub nuty. Osobno potwierdź kierunek zwrotny, zakres, tryb względny i reakcję instrumentu. Zapisuj profil według modelu, firmware’u i wersji. Dla programu bez sygnału zwrotnego pozwól ręcznie przypisać udokumentowane komunikaty.
- **Wspólny moduł dla autorów firmware’u** — wykorzystaj Big Screen do obrazu. Wprowadź do kolejki obsługi panelu te same zdarzenia co lokalny skaner, z rozróżnieniem źródła fizycznego i zdalnego. Dla SMK‑37 uzgodnij z autorami osobny opis możliwości i identyfikatory kontrolek, uwzględniając velocity, pady i wartości ciągłe. Utrata połączenia zwalnia wyłącznie wejścia zdalne. Jest to propozycja rozszerzenia.
- **Panel WWW** — ten sam model sekcji można przenieść do aplikacji HTTPS z Web MIDI i zgodą na SysEx. Sprawdź dostępność API w przeglądarce telefonu. Przy połączeniu bezpośrednim przeglądarka przejmuje port po rozłączeniu aplikacji. [Web MIDI](https://developer.mozilla.org/en-US/docs/Web/API/Navigator/requestMIDIAccess)
- **Łączność bez kabla przy telefonie** — BLE MIDI dla parametrów przy zgodnym firmware lub niewielki host USB połączony z instrumentem i udostępniający panel przez lokalne Wi‑Fi. Most przekazuje wyłącznie dostępne funkcje. Zmierz opóźnienia i przepustowość obrazu osobno.
- **Dowolny firmware bez interfejsu zdalnego** — dla samego powiększenia wystarczy kamera telefonu. Pełne sterowanie wymaga zewnętrznego układu odwzorowującego przyciski i enkodery oraz przechwytującego SPI ekranu. SMK‑37 wymaga dodatkowo obsługi wejść analogowych. To osobny projekt sprzętowy dla każdej rodziny. [Wyświetlacz](https://fm1-dev.github.io/wiki/Display.html) · [SMK‑37](https://fm1-dev.github.io/wiki/SMK-37.html)
- **Emulator** — do prób rozmieszczenia sekcji i obsługi wielu palców bez instrumentu. Ma własny stan. [fm1-emu](https://github.com/joakimeriksson/fm1-emu)

## Kolejność wdrożenia i odbiór

1. Na FM‑1 z Remote Panel oraz na SMK‑37 Pro i Elite z FRASIL porównaj działanie z właściwym klientem referencyjnym. Zapisz model telefonu, wersję Androida, firmware, nazwy i numery portów, próbki obrazu i zdarzeń. Ustal osobno protokół każdego modelu przed włączeniem wysyłania.
2. Uruchom minimalny zestaw na obu rodzinach — wybór portu, pełny obraz, nawigacja, jeden enkoder, przytrzymanie i kombinacja dwóch palców. Porównaj wykonanie tej samej operacji na instrumencie i na telefonie. Zmierz czas od dotyku do zmiany ekranu oraz liczbę utraconych kroków przy szybkich obrotach.
3. Rozszerzaj sekcje według potwierdzonych map. Dla każdej kontrolki sprawdź pojedynczy gest, przytrzymanie, zwolnienie, anulowanie, zmianę sekcji, obrót telefonu i utratę USB. Sprawdź sprzętową gałkę MASTER po sterowaniu dotykowym oraz brak podwójnych nut.
4. Powtórz z samym obrazem, z fabrycznym V016, z OPEN na SMK‑37 i z nieznanym firmware. Brak potwierdzonej mapy wyłącza przypisane do niej polecenia. Sprawdź pracę w hubie z dwoma instrumentami, zajęty port, odmowę dostępu, odłączenie podczas gestu i przejście do flashowania.
5. Testy automatyczne obejmują pocięte i uszkodzone ramki, echo, skrajne współrzędne, kolejność gestów, utratę pakietów, zwolnienie blokady i brak transmisji na drugi instrument. Zgodność sprzętową publikuj osobno dla obrazu, przycisków, enkoderów, LED, klawiszy, padów i suwaków.
