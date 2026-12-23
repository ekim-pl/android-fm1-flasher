# FM-1 Flasher MIDI Hub Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Wspólny zegar oraz niezależny wybór kanału, nuty testowej, CC X/Y i Program Change dla 1–3 FM-1 z JIANT w dowolnej kombinacji USB OTG i Bluetooth LE MIDI od pierwszej wersji.

**Architecture:** Wspólny silnik Kotlin wylicza terminy impulsów. Jedna sesja Androida otwiera wybrane wyjścia i utrzymuje rezerwację MIDI do zamknięcia Huba lub zakończenia sesji. Compose wyświetla stan i przekazuje polecenia.

**Tech Stack:** Kotlin Multiplatform, Compose Multiplatform, Android MIDI API, StateFlow, kotlin.test i JUnit.

**Spec:** [Analiza Das-Clock, JIANT i Flashera wraz z kryteriami pomiarowymi](../specs/2026-12-23-midi-clock.md).

**Makiety:** [MIDI Hub, wyjścia i sterowanie](../../../design/ui-concepts/midi-clock.html). Domyślna próba to trzy FM-1 na hubie. Lista scenariuszy, przyciski odłączania i zmiana motywu są narzędziami weryfikacji makiety. W aplikacji utrata połączenia pochodzi z systemu, a wygląd z EkimTheme.

## Stan wdrożenia

Eksperymentalna wersja na Androida obejmuje zadania 1–8 oraz narzędzie pomiarowe z zadania 9. Poniższe listy pozostają scenariuszami weryfikacji. Próby na fizycznych instrumentach są otwarte. [Stan testów](../../verification.md#experimental-midi-hub-unreleased).

Dodatkowe kryterium dla zadania 8 obejmuje pełny ekran X/Y w pionie i poziomie. Obrót zachowuje instrument, kanał i sesję. Podczas gry Stop jest zawsze dostępny, a Wstecz przywraca ustawienia kontrolera.

## Global Constraints

- Pierwsze wydanie eksperymentalne obejmuje zadania 1–9, Android 14+, USB i BLE jednocześnie, widoczną aplikację i JIANT. Zadanie 10 jest odrębnym rozszerzeniem.
- 24 impulsy na ćwierćnutę, 96 na takt 4/4. Domyślnie 120, zakres 40–240 BPM. Jeden zegar na grupę.
- Jedna trasa na urządzenie. Maksymalnie trzy łącznie, dowolna liczba kandydatów. Połącz wymaga 1 ≤ liczba USB + liczba BLE ≤ 3 oraz aktualnej zgody na skład mieszany. Start wymaga ponadto włączonego Clock na co najmniej jednej trasie.
- Kanały 1–16 są dostępne, także dla Program Change. Na CH 16 pokazujemy ostrzeżenie bez blokady. Bez SysEx, zapisu firmware i zmian w protokole instalacji. Brak automatycznego Start po rozłączeniu.
- Zachować działanie iOS, F-Droid i dotychczasową blokadę MIDI. Teksty po angielsku, polsku i chińsku uproszczonym.

## Review Focus

1. Wiele identycznych nazw i jeden FM-1 widoczny dwoma drogami wymagają kontroli trasy, potwierdzenia konfiguracji i wspólnego limitu.
2. Spóźniona zgoda lub wynik otwierania nie może uruchomić sesji po odłączeniu i powrocie urządzenia.
3. Błąd drugiego wyjścia nie może pozostawić pierwszego w stanie odtwarzania bez próby Stop.
4. Spóźnienie o pełny okres nie może wywołać serii impulsów nadrabiających.
5. Obrót ekranu, wyjście do tła i żądanie instalacji nie mogą stworzyć drugiego nadawcy ani zwolnić portów przed końcem sesji.

---

## Weryfikacja makiety przed implementacją

- [ ] **Hub OTG.** W konfiguracji „3 × USB” uruchom zegar, zmień BPM i wybierz „Odłącz USB 005”. Powinny pozostać dwa wybrane instrumenty i wyłączony zegar. „Podłącz ponownie” przywraca widoczność portu bez samoczynnego uruchomienia gry.
- [ ] **Zmiana składu.** Wybierz 2 USB + 1 Bluetooth. Odznacz FM-1 B, wybierz JIANT 9F30. Sprawdź licznik 3/3 oraz blokadę czwartego wyboru. Po potwierdzeniu trzech różnych instrumentów uruchom zegar i zasymuluj utratę BLE.
- [ ] **Bez USB.** Wybierz trzy Bluetooth, uruchom zegar i naciśnij Anuluj podczas otwierania. W scenariuszu odmowy zgody Bluetooth sprawdź, czy można uruchomić trzy USB.
- [ ] **Czytelność.** Sprawdź jasny i ciemny motyw oraz widok telefonu. Stop ma być osiągalny podczas całej gry bez przewijania listy. Na małym ekranie przejście do wyboru instrumentów wymaga najpierw Stop.

- [ ] **Tryby wyjść.** Na FM-1 A pozostaw obie opcje włączone. Na B wyłącz Start/Stop, na C wyłącz Clock. Sprawdź podsumowania. Wyłączenie ostatniego zegara blokuje Start, nadal dostępne jest Połącz.
- [ ] **Sterowanie.** Ustaw alias i kolor. Wybierz Połącz. Porusz X/Y i zmień kanał. Wybierz inny instrument, wyślij nutę i wróć. Ustawienia każdego portu mają być niezależne.
- [ ] **CH 16.** Wybierz scenariusz „CH 16 · Program Change”. Zmień PC na 3, 23 i 24. Oczekuj odpowiednio sekcji D, projektu 8 i ostrzeżenia ogólnego. Dopiero „Wyślij” pokazuje CF 18 dla PC 24. Włącz Start i powtórz próbę.

## Ścieżki i cykl pracy

Skróty ścieżek w zadaniach odnoszą się do katalogów w repozytorium. Nowe pliki Kotlin mają pakiet `pl.ekim.fm1_flasher`.

| Skrót | Katalog |
|---|---|
| S | `shared/src/commonMain/kotlin/pl/ekim/fm1_flasher/` |
| ST | `shared/src/commonTest/kotlin/pl/ekim/fm1_flasher/` |
| A | `app/src/main/java/pl/ekim/fm1_flasher/` |
| AT | `app/src/test/java/pl/ekim/fm1_flasher/` |
| UI | `composeApp/src/commonMain/kotlin/pl/ekim/fm1_flasher/` |
| IT | `app/src/androidTest/java/pl/ekim/fm1_flasher/` |

W każdym zadaniu najpierw dopisać testy i uruchomić wskazane polecenie. Potwierdzić błąd brakującego kontraktu lub zachowania. Po implementacji wymagać `BUILD SUCCESSFUL` i wykonania wskazanych testów bez pominięć. Przed każdym commitem sprawdzić `git diff --cached --check` i dołączyć tylko zmiany danego zadania. W chwili analizy `docs/user-guide.md` zawierał już lokalne zmiany.

### Task 1: Deterministyczny zegar

**Nowe pliki** S/MidiClockTimeline.kt, ST/MidiClockTimelineTest.kt.

**Interfejs** `MidiClockTimeline(startNs: Long, bpm100: Int)` udostępnia `dueNs: Long`, `pulse: Long`, `isMissed(nowNs: Long): Boolean` i `advance(bpm100: Int): Unit`. Po utworzeniu `pulse == 0` i `dueNs == startNs`.

- [ ] Dodać testy `exactBar`, `fractionalTempo`, `changeKeepsPhase`, `missedAtNextDeadline`. Sprawdzić też odrzucenie 3999 i 24001.

  ```kotlin
  val clock = MidiClockTimeline(7L, 12000)
  repeat(96) { clock.advance(12000) }
  assertEquals(2_000_000_007L, clock.dueNs)
  assertEquals(96L, clock.pulse)
  assertFalse(clock.isMissed(clock.dueNs + 20_833_332L))
  assertTrue(clock.isMissed(clock.dueNs + 20_833_333L))
  clock.advance(12500)
  assertEquals(2_020_000_007L, clock.dueNs)
  ```

- [ ] Uruchomić `./gradlew :shared:jvmTest --tests '*MidiClockTimelineTest'`.
- [ ] Dla każdego odstępu podzielić `250_000_000_000L + remainder` przez `bpm100`. Dodać iloraz do poprzedniego terminu i zachować resztę. Po zmianie tempa wyzerować tylko resztę. Próg spóźnienia to kolejny termin obliczony bez zmiany stanu.
- [ ] Powtórzyć testy, w tym 100 000 odstępów przy 12345 i porównanie z `startNs + 100_000L * 250_000_000_000L / 12345`.
- [ ] Commit `feat: add drift-free MIDI clock timeline`.

### Task 2: Wybór i otwieranie wyjść USB

**Nowe pliki** A/ClockPorts.kt, A/UsbClockPorts.kt, AT/UsbClockPortsTest.kt. **Wykorzystać** A/AndroidMidi.kt i `PanelOpen<T>` z A/PanelMidiLink.kt.

**Interfejs** `UsbClockRoute(endpoint: Endpoint, usbEpoch: Long, port: Int)`. `ClockPort : Closeable` z `send(bytes: ByteArray, dueNs: Long): Unit`. `AndroidMidi.clockRoutes(loaderPaths: Set<String>, epoch: (String) -> Long): List<UsbClockRoute>` oraz `UsbClockPorts.open(route: UsbClockRoute, valid: () -> Boolean): ClockPort`.

- [ ] Dodać testy z atrapami uchwytów. `sameNameDifferentPaths` daje dwie trasy. `duplicatePath` odrzuca wybór dwóch portów jednego urządzenia. `inputOnly` dopuszcza port bez zwrotnego. `privateOrLoader` daje zero wyników po filtrze serwisu. `lateOpen` zamyka spóźniony uchwyt dokładnie raz.
- [ ] Uruchomić `./gradlew :app:testDebugUnitTest --tests '*UsbClockPortsTest'`.
- [ ] Zbudować listę z `interfaces()` i portów `TYPE_INPUT`. Wydzielić czysty filtr przyjmujący zbiór ścieżek znanych loaderów z serwisu. Wykluczyć porty SMK-37 Private. Wybór powiązać z pełną trasą, bez dopasowania po nazwie. Nie zmieniać `AndroidMidi.devices()`.
- [ ] Przed otwarciem i po powrocie z `PanelOpen.await` sprawdzić aktualność trasy, zgodę i token sesji. Otworzyć tylko `openInputPort(port)`. Zamknąć najpierw port, potem urządzenie, także po wyjątku. W `send` użyć czteroargumentowego `MidiInputPort.send`.
- [ ] W teście `threeOnHub` użyć trzech urządzeń o tej samej nazwie i VID/PID, trzech różnych ścieżkach bez numerów seryjnych. Sprawdzić trzy otwarte porty bez agregacji. Po zmianie epoki odrzucić starą trasę nawet przy tej samej ścieżce. Powtórzyć testy razem z `--tests '*PanelUsbPortsTest'`.
- [ ] Commit `feat: open selected USB MIDI clock destinations`.

### Task 3: Bluetooth LE MIDI od pierwszej wersji

**Nowe pliki** A/BleClockDiscovery.kt, A/BleClockPorts.kt, AT/BleClockDiscoveryTest.kt, AT/BleClockPortsTest.kt. **Zmiany** `app/src/main/AndroidManifest.xml`, A/ComposeActivity.kt.

**Interfejs** `BleClockDiscovery.scan(onFound: (BleCandidate) -> Unit): Unit`, `stopScan(): Unit`, `BleClockPorts.open(id: String, valid: () -> Boolean): ClockPort`. `BleCandidate(id: String, label: String, scanEpoch: Long)` reprezentuje wpis lokalny. Obiekt `BluetoothDevice` pozostaje w adapterze Androida.

- [ ] Dodać `threeSameNames` dla trzech urządzeń „JIANT FM-1” i duplikatu reklamy jednego z nich. Oczekiwać trzech odrębnych identyfikatorów. `scanDeniedUsbAvailable`, `adapterOff`, `cancelScan` i `staleScan` sprawdzają dostępność USB i odrzucanie wyników po zakończeniu skanu.
- [ ] Dodać `openThreeBle`, `nullDevice`, `noInputPort`, `lateBleOpen` i `rawRealtimeBytes`. Każdy uchwyt żyje do końca sesji, wynik po anulowaniu zostaje zamknięty. Na wejściu API oczekiwane dokładnie `FA F8` bez nagłówków GATT.
- [ ] Uruchomić `./gradlew :app:testDebugUnitTest --tests '*BleClock*Test'`.
- [ ] Zadeklarować opcjonalny `android.hardware.bluetooth_le`. Prosić o `BLUETOOTH_SCAN` i `BLUETOOTH_CONNECT` dopiero po dotknięciu „Szukaj”. Bez ustalania lokalizacji użyć `neverForLocation` i sprawdzić widoczność JIANT na urządzeniu. Brak sprzętu, odmowa i wyłączenie adaptera nie blokują USB. Nie wymagać zgody na nadawanie reklam.
- [ ] Skanować do 10 s, bez automatycznych ponowień. Identyfikować kandydatów według nazwy JIANT FM-1 lub usługi BLE MIDI `03B80E5A-EDE8-4B33-A751-6CE34EC70000`. Pokazywać krótki wyróżnik, deduplikować według urządzenia w danym skanie. Nie zapisywać adresów w analityce, historii ani logach. Odświeżenie czyści wybór BLE i potwierdzenie grupy. Zatrzymać skan przy anulowaniu, w tle i przed otwieraniem.
- [ ] Otwierać kolejno przez `MidiManager.openBluetoothDevice`, z limitem 10 s na próbę i możliwością anulowania. Wymagać jednego wejścia MIDI do zapisu. Brak portu, zajęty lub niejednoznaczny port oznacza błąd wskazanego urządzenia. Zachować powiązanie z systemowym MIDI ID do obsługi utraty trasy. Zamknąć także urządzenie zwrócone po upływie limitu.
- [ ] Powtórzyć testy oraz `./gradlew :app:lintDebug`. Commit `feat: discover and open Bluetooth MIDI clock outputs`.

### Task 4: Wybór grupy i zabezpieczenie przed powieleniem zegara

**Nowe pliki** S/ClockSelection.kt, ST/ClockSelectionTest.kt.

**Interfejs** `ClockTarget(id: String, transport: ClockTransport, deviceKey: String, unitKey: String?)`, `ClockTransport { USB, BLE }`. `ClockSelection.validate(targets: List<ClockTarget>, confirmedIds: Set<String>): ClockDecision` zwraca `EMPTY`, `LIMIT`, `DUPLICATE`, `CONFIRM` lub `READY`. ID zawiera generację i port. Klucz urządzenia grupuje porty jednego fizycznego podłączenia. Opcjonalny wspólny klucz jednostki tylko przy wiarygodnym powiązaniu.

- [ ] Sprawdzić wszystkie 16 kombinacji liczebności 0…3 × 0…3. Pusta lista daje EMPTY. Dziewięć składów dla 1 ≤ USB + BLE ≤ 3 daje READY po wymaganym potwierdzeniu. Sześć pozostałych kombinacji daje LIMIT. Dodać też 4 + 0 oraz 0 + 4. Nie przycinać błędnej listy do trzech.
- [ ] `sameUsbDifferentPorts`, `sameBleRepeated`, `knownCrossTransportDuplicate` zwracają DUPLICATE nawet po potwierdzeniu. `unknownMixed` oczekuje CONFIRM, po zatwierdzeniu READY, po podmianie jednej trasy ponownie CONFIRM. Te same nazwy nie oznaczają duplikatu.
- [ ] Uruchomić `./gradlew :shared:jvmTest --tests '*ClockSelectionTest'`.
- [ ] Wprowadzić jeden limit trzech wybranych tras łącznie. W mieszanej grupie wymagać potwierdzenia aktualnego zbioru identyfikatorów. Nie wyprowadzać wspólnej tożsamości z aliasu, numeru MIDI, nazwy JIANT ani końcówki adresu. Weryfikować ponownie w serwisie, także po udzieleniu zgód.
- [ ] Powtórzyć testy. Commit `feat: limit MIDI clock groups to three independent routes`.

### Task 5: Tryby wyjść i komunikaty kanałowe

**Nowe pliki** S/HubRoute.kt, S/HubMidi.kt, ST/HubMidiTest.kt, ST/HubRouteTest.kt.

**Interfejs** `HubRoute(target: ClockTarget, mode: HubMode, channel: Int, xCc: Int, yCc: Int, program: Int)`. `HubMode` ma wartości `CLOCK_TRANSPORT`, `CLOCK_ONLY`, `CONTROL_ONLY`. `HubMidi.cc(channel: Int, number: Int, value: Int): ByteArray`, `note(channel: Int, key: Int, velocity: Int, on: Boolean): ByteArray`, `pc(channel: Int, program: Int): ByteArray`, `warning(channel: Int, program: Int): HubWarning?`. `HubWarning` rozróżnia sekcję, projekt i ogólny komunikat CH 16.

- [ ] Napisać testy dla wszystkich kanałów z zakresem danych 0–127. Przykładowe oczekiwania dla CH 16 i CH 1:

  ```kotlin
  assertContentEquals(byteArrayOf(0xCF.toByte(), 16), HubMidi.pc(16, 16))
  assertContentEquals(byteArrayOf(0xBF.toByte(), 74, 127), HubMidi.cc(16, 74, 127))
  assertContentEquals(byteArrayOf(0x90.toByte(), 60, 96), HubMidi.note(1, 60, 96, true))
  assertContentEquals(byteArrayOf(0x8F.toByte(), 60, 0), HubMidi.note(16, 60, 0, false))
  ```

- [ ] Test `pc16IsAllowedWithWarning` sprawdza każdą wartość PC na CH 16. Dla 0–3 oczekiwać sekcji A–D, 16–23 projektu 1–8, dla pozostałych ogólnego ostrzeżenia. Kanały 1–15 dają null. Odrzucić kanały 0 i 17, dane −1 i 128 oraz dwie identyczne osie.
- [ ] Uruchomić `./gradlew :shared:jvmTest --tests '*Hub*Test'`.
- [ ] Wprowadzić wartości domyślne CH 1, CLOCK_TRANSPORT, CC74/71 i PC 0. Status kanałowy tworzyć przez dodanie kanału pomniejszonego o jeden do 0x80, 0x90, 0xB0 lub 0xC0. Nie modyfikować statusów FA, FC, F8. Dla X/Y dopuścić CC 7, 10, 71, 74, 91, 93, 94, 102, 103. Współrzędne przeliczać liniowo, bez profilu innego firmware.
- [ ] Powtórzyć testy. Commit `feat: encode per-output MIDI controls and CH16 notices`.

### Task 6: Jedna sesja i transport grupowy

**Nowe pliki** A/HubSession.kt, A/ClockDispatch.kt, AT/HubSessionTest.kt, AT/ClockDispatchTest.kt. **Wykorzystać** A/MidiSessionGuard.kt.

**Interfejs** `HubSession.open(routes: List<HubRoute>, openPort: (ClockTarget) -> ClockPort, bpm100: Int, play: Boolean): Boolean`, `startClock(): Unit`, `setTempo(bpm100: Int): Unit`, `stop(done: () -> Unit = {}): Unit`. `ClockDispatch.tick(nowNs: Long): Unit` używa osi z zadania 1 i portów z zadań 2–3. Czas, oczekiwanie i otwieranie wstrzykiwane w testach.

- [ ] Napisać testy na sztucznym czasie dla wszystkich dziewięciu składów z zadania 4. `sameDeadlines` oczekuje na każdym porcie `[FA,F8], [F8], [F8]` dla terminów 0, 20 833 333, 41 666 666 ns przy 120 BPM. `missedTick` po spóźnieniu o okres oczekuje wyłącznie Stop. `openFailure` oczekuje zera bajtów i zamknięcia wcześniejszych portów.
- [ ] `threeModes` sprawdza pakiety dla każdej kolumny tabeli w specyfikacji. `readyIsSilent` wymaga braku FA/F8/FC po samym połączeniu. `allControl` dopuszcza READY i odrzuca Start. `startOnce` sprawdza jeden Start na trasę mimo ponownego dotknięcia.
- [ ] Dodać `partialWriteFailure`, `doubleStop` i `stopWhileOpening`. Wymusić wyjątek drugiego wyjścia po starcie pierwszego. Wszystkie osiągalne porty z aktywnym transportem dostają próbę `FC`, brak późniejszego `F8`, każde zamknięcie dokładnie raz. Inny wątek może pobrać blokadę dopiero po zamknięciu.
- [ ] Uruchomić `./gradlew :app:testDebugUnitTest --tests '*Clock*Test' --tests '*Hub*Test' --tests '*MidiSessionGuardTest'`.
- [ ] W `HubSession.open` sprawdzić także `routes.size in 1..3`. Na pojedynczym wątku przejąć blokadę raz, otworzyć wszystkie trasy i powtórnie sprawdzić ich aktualność. Jeśli otwarcie trzeciego portu zawiedzie, zamknąć dwa poprzednie bez wysyłania `FA`. Przy każdym impulsie użyć tego samego terminu dla wszystkich, początkowo w kolejności USB, następnie BLE. Dla CLOCK_TRANSPORT wysłać `FA F8` w jednym buforze na starcie, potem `F8`. Dla CLOCK_ONLY od pierwszego impulsu wysyłać tylko `F8`. CONTROL_ONLY nie dostaje komunikatów czasu rzeczywistego. Przy `play=false` pozostać w READY bez zegara aż do `startClock()`. Wyznaczyć impuls zero dopiero w chwili Start. Użyć stałych buforów. Czekać do absolutnego terminu z ponownym sprawdzeniem czasu i możliwością wybudzenia przez Stop.
- [ ] Zmierzyć spóźnienie, czas rozsyłania i błędy. Przerwać przy utracie trasy, błędzie lub przekroczeniu okresu również podczas zapisu. Nie powtarzać wadliwego zapisu. Na sprawnych portach CLOCK_TRANSPORT, na których próbowano Start, wykonać do trzech prób Stop co 20 ms. Rozłączenie w READY nie nadaje FC. W `finally` zamknąć uchwyty, zwolnić blokadę i dopiero wtedy wywołać oczekujące zakończenia. Nie deklarować zakończenia, jeśli zapis nadal blokuje wątek.
- [ ] Powtórzyć testy oraz próbę 10 000 impulsów z nierównym czasem zapisów. Ostatni termin musi pozostać niezależny od czasu wykonania poprzednich wysyłek.
- [ ] Commit `feat: drive multiple MIDI outputs from one clock session`.

### Task 7: Sterowanie w czasie gry i bez zegara

**Nowe pliki** A/HubControls.kt, AT/HubControlsTest.kt. **Zmiany** A/HubSession.kt, A/ClockDispatch.kt, AT/HubSessionTest.kt.

**Interfejs** `HubControls.update(route: HubRoute): Unit`, `xy(id: String, x: Int, y: Int): Unit`, `testNote(id: String): Unit`, `sendProgram(id: String): Unit`, `releaseNote(): Unit`. Wątek sesji obsługuje bufor poleceń, zlecenia zawierają token sesji, identyfikator portu, wersję konfiguracji i kanał. Nigdy nie otwierać drugiego portu z panelu X/Y.

- [ ] Dodać test `distinctTargetsSameChannel`. Dwa instrumenty na CH 2 dostają wspólny zegar. Po dotknięciu X/Y urządzenia B tylko B otrzymuje B1 4A 7F i B1 47 00 przy X=127, Y=0. Sprawdzić również wyjście CONTROL_ONLY, działanie w READY oraz brak pakietów przed połączeniem.
- [ ] `changeIsSilent` sprawdza brak PC, nut i CC po zmianie wartości, otwarciu, obrocie ekranu, Start i ponownym połączeniu. `oneTapOneProgram` oczekuje jednego CF 17 dla PC 23 na CH 16 po użyciu „Wyślij”, także podczas odtwarzania. Nie wysyłać do pozostałych portów. Bez automatycznych ponowień.
- [ ] `oldNoteOff` wymaga 9F 3C 60, a po 250 ms 8F 3C 00 na tej samej trasie. Zmiana kanału lub celu, ponowna próba, wyjście ze sterowania, Stop, anulowanie i tło kończą poprzednią nutę dokładnie raz. Spóźniony timer nie może zakończyć nowej nuty. Przy utracie portu zakończyć próbę lokalnie i nie kierować Note Off na zastępczy port.
- [ ] `clockUnderLoad` symuluje 1000 przesunięć/s przez 10 s przy 240 BPM, trzy porty i zegar testowy. Oczekiwać 960 impulsów na każdym porcie z Clock w przedziale [0, 10 s), bez zaległych CC po zmianie celu i bez utraty Note Off. Po zapełnieniu bufora kolejny PC ma zwrócić czytelny błąd przeciążenia.
- [ ] Uruchomić `./gradlew :app:testDebugUnitTest --tests '*Hub*Test' --tests '*ClockDispatchTest'`.
- [ ] Wprowadzić pojedynczą nutę testową o velocity 96. Utrzymać zapas na jej zakończenie poza kolejką zwykłych zdarzeń. Priorytet mają zatrzymanie, terminowe zakończenie nuty i impulsy zegara. Obsłużyć do 32 dyskretnych zleceń FIFO z jawnym odrzuceniem nadmiaru. Dla X/Y zostawić najświeższą parę na trasę, maksymalnie 30 par/s i tylko zmienione wartości. Nie łączyć komunikatów z różnych kanałów. Porzucić niewysłane CC po zmianie kanału, celu lub mapowania. PC wiązać z trasą, kanałem i numerem z momentu kliknięcia. Przy zamykaniu odrzucić niewysłane polecenia poza Note Off i Stop.
- [ ] Powtórzyć testy. Commit `feat: schedule hub controls alongside real-time MIDI`.

### Task 8: Ekran grupy i wyłączność w serwisie

**Nowe pliki** UI/HubBackend.kt, UI/MidiHubScreen.kt, UI/HubControlsScreen.kt, UI/HubOutputsScreen.kt, A/HubCoordinator.kt, AT/HubCoordinatorTest.kt, IT/MidiHubUiTest.kt. **Zmiany** UI/AppBackend.kt, UI/FlasherApp.kt, UI/FleetScreen.kt, A/ComposeActivity.kt, A/FlasherService.kt, `app/src/main/res/{values,values-pl,values-b+zh+Hans}/fleet.xml`. Wygenerowane UI/CoreStrings.kt i A/ResourceKeys.kt.

**Interfejs** `AppBackend.hub: HubBackend? get() = null`. `HubBackend` udostępnia `state: StateFlow<HubState>`, `select(id: String, enabled: Boolean)`, `setTempo(bpm100: Int)`, `scanBle()`, `cancelScan()`, `confirmDistinct(confirmed: Boolean)`, `connect()`, `start()`, `stop()`, `rename(id: String, alias: String, color: Int)`, `update(route: HubRoute)`, `xy(id: String, x: Int, y: Int)`, `testNote(id: String)`, `sendProgram(id: String)` i `releaseNote()`. Stan obejmuje fazę, dostępne i wybrane identyfikatory, opisy, BPM, numer taktu, statystyki i błąd. Identyfikator jest lokalny dla aktualnej trasy. `HubCoordinator` odwzorowuje go na adapter.

- [ ] Dodać testy `staleGrantAfterReplug`, `denySecondGrant`, `busyDuringFlashReconnect`, `noFlashWhileClosing`, `fourthOutputRejected`, `hubDetachStorm`, `unrelatedMidiAdded`, `backgroundStops`, `rotationKeepsSingleWorker`. Oczekiwać odpowiednio braku Start, braku Start, odmowy, odmowy do zakończenia, odmowy czwartej trasy, jednego zamknięcia grupy po serii odłączeń, braku przerwania gry po dodaniu niewybranego portu, Stop i jednego nadawcy. Test UI ma potwierdzić brak funkcji bez backendu lub eksperymentów, blokadę Start bez wyboru, dostępność Stop i rozróżnienie identycznych nazw.
- [ ] Uruchomić `./gradlew :app:testDebugUnitTest --tests '*HubCoordinatorTest' :app:assembleDebugAndroidTest`.
- [ ] W serwisie obsłużyć `OFF → PERMISSION → OPENING → READY → PLAYING → CLOSING → OFF`. Z READY można przejść do CLOSING bez gry. Start z OFF wykonuje oba kroki. Błąd w dowolnej fazie kończy się sprzątaniem i powrotem do OFF z zapisaną przyczyną błędu. Rezerwować grupę przed pierwszą zgodą. Pobierać zgody kolejno przez `ComposeActivity.withPermission`, kontrolując token, epokę, generację i widoczność. Unieważniać również oczekujące zgody przy anulowaniu. Żadne opóźnione wywołanie nie może odtworzyć starego wyboru.
- [ ] Odrzucać kolizje w obu kierunkach od rezerwacji do końca zamykania. Objąć `requestPanel`, monitor, banki, identyfikację, ścieżki narzędzi i ROM, `foreground` przed `startForegroundService` i `onStartCommand`. Systemowe zdarzenia pojawienia się urządzenia Bluetooth po otwarciu nie mogą wywoływać niepowiązanego `bankFlow?.cancel()` ani `fleet.attach` dla urządzeń USB. Rozdzielić gałęzie callbacków według typu i ID. Zachować dotychczasowe przekazywanie portów przez `stopPanelThen`. Nie uruchamiać zaległej instalacji po Stop.
- [ ] Powiązać utratę wybranej trasy z oboma zdarzeniami USB i MIDI oraz wyłączeniem Bluetooth, jeżeli grupa zawiera BLE. Po pierwszej utracie wybudzić wątek Stop. Kolejne zdarzenia odpięcia huba usuwają pozostałe nieaktualne trasy bez ponawiania zamykania. Odpięcie jednego kabla zachowuje pozostałe zaznaczenia. Podłączenie ponowne wymaga nowego wyboru. Nie zakładać, że system zgłasza sam hub jako urządzenie MIDI. Wyjście z ekranu, `onAppClosed`, wyłączenie eksperymentów i zamknięcie serwisu zatrzymują sesję. Przy obrocie zachować trwającą grę i anulować niedokończone prośby o zgodę. Uwzględnić zegar w warunkach `stopSelf()`.
- [ ] Dodać testy UI `sameAliasDifferentPorts`, `switchTarget`, `ch16NoticeAndSend`, `stopFromControls`. Sprawdzić również obrót po wysłaniu PC, widoczność etykiet w językach en/pl/zh i brak zapisów ustawień BLE do floty.
- [ ] Dodać przycisk MIDI Hub nad listą urządzeń, widoczny też przy braku USB. Zgodnie z makietą wyświetlić grupy USB OTG i Bluetooth MIDI, licznik n/3 i osobne wiersze z aliasem, kolorem i wyróżnikiem. Przy n=3 zablokować tylko niezaznaczone wiersze i wyjaśnić sposób zamiany. Połącz i Start zablokować przy braku tras, trwającym skanie i niepotwierdzonej grupie mieszanej. Start wyłączyć również przy braku wyjść z aktywnym zegarem. Pokazać postęp otwierania i Anuluj. Na małym ekranie rozdzielić wybór i grę, w czasie gry zachować dostęp do Stop. Pokazać nazwę, ścieżkę i port, instrukcję CLOCK USB +BT, BPM ±1, Start, Stop i stan „Wysyłam”. Podczas gry zamrozić wybór. Publikować licznik najwyżej 10 razy/s, błąd i Stop od razu. Wygenerować zasoby poleceniem `python3 tools/sync-resources.py`.
- [ ] W UI/MidiHubScreen.kt pokazać wiersze z aliasem i kolorem z S/Fleet.kt oraz S/DeviceColor.kt. Dla jednoznacznego USB edytować przez A/FlasherService.kt `configureDevice`, dla pozostałych zachować zmiany w HubState do utraty trasy. Nie zapisywać na podstawie samego USB ID ani nazwy. Edycja składu, aliasu, koloru i trybu tylko przed połączeniem.
- [ ] W UI/HubControlsScreen.kt użyć `XyPoint.fromTouch` z UI/XyPad.kt bez otwierania PanelSession i bez przetwarzania wartości przez bank OPEN_303. Dodać selektor CH 1–16, przełączniki Clock i Start/Stop, osie X/Y, nutę 60, PC 0–127, „Wyślij” i podgląd komunikatu. Powyżej przycisku na CH 16 umieścić widoczny tekst z zadania 5 zgodny ze specyfikacją. Ostrzeżenie ma być dostępne również dla czytnika ekranu. Nie wymagać dodatkowego potwierdzenia. W READY i PLAYING pozwolić wysłać PC również na CH 16. Poza nimi wyłączyć nadawanie na wszystkich kanałach. Poinformować o możliwości nagrania nuty na uzbrojonej ścieżce.
- [ ] Podczas gry utrzymać dostęp do Stop w obu widokach. Zmiana widoku wewnątrz Huba nie wywołuje `onAppClosed`. Wyjście z kontrolera kończy nutę i gest. Nie otwierać samodzielnego panelu X/Y równolegle.
- [ ] Powtórzyć testy jednostkowe i na emulatorze uruchomić `./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=pl.ekim.fm1_flasher.MidiHubUiTest`. Po obrocie ma pozostać jedna sesja i jeden ekran grupy.
- [ ] Commit `feat: expose MIDI Hub and per-device controls`.

### Task 9: Pomiary całej grupy i decyzja o wydaniu

**Nowe pliki** `tools/clock_onsets.py`, `tests/test_clock_onsets.py`. **Zmiany** `docs/verification.md`, `docs/user-guide.md`. [Progi z analizy](../specs/2026-12-23-midi-clock.md#kryteria-decyzji-o-wydaniu).

- [ ] Dodać test syntetycznego WAV 48 kHz z trzema kanałami w układzie 2 USB + 1 BLE. Ataki przesunięte o 0, 96 i 384 próbki powinny dać rozrzut USB 2 ms i grupy 8 ms. Usunięcie lub dodanie ataku ma unieważnić wynik. Uruchomić `python3 -m unittest discover -s tests -p test_clock_onsets.py`.
- [ ] Przygotować analizator offline dla wielokanałowego WAV PCM. Wejście `python3 tools/clock_onsets.py take.wav --usb 2 --ble 1 --bpm 120 --beats 1200`. Sprawdzić kolejność kanałów USB, potem BLE. Wyznaczyć ataki per kanał wspólną metodą na identycznych krótkich klikach. Przypisać do ćwierćnut według jednej osi, bez wyrównywania początku każdego kanału oddzielnie. Raportować braki, duble, pierwszy atak, medianę, p95, maksimum i zmianę przesunięcia każdej pary. Zweryfikować próbkę ręcznie w edytorze audio. Powtórzyć testy.
- [ ] Uruchomić `python3 tools/sync-resources.py --check` i `./gradlew :shared:jvmTest :app:testDebugUnitTest :app:lintDebug :app:assembleDebug`. Sprawdzić również `./gradlew -Pfm1Analytics=false -Pfm1FdroidUpdates=true :app:assembleDebug`. Wymagać kodu wyjścia 0.
- [ ] Rejestrować audio z niezależnych wyjść do jednego rejestratora ze wspólnym zegarem. Telefon wysyła wyłącznie MIDI. Wszystkie wyjścia w próbie bazowej pracują w trybie CLOCK_TRANSPORT. Dla każdej pełnej próby odtworzyć po 10 min przy 40, 120 i 240 BPM oraz po 20 cykli Start/Stop dla każdego tempa. Osobno sprawdzić zmianę 120 → 128. Zapisać wersje sprzętu i oprogramowania, statystyki zapisów, rozrzut ataków i liczbę błędów.

| USB | BLE | Zakres | Oczekiwany wynik |
|---:|---:|---|---|
| 3 | 0 | Pełna próba przez zasilany hub z wyłączonym Bluetooth | Trzy sekwencje, p95 ≤ 5 ms, brak pytania o Bluetooth |
| 0 | 3 | Pełna próba, trzy identyczne nazwy | Trzy odrębne połączenia, p95 ≤ 10 ms |
| 2 | 1 | Pełna próba mieszana z hubem | Trzy ataki na uderzenie, p95 grupy ≤ 10 ms i USB ≤ 5 ms |
| 1 | 2 | Pełna próba mieszana | Trzy ataki na uderzenie, p95 grupy ≤ 10 ms |
| 1 | 0 | Kontrola jednego wyjścia | Prawidłowa liczba impulsów i reakcji Start/Stop |
| 0 | 1 | Kontrola jednego wyjścia | Otwarcie i ponowne zamknięcie BLE |
| 2 | 0 | Dwa porty huba | Równy start po zmianie kolejności podłączeń |
| 1 | 1 | Najmniejsza grupa mieszana | Potwierdzenie składu, brak podwójnego tempa |
| 0 | 2 | Dwa urządzenia BLE | Jednoznaczny wybór przy identycznej nazwie |

- [ ] Dla pięciu mniejszych składów wykonać po 60 s przy 120 BPM i trzy cykle Start/Stop. Oczekiwać 2880 impulsów na wyjście w półotwartym przedziale 60 s i braku utraty uderzeń. Dla par sprawdzić te same progi p95, bez oceny długoterminowej zmiany przesunięcia.
- [ ] Dla każdej pełnej konfiguracji powtórzyć 60 s przy 240 BPM w trakcie używania X/Y. Sprawdzić rozrzut i 5760 impulsów na wyjście z zegarem. Zmianę kanału w czasie nuty sprawdzić na monitorze MIDI. Test PC 16–23 na CH 16 wykonać najpierw z atrapą wyjścia, na sprzęcie wyłącznie na przygotowanym projekcie testowym. W raporcie rozdzielić nadanie komunikatu od reakcji JIANT.
- [ ] W trakcie 3 + 0, 2 + 1 i 1 + 2 wykonać odpowiednie próby utraty połączenia. Odłączyć osobno jeden przewód, cały hub, jeden FM-1 BLE oraz wyłączyć radio telefonu. Po każdym przypadku sprawdzić Stop pozostałych, brak automatycznego Start, ponowny ręczny wybór i dostępność narzędzi USB po zamknięciu. Powtórzyć podczas otwierania ostatniego portu.
- [ ] Kryterium dla każdej pełnej próby to dodatkowo zero brakujących i podwójnych uderzeń, zero przekroczonych okresów oraz zmiana mediany przesunięcia każdej pary między pierwszą i ostatnią minutą ≤ 2 ms. Jeśli USB i BLE przechodzą osobno, a razem nie, porównać rozkład czasu zapisu na każdym porcie, zamienić kolejność transportów i powtórzyć nagranie. Dla stałego przesunięcia porównać niewielkie opóźnienie szybszej grupy. Dla zmiennego rozrzutu porównać niezależne kolejki zapisów o pojemności jednego impulsu ze wspólną osią czasu. Każdy wariant ponownie przetestować pod kątem Stop i podwójnych impulsów.
- [ ] Opublikować w dokumentacji wyniki dla konkretnych konfiguracji. Opisać osobno testy przewodowe, radiowe i mieszane. Dopóki pełne składy nie przejdą prób, nie deklarować potwierdzonej synchronizacji trzech instrumentów. Commit `test: measure USB and BLE ensemble clock timing`.

### Task 10: Opcjonalne wejścia i wyjścia na granicy taktu

**Zmiany** A/ClockDispatch.kt, A/HubSession.kt, AT/ClockDispatchTest.kt, UI/HubBackend.kt, UI/MidiHubScreen.kt, zasoby z zadania 8 i `docs/user-guide.md`.

**Interfejs** `HubBackend.toggleAtBar(id: String): Unit` zmienia stan oczekujący już otwartego wyjścia w trybie CLOCK_TRANSPORT. Drugie dotknięcie anuluje. Brak otwierania nowych urządzeń w trakcie gry.

- [ ] Dodać `joinAndLeaveAt96`, `cancelBeforeBoundary` i `stopClearsPending`. Dla polecenia po impulsie 95 oczekiwać na impulsie 96 odpowiednio `FA F8` dla wejścia, `FC F8` dla wyjścia i tylko `F8` dla niezmienionych torów. Na impulsie 97 każdy dostaje jeden `F8`.
- [ ] Uruchomić `./gradlew :app:testDebugUnitTest --tests '*ClockDispatchTest'`.
- [ ] Przed rozesłaniem impulsu o indeksie podzielnym przez 96 rozstrzygnąć cały zbiór zmian. Zachować zegar również na wstrzymanych torach. Pokazać „Od kroku 1 w następnym takcie”. Globalny Stop kasuje wszystkie żądania.
- [ ] Powtórzyć testy, zregenerować zasoby i nagrać 20 wejść z pętlą czterotaktową. Wymagać braku restartu pozostałych torów. Commit `feat: queue per-device transport at bar boundaries`.
