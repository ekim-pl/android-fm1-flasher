# Odbiór FM-1 Flasher dla iPhone’a

## 13 grudnia 2026 — eksperymentalna wersja 0.14.1 (52)

[GitHub Actions](https://github.com/ekim-pl/android-fm1-flasher/actions/runs/49058248873) zbudowało niepodpisane [IPA dla iPhone’a](https://github.com/ekim-pl/android-fm1-flasher/releases/tag/nightly-1000044) z commitu `306ed0f2260a13dc27c5168c2820118bfe7722b4`. Xcode 26.0.1, SDK 26.0, arm64, iOS 15.0+, Debug. Na symulatorze przeszło 155 testów Kotlin/Native i 6 XCTest.

SHA-256 pobranego IPA zgadza się z manifestem i wynosi `2098b4c1d3edc347b72885105d66e146dff11621b76f877f1b65e8d70441209f`. Przed instalacją wymagany jest lokalny podpis. Testy na fizycznym iPhonie i FM-1 pozostają do wykonania.

## 13 grudnia 2026 — wcześniejsze prace lokalne

Na tym etapie nie było jeszcze IPA. [Instalacja z Linuksa](iphone.md) i [oddzielne wydanie](release.md) są przygotowane do prób. Wersja projektu 0.13.2, build 50. Wyniki dotyczą lokalnych zmian na bazie `d47b19c6d9c50ef166d9c8b442028a5c7e78b7cb`. Sam ten commit nie zawiera zmian.

- Checkout `t3-592ecad5-2fa8a43ccacecabb`, gałąź `t3/ios-iphone-flasher-support`, origin `https://github.com/ekim-pl/android-fm1-flasher.git`, domyślna `main`. Na początku brak zmian staged, unstaged i nowych plików, brak AGENTS.md. Wrapper, JAR, właściwości, oba YAML i cztery istniejące źródła Swift są śledzone. Skopiowano wyłącznie trzy brakujące dokumenty iOS z głównego checkoutu. Przed budową w CI trzeba włączyć też nowe pliki implementacji.
- Ubuntu 24.04 x86_64, JDK 17.0.21.1, Gradle 8.13, Android SDK 36, Kotlin 2.2.21, Compose 1.9.3. Zachowano zależności i numerację Androida. Pierwszą próbę zatrzymała blokada zapisu cache Gradle. Po udostępnieniu cache uzyskano wynik bazowy.
- Właściciel podał iPhone 15 z najnowszym iOS. Dokładna wersja, kabel USB-C do danych, ewentualny adapter i zasilanie FM-1 pozostają niepotwierdzone. Na hoście jest usbmuxd. Przygotowano w katalogu tymczasowym idevicepair 1.3.0 i oficjalny pakiet [iloader 2.4.3](https://github.com/nab138/iloader/releases/tag/v2.4.3) amd64, porównano SHA-256 z metadanymi GitHub. Nie wykonano parowania ani logowania.

| Etap | Próba i wynik | Stan |
|---|---|---|
| Linux, baza | 131 testów JVM, obie kompilacje metadanych iOS wykonane | OK |
| Linux, pierwsze testy | Brak modułu pakowania, brak skryptu Release, brak wygaszania sesji, nieaktualny monitor, widoczne pakiety innego modelu. Kolejne testy ujawniły potwierdzenie po zmianie generacji podczas zamykania i utratę wyboru przy niedostępnym MIDI | BŁĄD, naprawiono |
| Linux, Kotlin/Native | Oba cele odrzuciły filtr @Throws na AutoCloseable.close. Po dopasowaniu kontraktu Kotlin i Swift powstały KLIB shared i composeApp dla iosArm64 i iosSimulatorArm64 oraz testowa KLIB shared dla symulatora | OK |
| Linux, JVM po zmianach | 134 testy shared, bez pominięć i błędów. Metadane iOS wykonane. Ostrzeżenia dotyczą m.in. expect/actual i powtarzających się nazw bibliotek metadanych | OK |
| Linux, Android | 231 testów, w tym 28 Portable, bez pominięć i błędów. assembleDebug, lintDebug (0 błędów, 30 ostrzeżeń), kontrola PL/EN/ZH | OK |
| Linux, Swift 6.2.3 | Analiza składni Swift, 4 XCTest w trybie Swift 5 dotyczące czasu w tle, blokady ekranu i portów. Stan sesji, dziennik i postęp badano osobno na atrapach Kotlin | OK |
| Linux, narzędzia | Pełne 53 testy Python z FM1_BUNDLE_INTEGRATION=1, w tym 18 testów iOS obejmujących odrzucenie arm64 IOSSIMULATOR, braków plików, obcego SHA i zmiany widoczności. bash -n obu skryptów, actionlint 1.7.9 obu workflow, git check-ignore i diff --check | OK |
| macOS | Brak Xcode. Do wykonania XcodeGen, kompilacja Swift z wygenerowanym nagłówkiem, linkowanie, kontrola minimum zależności, iphoneos, rzeczywiste IPA, ZIP i suma | BLOKADA |
| Symulator ARM64 | Brak środowiska iOS w panelu urządzeń. Oczekiwane wykonanie Kotlin/Native i XCTest w Xcode oraz start UI | NIE URUCHOMIONO |
| iPhone 15 | Podpis, instalacja, zimny start, PL/EN/ZH, obrót, motyw, licencje, Hub, ulubione, restart offline i odnowienie bez utraty biblioteki | NIE URUCHOMIONO |
| FM-1, odczyt | Widoczność w CoreMIDI, model, wersja, trzy ponowne podłączenia poza zapisem, monitor w tle | NIE URUCHOMIONO |
| FM-1, aktualizacja | Brak decyzji o zapisie, kopii, potwierdzenia odzyskania, typu pamięci, wersji przed i po, źródła i SHA pakietu. Port bootloadera, potwierdzenie po resecie i niezależny odczyt pozostają otwarte | BLOKADA |
| Release i TestFlight | Brak zatwierdzonego kandydata, prywatnego procesu z uprawnieniami i odbioru na urządzeniu. Nie wysłano do Apple | NIE URUCHOMIONO |

## Powtórzenie i granice dowodów

```bash
./gradlew :shared:jvmTest :composeApp:compileIosMainKotlinMetadata --stacktrace
./gradlew -Pkotlin.native.enableKlibsCrossCompilation=true :shared:compileKotlinIosArm64 :composeApp:compileKotlinIosArm64 :composeApp:compileKotlinIosSimulatorArm64 :shared:compileTestKotlinIosSimulatorArm64
./gradlew :app:testDebugUnitTest :app:assembleDebug :app:lintDebug
python3 tools/sync-resources.py --check
python3 -m unittest discover -s scripts -p 'test_ios_*.py'
bash -n scripts/ios_build.sh
bash -n scripts/ios_release.sh
actionlint .github/workflows/ios-build.yml .github/workflows/ios-release.yml
git diff --check
git status --short --untracked-files=all
```

W końcowej próbie Gradle ponowiono zadania JVM, metadanych i Androida z `--rerun-tasks` (166 wykonanych). Pominięte generatory Compose dla nieużywanych katalogów zasobów nie zastępują kontroli tłumaczeń. Niezależny przegląd wskazał konflikt @Throws, brak walidacji licencji i manifestu, potrzebę sprawdzania prywatności repozytorium po oczekiwaniu na akceptację i dobowy limit Hub. Dodano testy i poprawki, zachowano limit Hub. Próbne archiwa z atrap nie służą do instalacji.

Wybrano [macos-15 ARM64 z Xcode 26.0.1 i SDK 26.0](https://github.com/actions/runner-images/blob/main/images/macos/macos-15-arm64-Readme.md), zgodnie z [tabelą Kotlin 2.2.21](https://kotlinlang.org/docs/multiplatform/multiplatform-compatibility-guide.html) i [minimum Apple](https://developer.apple.com/support/upcoming-requirements/). Wersja AGP w repozytorium wykracza poza zakres z tabeli Kotlin. Nie stwierdzono potrzeby globalnej aktualizacji. Zachowano [integrację frameworka z fazą Xcode](https://kotlinlang.org/docs/multiplatform/multiplatform-direct-integration.html). Zweryfikowano SHA akcji z tagami checkout v6.1.0, setup-java v5.7.0, setup-android v3.2.2 i upload-artifact v6.0.0. Po zmianie obrazu ponownie sprawdź dostępność narzędzi.

Wpisuj każdy przyszły przebieg oddzielnie. W prywatnym rejestrze powiąż datę, kanał, URL, SHA źródła, wersję/build, sumę konkretnej paczki, telefon i system, przewód, zasilanie, model, wynik oczekiwany, rzeczywisty oraz ostatni potwierdzony etap. Oddziel sumy przed i po podpisaniu oraz po przetworzeniu przez Apple. Nie zapisuj w repozytorium identyfikatorów urządzeń, surowych logów ani materiałów konta.

## Rozszerzenie funkcji iPhone’a — próby do wykonania

Powyższe wyniki dotyczą wcześniejszego zakresu. Dla rozszerzonej wersji zapisz nowy SHA i osobny wynik każdego kroku z [instrukcji dla iPhone’a](iphone.md). Poniższe próby na iPhonie pozostają niewykonane.

| Zakres | Oczekiwany wynik |
| --- | --- |
| Źródła i biblioteka | Domyślne katalogi, własne publiczne źródła, filtry, import FWSC, zgodność według SHA-256, cofnięcie usunięcia i restart offline. |
| Core MIDI | Odrębne porty kilku FM-1, ponowna identyfikacja, zachowanie nazw i historii, podgląd kolejki. Pierwszą zatwierdzoną aktualizację sprawdź osobno na jednym FM-1. |
| DX7 | Wybór i anulowanie pliku, import SYX/BIN/ZIP, eksport SYX/ZIP, odbiór MIDI bez zapisu do instrumentu. |
| MBOOT | Odczyt diagnostyki, weryfikacja dwóch odczytów i CRC32, eksport ZIP oraz niezależne sprawdzenie SHA-256 obrazu. |
| SMK-37 | Przeglądanie katalogu i odczyt tożsamości bez możliwości instalacji. |

### Weryfikacja lokalna rozszerzenia z 13 grudnia 2026

W drzewie roboczym opartym na `15fb08b` przeszło 156 testów wspólnych na JVM, 244 testy jednostkowe Androida, 18 testów narzędzi iOS oraz 6 testów Swift na Linuksie. Symulacja dwóch FM-1 o tej samej nazwie wymagała czterech osobnych potwierdzeń portów. Druga próba potwierdziła, że po przejściu w tło kolejka pozostawia drugi instrument bez zmian. Sprawdzono też utratę miejsca na historię, zmianę wersji drugiego urządzenia przed startem i migrację nieprawidłowego katalogu.

Kompilacja bibliotek Kotlin dla iOS ARM64 i symulatora ARM64 oraz analiza składni Swift nie sprawdzają linkowania z SDK Apple. Do weryfikacji pozostają kompilacja w Xcode, instalacja, interfejs UIKit, działanie Core MIDI i próby z fizycznym sprzętem.

### Integracja wersji eksperymentalnej 0.14.1 (52)

Gałąź iPhone została połączona z lokalnym main `f229f4c`. Ekrany biblioteki, urządzeń, planu i ustawień używają wspólnego motywu ekiM. Na iPhonie po przeglądzie planu pozostaje osobne potwierdzenie kolejki. Przy odbiorze należy porównać opis portu i SHA-256 każdej pozycji. Na Androidzie standardowa kolejka FM-1 zachowuje dotychczasowe zachowanie.

Na Linuksie przeszło 160 testów JVM modułu shared, 252 testy jednostkowe Androida i 18 testów narzędzi iOS. Zbudowano APK debug oraz APK testów, biblioteki Kotlin dla urządzenia i symulatora ARM64 oraz testową bibliotekę dla symulatora. Lint Androida zgłosił 0 błędów i 30 ostrzeżeń. Sprawdzono zgodność zasobów językowych. Wyniki lokalne nie obejmują uruchomienia aplikacji na iPhonie ani testów sprzętowych. Wcześniejsze wyniki dla 0.13.2 dotyczą poprzedniej wersji projektu.
