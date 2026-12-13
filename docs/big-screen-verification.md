# Panel dotykowy USB — raport z 13 grudnia 2026

**Potwierdzono obraz Big Screen v2 z fizycznego FM‑1 z FOMAJAM 0.1.12. Pełny odbiór sprzętowy pozostaje otwarty.** Podczas pierwszej serii testów na hoście nie było FM‑1, SMK‑37 Pro ani Elite. Testy używały sztucznych portów, dekoderów i dwóch emulatorów Androida. W pierwszej serii nie wykonywano zapisu na instrumencie, aktualizacji ani transferu banków.

Checkout początkowy `516510890a44f327e1d0b87e32ea22df57a6c80b`, czysty. Plan, projekt i HTML były poza tym drzewem. Skopiowano je z lokalnego głównego checkoutu tego repozytorium. Nie zmieniano głównego checkoutu. Praca pozostała lokalna, bez commitów etapowych i publikacji. [Plan z wynikami](superpowers/plans/2026-12-13-big-screen-touch.md) · [Instrukcja](user-guide.md#panel-dotykowy-usb) · [Źródła, SHA i wektory w obie strony](big-screen/protocol.md).

W pliku planu są 52 wiersze z zadaniami oraz jeden przykład składni pola wyboru w nagłówku. Odhaczono 45 wierszy. Siedem pozostawiono otwartych w całości lub w części sprzętowej.

## Próba z fizycznym FM‑1 przez USB emulatora

13.12.2026 po podłączeniu instrumentu przekazano AURA-1 FM-1 (1209:0001) do osobnego emulatora FM1_USB_API36 z włączoną funkcją USB Host. Po korekcie uprawnień katalogów T3 działały także narzędzia Agent Device. Android wykrył jedno wejście i jedno wyjście MIDI. Panel pokazał w obu kierunkach port #0, ID 1 bez nazwy. Zaakceptowano systemową prośbę o dostęp USB. [Wynik próby Auto · display only](big-screen/fm1-usb-auto.png) to brak odpowiedzi ekranu. Panel pozostawił model jako Unknown. Późniejszy odczyt przez Linux MIDI potwierdził FM-1_7000003. [Konfiguracja AURA‑1](https://github.com/ahaku/AURA-1/blob/ccf3fb0cfa0d5557927a1f10cc5b2a0b2cbc1632/app/fm1.toml) zawiera obsługę czytnika tekstowego, bez włączenia mirror. Nie włączano zdalnego sterowania i nie wysyłano gestów ani nut.

### FOMAJAM 0.1.12 na tym samym instrumencie

Po zgodzie użytkownika na zmianę firmware’u zainstalowano [pakiet FM‑1](https://konsumer.github.io/fomajam/firmware.fwsc) przez Linux USB MIDI instalatorem fm1-base z AURA‑1, bez zasobów. SHA‑256 pakietu to `b18d747f4e005f392a4071a00847268fe244d5e4e7d8bd7a359c25bd9dc3ac88`. Po 100% zapisu instalator przekroczył czas oczekiwania na ponowne wykrycie (kod 5). Odczyt --info na nowym porcie FOMAJAM potwierdził działający FM-1_961. Nie wykonano kopii pełnej pamięci ani nie przywracano AURA‑1. Zapis utworu FOMAJAM może nadpisać projekt AURA‑1 w obszarze 0xFC000. Nie używano SAVE.

Po żądaniu v2 z aneksu zarejestrowano [6337 bajtów SysEx](../shared/src/jvmTest/resources/fomajam-0.1.12.syx) przez ALSA. Dekoder [FOMAJAM bf21d39](https://github.com/konsumer/fomajam/blob/bf21d39510f9d38752560c17f2fba93639ccfcc0/platform/bigscreen.h) i aplikacja odtworzyły identyczne 115200 bajtów RGB565 w kolejności od starszego bajtu. FomajamCaptureTest sprawdził porcje 1, 64 i 1024 bajty. Po dodaniu próbki przeszło 189 testów :shared:jvmTest.

Ponowne przekazanie USB do FM1_USB_API36, zgoda systemowa i Auto dały [podgląd LCD](big-screen/fm1-fomajam-v2.png) oraz [widok powiększony](big-screen/fm1-fomajam-enlarged.png). Na ekranie SCOPE, 1 909 BD, P1, 120. Sprawdzono statyczny obraz. Nie mierzono reakcji na zmiany, sterowania ani LED.
Pierwszy emulator USB po pokazaniu obrazu zakończył proces z kodem 139. Po ponownym uruchomieniu z renderowaniem programowym aplikacja odzyskała podgląd i zapisano powiększony widok. Przy renderowaniu programowym ponownie wystąpił kod 139. O 13:29:17 po rozpoczęciu zamykania emulatora zrzut awarii wskazał SIGSEGV w qemu-system-x86_64-headless. Nie ustalono przyczyny zamknięcia. Linux nadal widział USB FOMAJAM, lecz interfejsy nie miały przypisanego sterownika. Próba stabilności 30 minut pozostaje otwarta.

## Macierz zgodności

Każdy wiersz dotyczy 13.12.2026. **Test syntetyczny** oznacza sprawdzenie implementacji na wektorach lub atrapach. **Nie sprawdzono** dotyczy reakcji firmware’u i portów fizycznych. **Brak obsługi** oznacza brak danej drogi w aplikacji. Numery portów zależą od bieżącego podłączenia. Nie zastępuj ich numerami z makiety. Rewizje i ścieżki źródłowe podaje [aneks](big-screen/protocol.md).

| Instrument | Firmware / wersja | Para portów | Obraz i LED | Sterowanie | Podstawa |
| --- | --- | --- | --- | --- | --- |
| FM‑1 | FOMAJAM 0.1.12 | USB #0 ↔ #0, ID 1 | BS v2, LCD 240 × 240 | Tylko obraz | Fizyczny FM‑1 i Android 16 w emulatorze |
| FM‑1 | AURA‑1 0.0.3 | USB #0 ↔ #0, ID 1 | Auto bez odpowiedzi | Nie testowano | Fizyczny FM‑1 i Android 16 w emulatorze |
| FM‑1 | fm1_open screen-out ba7f7c5 z Remote Panel | USB MIDI, wybór ręczny | FS v1 i LED | 14 przycisków, 7 enkoderów, 27 klawiszy, MASTER | Test syntetyczny v1, jawny profil |
| FM‑1 | Big Screen v1 bez Remote | USB MIDI, wybór ręczny | FS v1, LED tylko po odebraniu maski | Brak obsługi zdalnych wejść w tym trybie | Test syntetyczny v1 |
| FM‑1 | FOMA 885100f | USB MIDI, wybór ręczny | BS v2, RGB565 240 × 240, bez LED | Brak obsługi w v2 | Test syntetyczny, nadajnik C |
| FM‑1 | fm1-base f5e3afd | USB MIDI mirror | Prostokąty i LED | FM‑1 po deklaracji protokołu 2–5 i wyborze profilu | Test syntetyczny mirror |
| FM‑1 | fabryczny V016 | Nie sprawdzono | Nie sprawdzono | Ręczny MIDI, brak wbudowanej mapy Remote | Test kodowania MIDI |
| SMK‑37 Pro | FRASIL 3.4.1 / 3.5 | Para FRASIL, numery nieznane | mirror i LED | 16 przycisków, K1–K7, F3–G5 | Test syntetyczny Pro, źródła obu wersji |
| SMK‑37 Elite | FRASIL 3.4.1 / 3.5 | Para FRASIL, numery nieznane | mirror i LED | 16 przycisków, K1–K7, F3–G5 | Test syntetyczny Elite, źródła obu wersji |
| SMK‑37 Pro | V016 | Nie sprawdzono | Nie sprawdzono | Ręczny MIDI | Brak potwierdzonego Remote |
| SMK‑37 Elite | V016 | Nie sprawdzono | Nie sprawdzono | Ręczny MIDI | Brak potwierdzonego Remote |
| SMK‑37 Pro | OPEN V01 | Nie sprawdzono | Nie sprawdzono | Ręczny MIDI | Brak potwierdzonego Remote |
| SMK‑37 Elite | OPEN V01 | Nie sprawdzono | Nie sprawdzono | Ręczny MIDI | Brak potwierdzonego Remote |

Na SMK strzałki wykraczają poza 16-bitową maskę. Nie ma potwierdzonego polecenia mirror dla K8, skrajnych dziesięciu klawiszy, padów, suwaków i kół. Udostępnia je jawne przypisanie MIDI. Faktyczne odbieranie komunikatów przez dany firmware wymaga próby. Modele mają rozdzielone profile i klucze zapisu. Powtarzające się role wynikają ze wspólnych definicji obu wydań, a ich kodowanie jest testowane dla każdego modelu oddzielnie. [Opis wydania FRASIL](https://thefirmwarehub.com/firmware/frasil/) był punktem wyjścia do sprawdzenia źródeł. Implementację Kotlin napisano w repozytorium na podstawie formatów wiadomości. W APK nie ma zewnętrznego firmware’u, kodu klienta WWW ani nadajnika C. Wektory zapisują dane protokołu i oczekiwane wyniki.

## Granice działania i decyzje

- Przed identyfikacją użytkownik może wybrać model. Wykluczone są rozpoznane bootloadery. Auto próbuje wyłącznie obrazu BS v2 i FS v1, po trzy sekundy na próbę. Jawny wybór fm1-base / FRASIL uruchamia odrębne zapytanie. FRASIL używa wariantu fm1-base, więc nie powstał drugi dekoder tego samego formatu. Obraz w v1 staje się dostępny od pierwszego prawidłowego fragmentu. Brak SYNC w v1 nie pozwala potwierdzić kompletności całego LCD. Po luce flaga nieaktualności znika po odebraniu poprawnej aktualizacji po żądaniu odświeżenia.
- W Compose użyto metod PanelBackend zamiast jednej funkcji dispatch. Klatki i stan mają oddzielne strumienie. Migawki ARGB mają własną tablicę. Dane dekodera pozostają RGB565. Android ma adapter bitmapy, iOS nie wystawia panelu. Obraz publikowany najwyżej raz na 34 ms. Wejście do sesji zablokowane podczas zajętości flashera. Obrót kończy gesty, otwarta sesja jest utrzymywana przez usługę. Oczekującą zgodę przy obrocie trzeba ponowić.
- Wejście MIDI ma limit 256 porcji i 256 KiB. Kolejka poleceń mieści 256 pozycji. Po przeciążeniu pomija niewykonane gesty i zwalnia rozpoczęte. Zakończenie mirror używa komendy wyłączenia, która zwalnia wejścia w firmware. Po fizycznym wypięciu nie można wysłać zwolnień. Utrata osobnego wejścia odbiorczego przy sprawnym wyjściu pozwala jeszcze wysłać Note Off.
- Tryb MIDI pracuje oddzielnie od Remote, z edytorem i jawnym wyborem profilu. Brak automatycznej aktywacji po ponownym podłączeniu. Wersja pochodzi z identyfikacji, a przed odczytem jest pusta. Wariant jest nazwą podaną przez użytkownika. Przy braku odczytu wersji sprawdź wariant ręcznie. MIDI Learn uruchamia przycisk w edytorze. Filtr echa porównuje najwyżej 128 ostatnich komunikatów z 200 ms. Późniejsze echo lub identyczna szybka wiadomość z instrumentu są niejednoznaczne. Odebranie wiadomości nie uruchamia wysyłania. Zakres CC jest liniowy, względny CC używa dopełnienia do dwóch, nuta ma stałe velocity z profilu. Odczyt MIDI jest opcjonalny.
- Testy pisano przed zmianami. Wczesne próby kompilacji wykrywały też brakujące typy w równolegle powstających modułach. Nie każdy krok miał niezależną porażkę asercji. Równoległe przebiegi Gradle kolidowały w katalogu wyników JVM. Weryfikację powtórzono sekwencyjnie. Zgłoszone rozbieżności obejmowały m.in. porzucony fragment v2, zaległe polecenia mirror, utratę osobnego interfejsu odbiorczego i kliknięcia podczas zmiany widoku testowego.

## Do wykonania na instrumentach

1. Dla każdego wiersza zapisać dokładny build, telefon, Android, nazwy i numery obu portów, wariant sprzętowy i próbki USB w obu kierunkach. Porównać tekst, kolory oraz narożniki LCD, maski LED, nawigację, ±1 i 100 kolejnych kroków, kombinację dwóch palców, długie przytrzymanie, grę i przejęcie MASTER przez gałkę. Osobno sprawdzić reakcję na MIDI bez obrazu.
2. Przeprowadzić 20 cykli na fizycznym hubie z dwoma instrumentami, zmieniać cel, odłączyć podczas gestu. Policzyć wiadomości do niewybranego urządzenia, utrzymane porty i zaległe wejścia. Sprawdzić zachowanie firmware’u po wyrwaniu kabla, zmianę orientacji, odmowę zgody USB, powrót z tła i przejęcie przez atrapy operacji. Bez zapisu na sprzęt.
3. Dla co najmniej 100 gestów na każdej kombinacji zmierzyć medianę i p95 od kontaktu do wysłania oraz do widocznej reakcji z nagrania obu ekranów. Cele p95 wynoszą odpowiednio 30 i 150 ms. Zmierzyć utracone kroki, opóźnienie zwolnień i liczbę ponowień. Przez 30 minut monitorować kolejki, straty, odświeżenia, pamięć i stabilność. Brak pomiarów sprzętowych dla wszystkich tych metryk.

## Kontrole i artefakty

OpenJDK 17.0.21, Gradle 8.13, compileSdk 36, aplikacja Android 0.14.3 debug. Sprawdzono listę zadań przez `./gradlew :app:tasks :shared:tasks`. Przebiegi z 13.12.2026, polecenia wykonywane w katalogu głównym.

| Polecenie lub zestaw | Wynik |
| --- | --- |
| `./gradlew :shared:jvmTest :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest` | Początkowo sukces, 181 zadań. Po zmianach sukces, 188 testów shared i 280 Android JVM, bez pominięć. Lint 0 błędów i 35 ostrzeżeń. |
| `./gradlew -Pfm1Analytics=true -Pfm1AnalyticsEnvironment=test :app:compileDebugKotlin :app:lintDebug` | Sukces. Brakujący ignorowany plik konfiguracji testowej udostępniono na czas próby z głównego checkoutu. Konfiguracji nie dołączono do zmian. Potem ponownie zbudowano standardowy APK bez analityki. |
| `./gradlew :app:connectedDebugAndroidTest` z argumentem klasy dla FleetUiTest, UsbPermissionIntentTest i DeviceToolsUiTest | 11/11 na każdym z Ekim_UI_API34 (Android 14) i FM1_DX7_Test_API36 (Android 16). |
| `./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=pl.ekim.fm1_flasher.TouchPanelUiTest` | 4/4 na każdym emulatorze. Testowano dostępność z karty, odłączenie, LCD, sterowanie, edycję i usunięcie profilu, oba SMK oraz ręcznie przypisane pady. |

Testy JVM obejmują m.in. MidiSessionGuardTest, MidiLoggerTest, BankMidiFlowTest i PortableAppBackendTest. PanelHandoffTest zasymulował 20 połączeń z naprzemiennym wyborem dwóch ścieżek. W dziesięciu próbach przerwano łącze podczas nuty, w dziesięciu przejęto blokadę po zamknięciu i Note Off. Zamknięto 20 łączy. Zero dodatkowych wiadomości i zero wysyłek na niewybranej ścieżce atrapy. Pięć rodzajów operacji korzystało z jednej atrapy pierwszego przejęcia blokady. Nie był to przebieg rzeczywistych procedur loggera, diagnostyki, DX7, ROM lub OTA na USB. Osobna próba utraty wyłącznie interfejsu odbiorczego potwierdziła Note Off na działającym wyjściu.

PanelStepReplayTest podał po 100 dodatnich i 100 ujemnych kroków dla FM‑1 v1, Pro i Elite mirror z syntetycznym ACK. W każdej serii suma kroków wyniosła ±100, utrata 0/600 po połączeniu w porcje 63 i 37. Test nie mierzy czasu ani zachowania fizycznego enkodera. PanelProtocolReplayTest porównuje hash klatki z wzorcem w aneksie.

- [Debug APK](../app/build/outputs/apk/debug/app-debug.apk) · [SHA‑256](big-screen/app-debug.sha256) · [APK testowy](../app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk)
- SHA‑256 standardowego debug APK `d9241f94d4b68b89c72a533898bf6d415e94ce7b455584066c03ca1c3c5ed3de`

## Porównanie z projektem

W [makiecie](../design/ui-concepts/big-screen-touch.html) sprawdzono widok podwójny i oba pojedyncze, przełączenie motywu, USB → Tylko MIDI → Połącz, MIDI Learn, Nawigację, pad 4, pionowy ruch K1 i powiększenie. Podgląd HTML nie zwrócił klatki okna, dlatego porównanie oparto na stanie strony, stylach i układzie kontrolek. Przeciągnięcie było symulowane w obsłudze zdarzeń strony. W Compose pozostały kolory ekiM, zakładki, pierścienie i kontrastowy LCD. GLO jest przy zakładkach, a enkodery pokazują kroki zamiast fikcyjnych wartości. Nie ma widoku porównawczego ani przełączników symulacji.

Zrzuty PNG z testów interfejsu powstały przez PixelCopy podczas testu na emulatorze API 36. To rzeczywisty widok Compose ze sztucznym backendem oraz testową bitmapą. Wymiary obszaru aplikacji zmieniono w teście z 390 × 820 na 820 × 390 dp. Poziomy obszar mieści się między paskami systemowymi pionowego emulatora. Nie wykonywano sprzętowego obrotu urządzenia. Pierwszy zrzut poziomy wykazał zajęcie przestrzeni przez wcięcia okna zewnętrznego. Po korekcie symulacji widać LCD i pięć enkoderów obok siebie. Test sprawdził też PL, EN, zh-CN, powrót systemowy i etykiety przy skali tekstu 1,5. Ręczna weryfikacja TalkBack, rzeczywistych gestów wielopunktowych i obrotu pozostaje otwarta. Panel Device dwukrotnie zwrócił „Agent tools failed to start (exit code 1)”. Zadziałały testy projektowe. Test zrzutów powtórzono osobno, aby pobrać pliki przed odinstalowaniem aplikacji przez Gradle.

| Ekran | Jasny | Ciemny |
| --- | --- | --- |
| FM‑1 w pionie | [PNG](big-screen/panel-light-portrait.png) | [PNG](big-screen/panel-dark-portrait.png) |
| FM‑1 w poziomie | [PNG](big-screen/panel-light-landscape.png) | [PNG](big-screen/panel-dark-landscape.png) |
| SMK‑37 Elite, testowa mapa MIDI | [Pady 4 × 4](big-screen/panel-smk-pads.png) | — |
