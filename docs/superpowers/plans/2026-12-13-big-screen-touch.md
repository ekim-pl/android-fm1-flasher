# Panel dotykowy USB dla FM‑1 i SMK‑37 — Implementation Plan

> Aktualizacja 13.12.2026 — [raport i ograniczenia](../../big-screen-verification.md). Zaznaczenie dotyczy wykonania lokalnego. Kroki 5 i 6 z porównaniem fizycznym oraz krok 7 z portami i odbiorem SMK pozostają otwarte w części sprzętowej. Próby na atrapach nie zamykają odbioru na urządzeniach. Zmiany lokalne bez commitów etapowych.

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Na telefonie z Androidem użytkownik wybiera instrument i porty USB MIDI, powiększa ekran oraz obsługuje dotykiem sekcje panelu obsługiwane przez jego firmware.

**Architecture:** Moduł shared dekoduje obraz i mapuje gesty. FlasherService zarządza pojedynczą sesją USB, a Compose wyświetla osobne strumienie stanu i obrazu. Adapter protokołu określa format transmisji, profil opisuje dostępne kontrolki konkretnego urządzenia.

**Tech Stack:** Kotlin Multiplatform, Android 14+, Android MIDI byte stream, USB Host, Compose Multiplatform, StateFlow, Gradle i JDK 17.

**Spec:** [Projekt panelu i tabela komunikatów](../../plans/big-screen-touch.md). Do pierwszej zmiany dołącz oba dokumenty. Status początkowy — plan, bez wyników pomiarów sprzętowych.

## Global Constraints

- Pierwsze wydanie eksperymentalne na Androidzie. Wejście na karcie urządzenia, także przed odczytem wersji. Jedna aktywna para portów na jednym fizycznym urządzeniu. Brak automatycznego przełączania po odłączeniu.
- Osobne możliwości dla obrazu, LED, przycisków, enkoderów, klawiszy, MASTER, padów, suwaków i kół. Do każdej przypisz źródło potwierdzenia. Identyfikator firmware’u służy do podpowiedzi.
- Wykrywanie wysyła wyłącznie zapytania obsługiwanych protokołów podglądu na wybrany port. Wyklucz rozpoznane bootloadery. Bez próbnego PLAY, SAVE, nut, instalacji firmware’u i komend ROM.
- Odłączenie, cofnięcie i tło kończą sesję. Po obrocie zwolnij gesty, zachowaj wybór sekcji i działającą sesję, jeśli nadal należy do widocznego panelu. Nowy proces zaczyna rozłączony.
- Lokalizacja PL, EN i zh-CN. Minimalne pole dotyku przycisku 48 dp. Poniższe limity kolejek, czasy i cele wydajności są wartościami startowymi do weryfikacji.
- Zakres obejmuje klienta Android i profile MIDI. WWW, BLE, most Wi‑Fi, emulator jako osobny produkt i zmiany w sprzęcie lub firmware to możliwe dalsze projekty.

## Review Focus

| Ryzyko | Oczekiwany wynik | Zadanie |
| --- | --- | --- |
| Dwa identyczne instrumenty, ponowne użycie adresu USB po zgodzie | Zero bajtów na nowym urządzeniu | 3 |
| Echo hello, przerwany SysEx albo zbyt długa seria pikseli | Brak fałszywego wykrycia i częściowego zapisu | 2 |
| OTA startuje podczas otwierania portu lub oczekiwania na zgodę | Wygasa żądanie panelu, dostęp przejmuje jedna operacja | 4 |
| Dwa palce, obrót, przeciążenie kolejki podczas przytrzymania | Każde aktywne wejście ma jedno końcowe zwolnienie przy sprawnym łączu | 6 |
| SMK‑37 wysyła obraz albo CC bez potwierdzenia sterowania | Dostępne są tylko udokumentowane lub jawnie skonfigurowane akcje | 7–8 |

## Mapa plików i wykonywanie testów

Do każdego katalogu poniżej dopisz `/pl/ekim/fm1_flasher/`. Nazwy w zadaniach są względem tych katalogów.

| Skrót | Katalog | Odpowiedzialność |
| --- | --- | --- |
| S / ST | `shared/src/commonMain/kotlin` / `shared/src/commonTest/kotlin` | Protokoły, profile, gesty i testy wspólne |
| A / AT | `app/src/main/java` / `app/src/test/java` | Transport, sesja, trwałość i testy JVM |
| C | `composeApp/src/commonMain/kotlin` | Kontrakt hosta, ekran i tłumaczenia |
| UI | `app/src/androidTest/java` | Testy interfejsu i integracji Androida |

Uruchamiaj polecenia z katalogu głównego. W poleceniach S i A zastąp NAZWA nazwą klasy z zadania. Dla kilku klas powtórz filtr lub uruchom cały moduł.

- S — `./gradlew :shared:jvmTest --tests '*NAZWA'`
- A — `./gradlew :app:testDebugUnitTest --tests '*NAZWA'`
- UI — `./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=pl.ekim.fm1_flasher.TouchPanelUiTest` na podłączonym urządzeniu testowym.
- Pełna kontrola — `./gradlew :shared:jvmTest :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest`.

Kolejność zależności — 1 → 2 i 3 → 4 → 5 → 6. Po 6 można rozwijać 7 i 8 niezależnie. Zadanie 9 zbiera wyniki dla każdej kombinacji sprzętu i firmware’u. W każdym zadaniu programistycznym uruchom wskazany test przed implementacją, potwierdź spodziewaną porażkę, powtórz po zmianie i zapisz osobny commit po przejściu testów.

## Zadanie 1. Kontrakt możliwości i materiał odniesienia

**Nowe pliki** — S/PanelModel.kt, ST/PanelModelTest.kt, ST/PanelVectors.kt oraz `docs/big-screen-verification.md`.

- [x] Uruchom pełną kontrolę na wyjściowej rewizji. Zapisz wersje narzędzi i istniejące błędy.
- [x] W raporcie utwórz wiersze FM‑1 Big Screen z Remote Panel, FM‑1 tylko obraz, FM‑1 V016, SMK‑37 Pro i Elite osobno z FRASIL, V016 i OPEN V01. Dodaj kolumny wersji, portów, protokołu, sekcji, źródła i daty próby.
- [x] Zapisz syntetyczne wektory hello, HOME, diod i koloru ze [specyfikacji v1](https://github.com/pfkellogg/fm1_open/blob/screen-out/BIG_SCREEN.md). Oznacz oddzielnie nagrania z klienta referencyjnego. Zapisz kierunek, czas względny, wersję źródła i oczekiwany wynik. Usuń identyfikatory użytkownika.
- [x] W PanelModelTest sprawdź, że sam obraz, sama dioda i wersja urządzenia nie odblokowują HOME. Profil FM‑1 użyty z SMK‑37 ma zostać odrzucony. Uruchom S.
- [x] Dodaj `PanelTarget` z modelem i wersją, `ControlId` z rodzajem i indeksem, `PanelCapabilities` z dowodami obsługi i `allows(control: ControlId): Boolean`. Dla nieznanej wersji zezwól na ręczny wybór zgodnego profilu, bez automatycznego przypisywania przycisków.
- [x] Powtórz S. Zapisz kontrakt i wektory. Brak urządzenia oznacz „oczekuje na próbę” i kontynuuj z danymi syntetycznymi.

## Zadanie 2. Dekoder Big Screen v1 i odzyskiwanie obrazu

**Nowe pliki** — S/PanelProtocol.kt, S/BigScreenV1.kt, S/PanelFrame.kt, ST/BigScreenV1Test.kt. **Wykorzystaj** S/MidiLog.kt, klasę MidiStreamParser.

- [x] W BigScreenV1Test podziel poprawną ramkę w każdym możliwym miejscu, wstaw F8, sklej dwa komunikaty i sprawdź ostatni piksel (239,239). Sprawdź czarny, biały i trzy barwy podstawowe. Dla współrzędnych ponad 127 zweryfikuj kolejność bajtów na źródle referencyjnym. Uruchom S.
- [x] Dodaj przypadki echa sześciobajtowego hello, zerowej serii, niedomkniętego koloru, przekroczenia wiersza, obcego SysEx, przerwania i limitu 65 536 bajtów. Uszkodzenie ostatniej serii zachowuje cały poprzedni wiersz.
- [x] Zdefiniuj `PanelProtocol.hello(full: Boolean): ByteArray`, `decode(message: ByteArray): PanelEvent?` i `encode(action: PanelAction): List<ByteArray>`. Akcje obejmują wciśnięcie, zwolnienie, obrót i wartość ciągłą. Dla nieobsługiwanej akcji zwracaj pustą listę.
- [x] Utwórz jeden MidiStreamParser na port. Odrzucaj dane oznaczone jako przerwane lub ucięte. Weryfikuj cały komunikat przed zmianą bufora RGB565 240 × 240. Dekoduj maski 12 i 18 bajtów z osobnymi stanami świecenia i przygaszenia.
- [x] Publikuj niezmienny PanelFrame z numerem rewizji i rozmiarem, bez współdzielenia zapisywanej tablicy z UI. Po luce zresetuj parser, oznacz obraz jako niepełny i zażądaj pełnego odświeżenia najwyżej raz na sekundę. Sprawdź brak kolejnej publikacji dla identycznych pikseli.
- [x] Powtórz S i cały `:shared:jvmTest`. Zapisz dekoder z testami regresji MIDI.

## Zadanie 3. Wybór instrumentu i pary portów

**Nowe pliki** — A/PanelUsbPorts.kt, A/PanelMidiLink.kt, AT/PanelUsbPortsTest.kt. **Integracja** — A/AndroidMidi.kt, A/ComposeActivity.kt i A/FlasherService.kt.

- [x] Przetestuj wybór z trzech portów SMK, różne numery wejścia i wyjścia, powtarzające się nazwy, osobne interfejsy jednego USB, brak kierunku, dwa identyczne urządzenia i ponowne użycie ścieżki. Uruchom A na sztucznych deskryptorach.
- [x] Dodaj `PanelRoute` z usbPath, usbEpoch i dwoma końcami (MIDI device ID, kierunek, portNumber). `routes(endpoint: Endpoint)` wyszukuje wszystkie interfejsy USB byte stream przypisane do wskazanego urządzenia. Obecne AndroidMidi.devices() preferuje Private, więc pobierz pełną listę z MidiManager przed tą filtracją.
- [x] Powiąż wybór z generacją endpointu i FlasherService.usbEpoch. Wykorzystaj ComposeActivity.withPermission. Po zgodzie i po każdym asynchronicznym otwarciu ponownie sprawdź generację, widoczność, identyfikator żądania i obecność obu końców.
- [x] Otwórz każdy MidiDevice raz. Do instrumentu użyj openInputPort, z instrumentu openOutputPort. Gdy drugi koniec jest zajęty, zamknij pierwszy i wszystkie uchwyty. Zamykaj także spóźniony wynik openDevice po anulowaniu lub po 5 s oczekiwania.
- [x] Powtórz A, w tym odmowę zgody, anulowanie, częściowe otwarcie i błędne połączenie dwóch urządzeń. Sprawdź licznik zamknięć każdego uchwytu równy jeden. Zapisz transport.

## Zadanie 4. Sesja, wykrywanie i wyłączność flashera

**Nowe pliki** — A/PanelSession.kt, AT/PanelSessionTest.kt. **Zmień** A/FlasherService.kt i A/ComposeActivity.kt. **Wykorzystaj** A/MidiSessionGuard.kt i A/MidiMonitor.kt.

- [x] W PanelSessionTest użyj sztucznego czasu i łącza rejestrującego wysyłki. Sprawdź podwójne Połącz, Stop podczas zgody, odłączenie podczas otwierania, przejście do OTA podczas strumienia i callback poprzedniej sesji. Uruchom A.
- [x] Wprowadź stany Rozłączony → Zgoda → Otwieranie → Wykrywanie → Aktywny → Zamykanie. Błąd kończy sprzątanie i zwraca przyczynę do widoku. Każde żądanie ma rosnący numer sesji. Anulowanie unieważnia numer przed zamknięciem.
- [x] Na głównym wątku usługi rezerwuj operację i zatrzymuj logger. Na pojedynczym dedykowanym wątku przejmuj i zwalniaj MidiSessionGuard w bloku finally. ReentrantLock wymaga tego samego wątku. Callbacki MIDI tylko kopiują wskazany zakres danych do kolejki z limitem początkowym 256 KiB i 256 porcji.
- [x] Wyślij pełne hello w chwili 0, podtrzymanie po 1 i 2 s. Po 3 s bez poprawnego obrazu udostępnij wybór profilu MIDI lub ponowienie. Po wykryciu kontynuuj podtrzymanie co sekundę. Statyczny ekran zachowaj do wykrycia luki, błędu lub rozłączenia.
- [x] Dodaj `stopPanelThen(next: () -> Unit)` z asynchronicznym powrotem na główny wątek po zwolnieniu portów. Obejmij identyfikację, diagnostykę, kolejkę, OTA, ROM, banki i start loggera. Zablokuj ponowne Połącz podczas przejęcia. Gdy zamknięcie zawiedzie, przerwij operację zależną i pokaż błąd.
- [x] Obsłuż usunięcie USB i MIDI, wyłączenie eksperymentów, onAppClosed, onDestroy oraz utratę usługi. Sprawdź brak oczekiwania na głównym wątku i brak wysyłek po Stop. Powtórz A oraz MidiSessionGuardTest, MidiLoggerTest i BankMidiFlowTest. Zapisz obsługę sesji.

## Zadanie 5. Pierwsza działająca wersja — powiększony ekran

**Nowe pliki** — C/TouchPanelScreen.kt, C/PanelBackend.kt, UI/TouchPanelUiTest.kt. **Zmień** C/AppBackend.kt, C/FleetScreen.kt, C/FlasherApp.kt, C/CoreStrings.kt i A/ComposeActivity.kt.

- [x] Z fałszywym backendem sprawdź drogę Urządzenia → wybrana karta → Panel dotykowy → dwa kierunki → Połącz → Powiększ → Rozłącz. Uruchom UI. Dodaj przypadki braku usługi, wyłączonych eksperymentów i niewspieranego hosta.
- [x] Dodaj `AppBackend.panel: PanelBackend?` z domyślnym getterem null. PanelBackend udostępnia `state: StateFlow<PanelUiState>`, `frame: StateFlow<PanelFrame?>` oraz `dispatch(command: PanelCommand)`. ComposeActivity łączy polecenia z usługą. Podczas zmiany usługi odłącz poprzednie obserwatory.
- [x] Z FleetScreen przekaż wybrany Endpoint do widoku w FlasherApp. Otwórz widok bez wywoływania akcji CONNECT flashera. Wyświetl obie nazwy, numery, ścieżkę USB i statusy funkcji. Zaznacz automatycznie tylko jedyną możliwą parę. Dodaj ponowienie i wybór innej pary po zamknięciu.
- [x] Rysuj obraz w Canvas z zachowaniem proporcji, początkowo do 30 odświeżeń/s. Obserwuj klatki wyłącznie w komponencie obrazu. Dodaj pełny ekran, powiększenie, przesuwanie i dopasowanie. Gest na obrazie nie wysyła przycisków. Przy rozłączeniu usuń obraz przed otwarciem kolejnej sesji.
- [ ] Powtórz UI w pionie, poziomie i przy dużej czcionce. Sprawdź PL/EN/zh-CN, powrót systemowy i PortableAppBackendTest. Zapisz pierwszy działający podgląd. Na sprzęcie porównaj tekst, kolory oraz wszystkie narożniki z LCD.

## Zadanie 6. Sterowanie FM‑1 i wielodotyk

**Nowe pliki** — S/PanelGestures.kt, S/Fm1RemotePanel.kt, C/PanelControls.kt, ST/PanelGesturesTest.kt i ST/Fm1RemotePanelTest.kt. **Zmień** S/BigScreenV1.kt, A/PanelSession.kt, AT/PanelSessionTest.kt, C/TouchPanelScreen.kt, C/CoreStrings.kt i UI/TouchPanelUiTest.kt.

- [x] Uruchom S z oczekiwaniami HOME w dół `F0 7D 46 53 07 08 01 F7`, w górę `F0 7D 46 53 07 08 00 F7`, SELECT −1 → `04 00 7F`, MASTER 1023 → `06 7F 07` w obrębie nagłówka i końca ramki. Przetestuj wszystkie ID przycisków 0–13, klawiszy 14–40 i enkoderów 0–6 oraz wartości poza zakresem.
- [x] Zaimplementuj mapę z tabeli specyfikacji. Rozbij ±64 na ±63 i ±1. Łącz tylko kolejne kroki tego samego enkodera. Zachowaj kolejność względem modyfikatorów. Ponownie sprawdzaj capabilities przed zapisem na port.
- [x] Dodaj `press(pointer: Long, control: ControlId)`, `release(pointer: Long)` i `releaseAll()` w PanelGestures. Zapamiętaj kontrolkę z chwili dotknięcia i licz jej aktywne palce. Sprawdź GLO + SELECT, dwa palce na HOME, anulowanie, zmianę sekcji, ponowne użycie ID palca i obrót.
- [x] Rozdziel kolejkę gestów od obrazu. Przy przeciążeniu odrzuć oczekujące obroty i wstrzymaj nowe wciśnięcia, zachowaj zwolnienia faktycznie wysłanych wejść. Przetestuj pełną kolejkę, błąd zapisu oraz fizyczne wypięcie. Po wypięciu wyczyść stan bez późniejszego odtwarzania zdarzeń.
- [x] Dodaj Nawigację, Brzmienie, Sekwencer i Grę zgodnie z tabelą sekcji. Obsłuż przypięcie modyfikatora podczas zmiany sekcji, przyciski ±1, gest obrotu, 27 klawiszy z przesuwaniem zakresu, MASTER i przycisk Zwolnij. Rozróżnij aktywny dotyk, diodę i wartość wysłaną. Obsłuż anulowanie gestów również przy usunięciu widoku.
- [ ] Uruchom S, A i UI. Na zgodnym FM‑1 porównaj fizyczne i zdalne operacje, zwłaszcza długie przytrzymanie oraz przejęcie MASTER przez gałkę. Zapisz pierwszą wersję sterowania FM‑1.

## Zadanie 7. SMK‑37 Pro i Elite oraz kolejne protokoły obrazu

**Nowe pliki** — S/SmkPanelProfile.kt, ST/SmkPanelProfileTest.kt, ST/PanelProtocolReplayTest.kt. **Rozszerz** S/PanelProtocol.kt, A/PanelSession.kt, C/PanelControls.kt, C/CoreStrings.kt, UI/TouchPanelUiTest.kt i raport z zadania 1.

- [ ] Dla każdej wersji Pro i Elite ustal porty używane przez klienta [FRASIL](https://thefirmwarehub.com/firmware/frasil/). Porównaj źródło klienta lub zapis transmisji w obu kierunkach z v1, [Big Screen v2](https://github.com/konsumer/foma/tree/main/bigscreen) oraz [fm1-base](https://github.com/charlesvestal/fm1-base). Zanotuj zapytanie, odpowiedź, kolejność danych, identyfikatory kontrolek i zachowanie po utracie sesji.
- [x] W PanelProtocolReplayTest odtwórz te same próbki w porcjach różnej długości. Sprawdź sumę pikseli względem znanej klatki referencyjnej przez porównanie SHA‑256 jej bajtów RGB565 w ustalonej kolejności. Uruchom S. Dla niepotwierdzonego protokołu oczekuj wyłączonych poleceń panelu i dostępnego wyboru MIDI.
- [x] W S/BigScreenV2.kt dodaj dekodowanie zmian i publikację po końcu klatki. W S/Fm1BaseMirror.kt zaimplementuj właściwy format i odświeżanie fm1-base. Dla każdego oprzyj hello, limity, kompresję i zakończenie sesji na przypiętej wersji źródła oraz własnych wektorach. Każdy adapter uruchamiaj po przejściu jego testów. Jeżeli FRASIL używa osobnego protokołu, dodaj S/FrasilMirror.kt według tych samych kryteriów.
- [x] Wprowadź sekwencyjne wykrywanie, preferując protokół potwierdzony dla profilu. Zakończ poprzednią próbę przed kolejną, filtruj opóźnione odpowiedzi. Po poprawnym rozpoznaniu używaj jednego dekodera obrazu. Sprawdź v2 → v1, brak odpowiedzi, przerwaną klatkę i ręczny wybór.
- [x] W SmkPanelProfileTest dla obu modeli sprawdź mapowanie każdej potwierdzonej kontrolki i brak emisji dla pozostałych. Uwzględnij różne znaczenie tego samego ID w FM‑1 i SMK‑37. Przetestuj oddzielnie firmware z samym obrazem.
- [x] Włącz w UI potwierdzone funkcje spośród 18 przycisków, K1–K8, 37 klawiszy, 16 padów, czterech suwaków i dwóch kół. Dodaj siatkę padów 4 × 4, tryb pełnoekranowy gry i powrót pitch do środka po puszczeniu. Parametry velocity i zakres ciągły zaczerpnij z profilu.
- [ ] Powtórz S i UI. Zapisz każdy działający adapter osobno. Jeżeli brakuje pomiarów, pozostaw odpowiedni wiersz otwarty i kontynuuj zadanie 8. Odbiór sterowania SMK wymaga próby na danym modelu.

## Zadanie 8. Sterowanie MIDI i profile użytkownika

**Nowe pliki** — S/PanelMidiProfile.kt, ST/PanelMidiProfileTest.kt, A/PanelProfileStore.kt, AT/PanelProfileStoreTest.kt i C/PanelMappingScreen.kt. **Zmień** A/PanelSession.kt, C/PanelBackend.kt, C/PanelControls.kt, C/CoreStrings.kt i UI/TouchPanelUiTest.kt.

- [x] Uruchom S dla kanałów 1 i 16, nut 0 i 127, Note On z velocity 0, CC absolutnego i względnego, Program Change, pitch bend 0/8192/16383 oraz nieprawidłowych zakresów. Sprawdź brak odbicia odebranego CC i brak podwójnej nuty przy aktywnym Remote Panel.
- [x] Zdefiniuj pojedyncze wiązanie kontrolki z kanałem, typem, zakresem, trybem względnym i źródłem informacji zwrotnej. Pozwól uruchomić MIDI również przy braku obrazu. Na kontrolkę wybieraj jedną drogę wysyłki. Dla aktywnej nuty zachowaj pierwotny kanał i numer do Note Off, nawet po zmianie oktawy.
- [x] W MIDI Learn wyświetl pierwszy pasujący CC lub nutę jako propozycję. Pomiń zegar, obraz i echo własnej wysyłki. Użytkownik potwierdza kierunek, zakres i zapis. Pozwól też wprowadzić mapę ręcznie. Bez odczytu zwrotnego pokaż „Wysłano”. Nie uruchamiaj automatycznie zwrotnego sterowania z odebranej wiadomości.
- [x] Przechowuj lokalnie wersjonowany profil według modelu, wariantu firmware’u, wersji i nazwy użytkownika. Nie zapisuj bieżących adresów USB. Zapisz całą zmianę atomowo. W A sprawdź przerwanie zapisu, wadliwe dane, zmianę firmware’u i dwa profile z tą samą nazwą dla różnych modeli.
- [x] Powtórz S, A i UI dla utworzenia, edycji, ponownego otwarcia i usunięcia profilu. Sprawdź Zwolnij po zmianie kanału i wyczyszczenie stanu po rozłączeniu. Zapisz tryb MIDI.

## Zadanie 9. Odbiór i dokumentacja

**Zmień** `docs/big-screen-verification.md` oraz `docs/user-guide.md`. Uzupełnij testy zadań 2–8 przy każdej znalezionej regresji.

- [x] Uruchom pełną kontrolę i UI. Powtórz FleetUiTest, UsbPermissionIntentTest i DeviceToolsUiTest. Zbuduj wariant analityczny poleceniem `./gradlew -Pfm1Analytics=true -Pfm1AnalyticsEnvironment=test :app:compileDebugKotlin :app:lintDebug`.
- [ ] Wykonaj macierz z zadania 1. Dla każdego wiersza porównaj menu, obrót o ±1, 100 kolejnych kroków, kombinację dwóch palców, grę, powrót z tła i wypięcie kabla. Zapisz wynik oddzielnie dla każdej dostępnej funkcji. Dla profilu tylko MIDI potwierdź zachowanie bez obrazu.
- [ ] Z dwoma instrumentami na hubie wykonaj 20 cykli połączenia, zmiany celu i odłączenia podczas gestu. Wymagaj zera komunikatów na niewybranym urządzeniu, zera zaległych gestów po prawidłowym zamknięciu i braku utrzymanych portów. Po wyrwaniu kabla zanotuj zachowanie samego firmware’u.
- [ ] Przez 30 minut zmieniaj strony, graj i obracaj enkoderami. Zmierz rozmiar kolejek, utracone komunikaty, odświeżenia i pamięć. Dla co najmniej 100 gestów podaj medianę i p95 od dotyku do wysłania oraz osobno do widocznej zmiany przy użyciu nagrania obu ekranów. Wstępne cele p95 wynoszą 30 ms do wysłania i 150 ms do widocznej reakcji przy USB. Podaj sprzęt i odchylenia.
- [x] Sprawdź przejęcie portu przez logger, diagnostykę, DX7, ROM i OTA na atrapach do pierwszej operacji. Potwierdź brak jednoczesnych wysyłek. Do sprawdzenia wyłączności wystarczy symulacja zapisu.
- [x] Opisz w instrukcji dobór portu, stan „Tylko obraz”, MIDI Learn, zwalnianie gestów i odzyskanie połączenia. Dodaj tabelę wspieranych wersji ze źródłami wyników. Oznacz osobno „sprawdzono na sprzęcie”, „test syntetyczny”, „brak obsługi” i „nie sprawdzono”. Zapisz raport i instrukcję.

**Warunek zakończenia** — użytkownik otwiera panel z karty wybranego urządzenia, widzi ekran i steruje co najmniej nawigacją, enkoderem oraz kombinacją przycisków na zgodnym FM‑1, SMK‑37 Pro i Elite. Każdy model wymaga własnego wyniku. Na urządzeniu bez podglądu działa potwierdzona mapa MIDI. Wyłączność portów, zamykanie sesji i regresje flashera przechodzą wszystkie próby. Do czasu potwierdzenia danej kombinacji aplikacja prezentuje zakres faktycznie dostępny w profilu.
