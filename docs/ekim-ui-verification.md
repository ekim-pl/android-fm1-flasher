# Weryfikacja wspólnego interfejsu ekiM

13 grudnia 2026 · baza `d47b19c` · gałąź `t3/cross-platform-ui-refresh` · lokalny wariant debug

Interfejs działa w testach Androida 14 i 16. Pełny odbiór obu platform pozostaje otwarty. [Plan z wynikami poszczególnych kroków](superpowers/plans/2026-12-13-ekim-ui.md) opisuje również późniejsze zmiany zamówione po akceptacji makiet.

## Artefakty

- [Porównanie z czterema wzorcami, pomiary i różnice](ekim-ui/README.md)
- Biblioteka [jasna](ekim-ui/biblioteka-jasny.png) i [ciemna](ekim-ui/biblioteka-ciemny.png)
- Przed instalacją [jasny](ekim-ui/instalacja-jasny.png) i [ciemny](ekim-ui/instalacja-ciemny.png)
- [APK debug](../app/build/outputs/apk/debug/app-debug.apk) jest wynikiem lokalnej kompilacji, pomijanym przez Git. SHA-256 `17ff6006c6ec723b2ca5075ba833ca78afaf59e724cf8deb78eeb759869f2a18`.

## Dostępna aktualizacja

[Motyw jasny](ekim-ui/aktualizacja-jasny.png) i [motyw ciemny](ekim-ui/aktualizacja-ciemny.png) pokazują powiadomienie z testową wersją 0.14.0. Nie jest to informacja o wydaniu. Ten sam komponent pojawia się na ekranie głównym i w ustawieniach. Okrągła ikona ↗ otwiera miejsce dystrybucji. Czytnik otrzymuje nazwę akcji z właściwym kanałem. Przy dużym tekście znika dekoracyjna ikona po lewej. Test sprawdza cel dotyku 48 × 48 dp, oba kanały i ukrycie powiadomienia po przejściu offline.

## Wynik etapów

| Etap i stan | Co potwierdzono | Odstępstwa i próby otwarte |
|---|---|---|
| 1. Marka i typografia · częściowo | APK zawiera Inter, znak ekiM i licencję OFL. `fc-query` potwierdza „Zażółć gęślą jaźń” i „FM‑1”. Fala i instrument są rysowane w Compose. | Własna ilustracja zastępuje zdjęcie producenta z uwagi na brak udokumentowanego prawa do dystrybucji. „固件库” wymaga systemowych glifów. Do sprawdzenia archiwum, wagi i glify iOS. |
| 2. Motywy · częściowo | `SettingsUiTest` przełącza ciemny, jasny i systemowy, odtwarza aktywność oraz sprawdza flagi pasków. Motyw obejmuje ładowanie i dialogi. | Brakuje wymuszonej zmiany wyglądu systemu podczas pracy, pełnego audytu kontrastu i kontroli natywnego iOS. |
| 3. Nawigacja · częściowo | Dolna nawigacja poniżej 600 dp, boczna od 600 dp, menu Więcej w trybie pojedynczym. Testy tras, raportowania i wąskiego układu z aktualizacją, statusem i cofnięciem. | Powrót z powiadomienia i wszystkie odnośniki aplikacji wymagają prób systemowych. |
| 4. Biblioteka · częściowo | Cztery oferty, brak grafiki, 0/1/2 urządzenia, filtrowanie, odświeżanie i dostępność po zmianie katalogu. Licznik przy tytule pokazuje liczbę albo wynik / całość. Jedno wywołanie okładki pierwszej oferty przy zmianie motywu. | Do sprawdzenia łączna sekwencja powrotu, odświeżenia i odzyskania pozycji listy oraz ponowne pobrania po przewinięciu. |
| 5. Szczegóły · częściowo | Dwa źródła z tym samym ID, zmiana wersji V15 → V16, wycofanie w otwartym dialogu, ulubiona z nieaktywnego źródła, asynchroniczne USE i import offline. | Anulowanie i błąd odczytu sprawdzone przez wynik dokumentu. Pełne przejście przez selektor systemowy z usunięciem i cofnięciem pozostaje otwarte. |
| 6. Urządzenia · częściowo | Odczyt, loader, niezgodność, rozróżnienie egzemplarzy, kolory, zmiana sesji i zerwanie połączenia. Wybór sygnalizuje źródło przy kolizji etykiet. | Brakuje fizycznych prób USB, parowania i odmowy uprawnień przy wielu portach. |
| 7. Przed instalacją · sprawdzone w symulacji | Dwa motywy, zmiana sesji, utrata kopii, rozłączenie, wymuszenie nieznanej zgodności za zgodą oraz podwójne wywołanie. Android wysyła pojedyncze QUEUE_ADD. W trybie pojedynczym FLASH wymaga drugiego dialogu. | `ReviewTarget` wiąże aktualne dane z akcją. Kontrole powstają z bieżącego stanu. Etykieta o lokalnej paczce nie poświadcza odczytu bajtów. Natywny host Apple i sprzęt poza próbą. |
| 8. Zadania · częściowo | Dwa instrumenty, osobna zgoda SMK, unieważnienie po zmianie planu i blokada po odłączeniu. Osobno oznaczone postęp, potwierdzenie i brak potwierdzenia. | Pozostaje obrót i powrót z tła w trakcie transmisji oraz odtworzenie całej historii. |
| 9. Banki DX7 · częściowo | Własna zakładka z klawiaturą pomiędzy Biblioteką a Urządzeniami lub Flasherem, gdy backend udostępnia banki. Sprawdzono edycję, powrót z ustawień, otwarcie dokumentu, transfer na symulowanym porcie oraz restart podglądu. | Pozostają kombinacje wszystkich faz ze zmianą motywu, anulowaniem i wygasłą zgodą oraz rzeczywisty port MIDI. |
| 10. Ustawienia i dokumenty · częściowo | Rozwijane listy języka i motywu, trzy języki, szkic źródła, błąd walidacji, odtworzenie aktywności, powrót, logi, autoryzacja testowa i warianty kompilacji. | Brak prób wszystkich klawiatur, odnośników, zewnętrznych usług OAuth i niedostępnych dokumentów na obu hostach. |
| 11. Narzędzia · częściowo | Test potwierdzenia bieżącego tokenu, odrzucenia poprzedniej migawki, bramek eksperymentalnych i wyjścia z loggera. Zachowano mapę pamięci, ostrzeżenia, kopie, ROM i SMK OPEN. | Brak pomiaru płynności rzeczywistego strumienia MIDI. Nie wykonywano zapisu na instrumencie. |
| 12. Odbiór · częściowo | CI wymaga dodatniej liczby testów w każdej klasie. Zaktualizowano trasy w instrukcjach PL, EN i zh-Hans, lokalnie zbudowano witrynę w trzech językach. Cztery zrzuty i pomiary zawiera zestawienie. | Do zamknięcia pozostają próby platformowe, dostępność i porównanie wydajności opisane poniżej. |

## Kontrola po integracji z główną gałęzią

Po połączeniu z `285bb2c` zaktualizowano licznik i szczegóły tak, aby uwzględniały grupowanie identycznych paczek z kilku źródeł. Zmiana kolejności źródeł zachowuje wybór użytkownika. Podmiana zawartości oferty w katalogu wymaga ponownego wyboru. Do żądania pobrania przekazywane są klucz oraz SHA-256 wskazanej oferty.

Przeszły synchronizacja zasobów, kompilacja obu APK debug i metadanych iOS, 133 testy JVM modułu shared i 230 aplikacji oraz lint debug (30 ostrzeżeń, 0 błędów). Suma SHA-256 w sekcji artefaktów dotyczy lokalnej kompilacji po integracji.

- **Android 16, API 36.** Na emulatorze uruchomiono oddzielnie wszystkie 17 klas z CI. Powodzeniem zakończyło się **91 testów** oraz cztery dodatkowe fazy z restartem procesu (DX7 i OAuth). Względem tabeli sprzed integracji katalog ma 4 testy, baza danych 29, a pozostałe klasy tyle samo. [Zrzuty z Androida 16](ekim-ui/README.md#android-16-po-integracji-katalogu) obejmują oba ekrany w dwóch motywach.
- **Android 14, API 34.** Po integracji ponownie przeszło 39 testów w pięciu klasach. Katalog (4), instalacja (18), ustawienia (3), urządzenia (7) oraz OAuth (7). Katalog obejmuje wybór alternatywnej oferty, zmianę priorytetu źródeł i ponowne przeliczenie wyników.
- **Odtworzenie aktywności podczas OAuth.** Na API 36 test przekroczył 180 sekund podczas celowego zablokowania operacji katalogu i oczekiwania na bezczynność interfejsu. Po zmianie synchronizacji test czeka na ponowne podłączenie tej samej usługi i stan zajętości odtworzonego ekranu. Zachowano asercje pojedynczej obsługi powrotu. Powtórzono całą klasę na obu platformach Androida i obie fazy zimnego startu OAuth na API 36. Do sumy wliczono wyłącznie udane powtórzenie.

## Kontrole techniczne przed integracją

Przed zmianami przeszły kompilacja, metadane Kotlin, lint i testy JVM. Na API 36 przeszły klasy bazowe `ComposeCatalogUpdatesTest` (3), `FleetUiTest` (7) oraz `SettingsUiTest` (2). Już podczas próby bazowej okno braku odpowiedzi systemowego interfejsu zasłaniało aplikację.

| Kontrola końcowa | Wynik |
|---|---|
| Synchronizacja zasobów EN, PL i zh-Hans | `--check` przeszedł. Sprawdzono także klucze komunikatów loadera i nierozpoznanego modelu. |
| JVM | 131 testów shared i 223 aplikacji, łącznie 354. Zero błędów, porażek i pominięć. |
| Lint debug | 0 błędów, 30 ostrzeżeń |
| Kompilacja Kotlin i lint z testową analityką | 0 błędów, 33 ostrzeżenia, w tym 3 o nieużywanych zasobach |
| APK aplikacji i testów | Oba pliki debug zbudowane bez włączonej analityki. Aplikacja 0.13.2 (50), minSdk 34, targetSdk 36. Przeszły weryfikacja podpisu v2 przez `apksigner` i kontrola archiwum. |
| Metadane Kotlin iOS | Zadanie Gradle przeszło. Ostrzeżenia o powtórzonych nazwach bibliotek KLIB występowały też w kompilacji odniesienia. |

Na API 34 w oddzielnych uruchomieniach **85 testów w 17 klasach** zakończyło się powodzeniem. Dodatkowo przeszły cztery fazy z restartem procesu, po jednym teście w każdej. Testy fazowe obejmują `prepare` i `check` dla DX7 oraz `seed` i `recover` dla OAuth. Liczba dla klasy nie obejmuje tych dodatkowych uruchomień. Po poprawkach ponownie uruchomiono pełne klasy `InstallReviewUiTest` i `FleetUiTest`. Wyniki zbierano w kolejnych kompilacjach debug w trakcie odbioru.

| Klasa na API 34 | Testy zakończone powodzeniem |
|---|---:|
| `BackgroundCatalogTest` | 1 |
| `BankLibraryUiTest` | 1 |
| `BankTransferUiTest` | 3 |
| `CatalogDatabaseTest` | 24 |
| `ComposeCatalogUpdatesTest` | 3 |
| `DeviceToolsUiTest` | 1 |
| `ExperimentalFeaturesTest` | 1 |
| `FirmwareSelectionTest` | 2 |
| `FleetUiTest` | 7 |
| `HistoryServiceTest` | 1 |
| `InstallReviewUiTest` | 18 |
| `MainActivityLaunchTest` | 2 |
| `OperationLogServiceTest` | 2 |
| `SettingsUiTest` | 3 |
| `SourceAuthenticationTest` | 7 |
| `PendingOAuthCallbackTest` | 7 |
| `UsbPermissionIntentTest` | 2 |

## Zakres weryfikacji

- **Android 14, API 34.** Testy uruchamiają aktywność Compose. Część scenariuszy wstrzykuje kontrolowany stan i rejestruje akcje, pozostałe korzystają z lokalnych usług, bazy i normalnej ścieżki startu. Dane są syntetyczne. Pierwszą serię przerwała utrata pakietu testowego na emulatorze. Po ponownej instalacji powtórzono klasy. W scenariuszach kolejki skorygowano oczekiwanie na aktywny przycisk po rekompozycji. W testach potwierdzeń oddzielono przyciski dialogu od identycznie opisanych akcji pod spodem. W teście urządzeń rozszerzono czas oczekiwania na etykietę modelu po przebudowie ekranu. Próby, podczas których równoległa aplikacja testowa przejęła ekran, powtórzono.
- **Android 16, API 36.** Pierwszą serię ograniczył błąd `Application Not Responding: com.android.systemui`. Emulator odzyskał sprawność. Wyniki pełnej serii po integracji są powyżej.
- **Apple.** Wspólny interfejs działa w testach trybu pojedynczego na Androidzie. Kompilację metadanych wykonano na Linuksie. Brak macOS i Xcode uniemożliwił `:shared:iosSimulatorArm64Test`, wygenerowanie i uruchomienie natywnego schematu FM1Flasher. Otwarty pozostaje odbiór iPhone’a i iPada, zasobów, bezpiecznych obszarów, klawiatury, VoiceOver i CoreMIDI.
- **Rozmiary i dostępność.** Test Compose wymusza 320 dp PL 200%, 390 dp EN 150%, 440 dp zh-Hans 100%, 599 dp PL 200%, 600 dp EN 150% oraz 840 × 390 dp zh-Hans 100%. Przełącza jasny i ciemny wygląd naprzemiennie. Sprawdza nagłówek, osiągalność nawigacji i rozmiar celu karty urządzeń co najmniej 48 × 48 dp. Zrzuty są po polsku przy 440 dp i 100%. To próbki układów, bez pełnego iloczynu konfiguracji ani fizycznego obrotu urządzenia. Pozostaje audyt wszystkich celów dotykowych i kolejności odczytu przez TalkBack i VoiceOver.
- **Kontrast.** Obliczenia z luminancji sRGB dla jasnego i ciemnego tła dały 16,58 i 17,52 dla tekstu głównego, 5,82 i 9,01 dla drugorzędnego. Na panelu magenta osiąga 5,12 i 5,90, cyjan 6,08 i 11,57. Ostrzeżenia osiągają 7,05 i 10,78 na własnym tle. Pomiar dotyczy kolorów bazowych. Gradient, przezroczystości, cienie i stany nieaktywne wymagają osobnego audytu.
- **Trwałość i wydajność.** Sprawdzono ponowne otwarcie danych, start offline w scenariuszach importu, odbudowę aktywności i wybrane przypadki restartu procesu. Brak pełnego testu aktualizacji instalacji z historycznym profilem użytkownika. Nie zebrano porównywalnych pomiarów czasu klatek biblioteki i loggera, rekompozycji postępu ani zimnego startu offline przed zmianami i po nich.
- **Sprzęt.** Żadna próba nie zapisywała firmware, ROM, banków ani kopii na fizycznym instrumencie. Wymaga to osobnej zgody na konkretną procedurę.

## Odtworzenie

```bash
python3 tools/sync-resources.py --check
./gradlew :shared:jvmTest :app:testDebugUnitTest :app:lintDebug
mkdir -p app/firebase/test
cp -n tools/fixtures/google-services.test.json app/firebase/test/google-services.json
./gradlew -Pfm1Analytics=true -Pfm1AnalyticsEnvironment=test :app:compileDebugKotlin :app:lintDebug
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest :composeApp:compileIosMainKotlinMetadata
git diff --check
git diff --cached --check
```

Na osobnym emulatorze testowym zainstaluj oba APK debug i uruchom pętle z [android-ci.yml](../.github/workflows/android-ci.yml) osobno na API 34 i 36. Pomiędzy fazami restartu zachowaj dane aplikacji. Procedura dla banków jest w [weryfikacji DX7](dx7-verification.md).

Do porównania widoków uruchom poniższe polecenie na emulatorze o proporcjach 1080 × 2400. Po komunikatach `EkimPreview` w logu systemowym wykonaj zrzut dla LIGHT i DARK w ciągu dziewięciu sekund. Powtórz z metodą `testReviewDoesNotWrite` dla podsumowania oraz `testUpdateNoticeOpensOnlyAvailableChannel` dla aktualizacji.

```bash
adb shell am instrument -w \
  -e class pl.ekim.fm1_flasher.InstallReviewUiTest#testLibraryThemes \
  -e ekimPreview demo \
  pl.ekim.fm1_flasher.test/android.test.InstrumentationTestRunner
```
