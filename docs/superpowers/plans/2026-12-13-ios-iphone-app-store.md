# FM-1 Flasher — iPhone i App Store — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Uruchomić FM-1 Flasher na prywatnym iPhonie bez własnego Maca, sprawdzić aktualizację instrumentu i przekazać przetestowaną wersję do App Store.

**Architecture:** Linux obsługuje rozwój i lokalną instalację. GitHub Actions na macOS ARM64 generuje projekt z XcodeGen i kompiluje Swift oraz statyczny framework FM1Compose. Osobny proces wydawniczy podpisuje archiwum, a właściciel wybiera przetestowaną kompilację w App Store Connect.

**Tech Stack:** Kotlin 2.2.21, Compose 1.9.3, Gradle Wrapper, JDK 17, Android SDK 36, Swift 5, CoreMIDI, XcodeGen, Xcode, iloader, TestFlight.

**Spec:** [Wymagania i kryteria odbioru](../specs/2026-12-13-ios-iphone-app-store.md). Punkt odniesienia — `d47b19c`, wersja 0.13.2, build 50. Zaznaczone kroki mają [lokalne dowody](../../ios/acceptance.md). Kroki wymagające macOS, konta lub sprzętu pozostają otwarte.

## Global Constraints

- Minimum projektu iOS 15.0. Urządzenie `iosArm64`, symulator `iosSimulatorArm64`. Sprawdzić rzeczywiste minimum zależności przed deklaracją wsparcia.
- Pierwsza wersja obejmuje jeden FM-1, Hub, lokalną bibliotekę i MIDI. Zachować PL, EN, ZH. Używać bazowego projektu bez Firebase. Nie zmieniać dystrybucji Androida.
- Pierwszy cel kończy się na zadaniu 4. Zadania 5–6 potwierdzają działanie z instrumentem. Płatne konto jest potrzebne w zadaniu 7. Gdy zawiedzie instalacja lokalna, można wcześniej uruchomić wewnętrzny TestFlight i wrócić do testów telefonu oraz instrumentu.
- Żadnych sekretów w artefaktach ani w kompilacji prywatnej. Rozdzielić budowanie, podpisywanie, wysyłanie i decyzję o publikacji. Nie uruchamiać wydania z kodu PR.
- Nie wykonywać automatycznych zapisów na sprzęcie. Przenosić wyniki tylko między identycznymi kompilacjami. Zmiana źródeł wymaga nowego kandydata i powtórzenia odpowiednich prób.

## Review Focus

1. Paczka dla symulatora też może mieć architekturę arm64. Sprawdzić platformę Mach-O przed udostępnieniem IPA (zadanie 2).
2. Zmiana konta lub identyfikatora przy ponownym podpisywaniu może oddzielić dane aplikacji. Sprawdzić aktualizację bez odinstalowania i ochronę danych (4).
3. Dwa porty o tej samej nazwie lub ponowne użycie ID po restarcie nie mogą powodować samoczynnego zapisu (5).
4. Przejście w tło lub utrata końcowej odpowiedzi nie może dać fałszywego wyniku 100% (5–6).
5. Powtórzenie wysyłki po błędzie sieci nie może zastąpić kandydata inną binarką ani zdublować numeru (8).

---

## Mapa zmian

| Obszar | Pliki i odpowiedzialność |
|---|---|
| Konfiguracja | `iosApp/project.yml` i `.gitignore` — ustawienia XcodeGen i pliki lokalne. Nie edytować generowanego xcodeproj ani Info.plist |
| Budowanie | Nowe `.github/workflows/ios-build.yml`, `scripts/ios_build.sh`, `scripts/ios_package.py`, `scripts/test_ios_package.py` — kompilacja, kontrola i pakowanie |
| Uruchomienie | Nowe `docs/ios/iphone.md`, `docs/ios/acceptance.md`, aktualizacja `MIGRATION.md` — instalacja i dowody |
| Integracja | Istniejące `iosApp/Sources/{FM1App,CoreMidiBackend,NativeServices}.swift`, `composeApp/src/commonMain/kotlin/pl/ekim/fm1_flasher/{PortableAppBackend,FlasherApp}.kt` — naprawy wynikające z testów |
| Sklep | Nowe `iosApp/Assets.xcassets/AppIcon.appiconset/`, `docs/ios/release.md`, `.github/workflows/ios-release.yml`, `scripts/ios_release.sh`, `scripts/test_ios_release.py`. Przegląd `PRIVACY_POLICY.md` i `README.md` |

### Zadanie 1. Ustalenie działającego środowiska

**Wejście** — czysty checkout wybranego SHA. **Wynik** — udokumentowany zestaw wersji i osobne wyniki testów Linux/macOS.

- [x] Zapisać w `docs/ios/acceptance.md` stan początkowy, SHA z `git rev-parse HEAD`, model telefonu, wersję iOS, typ przewodu lub adaptera i zasilanie. Brak danych oznaczyć jako „nie sprawdzono”. Sprawdzić `git ls-files gradlew gradle/wrapper iosApp` i brak zależności od lokalnych, nieśledzonych plików.
- [x] Na Linuksie wykonać `./gradlew :shared:jvmTest :composeApp:compileIosMainKotlinMetadata --stacktrace`. Oczekiwane `BUILD SUCCESSFUL`. Sprawdzić, czy zadanie metadata nie zostało pominięte. Oddzielić błędy bazowe od zmian portu.
- [x] W `scripts/ios_build.sh` wprowadzić `set -euo pipefail` oraz tryby `check`, `simulator`, `device`. W trybie check sprawdzić `uname -m` = arm64, `java -version`, `./gradlew --version`, `xcodebuild -version`, `xcrun --sdk iphoneos --show-sdk-version`, `xcodegen --version` i obecność platformy android-36. Błąd ma wskazać brakujące narzędzie.
- [x] W nowym workflow o nazwie FM-1 iOS zacząć od ręcznego `workflow_dispatch`, `contents: read`, `persist-credentials: false`, limitu 60 min i runnera `macos-15` ARM64, o ile nadal dostępny. Dobrać z obrazu Xcode spełniający bieżące wymagania Apple. Ustawić DEVELOPER_DIR i zapisać dokładne wersje w raporcie. Akcje przypiąć do zweryfikowanych SHA, zapewnić Temurin 17, SDK 36 i XcodeGen. Sprawdzić `bash -n scripts/ios_build.sh` i `actionlint .github/workflows/ios-build.yml`.
- [ ] Uruchomić `(cd iosApp && xcodegen generate --spec project.yml && xcodebuild -list -project FM1Flasher.xcodeproj)`. Wymagać schematu FM1Flasher. W trybie simulator wykonać `./gradlew :shared:iosSimulatorArm64Test` i build schematu na `generic/platform=iOS Simulator`, SDK iphonesimulator, ARCHS=arm64. Zachować raport testów. Pierwszy ręczny start z interfejsu Actions wymaga obecności workflow na domyślnej gałęzi.
- [ ] Przy błędzie sprawdzić pierwszy komunikat Gradle, Kotlin/Native, Swift lub linkera. Porównać nagłówek wygenerowanego FM1Compose z wywołaniami w Swift, w tym inicjalizatorem PortableAppBackend. Sprawdzić ścieżkę FRAMEWORK_SEARCH_PATHS. Zachować istniejące `:composeApp:embedAndSignAppleFrameworkForXcode` w fazie Xcode. Nie uruchamiać go poza środowiskiem Xcode. Przy koniecznej zmianie Kotlin/Compose powtórzyć Android CI.
- [ ] Po poprawnym przebiegu zapisać wersje i commit `ci(ios): verify native toolchain and simulator build`.

### Zadanie 2. Pakowanie i kontrola IPA dla telefonu

**Wejście** — Debug-iphoneos/FM1Flasher.app. **Wynik** — FM1Flasher-unsigned.ipa, SHA256SUMS i build.json.

- [x] Najpierw utworzyć `scripts/test_ios_package.py`. W katalogu tymczasowym budować małe fixture z plist i atrapą pliku wykonywalnego. Sprawdzić poniższe kontrakty. Pierwszy przebieg `python3 -m unittest discover -s scripts -p 'test_ios_package.py'` ma wskazać brak modułu.
  - `test_payload_layout` — w ZIP dokładnie jeden katalog aplikacji `Payload/FM1Flasher.app/`, Info.plist i wykonywalny FM1Flasher z bitem wykonania.
  - `test_reject_wrong_platform` — dla platformy IOSSIMULATOR i CPU arm64 oczekiwany ValueError. Testować również brak arm64.
  - `test_reject_incomplete_bundle` — brak programu, błędny bundle ID, zły CFBundleExecutable, brak daty lub obecność GoogleService-Info.plist kończą pakowanie błędem.
  - `test_clean_rebuild` — drugi przebieg nie zachowuje usuniętych plików pierwszego. Suma w SHA256SUMS odpowiada końcowemu IPA.
- [x] Dodać `validate_app(app: Path, platform: str, archs: set[str]) -> None` i `package(app: Path, out: Path) -> Path` w `scripts/ios_package.py`. Użyć plistlib, pustego katalogu tymczasowego i kompresji zachowującej tryby plików. CLI `python3 scripts/ios_package.py APP OUT` pobiera platformę z `xcrun vtool -show-build` i architektury z `xcrun lipo -archs`. Sprawdzić platformę IOS dokładnie, bez dopasowania prefiksu. Odrzucić brak wyniku.
- [ ] W trybie device uruchomić z katalogu repozytorium po generacji XcodeGen poniższe polecenia. Nie zmieniać na stałe podpisu w project.yml.

```bash
xcodebuild -project iosApp/FM1Flasher.xcodeproj -scheme FM1Flasher \
  -configuration Debug -sdk iphoneos -destination 'generic/platform=iOS' \
  -derivedDataPath "$RUNNER_TEMP/DerivedData" CODE_SIGNING_ALLOWED=NO build
app="$RUNNER_TEMP/DerivedData/Build/Products/Debug-iphoneos/FM1Flasher.app"
python3 scripts/ios_package.py "$app" "$RUNNER_TEMP/ios-out"
```

- [ ] Odczytać z produktu `CFBundleIdentifier`, `CFBundleShortVersionString`, `CFBundleVersion`, `MinimumOSVersion`. Zapisać w build.json wraz z SHA źródła, ID przebiegu, Xcode, SDK, platformą, architekturą, SHA-256 IPA i oznaczeniem unsigned. Sprawdzić obecność about, third_party, LICENSE.md i FM1BuildDate.txt. Statyczny FM1Compose nie wymaga osobnego frameworka w Payload.
- [ ] Powtórzyć testy jednostkowe, `unzip -t FM1Flasher-unsigned.ipa` i `shasum -a 256 -c SHA256SUMS` z katalogu wynikowego. Oczekiwane zero błędów. Commit `build(ios): validate and package unsigned device IPA`.

### Zadanie 3. Pobranie powtarzalnego wyniku z GitHub Actions

**Wejście** — tryby z zadań 1–2. **Wynik** — ręcznie pobierany artefakt `fm1-ios-<SHA>-<run_attempt>`.

- [x] Sprawdzić w próbie negatywnej, że brak IPA przerywa zadanie i żaden artefakt instalacyjny się nie pojawia. Ustawić `if-no-files-found: error` i kontrolować wszystkie trzy pliki przed uploadem.
- [ ] Po udanych testach spakować wyłącznie trzy wyniki z zadania 2 przez upload-artifact, retencja 7 dni. Nie dodawać DerivedData, profili ani certyfikatów. W podsumowaniu podać SHA, wersję i informację o konieczności lokalnego podpisania. W publicznym repozytorium artefakt może być dostępny publicznie.
- [ ] Po włączeniu workflow na domyślnej gałęzi uruchomić Actions → FM-1 iOS → Run workflow dla wybranego ref. Porównać SHA checkoutu z oczekiwanym. Na Linuksie rozpakować zewnętrzny ZIP do pustego katalogu. W nim wykonać `sha256sum -c SHA256SUMS` i `unzip -l FM1Flasher-unsigned.ipa`. Oczekiwane OK i Payload/FM1Flasher.app. Wewnętrzny IPA pozostawić w całości.
- [ ] Odnotować URL przebiegu, SHA i wynik. Commit `ci(ios): publish verified unsigned iPhone artifact`.

### Zadanie 4. Pierwsza instalacja na własnym iPhonie

**Wejście** — zweryfikowane IPA i odblokowany iPhone. **Wynik** — aplikacja uruchamia się bez komputera. To pierwszy niezależny punkt odbioru.

- [ ] W `docs/ios/iphone.md` opisać test bez instrumentu. Na Linuksie sprawdzić `uname -m`, dostępność usbmuxd i wersję iOS obsługiwaną przez wybrane wydanie [iloader](https://github.com/nab138/iloader). Na Debianie lub Ubuntu brakujące pakiety można doinstalować poleceniem `sudo apt install usbmuxd libimobiledevice-utils`. Podłączyć telefon przewodem danych, zaakceptować zaufanie i wykonać `idevicepair validate`. Oczekiwane SUCCESS. Nie publikować wyniku z identyfikatorem.
- [ ] Pobrać program wyłącznie z oficjalnego wydania. Właściciel loguje się lokalnie i zatwierdza 2FA. Rozważyć osobne konto testowe. Użyć importu własnego IPA, wybrać telefon i zainstalować. Bez zdalnych usług podpisujących. Nie przesyłać konta ani pliku parowania do CI.
- [ ] Na iPhonie, jeśli wymagane, zatwierdzić dewelopera w Ustawienia → Ogólne → VPN i zarządzanie urządzeniem. Od iOS 16 sprawdzić Tryb deweloperski w Prywatność i ochrona, wykonać wymagany restart i potwierdzenie. Przy problemach oddzielić błąd parowania, uprawnień, limitu aplikacji, podpisu i awarię po starcie. Zmiana podpisu nie naprawi awarii Swift.
- [ ] Odłączyć kabel. Uruchomić aplikację dwukrotnie, sprawdzić wersję, datę, nawigację, orientację, obszary przy krawędziach ekranu, PL/EN/ZH, zmianę motywu oraz ekrany licencji. Włączyć tryb offline, ponownie otworzyć aplikację. Brak internetu i brak MIDI nie mogą blokować interfejsu.
- [ ] Wrócić online, pobrać zgodny pakiet z Hub, zaznaczyć jako ulubiony i potwierdzić odczyt offline po restarcie. Lokalny import FWSC jest w bieżącym PortableAppBackend oznaczony jako niedostępny. Sprawdzić, czy UI nie prowadzi do niedziałających akcji. W razie potrzeby ukryć je w FlasherApp.kt tylko dla tego backendu.
- [ ] Zanotować faktyczny identyfikator po podpisaniu, datę wygaśnięcia i wersję narzędzia. Dla bezpłatnego profilu przyjąć 7 dni i limit 3 aplikacji. Przed wygaśnięciem powtórzyć instalację na tym samym koncie i identyfikatorze bez usuwania aplikacji. Sprawdzić ulubione, motyw i bibliotekę. Jeśli narzędzie wymaga usunięcia aplikacji, zatrzymać próbę i zabezpieczyć dane. NativeStorage wyklucza katalog z kopii systemowej. Nie obiecywać migracji do TestFlight. Opcjonalny [SideStore](https://docs.sidestore.io/docs/installation/prerequisites.html) ocenić osobno.
- [ ] Zapisać wyniki w `docs/ios/acceptance.md`. Commit `docs(ios): document Linux signing and iPhone smoke tests`.

### Zadanie 5. Sprawdzenie odczytu i odporności protokołu

**Wejście** — działająca aplikacja, jeden FM-1 i sprawny przewód danych. **Wynik** — raport z odczytu, testy awarii bez rzeczywistego zapisu.

- [x] W `shared/src/commonTest/kotlin/pl/ekim/fm1_flasher/` przejrzeć ProtocolTest.kt i FlashSessionTest.kt. Dopisać tylko brakujące przypadki. Użyć istniejących atrap MidiConnection. Dla każdego nowego testu uruchomić `./gradlew :shared:jvmTest` przed poprawką i zapisać rzeczywisty wynik.
  - `fragmentedSysExAcrossPackets` — SysExAssembler.accept z podziałem po każdym bajcie daje dokładnie jedną identyczną ramkę. Dwie kolejne ramki dają dwa wyniki.
  - `staleEndpointCannotResume` — ReconnectGate.candidates odrzuca niezmieniony stary port i pozostałe wcześniej obecne urządzenia. Nowa generacja wymaga ponownego potwierdzenia. Identyczna nazwa nie stanowi dowodu tożsamości.
  - `missingFinalIdentityIsUnconfirmed` — atrapa nie zwraca końcowego potwierdzenia. FlashSession.flash nie zwraca potwierdzonej FirmwareIdentity. Sprawdzić również niezgodność pakietu i tożsamości przed zapisem, liczba zapisanych bloków ma wynosić zero.
- [ ] W razie regresji zmienić odpowiednio `shared/src/commonMain/kotlin/pl/ekim/fm1_flasher/{Protocol,FlashSession}.kt` lub adapter CoreMidiBackend.swift. Sprawdzić `devices()`, `open(port:)`, `receive(timeoutMs:)`, obsługę zmiany topologii i zamykanie portu. Powtórzyć JVM i `./gradlew :shared:iosSimulatorArm64Test` na macOS. Testy Kotlin nie obejmują Swift.
- [ ] W symulatorze dodać do projektu XcodeGen target testowy FM1FlasherTests z plikiem `iosApp/Tests/SessionLifecycleTests.swift`. Użyć kontrolowanego źródła odpowiedzi MIDI i zastępczego hosta zamiast fizycznego USB. Dla testów `testBackgroundWithoutFinalReply` i `testExpiredBackgroundTime` zasymulować foreground(false), powrót i utratę odpowiedzi. Oczekiwać braku wpisu confirmed, braku 100%, zwolnionej blokady ekranu po zakończeniu i braku automatycznego wznowienia. W razie potrzeby wydzielić z NativeAppHost obsługę czasu w tle z wstrzykiwanym wywołaniem wygaśnięcia. Wygaśnięcie czasu samo w sobie nie jest potwierdzeniem wyniku.
- [ ] Dodać target do akcji test schematu. Z `xcodebuild -showdestinations -project iosApp/FM1Flasher.xcodeproj -scheme FM1Flasher` wybrać dostępny iPhone Simulator. Uruchomić `xcodebuild test -project iosApp/FM1Flasher.xcodeproj -scheme FM1Flasher -destination "platform=iOS Simulator,id=$SIMULATOR_ID" -only-testing:FM1FlasherTests`. Wymagać obu testów zakończonych sukcesem.
- [ ] Na fizycznym iPhonie użyć złącza USB-C lub odpowiedniego adaptera Lightning z transmisją danych, w razie potrzeby z zasilaniem. Sprawdzić stan bez urządzenia, podłączenie, ręczne odświeżenie, odczyt modelu i wersji. Porównać ze znanym odczytem tego samego FM-1. Przed zapisem odłączyć, ponownie podłączyć i potwierdzić nowy wybór. Powtórzyć trzy razy. Brak portu w CoreMIDI wymaga sprawdzenia przewodu, zasilania oraz zgodności USB MIDI.
- [ ] Poza zapisem sprawdzić przejście w tło przy aktywnym monitorze i powrót. Oczekiwane zatrzymanie monitora, brak zduplikowanych portów i ponowny odczyt. W przypadku niejednoznacznego urządzenia przerwać próby sprzętowe. Commit `test(ios): cover MIDI continuity and unconfirmed sessions`.

### Zadanie 6. Kontrolowana aktualizacja jednego FM-1

**Wejście** — pozytywne wyniki zadań 4–5. **Wynik** — dowód działania albo udokumentowana blokada wydania.

- [ ] W raporcie zanotować wersję przed próbą, zgodny model, typ pamięci, wersję docelową, źródło i SHA-256 pakietu. Zweryfikować kopię ustawień instrumentu oraz dostępną procedurę odzyskania. Przy braku potwierdzenia zgodności zakończyć na odczycie. Nie używać forceUnknown.
- [x] Na atrapie sprawdzić zmianę SHA po wyborze pakietu, nieaktualny port i przekroczenie czasu oczekiwania na reconnect. W PortableAppBackend przygotowany pakiet musi przejść ponowną kontrolę. Po błędzie `flashing=false`, `awaitingPort=false`, brak sukcesu i brak kolejnego automatycznego zapisu. Limit ponownego połączenia wynosi do 180 s, z uwzględnieniem końca sesji.
- [ ] Właściciel potwierdza pojedynczą aktualizację w aplikacji przy stabilnym zasilaniu. Utrzymać aplikację na pierwszym planie. Przy restarcie sprawdzić obecność portu bootloadera w CoreMIDI i ręcznie wskazać właściwe urządzenie, gdy pojawi się prośba. Nie rozłączać kabla. Jeśli bootloader nie wystawia portu MIDI na iOS, odnotować blokadę i nie powtarzać zapisu w ciemno.
- [ ] Porównać wynik weryfikacji, końcową tożsamość i niezależny odczyt po ponownym uruchomieniu. Sprawdzić przywrócenie usypiania ekranu. Wynik nieznany wymaga diagnostyki przed kolejną próbą. Zapisać zanonimizowany raport i commit `docs(ios): record FM-1 hardware acceptance`.

### Zadanie 7. Przygotowanie oficjalnego wydania

**Wejście** — decyzja właściciela o członkostwie w Apple Developer Program. **Wynik** — skonfigurowana aplikacja i możliwa do podpisania wersja Release.

- [ ] Przed rejestracją sprawdzić dostępność dokładnego `pl.ekim.fm1-flasher` w zespole Apple. Nie przenosić identyfikatora Androida z podkreśleniem. Zarejestrować explicit App ID, utworzyć rekord iOS w App Store Connect i zapisać Team ID oraz numeryczny identyfikator aplikacji w konfiguracji wydawniczej. Konflikt identyfikatora rozstrzyga właściciel przed pierwszą wysyłką.
- [ ] Zbudować próbne archiwum i spisać brakujące elementy walidacji. Dodać do project.yml katalog Assets.xcassets i ASSETCATALOG_COMPILER_APPICON_NAME=AppIcon. Przygotować ikonę 1024×1024 bez przezroczystości z zatwierdzonego projektu oraz warianty wymagane przez wybrany Xcode dla iOS 15. Sprawdzić TARGETED_DEVICE_FAMILY. Dla startu wyłącznie na iPhonie proponowane `1`. Przy zachowaniu iPada rozszerzyć testy i materiały sklepu.
- [ ] Sprawdzić użycie API wymagających uzasadnienia w Swift, Kotlin/Native oraz zależnościach. Zależnie od wyniku dodać `iosApp/PrivacyInfo.xcprivacy` do zasobów z faktycznymi powodami. Sprawdzić raport prywatności archiwum. Uzgodnić opis danych z ruchem Hub, pobieraniem grafik, logami i eksportem. Brak Firebase nie rozstrzyga deklaracji prywatności.
- [ ] Na Linuksie wygenerować lokalnie klucz i CSR dla Apple Distribution, przekazać Apple tylko CSR. Po otrzymaniu certyfikatu połączyć go z kluczem w zaszyfrowany P12. W portalu utworzyć profil dystrybucyjny App Store Connect dla tego App ID i certyfikatu. Przygotować klucz API App Store Connect z minimalnymi wymaganymi uprawnieniami. Profil lokalnego iloader nie służy do publikacji.
- [x] Rozszerzyć .gitignore o `*.p8`, `*.mobileprovision`, `*.certSigningRequest`, `*.ipa` i `*.xcarchive/`. Klucze prywatne trzymać poza checkoutem. Sprawdzić `git check-ignore iosApp/test.p8 iosApp/test.mobileprovision`. Test negatywny — zwykły workflow nie ma żadnego odwołania do sekretów podpisujących.
- [ ] W `docs/ios/release.md` zapisać właściciela odnowienia i daty ważności bez materiału kluczowego. Commit `build(ios): prepare App Store resources and signing configuration`.

### Zadanie 8. Podpisanie i wysyłka do TestFlight

**Wejście** — zatwierdzony SHA na main, marketing version z project.yml i unikalny dodatni numer build. **Wynik** — przetworzony build dostępny w wewnętrznej grupie TestFlight.

- [x] W `scripts/test_ios_release.py` zbudować testy kontraktu dla `scripts/ios_release.sh verify` na sztucznym manifeście. Oczekiwać kodu różnego od zera dla złego SHA, Team ID, bundle ID, wygasłego profilu, niezgodnego hasha IPA oraz tego samego numeru z innym SHA. Dla zgodnego zestawu oczekiwać 0. Uruchomić `python3 -m unittest discover -s scripts -p 'test_ios_release.py'` przed implementacją i po niej.
- [x] Dodać ręczny ios-release.yml ograniczony do main, bez PR i bez checkoutu dowolnego ref w zadaniu z sekretami. Przyjąć wejścia `source_sha` i `build_number`. Wymagać SHA równego github.sha oraz zielonego przebiegu ios-build dla tego SHA. Ustawić `contents: read`, `actions: read`, wspólną grupę concurrency i `cancel-in-progress: false`. Przed podpisaniem sprawdzić numer w App Store Connect. Nie modyfikować androidowego versionCode.
- [ ] Rozdzielić chronione środowiska GitHub. `ios-sign` zawiera IOS_P12_BASE64, IOS_P12_PASSWORD i IOS_PROFILE_BASE64. `ios-upload` zawiera ASC_KEY_P8_BASE64, ASC_KEY_ID i ASC_ISSUER_ID. Ograniczyć środowiska do main, użyć zatwierdzania przez właściciela tam, gdzie jest dostępne. Nie wystawiać plików podpisanego wydania jako publicznych artefaktów. Dla publicznego repozytorium zastosować prywatny magazyn z krótką retencją i kontrolą dostępu lub prywatny proces wydawniczy.
- [ ] W trybie `archive` utworzyć tymczasowy keychain, zaimportować certyfikat, zdekodować profil przez `security cms -D`, porównać Team ID, application-identifier, termin ważności i certyfikat. Ustawić sprzątanie przez trap EXIT. Wygenerować projekt z bazowego YAML. Uruchomić `xcodebuild archive` dla schematu FM1Flasher, konfiguracji Release, generic/platform=iOS, z manualnym podpisem, DEVELOPMENT_TEAM, PROVISIONING_PROFILE_SPECIFIER, CURRENT_PROJECT_VERSION i jawnym archivePath.
- [ ] W trybie `export` wygenerować tymczasowy ExportOptions.plist według `xcodebuild -help` wybranego Xcode. Użyć metody app-store-connect, podpisu manualnego, mapy profilu i wyłączyć automatyczną zmianę numeru kompilacji. Wykonać `xcodebuild -exportArchive`. Sprawdzić `codesign --verify --deep --strict` na aplikacji po eksporcie, wersję, uprawnienia, brak get-task-allow=true i sumę SHA-256. Zachować prywatnie dSYM oraz manifest powiązany z SHA. Publiczne logi nie mogą zawierać profilu ani danych kluczy.
- [ ] W osobnym kroku wysyłki pobrać niezmienione IPA i porównać z zatwierdzonym hashem. Przez obsługiwane w danym Xcode narzędzie Transporter z kluczem API zweryfikować i wysłać IPA. Po błędzie sieci odpytać App Store Connect o wersję i build. Przy Processing poczekać na wynik, przy już przyjętym buildzie nie wysyłać ponownie. Przy wymaganej zmianie binarnej nadać nowy numer. Nie ponawiać w ciemno.
- [ ] Po przetworzeniu uzupełnić rzeczywiste informacje o szyfrowaniu, dodać właściciela do grupy wewnętrznej, zainstalować z TestFlight i powtórzyć zadania 4–6 w zakresie uruchomienia, biblioteki i sprzętu. Nie wybierać opcji TestFlight Internal Only dla kandydata do App Store. Przy ścieżce rezerwowej przed zadaniem 6 pozostawić zakaz publikacji do pozytywnego wyniku sprzętowego. Commit `ci(ios): separate signed archive and TestFlight upload` przed produkcyjnym przebiegiem, raport dopisać po nim.

### Zadanie 9. App Review i ręczne wydanie

**Wejście** — konkretny build z TestFlight po akceptacji. **Wynik** — zatwierdzone i ręcznie wydane zgłoszenie albo udokumentowany powód wstrzymania.

- [ ] W `docs/ios/release.md` zapisać parę wersja/build, SHA i wynik testów. Sprawdzić bieżące wymagania SDK, umowy, dostępność terytorialną i informacje wymagane od wydawcy. Zweryfikować uprawnienia do rozpowszechniania firmware, materiałów producenta i oznaczeń. Niewyjaśnione prawa blokują publikację tych treści.
- [ ] Przygotować opis, zrzuty z rzeczywistej wersji iOS, kategorię, klasyfikację wiekową, działający URL wsparcia i publiczną politykę prywatności. Podać wymagane połączenie USB MIDI oraz konieczność podłączenia FM-1. Usunąć obietnice funkcji dostępnych wyłącznie na Androidzie. Zweryfikować App Privacy na podstawie zadania 7.
- [ ] W Review Notes wyjaśnić, że pobrany firmware jest przeznaczony dla zewnętrznego instrumentu i nie jest wykonywany na iPhonie. Opisać przeglądanie biblioteki bez sprzętu, kroki odczytu oraz przebieg aktualizacji. Przygotować film z działającej konfiguracji i możliwość udostępnienia sprzętu recenzentowi na żądanie. Film nie gwarantuje akceptacji.
- [ ] Porównać numer wybrany w App Store Connect z zaakceptowanym raportem. Przy rozbieżności wstrzymać zgłoszenie. Wybrać wydanie ręczne. Właściciel wysyła do recenzji. Zmiana binarki po uwagach Apple oznacza powrót do zadania 8.
- [ ] Po zatwierdzeniu właściciel uruchamia publikację. Zweryfikować instalację sklepową, zimny start, bibliotekę i odczyt MIDI. Dopiero wtedy dodać link do README.md i zaktualizować MIGRATION.md. Jeśli pojawi się ryzyko niepoprawnego zapisu, wstrzymać dystrybucję, ostrzec użytkowników i przygotować poprawione wydanie. Wycofanie ze sprzedaży nie cofa instalacji. Commit `docs(ios): document verified App Store release`.

## Wzór raportu odbioru

Każdy przebieg otrzymuje osobny wiersz. Statusy — NIE URUCHOMIONO, OK, BŁĄD, BLOKADA. Do każdego błędu dołączyć krótką reprodukcję i ostatni potwierdzony etap.

| Data | Kanał i SHA | Wersja/build | Telefon i iOS | FM-1 i połączenie | Próba | Oczekiwane | Faktyczne | Status |
|---|---|---|---|---|---|---|---|---|
| — | lokalny IPA | — | — | bez instrumentu | zimny start | widoczny interfejs | — | NIE URUCHOMIONO |

W prywatnym raporcie powiązać wiersz z hashem właściwej paczki, przebiegiem CI i danymi diagnostycznymi po anonimizacji. Nie utożsamiać sumy lokalnie podpisanego pliku z sumą unsigned IPA ani kopii przetworzonej przez Apple z plikiem wysłanym do Apple.

## Dokumentacja do sprawdzenia przy wdrożeniu

- [GitHub — środowiska macOS](https://docs.github.com/en/actions/reference/runners/github-hosted-runners) i [Kotlin — integracja bezpośrednia z Xcode](https://kotlinlang.org/docs/multiplatform/multiplatform-direct-integration.html).
- [Apple — ograniczenia konta osobistego](https://developer.apple.com/help/account/basics/about-your-developer-account/) i [narzędzie iloader](https://github.com/nab138/iloader).
- [Aktualne wymagania Apple](https://developer.apple.com/news/upcoming-requirements/) — przed wysyłką potwierdzić aktualne minimum, w chwili opracowania planu Xcode 26 i SDK iOS 26. Minimalny system na telefonie to odrębne ustawienie.
- [Wysyłanie kompilacji](https://developer.apple.com/help/app-store-connect/manage-builds/upload-builds/), [wewnętrzny TestFlight](https://developer.apple.com/help/app-store-connect/test-a-beta-version/add-internal-testers) i [App Review Guidelines](https://developer.apple.com/app-store/review/guidelines/).
